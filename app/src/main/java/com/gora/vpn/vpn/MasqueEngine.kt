package com.gora.vpn.vpn

/**
 * Kotlin bridge to Gora's experimental Rust MASQUE engine (`libgora_masque.so`).
 *
 * Shape mirrors Usque's `NativeEngine` (MIT, see `rust/masque-engine/NOTICE.md`):
 * the native side takes an Android TUN fd, a profile JSON and the opaque
 * WARP secret bytes, and returns an int status code.
 *
 * STATUS (step 2): the Rust side implements a real minimal MASQUE transport
 * (quiche QUIC + HTTP/3 CONNECT-IP to engage.cloudflareclient.com:443, IP
 * packets as HTTP/3 datagrams). It is NOT yet proven — it has never been
 * compiled or run — and it cannot connect until MASQUE identity enrollment
 * lands (step 3): without a P-256 client certificate in the profile, the
 * native side returns [ERROR_NO_IDENTITY] and `GoraVpnService` falls back
 * to WireGuard. WireGuard (sing-box) remains the default engine.
 */
object MasqueEngine {

    /** Returned by [start] when the native library is not linked. */
    const val ERROR_NOT_LINKED = -1

    /** Returned by [start] while the engine is a skeleton (step 1). */
    const val ERROR_NOT_IMPLEMENTED = -100

    /** No MASQUE client-certificate identity enrolled yet (step 3). */
    const val ERROR_NO_IDENTITY = -101

    /** QUIC / HTTP/3 handshake failed. */
    const val ERROR_HANDSHAKE = -102

    /** Tunnel failed after the handshake. */
    const val ERROR_TUNNEL = -103

    /** No network / cannot resolve or bind. */
    const val ERROR_NO_NETWORK = -104

    /** Handshake timed out (15s). */
    const val ERROR_TIMEOUT = -105

    const val OK = 0

    /**
     * True only when `libgora_masque.so` loaded AND the native side reports
     * a real engine.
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
     * Start the MASQUE tunnel, passing the `VpnService` so Rust can call
     * `VpnService.protect(fd)` on its QUIC UDP socket before connecting.
     *
     * @param tunFd Android TUN file descriptor from `VpnService.Builder.establish()`.
     * @param profileJson JSON config: MASQUE relay host/port, MTU, device id,
     *  and (once enrolled in step 3) `masque_identity` with the P-256 client
     *  certificate + key PEMs.
     * @param warpSecret opaque WARP identity bytes (WireGuard identity; the
     *  MASQUE connection authenticates with the profile's client
     *  certificate, not with these bytes).
     * @param vpnService the running `VpnService`, used only for `protect(fd)`.
     * @return [OK] once CONNECT-IP is accepted, or a negative error code.
     */
    fun startWithService(
        tunFd: Int,
        profileJson: String,
        warpSecret: ByteArray,
        vpnService: android.app.Service,
    ): Int {
        if (!libraryLoaded) return ERROR_NOT_LINKED
        return runCatching { nativeStartWithService(tunFd, profileJson, warpSecret, vpnService) }
            .getOrDefault(ERROR_NOT_IMPLEMENTED)
    }

    /**
     * Start without a `VpnService` (legacy, step 1 signature). The native
     * side cannot protect its QUIC socket without one, so it returns
     * [ERROR_NO_NETWORK] instead of hanging. Prefer [startWithService].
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
    private external fun nativeStartWithService(
        tunFd: Int,
        profileJson: String,
        warpSecret: ByteArray,
        vpnService: Any,
    ): Int
    private external fun nativeStop(): Boolean
    private external fun nativeCancel()
    private external fun nativeGetStatus(): String?
}
