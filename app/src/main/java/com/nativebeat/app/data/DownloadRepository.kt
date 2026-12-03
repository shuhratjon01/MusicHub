package com.nativebeat.app.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.Constraints
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

enum class DlStatus { QUEUED, DOWNLOADING, DONE, FAILED }
data class DlState(val status: DlStatus, val progress: Float = 0f)

/** Менеджер загрузок: ставит задачи в WorkManager, хранит прогресс для UI. */
object DownloadRepository {
    private val _states = MutableStateFlow<Map<String, DlState>>(emptyMap())
    val states: StateFlow<Map<String, DlState>> = _states.asStateFlow()

    internal fun set(id: String, state: DlState?) {
        _states.update { m -> if (state == null) m - id else m + (id to state) }
    }

    fun enqueue(context: Context, track: Track) {
        if (track.isLocal || LibraryStore.downloadedPath(track.id) != null) return
        set(track.id, DlState(DlStatus.QUEUED))
        val data = Data.Builder()
            .putString("id", track.id).putString("title", track.title).putString("artist", track.artist)
            .putString("album", track.album).putString("thumb", track.thumb).putInt("duration", track.durationSec)
            .build()
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(data)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("dl_${track.id}", ExistingWorkPolicy.REPLACE, req)
        AppLog.i("Download", "Queued '${track.title}'")
    }

    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork("dl_$id")
        File(File(context.filesDir, "downloads"), "$id.part").delete()
        set(id, null)
    }

    fun delete(context: Context, id: String) {
        cancel(context, id)
        LibraryStore.removeDownload(id)
    }
}

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("id") ?: return@withContext Result.failure()
        val track = Track(
            id = id,
            title = inputData.getString("title").orEmpty(),
            artist = inputData.getString("artist").orEmpty(),
            album = inputData.getString("album").orEmpty(),
            durationSec = inputData.getInt("duration", 0),
            thumb = inputData.getString("thumb").orEmpty(),
        )
        val dir = File(applicationContext.filesDir, "downloads").apply { mkdirs() }
        val part = File(dir, "$id.part")
        val out = File(dir, "$id.m4a")
        var lastError: Exception? = null

        // До 3 попыток: уже загруженные куски лежат в дисковом кэше C++, поэтому повтор продолжает почти с того же места
        for (attempt in 1..3) {
            var handle = 0L
            try {
                DownloadRepository.set(id, DlState(DlStatus.DOWNLOADING, 0f))
                handle = NativeBridge.nativeOpenDownloadStream(id)       // сеть — в C++
                val total = NativeBridge.nativeStreamLength(handle)
                if (total <= 0) throw IOException("Unknown length")
                val buf = ByteArray(64 * 1024)
                var pos = 0L
                var lastReported = -1
                FileOutputStream(part).use { fos ->
                    while (pos < total) {
                        if (isStopped) throw CancellationException("stopped")
                        val want = minOf(buf.size.toLong(), total - pos).toInt()
                        val n = NativeBridge.nativeReadStream(handle, pos, buf, 0, want)
                        if (n <= 0) throw IOException("Read failed at byte $pos of $total (${pos * 100 / total}%)")
                        fos.write(buf, 0, n)
                        pos += n
                        val pct = (pos * 100 / total).toInt()
                        if (pct != lastReported) {
                            lastReported = pct
                            DownloadRepository.set(id, DlState(DlStatus.DOWNLOADING, pos.toFloat() / total))
                        }
                    }
                }
                if (!part.renameTo(out)) throw IOException("Cannot save file")
                LibraryStore.addDownload(track, out)
                DownloadRepository.set(id, null)   // «скачано» берётся из LibraryStore
                AppLog.i("Download", "Done '${track.title}' (${out.length()} bytes, attempt $attempt)")
                return@withContext Result.success()
            } catch (e: CancellationException) {
                part.delete()
                DownloadRepository.set(id, null)
                return@withContext Result.failure()
            } catch (e: Exception) {
                lastError = e
                AppLog.e("Download", "Attempt $attempt/3 failed for '${track.title}'", e)
            } finally {
                if (handle != 0L) NativeBridge.nativeCloseStream(handle)
            }
            if (attempt < 3) delay(2000L * attempt)
        }
        part.delete()
        DownloadRepository.set(id, DlState(DlStatus.FAILED))
        AppLog.e("Download", "Giving up on '${track.title}'", lastError)
        Result.failure()
    }
}
