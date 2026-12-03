package com.nativebeat.app.data

import java.nio.ByteBuffer

/**
 * Единственная точка входа в C++ (libnativebeat.so).
 * Методы регистрируются через RegisterNatives в JNI_OnLoad (см. jni_bridge.cpp).
 */
object NativeBridge {
    init {
        System.loadLibrary("nativebeat")
    }

    // --- сеть, парсинг, кэш (возвращают нормализованный JSON) ---
    @JvmStatic external fun nativeInit(cacheDir: String, caBundle: String, hl: String, gl: String, maxCacheBytes: Long): Boolean
    @JvmStatic external fun nativeSearch(query: String, continuation: String): String
    @JvmStatic external fun nativeHome(): String
    @JvmStatic external fun nativeCacheSize(): Long
    @JvmStatic external fun nativeClearCache()

    // --- аудиопоток: сеть + чанки + кэш на стороне C++, чтение из Kotlin ---
    /** Бросает IOException, если поток не удалось получить. */
    @JvmStatic external fun nativeOpenStream(videoId: String): Long
    /** Режим скачивания: крупные чанки и меньше запросов. */
    @JvmStatic external fun nativeOpenDownloadStream(videoId: String): Long
    @JvmStatic external fun nativeStreamLength(handle: Long): Long
    @JvmStatic external fun nativeReadStream(handle: Long, position: Long, buffer: ByteArray, offset: Int, length: Int): Int
    @JvmStatic external fun nativeCloseStream(handle: Long)

    // --- журнал событий (общий буфер для C++ и Kotlin) ---
    @JvmStatic external fun nativeLogAdd(msg: String)
    @JvmStatic external fun nativeLogError(msg: String)
    @JvmStatic external fun nativeLogClear()
    @JvmStatic external fun nativeLogDump(): ByteArray

    // --- DSP на PCM16 ---
    @JvmStatic external fun nativeFxConfigure(sampleRate: Int, channels: Int)
    @JvmStatic external fun nativeFxReset()
    @JvmStatic external fun nativeFxSetBass(db: Float)
    @JvmStatic external fun nativeFxProcess(buffer: ByteBuffer, sizeBytes: Int)
    @JvmStatic external fun nativeFxBands(out: FloatArray)
}
