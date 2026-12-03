package com.nativebeat.app.data

import org.json.JSONObject

/**
 * Трек. [uri] != null — локальный файл («Мои треки»); иначе это трек YouTube Music (id = videoId).
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val thumb: String,
    val uri: String? = null,
) {
    val isLocal: Boolean get() = uri != null

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("artist", artist).put("album", album)
        .put("duration", durationSec).put("thumb", thumb).put("uri", uri ?: "")

    companion object {
        fun fromJson(o: JSONObject) = Track(
            id = o.getString("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            durationSec = o.optInt("duration", 0),
            thumb = o.optString("thumb"),
            uri = o.optString("uri").ifEmpty { null },
        )
    }
}

data class Shelf(val title: String, val tracks: List<Track>)

data class SearchPage(val tracks: List<Track>, val continuation: String?)

private val sizeRegex = Regex("=w\\d+-h\\d+")

/** Увеличенная обложка для плеера (у googleusercontent размер задаётся в URL). */
fun Track.bigThumb(): String = if (thumb.contains("googleusercontent") || thumb.contains("ggpht")) {
    thumb.replace(sizeRegex, "=w720-h720")
} else thumb

fun formatTime(totalSeconds: Long): String {
    val s = if (totalSeconds < 0) 0 else totalSeconds
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f ГБ".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f МБ".format(bytes / 1_048_576.0)
    else -> "%d КБ".format(bytes / 1024)
}
