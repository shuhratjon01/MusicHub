package com.nativebeat.app.data

/** Запись событий в общий журнал (тот же буфер, что использует C++). */
object AppLog {
    fun i(tag: String, msg: String) {
        runCatching { NativeBridge.nativeLogAdd("[$tag] $msg") }
    }

    fun e(tag: String, msg: String, t: Throwable? = null) {
        val details = buildString {
            append("[$tag] $msg")
            var cur = t
            var depth = 0
            while (cur != null && depth < 5) {
                append("\n    caused by ${cur.javaClass.simpleName}: ${cur.message}")
                cur = cur.cause
                depth++
            }
        }
        runCatching { NativeBridge.nativeLogError(details) }
    }

    fun dump(): String = runCatching { String(NativeBridge.nativeLogDump(), Charsets.UTF_8) }.getOrDefault("")

    fun clear() {
        runCatching { NativeBridge.nativeLogClear() }
    }
}
