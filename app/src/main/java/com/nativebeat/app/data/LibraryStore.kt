package com.nativebeat.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DownloadedTrack(val track: Track, val path: String, val sizeBytes: Long)
data class HistoryEntry(val track: Track, val playedAt: Long, val plays: Int)

/**
 * Локальное хранилище библиотеки (JSON-файлы в приватной папке приложения):
 * скачанные треки, импортированные файлы, избранное, история.
 */
object LibraryStore {
    private lateinit var dir: File
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _downloads = MutableStateFlow<List<DownloadedTrack>>(emptyList())
    private val _local = MutableStateFlow<List<Track>>(emptyList())
    private val _favorites = MutableStateFlow<List<Track>>(emptyList())
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())

    val downloads: StateFlow<List<DownloadedTrack>> = _downloads.asStateFlow()
    val localTracks: StateFlow<List<Track>> = _local.asStateFlow()
    val favorites: StateFlow<List<Track>> = _favorites.asStateFlow()
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    fun init(context: Context) {
        dir = File(context.filesDir, "library").apply { mkdirs() }
        _downloads.value = readArray("downloads.json").map {
            DownloadedTrack(Track.fromJson(it.getJSONObject("track")), it.getString("path"), it.optLong("size"))
        }.filter { File(it.path).exists() }
        _local.value = readArray("local.json").map { Track.fromJson(it) }
        _favorites.value = readArray("favorites.json").map { Track.fromJson(it) }
        _history.value = readArray("history.json").map {
            HistoryEntry(Track.fromJson(it.getJSONObject("track")), it.optLong("at"), it.optInt("plays", 1))
        }
    }

    // ---------- загрузки ----------
    fun downloadedPath(id: String): String? = _downloads.value.firstOrNull { it.track.id == id }?.path

    fun addDownload(track: Track, file: File) {
        _downloads.update { list -> list.filter { it.track.id != track.id } + DownloadedTrack(track, file.absolutePath, file.length()) }
        saveDownloads()
    }

    fun removeDownload(id: String) {
        _downloads.value.firstOrNull { it.track.id == id }?.let { File(it.path).delete() }
        _downloads.update { list -> list.filter { it.track.id != id } }
        saveDownloads()
    }

    private fun saveDownloads() = write("downloads.json", JSONArray().also { arr ->
        _downloads.value.forEach { arr.put(JSONObject().put("track", it.track.toJson()).put("path", it.path).put("size", it.sizeBytes)) }
    })

    // ---------- мои треки (импорт) ----------
    fun addLocal(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        _local.update { old ->
            val ids = tracks.map { it.id }.toSet()
            old.filter { it.id !in ids } + tracks
        }
        write("local.json", JSONArray().also { arr -> _local.value.forEach { arr.put(it.toJson()) } })
    }

    fun removeLocal(id: String) {
        _local.update { list -> list.filter { it.id != id } }
        write("local.json", JSONArray().also { arr -> _local.value.forEach { arr.put(it.toJson()) } })
    }

    // ---------- избранное ----------
    fun toggleFavorite(track: Track) {
        _favorites.update { list ->
            if (list.any { it.id == track.id }) list.filter { it.id != track.id } else listOf(track) + list
        }
        write("favorites.json", JSONArray().also { arr -> _favorites.value.forEach { arr.put(it.toJson()) } })
    }

    // ---------- история ----------
    fun recordPlay(track: Track) {
        _history.update { list ->
            val old = list.firstOrNull { it.track.id == track.id }
            (listOf(HistoryEntry(track, System.currentTimeMillis(), (old?.plays ?: 0) + 1)) + list.filter { it.track.id != track.id })
                .take(300)
        }
        write("history.json", JSONArray().also { arr ->
            _history.value.forEach { arr.put(JSONObject().put("track", it.track.toJson()).put("at", it.playedAt).put("plays", it.plays)) }
        })
    }

    fun clearHistory() {
        _history.value = emptyList()
        write("history.json", JSONArray())
    }

    // ---------- файлы ----------
    private fun readArray(name: String): List<JSONObject> = runCatching {
        val f = File(dir, name)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        List(arr.length()) { arr.getJSONObject(it) }
    }.getOrDefault(emptyList())

    private fun write(name: String, arr: JSONArray) {
        val text = arr.toString()
        io.launch {
            synchronized(lock) {
                runCatching {
                    val tmp = File(dir, "$name.tmp")
                    tmp.writeText(text)
                    tmp.renameTo(File(dir, name))
                }
            }
        }
    }
}
