package com.nativebeat.app.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nativebeat.app.App
import com.nativebeat.app.data.DlState
import com.nativebeat.app.data.DlStatus
import com.nativebeat.app.data.DownloadRepository
import com.nativebeat.app.data.LibraryStore
import com.nativebeat.app.data.NetworkMonitor
import com.nativebeat.app.data.Track
import com.nativebeat.app.player.PlayerController
import com.nativebeat.app.player.PlayerUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Глобальная модель плеера. Живёт на уровне Activity, поэтому мини-плеер, закреплённый над
 * нижней навигацией, не пересоздаётся при переходах между вкладками.
 */
class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val controller: PlayerController = (app as App).player

    val state: StateFlow<PlayerUiState> = controller.state

    /** Состояние загрузки по id трека (скачанные из LibraryStore считаются DONE). */
    val downloads: StateFlow<Map<String, DlState>> =
        combine(DownloadRepository.states, LibraryStore.downloads) { running, done ->
            running + done.associate { it.track.id to DlState(DlStatus.DONE, 1f) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val favoriteIds: StateFlow<Set<String>> =
        LibraryStore.favorites.map { list -> list.map { it.id }.toSet() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val online: StateFlow<Boolean> = NetworkMonitor.online

    init {
        // История прослушивания: пишем каждый новый текущий трек
        viewModelScope.launch {
            controller.state.map { it.current }.filterNotNull().distinctUntilChangedBy { it.id }.collect {
                LibraryStore.recordPlay(it)
            }
        }
    }

    fun play(tracks: List<Track>, index: Int) = controller.playTracks(tracks, index)
    fun togglePlayPause() = controller.togglePlayPause()
    fun next() = controller.next()
    fun previous() = controller.previous()
    fun seekTo(ms: Long) = controller.seekTo(ms)
    fun skipTo(index: Int) = controller.skipTo(index)
    fun toggleShuffle() = controller.toggleShuffle()
    fun cycleRepeat() = controller.cycleRepeat()
    fun setBass(db: Float) = controller.setBassBoost(db)
    fun dismissError() = controller.dismissError()

    fun toggleFavorite(track: Track) = LibraryStore.toggleFavorite(track)

    fun download(track: Track) = DownloadRepository.enqueue(getApplication(), track)
    fun cancelDownload(id: String) = DownloadRepository.cancel(getApplication(), id)
    fun deleteDownload(id: String) = DownloadRepository.delete(getApplication(), id)
}
