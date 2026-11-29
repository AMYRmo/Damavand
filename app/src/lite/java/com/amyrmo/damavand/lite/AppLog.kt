package com.amyrmo.damavand.lite

import android.util.Log
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Log lines (3.1.0, PattNG log viewer): a 300-line in-memory ring
 * buffer with timestamps. The VPN service and the core feed it through
 * [addLine]; the Logs tab reads [lines] live.
 */
object AppLog {
    // 1.0.7 (U-13): was "Khazar" (a copy-paste) — logcat filters for
    // Damavand never caught these lines.
    private const val TAG = "Damavand"
    private const val MAX_LINES = 300

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    // 1.0.7 (U-13): SimpleDateFormat is not thread-safe, and addLine
    // is called from the service thread and the UI thread alike —
    // a shared formatter could corrupt a timestamp or throw.
    // DateTimeFormatter is immutable and thread-safe (API 26+).
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    fun addLine(text: String) {
        val stamped = "${timeFormat.format(LocalTime.now())} $text"
        // 1.0.7 (U-13): update() is atomic — two threads appending
        // at once used to read the same list and drop each other's line.
        _lines.update { (it + stamped).takeLast(MAX_LINES) }
    }

    fun clear() {
        _lines.value = emptyList()
    }

    fun i(tag: String, msg: String) {
        Log.i(TAG, "$tag: $msg")
        addLine("$tag: $msg")
    }

    fun w(tag: String, msg: String) {
        Log.w(TAG, "$tag: $msg")
        addLine("$tag: $msg")
    }

    fun e(tag: String, msg: String, e: Throwable? = null) {
        Log.e(TAG, "$tag: $msg", e)
        addLine("$tag: $msg${if (e != null) " — ${e.message}" else ""}")
    }
}
