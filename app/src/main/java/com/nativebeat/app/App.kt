package com.nativebeat.app

import android.app.Application
import com.nativebeat.app.data.NativeBridge
import com.nativebeat.app.player.PlayerController
import java.io.File
import java.util.Locale

class App : Application() {

    val player: PlayerController by lazy { PlayerController(this) }

    override fun onCreate() {
        super.onCreate()
        initNative()
        com.nativebeat.app.data.LibraryStore.init(this)
        com.nativebeat.app.data.NetworkMonitor.init(this)
    }

    private fun initNative() {
        // CA-бандл лежит в assets; curl/OpenSSL читает его с диска
        val ca = File(filesDir, "cacert.pem")
        if (!ca.exists() || ca.length() == 0L) {
            assets.open("cacert.pem").use { input -> ca.outputStream().use { input.copyTo(it) } }
        }
        val audioCache = File(cacheDir, "audio").apply { mkdirs() }
        val locale = Locale.getDefault()
        NativeBridge.nativeInit(
            audioCache.absolutePath,
            ca.absolutePath,
            locale.language.ifEmpty { "en" },
            locale.country.ifEmpty { "US" },
            256L * 1024 * 1024,
        )
    }
}
