package com.nativebeat.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Тонкая обёртка: вся работа с сетью и парсингом YouTube — в C++, здесь только разбор компактного JSON. */
object MusicRepository {

    suspend fun search(query: String, continuation: String? = null): Result<SearchPage> =
        withContext(Dispatchers.IO) {
            safe {
                val obj = JSONObject(NativeBridge.nativeSearch(query, continuation ?: ""))
                checkOk(obj)
                SearchPage(
                    tracks = parseTracks(obj.getJSONArray("tracks")),
                    continuation = obj.optString("continuation").ifEmpty { null },
                )
            }
        }

    suspend fun home(): Result<List<Shelf>> = withContext(Dispatchers.IO) {
        safe {
            val obj = JSONObject(NativeBridge.nativeHome())
            checkOk(obj)
            val arr = obj.getJSONArray("shelves")
            List(arr.length()) { i ->
                val s = arr.getJSONObject(i)
                Shelf(s.optString("title"), parseTracks(s.getJSONArray("tracks")))
            }
        }
    }

    suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) { NativeBridge.nativeCacheSize() }

    suspend fun clearCache() = withContext(Dispatchers.IO) { NativeBridge.nativeClearCache() }

    private fun checkOk(obj: JSONObject) {
        if (!obj.optBoolean("ok", false)) throw RuntimeException(obj.optString("error", "Unknown error"))
    }

    private fun parseTracks(arr: JSONArray): List<Track> = List(arr.length()) { i ->
        val t = arr.getJSONObject(i)
        Track(
            id = t.getString("id"),
            title = t.optString("title"),
            artist = t.optString("artist"),
            album = t.optString("album"),
            durationSec = t.optInt("duration", 0),
            thumb = t.optString("thumb"),
        )
    }

    private inline fun <T> safe(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLog.e("Repo", "Request failed", e)
        Result.failure(e)
    }
}
