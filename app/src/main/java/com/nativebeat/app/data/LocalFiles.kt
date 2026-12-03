package com.nativebeat.app.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav")

data class ImportResult(val added: Int, val skipped: Int)

/** Импорт локальной музыки через Storage Access Framework (без разрешений на хранилище). */
object LocalImporter {

    /** Файлы, выбранные пользователем (OpenMultipleDocuments). */
    suspend fun importFiles(context: Context, uris: List<Uri>): ImportResult = withContext(Dispatchers.IO) {
        val tracks = ArrayList<Track>()
        var skipped = 0
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val track = readTrack(context, uri)
            if (track != null) tracks += track else skipped++
        }
        LibraryStore.addLocal(tracks)
        AppLog.i("Import", "Files: added=${tracks.size} skipped=$skipped")
        ImportResult(tracks.size, skipped)
    }

    /** Сканирование папки (OpenDocumentTree) с подпапками. */
    suspend fun scanTree(context: Context, tree: Uri): ImportResult = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val root = DocumentFile.fromTreeUri(context, tree) ?: return@withContext ImportResult(0, 0)
        val tracks = ArrayList<Track>()
        var skipped = 0
        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 8) return
            for (f in dir.listFiles()) {
                if (f.isDirectory) {
                    walk(f, depth + 1)
                } else if (f.name?.substringAfterLast('.', "")?.lowercase() in AUDIO_EXT) {
                    val t = readTrack(context, f.uri)
                    if (t != null) tracks += t else skipped++
                }
            }
        }
        walk(root, 0)
        LibraryStore.addLocal(tracks)
        AppLog.i("Import", "Folder scan: added=${tracks.size} skipped=$skipped")
        ImportResult(tracks.size, skipped)
    }

    private fun readTrack(context: Context, uri: Uri): Track? {
        val name = displayName(context, uri) ?: uri.lastPathSegment ?: return null
        if (name.substringAfterLast('.', "").lowercase() !in AUDIO_EXT) return null
        val id = "local:" + Integer.toHexString(uri.toString().hashCode())
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            val title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                ?: name.substringBeforeLast('.')
            val artist = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.takeIf { it.isNotBlank() }
                ?: "Неизвестный исполнитель"
            val album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            val durSec = ((r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000).toInt()
            var thumb = ""
            r.embeddedPicture?.let { bytes ->
                val dir = File(context.filesDir, "covers").apply { mkdirs() }
                val f = File(dir, id.replace(':', '_') + ".jpg")
                runCatching { f.writeBytes(bytes) }.onSuccess { thumb = f.absolutePath }
            }
            Track(id, title, artist, album, durSec, thumb, uri.toString())
        } catch (e: Exception) {
            AppLog.e("Import", "Cannot read $name", e)
            null
        } finally {
            runCatching { r.release() }
        }
    }

    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

/** Экспорт треков в общую папку «Загрузки» (Downloads/MusicHub) через MediaStore. */
object Exporter {

    data class Result(val ok: Int, val failed: Int, val message: String?)

    suspend fun export(context: Context, tracks: List<Track>, downloadedPaths: Map<String, String>): Result =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@withContext Result(0, tracks.size, "Экспорт в «Загрузки» работает на Android 10 и новее")
            }
            var ok = 0
            var failed = 0
            for (t in tracks) {
                try {
                    val srcStream = when {
                        t.uri != null -> context.contentResolver.openInputStream(Uri.parse(t.uri))
                        downloadedPaths[t.id] != null -> File(downloadedPaths.getValue(t.id)).inputStream()
                        else -> null
                    } ?: throw IllegalStateException("Нет файла для ${t.title}")
                    val ext = when {
                        t.uri != null -> (DocumentName.of(context, t) ?: "").substringAfterLast('.', "mp3")
                        else -> "m4a"
                    }
                    val fileName = sanitize("${t.artist} - ${t.title}") + "." + ext
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeFor(ext))
                        put(MediaStore.Downloads.RELATIVE_PATH, "Download/MusicHub")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("MediaStore insert failed")
                    srcStream.use { input ->
                        resolver.openOutputStream(target)!!.use { output -> input.copyTo(output) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(target, values, null, null)
                    ok++
                } catch (e: Exception) {
                    failed++
                    AppLog.e("Export", "Failed '${t.title}'", e)
                }
            }
            AppLog.i("Export", "ok=$ok failed=$failed")
            Result(ok, failed, null)
        }

    private fun sanitize(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)

    private fun mimeFor(ext: String) = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    private object DocumentName {
        fun of(context: Context, t: Track): String? = t.uri?.let { LocalImporter.displayName(context, Uri.parse(it)) }
    }
}
