package com.gora.vpn.vpn

/**
 * Kotlin bridge to Gora's experimental Rust MASQUE engine (`libgora_masque.so`).
 *
 * Shape mirrors Usque's `NativeEngine` (MIT, see `rust/masque-engine/NOTICE.md`):
 * the native side takes an Android TUN fd, a profile JSON and the opaque
 * WARP secret bytes, and returns an int status code.
 *
 * STATUS (step 1): skeleton only. The native library does not exist yet and
 * no code in the connect flow calls this object. [isReady] is false until
 * step 2 builds `libgora_masque.so` with a real quiche/MASQUE transport.
 * WireGuard (sing-box) remains the only working tunnel and the default.
 */
object MasqueEngine {

    /** Returned by [start] when the native library is not linked. */
    const val ERROR_NOT_LINKED = -1

    /** Returned by [start] while the engine is a skeleton (step 1). */
    const val ERROR_NOT_IMPLEMENTED = -100

    const val OK = 0

    /**
     * True only when `libgora_masque.so` loaded AND the native side reports
     * a real engine. Step 1: always false.
     */
    val isReady: Boolean
        get() = libraryLoaded && runCatching { nativeIsReady() }.getOrDefault(false)

    /** True when the `.so` was found at all (even if it is only a skeleton). */
    val isLinked: Boolean
        get() = libraryLoaded

    private val libraryLoaded: Boolean = try {
        System.loadLibrary("gora_masque")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: Exception) {
        false
    }

    /**
     * Start the MASQUE tunnel.
     *
     * @param tunFd Android TUN file descriptor from `VpnService.Builder.establish()`.
     * @param profileJson JSON config: WARP account, endpoint, MTU, DNS, exit region.
     * @param warpSecret opaque WARP identity bytes.
     * @return [OK] on success, [ERROR_NOT_LINKED] if the library is absent,
     *  [ERROR_NOT_IMPLEMENTED] while the engine is a skeleton.
     */
    fun start(tunFd: Int, profileJson: String, warpSecret: ByteArray): Int {
        if (!libraryLoaded) return ERROR_NOT_LINKED
        return runCatching { nativeStart(tunFd, profileJson, warpSecret) }
            .getOrDefault(ERROR_NOT_IMPLEMENTED)
    }

    /** Stop the tunnel. Returns false when the library is absent. */
    fun stop(): Boolean {
        if (!libraryLoaded) return false
        return runCatching { nativeStop() }.getOrDefault(false)
    }

    /** Cancel a start that is in progress. No-op when the library is absent. */
    fun cancel() {
        if (libraryLoaded) runCatching { nativeCancel() }
    }

    /** Build info JSON from the native side, or null when absent. */
    fun buildInfo(): String? {
        if (!libraryLoaded) return null
        return runCatching { nativeBuildInfo() }.getOrNull()
    }

    /** One-line engine status for diagnostics, or null when absent. */
    fun getStatus(): String? {
        if (!libraryLoaded) return null
        return runCatching { nativeGetStatus() }.getOrNull()
    }

    private external fun nativeIsReady(): Boolean
    private external fun nativeBuildInfo(): String?
    private external fun nativeStart(tunFd: Int, profileJson: String, warpSecret: ByteArray): Int
    private external fun nativeStop(): Boolean
    private external fun nativeCancel()
    private external fun nativeGetStatus(): String?
}
