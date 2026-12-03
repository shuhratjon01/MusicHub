package com.nativebeat.app.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.nativebeat.app.data.NativeBridge
import java.nio.ByteBuffer

/** Прогоняет декодированный PCM16 через C++ DSP (bass boost, лимитер, анализатор спектра). */
@UnstableApi
class NativeAudioProcessor : BaseAudioProcessor() {

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) {
            return AudioProcessor.AudioFormat.NOT_SET   // процессор неактивен для такого формата
        }
        NativeBridge.nativeFxConfigure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)   // direct ByteBuffer
        out.put(inputBuffer)
        out.flip()
        NativeBridge.nativeFxProcess(out, size)
    }

    override fun onFlush() {
        NativeBridge.nativeFxReset()
    }
}
