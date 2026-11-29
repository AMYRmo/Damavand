package com.amyrmo.damavand.lite.root

import com.amyrmo.damavand.lite.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Detects whether the device grants root (`su`) access.
 *
 * The result is cached after the first successful probe. Probing spawns `su` and
 * blocks, so [refresh] (a suspending call on [Dispatchers.IO]) should be used from UI
 * code; [isRootAvailable] may block and must not be called on the main thread the first time.
 * Ported from PattNG's RootManager (3.2.10); LogUtil became AppLog.
 */
object RootManager {

    private const val TAG = "RootManager"

    @Volatile
    private var cached: Boolean? = null

    /** 1.0.7 (A-11): when the negative answer was cached, so a stale "no root" expires. */
    private var cachedAtMs = 0L

    /** A cached "no root" lives only this long — the user may root the phone and retry. */
    private val negativeCacheMs = 60_000L

    /** Last known result without probing. Defaults to false when never probed. */
    fun cachedRoot(): Boolean = cached ?: false

    /**
     * Returns whether root is available, probing once if unknown.
     * May block while `su` is spawned; avoid calling on the main thread before a probe.
     */
    fun isRootAvailable(forceRefresh: Boolean = false): Boolean {
        if (!forceRefresh) {
            val previous = cached
            if (previous != null) {
                // 1.0.7 (A-11): a positive answer is stable, but a
                // negative one is not — the user may root the phone
                // and retry. Re-probe after a minute.
                if (previous || System.currentTimeMillis() - cachedAtMs < negativeCacheMs) return previous
            }
        }
        val result = probe()
        cached = result
        cachedAtMs = System.currentTimeMillis()
        return result
    }

    /** Probes root off the main thread, updates the cache, and returns the result. */
    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        val result = probe()
        cached = result
        cachedAtMs = System.currentTimeMillis()
        result
    }

    private fun probe(): Boolean {
        return try {
            val result = RootProcessRunner.run(listOf("su", "-c", "id -u"), 10000, 1024)
            if (result.code == -1) {
                AppLog.w(TAG, "RootManager: su probe timed out")
                return false
            }
            // 1.0.7 (A-11): the old test demanded the LAST non-blank
            // line be exactly "0" — a banner or warning after the `id`
            // output (common on su builds) falsely reported "no root".
            // Any exact "0" line is root.
            val isRoot = result.code == 0 && result.output.lineSequence().any { it.trim() == "0" }
            AppLog.i(TAG, "RootManager: root available = $isRoot")
            isRoot
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            AppLog.w(TAG, "RootManager: root probe failed")
            false
        }
    }
}
