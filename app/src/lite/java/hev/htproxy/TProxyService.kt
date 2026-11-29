package hev.htproxy

object TProxyService {
    @Suppress("FunctionName")
    external fun TProxyStartService(configPath: String, fd: Int): Boolean

    @Suppress("FunctionName")
    external fun TProxyStopService(): Boolean

    @Suppress("FunctionName")
    external fun TProxyIsRunning(): Boolean

    @Suppress("FunctionName")
    external fun TProxyGetStats(): LongArray?

    /** True when the native library failed to load (wrong/missing .so for this ABI). */
    var loadFailed: Boolean = false
        private set

    init {
        // 1.0.7 (B-7): a missing/broken .so throws UnsatisfiedLinkError
        // — an Error, not an Exception — which escaped every catch in
        // the connect path and crashed the process. Fail the load
        // cleanly; HevTunCore refuses to start and the connect fails
        // with a message instead of a crash.
        try {
            System.loadLibrary("hev-socks5-tunnel")
        } catch (e: Throwable) {
            loadFailed = true
            android.util.Log.e("TProxyService", "loadLibrary failed", e)
        }
    }
}
