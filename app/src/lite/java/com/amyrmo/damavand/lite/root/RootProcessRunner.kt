package com.amyrmo.damavand.lite.root

import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Owns one bounded root command. Neither inherited stdout nor output volume
 * extends its deadline. Ported verbatim from PattNG's RootProcessRunner
 * (3.2.10); only the package changed.
 */
internal object RootProcessRunner {
    data class Outcome(val code: Int, val output: String)

    fun run(command: List<String>, timeoutMillis: Long, outputLimit: Int = 65536): Outcome {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val captured = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        var code = -1
        try {
            // Process.waitFor(timeout, unit) is API 26. Polling supports API 24–25 too.
            // Read only available bytes: a detached helper may retain stdout after su exits.
            while (System.nanoTime() < deadline) {
                val available = process.inputStream.available()
                if (available > 0) {
                    val size = process.inputStream.read(buffer, 0, minOf(buffer.size, available))
                    val remaining = outputLimit - captured.size()
                    if (size > 0 && remaining > 0) captured.write(buffer, 0, minOf(size, remaining))
                }
                try {
                    code = process.exitValue()
                    if (process.inputStream.available() == 0) break
                } catch (_: IllegalThreadStateException) {
                    if (available == 0) Thread.sleep(10)
                }
            }
        } finally {
            // The timeout was hit: kill it, and confirm it died.
            // 1.0.7 (A-12): the old code only destroyed it — a process
            // that ignores SIGTERM stayed alive as a zombie, holding
            // the listener and the iptables rules the root proxy was
            // meant to clean up.
            if (code == -1 && process.isAlive) {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                    if (!process.waitFor(2, TimeUnit.SECONDS)) {
                        android.util.Log.w("RootProcessRunner", "process survived SIGKILL (pid ${process.pid()})")
                    }
                }
            }
            process.inputStream.close()
            process.outputStream.close()
            process.errorStream.close()
        }
        return Outcome(code, captured.toString("UTF-8"))
    }
}
