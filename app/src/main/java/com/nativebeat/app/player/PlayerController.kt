package com.nativebeat.app.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import android.net.Uri
import com.nativebeat.app.data.AppLog
import com.nativebeat.app.data.LibraryStore
import com.nativebeat.app.data.NativeBridge
import com.nativebeat.app.data.Track
import com.nativebeat.app.data.bigThumb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val error: String? = null,
    val bassDb: Float = 0f,
)

/** Мост между UI и PlaybackService (Media3 MediaController). Все вызовы — на главном потоке. */
class PlayerController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()
    private val future: ListenableFuture<MediaController>

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFull(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            AppLog.e("Player", "Playback error ${error.errorCodeName} (track ${controller?.currentMediaItem?.mediaId})", error)
            _state.update { it.copy(error = error.cause?.message ?: error.message ?: "Playback error") }
            controller?.let { c ->
                if (c.hasNextMediaItem()) {
                    c.seekToNextMediaItem()
                    c.prepare()
                    c.play()
                }
            }
        }
    }

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = try {
                future.get()
            } catch (e: Exception) {
                _state.update { it.copy(error = "Cannot connect to playback service") }
                return@addListener
            }
            controller = c
            c.addListener(listener)
            syncFull(c)
            while (pending.isNotEmpty()) pending.removeFirst().invoke(c)
        }, ContextCompat.getMainExecutor(context))

        scope.launch {
            while (true) {
                delay(250)
                val c = controller ?: continue
                if (c.isPlaying || c.playbackState == Player.STATE_BUFFERING) {
                    _state.update {
                        it.copy(
                            positionMs = c.currentPosition.coerceAtLeast(0),
                            bufferedMs = c.bufferedPosition.coerceAtLeast(0),
                            durationMs = c.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                        )
                    }
                }
            }
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else pending.addLast(block)
    }

    private fun syncFull(p: Player) {
        val items = List(p.mediaItemCount) { p.getMediaItemAt(it).toTrack() }
        val idx = p.currentMediaItemIndex
        _state.update {
            it.copy(
                current = items.getOrNull(idx),
                currentIndex = idx,
                queue = items,
                isPlaying = p.isPlaying,
                isBuffering = p.playbackState == Player.STATE_BUFFERING,
                positionMs = p.currentPosition.coerceAtLeast(0),
                bufferedMs = p.bufferedPosition.coerceAtLeast(0),
                durationMs = p.duration.takeIf { d -> d > 0 } ?: (items.getOrNull(idx)?.durationSec?.times(1000L) ?: 0L),
                shuffle = p.shuffleModeEnabled,
                repeatMode = p.repeatMode,
                hasNext = p.hasNextMediaItem(),
                hasPrevious = p.hasPreviousMediaItem(),
                error = if (p.isPlaying) null else it.error,
            )
        }
    }

    // ---------- команды ----------

    fun playTracks(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        AppLog.i("Player", "Play '${tracks[startIndex.coerceIn(0, tracks.lastIndex)].title}' (queue ${tracks.size})")
        val items = tracks.map { it.toMediaItem() }
        withController { c ->
            c.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), 0L)
            c.prepare()
            c.play()
        }
    }

    fun togglePlayPause() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
            c.play()
        }
    }

    fun next() = withController { it.seekToNextMediaItem() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun skipTo(index: Int) = withController { c ->
        c.seekToDefaultPosition(index)
        c.play()
    }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setBassBoost(db: Float) {
        NativeBridge.nativeFxSetBass(db)   // DSP живёт в C++, в том же процессе
        _state.update { it.copy(bassDb = db) }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

private fun Track.toMediaItem(): MediaItem {
    // Приоритет: локальный файл пользователя -> скачанный файл -> потоковая передача через C++
    val playUri: Uri = when {
        uri != null -> Uri.parse(uri)
        else -> LibraryStore.downloadedPath(id)?.let { Uri.fromFile(java.io.File(it)) } ?: streamUri(id)
    }
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(playUri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setDurationMs(durationSec * 1000L)
                .setArtworkUri(if (thumb.isNotEmpty()) Uri.parse(bigThumb().let { if (it.startsWith("/")) "file://$it" else it }) else null)
                .setExtras(Bundle().apply {
                    putString("thumb", thumb)
                    putString("uri", uri)
                })
                .build()
        )
        .build()
}

private fun MediaItem.toTrack(): Track {
    val md = mediaMetadata
    return Track(
        id = mediaId,
        title = md.title?.toString().orEmpty(),
        artist = md.artist?.toString().orEmpty(),
        album = md.albumTitle?.toString().orEmpty(),
        durationSec = ((md.durationMs ?: 0L) / 1000).toInt(),
        thumb = md.extras?.getString("thumb") ?: md.artworkUri?.toString().orEmpty(),
        uri = md.extras?.getString("uri")?.ifEmpty { null },
    )
}
