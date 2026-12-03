package com.nativebeat.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.nativebeat.app.data.NativeBridge
import java.io.IOException

const val STREAM_SCHEME = "ytnative"

fun streamUri(videoId: String): Uri = Uri.parse("$STREAM_SCHEME://stream/$videoId")

/**
 * DataSource для ExoPlayer, байты которого отдаёт C++ (curl + чанки + дисковый кэш).
 * URI вида ytnative://stream/<videoId>.
 */
@UnstableApi
class NativeDataSource : BaseDataSource(/* isNetwork = */ true) {

    private var handle = 0L
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)

        val videoId = dataSpec.uri.lastPathSegment
            ?: throw IOException("Bad stream uri: ${dataSpec.uri}")
        handle = NativeBridge.nativeOpenStream(videoId)   // IOException при ошибке
        val total = NativeBridge.nativeStreamLength(handle)
        if (total <= 0) {
            releaseHandle()
            throw IOException("Unknown stream length")
        }
        if (dataSpec.position > total) {
            releaseHandle()
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        position = dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, total - position)
        } else {
            total - position
        }
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val toRead = minOf(remaining, length.toLong()).toInt()
        val n = NativeBridge.nativeReadStream(handle, position, buffer, offset, toRead)
        if (n < 0) throw IOException("Native read failed at $position")
        if (n == 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        try {
            releaseHandle()
        } finally {
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun releaseHandle() {
        if (handle != 0L) {
            NativeBridge.nativeCloseStream(handle)
            handle = 0L
        }
    }

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = NativeDataSource()
    }
}
