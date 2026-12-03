package com.nativebeat.app.vm

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nativebeat.app.data.Exporter
import com.nativebeat.app.data.LibraryStore
import com.nativebeat.app.data.LocalImporter
import com.nativebeat.app.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Импорт / экспорт локальных файлов. Результат операций приходит как одноразовое сообщение. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun consumeMessage() {
        _message.value = null
    }

    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val r = LocalImporter.importFiles(getApplication(), uris)
            _busy.value = false
            _message.value = "Добавлено: ${r.added}" + if (r.skipped > 0) ", пропущено: ${r.skipped}" else ""
        }
    }

    fun scanFolder(tree: Uri?) {
        if (tree == null) return
        viewModelScope.launch {
            _busy.value = true
            val r = LocalImporter.scanTree(getApplication(), tree)
            _busy.value = false
            _message.value = if (r.added == 0) "Аудиофайлы не найдены" else "Добавлено: ${r.added}" +
                if (r.skipped > 0) ", пропущено: ${r.skipped}" else ""
        }
    }

    fun export(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val paths = LibraryStore.downloads.value.associate { it.track.id to it.path }
            val r = Exporter.export(getApplication(), tracks, paths)
            _busy.value = false
            _message.value = r.message ?: ("Экспортировано в Загрузки/MusicHub: ${r.ok}" + if (r.failed > 0) ", ошибок: ${r.failed}" else "")
        }
    }

    fun removeLocal(id: String) = LibraryStore.removeLocal(id)
}
