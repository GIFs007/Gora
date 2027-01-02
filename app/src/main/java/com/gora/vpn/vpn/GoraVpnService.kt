package com.gora.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.example.R
import com.gora.vpn.GoraApplication
import com.gora.vpn.MainActivity
import com.gora.vpn.data.model.ActiveNetworkType
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.TunStack
import com.gora.vpn.data.model.TunnelEngine
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.data.network.MasqueIdentityManager
import org.json.JSONObject
import com.gora.vpn.service.GoraTileService
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.ServiceStatusMessage
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Foreground VPN service powered by `libbox` (`sing-box` core) + standard Android [VpnService]:
 *
 * Key reliability fixes:
 * - Never disconnects a healthy tunnel because of a single slow probe (eliminates 4s reconnect loops).
 * - Automatically falls back from `gvisor` to standard `system` stack if a device ROM rejects userspace TUN.
 * - Uses `local` bootstrap DNS and fast encrypted UDP DNS inside WireGuard by default.
 * - Ignores spurious link/capability callbacks during the initial startup settle window.
 * - Exposes one-tap `ACTION_SWITCH_NEXT_NODE` so users can instantly try another Cloudflare port/IP.
 */
class GoraVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectJob: Job? = null
    private var reconnectJob: Job? = null
    private var verifyJob: Job? = null
    private var disconnectJob: Job? = null

    /**
     * Serializes every read-modify-write of the persisted connect session.
     * DataStore edits are not ordered by launch order, so without this an
     * older persist could land after a newer clear and re-poison the
     * session (second connect on a network that only worked via MASQUE
     * failover would then restore a stale deadline / spent MASQUE retry).
     */
    private val connectSessionMutex = Mutex()

    private lateinit var notificationManager: NotificationManager
    private lateinit var connectivityManager: ConnectivityManager

    private var commandServer: CommandServer? = null
    private var commandClient: CommandClient? = null
    private var platformInterface: GoraPlatformInterface? = null

    /** TUN fd owned by the MASQUE engine path (null on the WireGuard path). */
    private var masqueTunPfd: ParcelFileDescriptor? = null

    @Volatile
    private var userRequestedDisconnect = false

    @Volatile
    private var connectedAtMs = 0L

    private var activeEndpoint: String = ""
    /**
     * v1.0.19: the `engage.cloudflareclient.com` endpoint resolved via
     * DNS for this connect session (see [resolveEngageEndpoint]), if
     * resolution succeeded. Kept so WireGuard failover
     * ([GoraRepository.buildFallbackCandidates]) can try the
     * DNS-resolved address first instead of only the hardcoded anycast
     * IPs. Cleared on a fresh user Connect tap ([resetConnectSession]).
     */
    private var dnsResolvedEngageEndpoint: String? = null
    private var lastInterfaceName: String = ""
    private var lastNetworkHandle: Long = -1L
    private var reconnectAttempt = 0
    private var libboxInitialized = false
    private val failedEndpointsInSession = LinkedHashSet<String>()

    /**
     * v1.0.17: when the current connect session entered Connecting.
     * 0 means no session is running. The total tunnel deadline runs
     * from here — see [TUNNEL_TOTAL_TIMEOUT_MS].
     */
    @Volatile
    private var connectStartedAtMs = 0L

    /** v1.0.17: MASQUE auto-failover is tried at most once per connect session. */
    @Volatile
    private var masqueAutoFailoverTried = false

    /**
     * v1.0.17: an explicit user Connect tap asked for a fresh session.
     * [connect] clears the persisted session before [executeConnect]
     * runs; a START_STICKY redelivery leaves this false and instead
     * restores the persisted failover state.
     */
    @Volatile
    private var pendingSessionReset = false

    private val serverHandler = object : CommandServerHandler {
        override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply {
            available = false
            enabled = false
        }

        override fun serviceReload() {
            VpnStateHub.logEvent("Core requested reload")
            runCatching { commandServer?.resetNetwork() }
        }

        override fun serviceStop() {
            userRequestedDisconnect = true
            disconnect()
        }

        override fun setSystemProxyEnabled(enabled: Boolean) {}

        override fun writeDebugMessage(message: String) {
            if (message.isNotBlank() && !message.contains("private_key", ignoreCase = true)) {
                VpnStateHub.logEvent(message.take(180))
            }
        }
    }

    private val statusHandler = object : CommandClientHandler {
        override fun clearLogs() {}
        override fun connected() {}
        override fun disconnected(message: String) {}
        override fun initializeClashMode(modeList: StringIterator, currentMode: String) {}
        override fun setDefaultLogLevel(level: Int) {}
        override fun updateClashMode(newMode: String) {}
        override fun writeConnectionEvents(events: ConnectionEvents) {}
        override fun writeGroups(groups: OutboundGroupIterator) {}
        override fun writeLogs(messageList: LogIterator) {}
        override fun writeServiceStatus(message: ServiceStatusMessage) {}

        override fun writeStatus(message: StatusMessage) {
            if (!message.trafficAvailable) return
            val rxRate = message.downlink.coerceAtLeast(0L)
            val txRate = message.uplink.coerceAtLeast(0L)
            VpnStateHub.updateStats { current ->
                current.copy(
                    rxBytes = message.downlinkTotal.coerceAtLeast(0L),
                    txBytes = message.uplinkTotal.coerceAtLeast(0L),
                    rxRateBytesPerSec = rxRate,
                    txRateBytesPerSec = txRate
                )
            }
            VpnStateHub.appendThroughputSample(rxRate, txRate)
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        createNotificationChannel()
        ensureLibboxSetup()
        VpnStateHub.setNetworkType(resolveActiveNetworkType())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_CONNECT
        when (action) {
            ACTION_CONNECT -> {
                userRequestedDisconnect = false
                // v1.0.17: a START_STICKY restart redelivers the last
                // intent with a null intent (or START_FLAG_REDELIVERY) —
                // that must NOT reset the failover state, or the failover
                // cap resets and the app can cycle through endpoints
                // forever. Only an explicit user Connect tap starts a
                // fresh session.
                val isStickyRedelivery = intent == null ||
                    (flags and START_FLAG_REDELIVERY) != 0
                if (isStickyRedelivery) {
                    VpnStateHub.logEvent("Service restarted by system — keeping failover state")
                } else {
                    resetConnectSession()
                }
                startAsForeground(buildNotification(getString(R.string.notification_connecting_title), ""))
                connect(intent?.getStringExtra(EXTRA_ENDPOINT))
            }
            ACTION_DISCONNECT -> {
                userRequestedDisconnect = true
                disconnect()
            }
            ACTION_REFRESH_CONFIG -> {
                if (VpnStateHub.connectionState.value is VpnConnectionState.Connected) {
                    userRequestedDisconnect = false
                    failedEndpointsInSession.clear()
                    restartTunnelForHandover(intent?.getStringExtra(EXTRA_ENDPOINT))
                }
            }
            ACTION_SWITCH_NEXT_NODE -> {
                userRequestedDisconnect = false
                startAsForeground(buildNotification(getString(R.string.notification_reconnecting_title), ""))
                switchToNextNode()
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        userRequestedDisconnect = true
        disconnect()
        super.onRevoke()
    }

    override fun onDestroy() {
        verifyJob?.cancel()
        connectJob?.cancel()
        reconnectJob?.cancel()
        stopLibboxCore()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureLibboxSetup() {
        if (libboxInitialized) return
        runCatching {
            val baseDir = File(filesDir, "gora_core").apply { mkdirs() }
            val workDir = File(filesDir, "gora_work").apply { mkdirs() }
            val tempDir = File(cacheDir, "gora_tmp").apply { mkdirs() }

            // Clean any leftover command socket from a previously killed process
            runCatching { File(baseDir, "command.sock").delete() }

            val options = SetupOptions().apply {
                basePath = baseDir.absolutePath
                workingPath = workDir.absolutePath
                tempPath = tempDir.absolutePath
                fixAndroidStack = true
                debug = false
                logMaxLines = 120
            }
            Libbox.setup(options)
            runCatching { Libbox.setMemoryLimit(true) }
            val version = runCatching { Libbox.version() }.getOrDefault("libbox")
            VpnStateHub.updateStats { it.copy(coreVersion = version) }
            VpnStateHub.logEvent("Core initialized: sing-box $version")
            libboxInitialized = true
        }.onFailure { err ->
            VpnStateHub.logEvent("Core init error: ${err.message}")
        }
    }

    private fun connect(overrideEndpoint: String? = null) {
        // A stale disconnect teardown must never kill a new tunnel: cancel
        // it before starting anything (its persisted clear is awaited
        // inside the job, so cancelling it here cannot re-poison the
        // session either — the mutex orders the surviving writes).
        disconnectJob?.cancel()
        connectJob?.cancel()
        reconnectJob?.cancel()
        verifyJob?.cancel()

        connectJob = serviceScope.launch {
            if (pendingSessionReset) {
                pendingSessionReset = false
                clearConnectSessionPersisted()
            } else {
                // v1.0.17: START_STICKY redelivery after the process was
                // killed — restore the persisted failover state so the
                // failover cap and the tunnel deadline survive the restart
                // instead of starting a fresh, unbounded cycle.
                runCatching {
                    val prefs = (applicationContext as GoraApplication)
                        .container.repository.preferences
                    failedEndpointsInSession.addAll(prefs.getFailedEndpointsSession())
                    if (connectStartedAtMs == 0L) {
                        connectStartedAtMs = prefs.getConnectStartedAtMs()
                    }
                    if (prefs.wasMasqueAutoFailoverTried()) {
                        masqueAutoFailoverTried = true
                    }
                }
                // A restored session whose deadline already passed is
                // stale (e.g. the process was killed mid-connect and the
                // redelivery arrived minutes later): treat it as no
                // session. Restoring it would make tunnelDeadlineExceeded()
                // true before anything is tried, so executeConnect() would
                // fail immediately with error_verify_failed — the
                // "second connect fails" pattern on a network whose first
                // connect only succeeded via MASQUE failover.
                if (tunnelDeadlineExceeded()) {
                    failedEndpointsInSession.clear()
                    connectStartedAtMs = 0L
                    masqueAutoFailoverTried = false
                    clearConnectSessionPersisted()
                    VpnStateHub.logEvent(
                        "Discarded stale persisted connect session (deadline already passed)"
                    )
                }
            }
            executeConnect(overrideEndpoint)
        }
    }

    /**
     * v1.0.17: reset the connect session's failover state. Called only for
     * an explicit user Connect tap (or a disconnect) — never on a
     * START_STICKY redelivery. The persisted clear runs in [connect]
     * before [executeConnect] starts.
     */
    private fun resetConnectSession() {
        reconnectAttempt = 0
        failedEndpointsInSession.clear()
        connectStartedAtMs = 0L
        masqueAutoFailoverTried = false
        dnsResolvedEngageEndpoint = null
        pendingSessionReset = true
    }

    /** v1.0.17: true once the current connect session has spent more than [TUNNEL_TOTAL_TIMEOUT_MS] in Connecting/failover. */
    private fun tunnelDeadlineExceeded(): Boolean =
        connectStartedAtMs != 0L &&
            System.currentTimeMillis() - connectStartedAtMs > TUNNEL_TOTAL_TIMEOUT_MS

    /**
     * v1.0.17: persist the connect session's failover state. Suspends
     * until the write lands, serialized through [connectSessionMutex], so
     * writes can never overtake each other: the verify-success clear and
     * the disconnect clear below are awaited before any later state
     * transition, and an older persist can no longer land after them.
     */
    private suspend fun persistConnectSession() {
        connectSessionMutex.withLock {
            runCatching {
                val prefs = (applicationContext as GoraApplication)
                    .container.repository.preferences
                prefs.saveConnectSession(
                    failedEndpoints = failedEndpointsInSession.toSet(),
                    startedAtMs = connectStartedAtMs,
                    masqueAutoFailoverTried = masqueAutoFailoverTried
                )
            }
        }
    }

    /** Clears the persisted connect session, serialized like [persistConnectSession]. */
    private suspend fun clearConnectSessionPersisted() {
        connectSessionMutex.withLock {
            runCatching {
                (applicationContext as GoraApplication)
                    .container.repository.preferences.clearConnectSession()
            }
        }
    }

    private fun switchToNextNode() {
        connectJob?.cancel()
        reconnectJob?.cancel()
        verifyJob?.cancel()

        connectJob = serviceScope.launch {
            val app = applicationContext as GoraApplication
            val repo = app.container.repository
            val settings = repo.preferences.getSettings()
            if (activeEndpoint.isNotBlank()) failedEndpointsInSession.add(activeEndpoint)
            // v1.0.17: switching node is an explicit user action — it
            // starts a fresh deadline and re-arms the one MASQUE attempt,
            // but keeps the failed-endpoint set so dead nodes stay excluded.
            connectStartedAtMs = 0L
            masqueAutoFailoverTried = false
            persistConnectSession()
            val next = repo.buildFallbackCandidates(
                excludeAddresses = failedEndpointsInSession,
                allowPremium = settings.isPremiumPoolUnlocked,
                maxCandidates = 1,
                // v1.0.19: same as auto-failover — the DNS-resolved engage
                // address is a valid next node when it has not failed yet.
                preferredEndpoint = dnsResolvedEngageEndpoint
            ).firstOrNull() ?: run {
                failedEndpointsInSession.clear()
                "162.159.192.1:4500"
            }
            VpnStateHub.logEvent("Switching node to $next")
            updateStateAndNotify(VpnConnectionState.Reconnecting(1))
            stopLibboxCore()
            delay(200)
            if (!userRequestedDisconnect) {
                executeConnect(next)
            }
        }
    }

    private suspend fun executeConnect(overrideEndpoint: String? = null) {
        val app = applicationContext as GoraApplication
        val repo = app.container.repository

        try {
            ensureLibboxSetup()

            // 1. Verify VPN consent first, before any slow network work, so a
            // missing permission fails fast instead of after registration.
            val settings = repo.preferences.getSettings()
            if (settings.tunEnabled && prepare(this@GoraVpnService) != null) {
                updateStateAndNotify(VpnConnectionState.Error(getString(R.string.vpn_permission_denied)))
                stopForegroundSafely()
                stopSelf()
                return
            }

            // 2. Register or load WARP account (on-device Curve25519 keys, zero personal data).
            // Bounded by REGISTRATION_TOTAL_TIMEOUT_MS: a registration that
            // never answers must surface as an Error, never hang on
            // "Registering..." forever.
            if (repo.preferences.getWarpAccount() == null) {
                updateStateAndNotify(VpnConnectionState.Registering)
                VpnStateHub.logEvent("Registering anonymous WARP device…")
            }
            val accountBefore = repo.preferences.getWarpAccount()
            val accountResult = withTimeoutOrNull(REGISTRATION_TOTAL_TIMEOUT_MS) {
                repo.getOrRegisterWarpAccount()
            }
            val account = when {
                accountResult == null -> {
                    VpnStateHub.logEvent(
                        "WARP registration timed out after ${REGISTRATION_TOTAL_TIMEOUT_MS / 1000}s"
                    )
                    updateStateAndNotify(
                        VpnConnectionState.Error(getString(R.string.error_registration_timeout))
                    )
                    stopForegroundSafely()
                    stopSelf()
                    return
                }
                accountResult.isFailure -> {
                    val err = accountResult.exceptionOrNull()
                    VpnStateHub.logEvent("WARP registration failed: ${err?.message}")
                    val message = if (err?.message?.contains("reset", ignoreCase = true) == true) {
                        getString(R.string.error_registration_reset)
                    } else {
                        err?.message?.take(120)?.takeIf { it.isNotBlank() }
                            ?.let { getString(R.string.error_registration_failed_with_reason, it) }
                            ?: getString(R.string.error_registration_failed)
                    }
                    updateStateAndNotify(VpnConnectionState.Error(message))
                    stopForegroundSafely()
                    stopSelf()
                    return
                }
                else -> accountResult.getOrThrow()
            }
            // A registration that finished after the user tapped Disconnect
            // must not start a tunnel the user no longer wants.
            if (userRequestedDisconnect) return

            // "fresh" when no usable saved account existed (a new device
            // was registered); "reused" when the saved account was kept.
            // Device id is masked to 8 chars — never log the full id.
            val registered = if (accountBefore?.deviceId == account.deviceId) "reused" else "fresh"
            VpnStateHub.logEvent(
                "WARP account ready (device ${account.deviceId.take(8)}…, registered=$registered)"
            )

            // 3. Pick endpoint
            val chosenEndpoint = resolveEndpoint(overrideEndpoint, settings, repo)
            activeEndpoint = chosenEndpoint

            // v1.0.17: total tunnel deadline — a session that has been
            // cycling for over TUNNEL_TOTAL_TIMEOUT_MS must end in a real
            // Error, never loop forever. (A redelivered START_STICKY
            // connect can arrive with a deadline inherited from the killed
            // session; fail fast instead of burning more endpoints.)
            if (tunnelDeadlineExceeded()) {
                VpnStateHub.logEvent(
                    "Tunnel deadline (${TUNNEL_TOTAL_TIMEOUT_MS / 1000}s) exceeded — stopping"
                )
                updateStateAndNotify(VpnConnectionState.Error(getString(R.string.error_verify_failed)))
                stopForegroundSafely()
                stopSelf()
                return
            }
            if (connectStartedAtMs == 0L) {
                connectStartedAtMs = System.currentTimeMillis()
                persistConnectSession()
            }

            updateStateAndNotify(VpnConnectionState.Connecting)
            VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.IDLE)

            // 3b. MASQUE (experimental, step 2): if the user selected it, try
            // the Rust engine first. On ANY failure, fall back to WireGuard
            // below — a MASQUE failure must never fail the whole connect.
            VpnStateHub.logEvent("Tunnel engine: ${settings.tunnelEngine.label}")
            if (settings.tunnelEngine == TunnelEngine.MASQUE && settings.tunEnabled) {
                if (startMasqueTunnel(repo, account, settings, chosenEndpoint)) {
                    markMasqueConnected(chosenEndpoint)
                    // The MASQUE path runs no local sing-box proxies, so the
                    // trace check must not use the proxy ports.
                    verifyConnectivityThroughTunnel(
                        chosenEndpoint,
                        settings.copy(socksProxyEnabled = false, httpProxyEnabled = false),
                        repo,
                        account,
                        verifiedViaMasque = true
                    )
                    return
                }
                VpnStateHub.logEvent("MASQUE failed, falling back to WireGuard")
                stopMasqueEngine()
            }

            // 4. Clean previous instance & give OS time to release local proxy ports
            stopLibboxCore()
            delay(150)

            // 5. Try preferred stack (default GVISOR), auto-fallback to standard SYSTEM stack if needed
            val stacksToTry = if (settings.tunEnabled) {
                listOf(settings.tunStack, TunStack.SYSTEM, TunStack.MIXED).distinct()
            } else {
                listOf(settings.tunStack)
            }

            var started = false
            var lastStartError: Exception? = null

            for (stack in stacksToTry) {
                if (userRequestedDisconnect) return
                try {
                    val configJson = SingBoxConfigFactory.build(
                        account = account,
                        settings = settings,
                        endpointAddress = chosenEndpoint,
                        selfPackageName = packageName,
                        overrideStack = stack,
                        preferFastUdpDns = true
                    )
                    Libbox.checkConfig(configJson)
                    VpnStateHub.logEvent("Starting tunnel • $chosenEndpoint • stack=${stack.id} • mtu=${settings.mtu}")

                    val platform = GoraPlatformInterface(
                        vpnService = this@GoraVpnService,
                        onDefaultNetworkChanged = { net, ifName, _ ->
                            handlePhysicalNetworkChange(net, ifName)
                        },
                        onTunOpened = { _ ->
                            VpnStateHub.updateStats { it.copy(tunActive = true) }
                        },
                        onNotificationRequested = { title, body ->
                            notificationManager.notify(NOTIFICATION_ID, buildNotification(title, body))
                        }
                    )
                    platformInterface = platform

                    val server = Libbox.newCommandServer(serverHandler, platform)
                    commandServer = server
                    server.start()
                    server.startOrReloadService(configJson, OverrideOptions())
                    started = true
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastStartError = e
                    VpnStateHub.logEvent("Stack ${stack.id} failed: ${e.message?.take(120)}")
                    stopLibboxCore()
                    delay(150)
                }
            }

            if (!started) {
                throw lastStartError ?: IllegalStateException("Could not start VPN core")
            }

            startStatsClient()

            val cachedLatency = runCatching {
                repo.preferences.cachedEndpointsFlow.first()
                    .firstOrNull { it.address == chosenEndpoint }?.latencyMs
            }.getOrNull()

            val now = System.currentTimeMillis()
            connectedAtMs = now
            reconnectAttempt = 0

            VpnStateHub.updateStats { current ->
                current.copy(
                    connectedSinceMs = now,
                    rxBytes = 0L,
                    txBytes = 0L,
                    rxRateBytesPerSec = 0L,
                    txRateBytesPerSec = 0L,
                    activeEndpoint = chosenEndpoint,
                    latencyMs = cachedLatency ?: current.latencyMs,
                    tunActive = settings.tunEnabled,
                    history = emptyList()
                )
            }

            // 6. Stay in Connecting until the tunnel is verified: showing Connected
            // before traffic actually flows is what produced "connected, no
            // internet". verifyConnectivityThroughTunnel() promotes the state
            // to Connected on success, or to Error after every failover
            // endpoint has been tried.
            verifyConnectivityThroughTunnel(chosenEndpoint, settings, repo, account)

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VpnStateHub.logEvent("Start failed: ${e.message}")
            stopLibboxCore()
            updateStateAndNotify(
                VpnConnectionState.Error(
                    getString(R.string.error_tunnel_failed, e.localizedMessage?.take(90) ?: "Unknown")
                )
            )
            stopForegroundSafely()
            stopSelf()
        }
    }

    /**
     * Try the experimental Rust MASQUE engine. Returns true only once the
     * HTTP/3 CONNECT-IP request is accepted. First ensures a MASQUE
     * identity is enrolled for this WARP account (step 3 — P-256 keypair
     * + Cloudflare enrollment, with a clear "Enrolling MASQUE identity…"
     * log line; enrollment failure falls back to WireGuard), then
     * establishes the Android TUN here (the Rust side only pumps packets
     * on the fd it is given) and passes the WARP account plus the identity
     * through as the profile JSON. The MASQUE connection authenticates
     * with the P-256 client certificate (`masque_identity`, regenerated
     * fresh from the stored key on every start).
     */
    /**
     * Called from native code (rust/masque-engine/src/lib.rs, after
     * VpnService.protect(fd)) to bind the MASQUE QUIC socket to the
     * selected physical (non-VPN) network — the same Usque-style bind the
     * WireGuard path applies in GoraPlatformInterface. Never throws and
     * never fails the connect: on any failure it logs and the socket
     * stays protect-only.
     */
    @Suppress("unused") // invoked via JNI from libgora_masque.so
    fun bindMasqueSocketToPhysicalNetwork(fd: Int) {
        val network = GoraPlatformInterface.selectPhysicalNetwork(connectivityManager)
        if (network == null) {
            VpnStateHub.logEvent("WARN: no physical (non-VPN) network to bind MASQUE socket fd=$fd — protect-only")
            return
        }
        GoraPlatformInterface.bindSocketToNetwork(network, fd)
            .onSuccess {
                VpnStateHub.logEvent(
                    "MASQUE socket fd=$fd protected + bound to physical network " +
                        GoraPlatformInterface.describeNetwork(connectivityManager, network)
                )
            }
            .onFailure { e ->
                VpnStateHub.logEvent("WARN: MASQUE bindSocket failed for fd=$fd: ${e.message}")
            }
    }

    private suspend fun startMasqueTunnel(
        repo: com.gora.vpn.data.repository.GoraRepository,
        account: WarpAccount,
        settings: AppSettings,
        endpoint: String,
    ): Boolean {
        if (!MasqueEngine.isLinked) {
            VpnStateHub.logEvent("MASQUE not linked: libgora_masque.so is missing (see rust/masque-engine/README.md)")
            return false
        }
        if (!MasqueEngine.isReady) {
            VpnStateHub.logEvent("MASQUE engine not ready")
            return false
        }
        // Step 3: enroll the MASQUE identity first (reuses the stored
        // one when it already belongs to this WARP device id). Enrollment
        // talks to api.cloudflareclient.com, so it inherits the same
        // network-reset risk as registration — on failure we log the
        // reason and fall back to WireGuard instead of failing connect.
        // hasMasqueIdentityCached() is a side-effect-free read: it never
        // triggers enrollment, it only says whether one is already stored.
        val hadCachedIdentity = repo.hasMasqueIdentityCached(account.deviceId)
        VpnStateHub.logEvent(
            if (hadCachedIdentity) "Reusing cached MASQUE identity…"
            else "Enrolling MASQUE identity…"
        )
        val identityResult = repo.ensureMasqueIdentity(account)
        val identity = identityResult.getOrElse {
            VpnStateHub.logEvent(
                "MASQUE identity enrollment failed: ${it.message?.take(120)} — falling back to WireGuard"
            )
            return false
        }
        VpnStateHub.logEvent(
            "MASQUE identity ready for device ${account.deviceId.take(8)}… " +
                "(${if (hadCachedIdentity) "cached" else "freshly enrolled"})"
        )
        return try {
            // v1.0.19: Builder.addAddress() needs BARE numeric IPs — the
            // stored account addresses used to carry a CIDR prefix
            // ("172.16.0.2/32"), which Android rejects with
            // "Not a numeric address: 172.16.0.2/32" and killed every
            // MASQUE start in v1.0.18 before the TUN was even built.
            // WarpAccount.plainIpv4/plainIpv6 strip the prefix, so this
            // also heals accounts saved by older versions. (The Rust
            // engine takes no local address at all — profile.rs carries
            // only host/port/mtu — so there is nothing to strip on the
            // native side; the crash was entirely here, in Kotlin.)
            val tunV4 = account.plainIpv4
            val tunV6 = account.plainIpv6
            val builder = Builder().apply {
                setSession("Gora MASQUE")
                setMtu(settings.mtu.coerceIn(1200, 1420))
                // Pin the MASQUE TUN to the selected physical (non-VPN)
                // network, Usque-style — same reason as
                // GoraPlatformInterface.openTun: with null Android may
                // route the tunnel's underlying traffic over the VPN
                // network itself. Falls back to dynamic (null) when no
                // physical network is known yet.
                runCatching {
                    val physical = GoraPlatformInterface.selectPhysicalNetwork(connectivityManager)
                    if (physical != null) setUnderlyingNetworks(arrayOf(physical))
                    else setUnderlyingNetworks(null)
                }
                if (tunV4.isNotBlank()) addAddress(tunV4, 32)
                if (settings.ipv6Enabled && tunV6.isNotBlank()) addAddress(tunV6, 128)
                addRoute("0.0.0.0", 0)
                if (settings.ipv6Enabled) addRoute("::", 0)
                addDnsServer("1.1.1.1")
                // v1.0.24: exclude Gora itself from its own VPN — the
                // WireGuard path already does this in
                // GoraPlatformInterface.openTun. The Rust QUIC socket
                // lives in this process: besides this, its handshake
                // packets are kept out of the TUN by VpnService.protect(fd)
                // via JNI plus bindMasqueSocketToPhysicalNetwork (called
                // from lib.rs right after protect), which pins the socket
                // to the selected physical network.
                runCatching { addDisallowedApplication(this@GoraVpnService.packageName) }
            }
            // v1.0.21: pass the already-resolved IPv4 relay address to
            // Rust instead of the hostname. The Rust side resolved
            // "engage.cloudflareclient.com" itself, after this TUN was
            // established: on Wi-Fi 1 that lookup ran into the dead TUN
            // (5s resolver timeout → ERROR_NO_NETWORK -104), and on
            // mobile data it could answer IPv6 first, which the
            // IPv4-only UDP socket cannot use (instant ERROR_HANDSHAKE
            // -102 in v1.0.20). `endpoint` here is the "ip:port" from
            // resolveEndpoint (IPv4-only by construction); SNI stays the
            // hostname so TLS verification is unchanged. A non-IP
            // endpoint (manual override) falls back to the hostname.
            val relayIp = endpoint.substringBefore(":").takeIf {
                it.split(".").size == 4 && it.all { c -> c.isDigit() || c == '.' }
            } ?: ENGAGE_HOST
            VpnStateHub.logEvent(
                "MASQUE start: TUN ${tunV4.ifBlank { "(no IPv4)" }}/32" +
                    (if (settings.ipv6Enabled && tunV6.isNotBlank()) " + $tunV6/128" else "") +
                    " • relay $relayIp:443 (SNI $ENGAGE_HOST) • mtu=${settings.mtu}"
            )
            // v1.0.24: keep the relay itself off the TUN at the routing
            // level (API 33+), so the QUIC handshake cannot route into
            // its own tunnel even if protect() is ineffective. The
            // WireGuard path does the same via inet4RouteExcludeAddress
            // in GoraPlatformInterface.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && relayIp != ENGAGE_HOST) {
                runCatching {
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(relayIp), 32))
                }
            }
            val pfd = builder.establish()
                ?: run { VpnStateHub.logEvent("MASQUE: TUN establish returned null"); return false }
            val tunFd = pfd.detachFd()
            val profileJson = JSONObject().apply {
                put("host", relayIp)
                put("sni", ENGAGE_HOST)
                put("port", 443)
                put("mtu", settings.mtu)
                put("device_id", account.deviceId)
                // masque_identity (step 3): the client certificate is
                // generated fresh from the stored P-256 key on every start
                // (self-signed, 1-day validity, like Usque); the endpoint
                // pin is the enrolled MASQUE endpoint public key, carried
                // for future peer-pin verification (not enforced yet).
                put("masque_identity", JSONObject().apply {
                    put("cert_pem", MasqueIdentityManager.buildClientCertificatePem(identity))
                    put("key_pem", identity.privateKeyPkcs8Pem)
                    put("endpoint_pin_spki_pem", identity.endpointPinSpkiPem)
                })
            }.toString()
            val warpSecret = account.token.toByteArray(Charsets.UTF_8)
            val code = MasqueEngine.startWithService(tunFd, profileJson, warpSecret, this)
            if (code == MasqueEngine.OK) {
                masqueTunPfd = pfd
                VpnStateHub.logEvent("MASQUE tunnel up • engage.cloudflareclient.com:443 • ${MasqueEngine.getStatus()}")
                true
            } else {
                VpnStateHub.logEvent("MASQUE start failed (code=$code): ${MasqueEngine.getStatus()}")
                runCatching { ParcelFileDescriptor.adoptFd(tunFd).close() }
                runCatching { pfd.close() }
                false
            }
        } catch (e: Exception) {
            VpnStateHub.logEvent("MASQUE start threw: ${e.message?.take(120)}")
            false
        }
    }

    /**
     * v1.0.17: shared bookkeeping for a MASQUE tunnel that just came up —
     * either MASQUE selected at step 3b or MASQUE auto-failover after
     * WireGuard was exhausted. Extracted so both MASQUE entry points stay
     * identical. (The connect-session deadline is deliberately NOT cleared
     * here: the tunnel still has to verify, and a failed verification
     * must stay inside the same deadline.)
     */
    private fun markMasqueConnected(endpoint: String) {
        val now = System.currentTimeMillis()
        connectedAtMs = now
        reconnectAttempt = 0
        VpnStateHub.updateStats { current ->
            current.copy(
                connectedSinceMs = now,
                rxBytes = 0L,
                txBytes = 0L,
                rxRateBytesPerSec = 0L,
                txRateBytesPerSec = 0L,
                activeEndpoint = endpoint,
                tunActive = true,
                history = emptyList()
            )
        }
    }

    /** Stop the MASQUE engine (if running) and close its TUN fd. */
    private fun stopMasqueEngine() {
        runCatching { MasqueEngine.stop() }
        runCatching { masqueTunPfd?.close() }
        masqueTunPfd = null
    }

    private fun verifyConnectivityThroughTunnel(
        endpoint: String,
        settings: AppSettings,
        repo: com.gora.vpn.data.repository.GoraRepository,
        account: WarpAccount? = null,
        // True when the tunnel being verified is MASQUE (selected at step
        // 3b or auto-failover). A MASQUE-verified tunnel must NOT record
        // this WireGuard endpoint as "last working": it never carried
        // WireGuard traffic, and pickBestEndpoint() would otherwise start
        // the next connect on that known-dead endpoint.
        verifiedViaMasque: Boolean = false
    ) {
        // v1.0.17: cancel the previous verification job *after* launching
        // the new one — MASQUE auto-failover below re-enters this function
        // from inside the current verify job, and cancelling first would
        // cancel the job doing the calling.
        val previousVerifyJob = verifyJob
        verifyJob = serviceScope.launch {
            VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.CHECKING)
            // Give WireGuard handshake enough time to complete before probing
            delay(1500)

            val tunnelProxy = when {
                settings.httpProxyEnabled -> java.net.Proxy(
                    java.net.Proxy.Type.HTTP,
                    java.net.InetSocketAddress("127.0.0.1", settings.httpProxyPort)
                )
                settings.socksProxyEnabled -> java.net.Proxy(
                    java.net.Proxy.Type.SOCKS,
                    java.net.InetSocketAddress("127.0.0.1", settings.socksProxyPort)
                )
                else -> null
            }

            // Up to 2 gentle attempts on the SAME tunnel (never tear down after a single slow probe!)
            var verified = false
            for (attempt in 1..2) {
                if (userRequestedDisconnect) return@launch

                val (traceResult, cf204, gstatic204) = coroutineScope {
                    val traceDef = async {
                        if (tunnelProxy != null) fetchTraceViaProxy(tunnelProxy)
                        else repo.fetchRealExitTrace()
                    }
                    val cfDef = async { probeUrl("https://cp.cloudflare.com/generate_204", tunnelProxy) }
                    val gsDef = async { probeUrl("https://connectivitycheck.gstatic.com/generate_204", tunnelProxy) }
                    Triple(traceDef.await(), cfDef.await(), gsDef.await())
                }

                traceResult.onSuccess { trace ->
                    if (trace.ip.isNotBlank() && trace.warpStatus.equals("on", ignoreCase = true)) {
                        verified = true
                        VpnStateHub.setTrace(trace)
                        val detail = buildString {
                            if (trace.countryCode.isNotBlank()) append(trace.countryCode)
                            if (trace.ip.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append(trace.ip)
                            }
                        }.ifBlank { endpoint }
                        notificationManager.notify(
                            NOTIFICATION_ID,
                            buildNotification(getString(R.string.notification_connected_title), detail)
                        )
                        VpnStateHub.logEvent("Verified • warp=${trace.warpStatus} • colo=${trace.colo}")
                    } else if (trace.ip.isNotBlank()) {
                        VpnStateHub.setTrace(trace)
                        VpnStateHub.logEvent("Trace shows warp=off — tunnel is not carrying traffic")
                    }
                }

                // 204 probes are only a secondary check when the trace fetch itself failed.
                if (traceResult.isFailure && (cf204 || gstatic204)) {
                    verified = true
                    VpnStateHub.logEvent("Verified via HTTP 204 probe")
                }

                if (verified) {
                    failedEndpointsInSession.clear()
                    // v1.0.17: a verified tunnel ends the connect session —
                    // clear the deadline and the MASQUE one-shot flag so a
                    // later handover starts fresh.
                    connectStartedAtMs = 0L
                    masqueAutoFailoverTried = false
                    persistConnectSession()
                    // Only a WireGuard-verified tunnel proves this
                    // WireGuard endpoint works. A MASQUE-verified tunnel
                    // leaves lastWorking alone (see verifiedViaMasque).
                    if (!verifiedViaMasque) {
                        repo.preferences.setLastWorkingEndpoint(endpoint)
                    }
                    VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.VERIFIED)
                    updateStateAndNotify(VpnConnectionState.Connected, endpoint)
                    return@launch
                }

                if (attempt == 1) {
                    delay(2000)
                }
            }

            // Only auto-failover when AUTO endpoint mode is active and capped at MAX_FAILOVER_ENDPOINTS
            failedEndpointsInSession.add(endpoint)
            persistConnectSession()
            // v1.0.17: the total tunnel deadline also caps failover — a
            // session that has been cycling for over
            // TUNNEL_TOTAL_TIMEOUT_MS must end in a real Error.
            val canAutoFailover = !userRequestedDisconnect &&
                settings.selectedEndpoint == AppSettings.AUTO_ENDPOINT &&
                failedEndpointsInSession.size < MAX_FAILOVER_ENDPOINTS &&
                !tunnelDeadlineExceeded()

            if (canAutoFailover) {
                val nextEndpoint = repo.buildFallbackCandidates(
                    excludeAddresses = failedEndpointsInSession,
                    allowPremium = settings.isPremiumPoolUnlocked,
                    maxCandidates = 1,
                    // v1.0.19: try the DNS-resolved engage address before
                    // the hardcoded anycast IPs when this session resolved
                    // one (it is skipped automatically once it has failed).
                    preferredEndpoint = dnsResolvedEngageEndpoint
                ).firstOrNull()
                if (nextEndpoint != null) {
                    VpnStateHub.logEvent(
                        "Node $endpoint unreachable — trying $nextEndpoint " +
                            "(${failedEndpointsInSession.size}/$MAX_FAILOVER_ENDPOINTS failed)"
                    )
                    restartTunnelForHandover(nextEndpoint)
                    return@launch
                }
            }

            // v1.0.17: WireGuard failover is exhausted — try MASQUE once
            // (QUIC/443 to engage.cloudflareclient.com) before giving up.
            // On these networks the WireGuard handshake never completes
            // while Usque's QUIC/443 path works, so a different transport
            // is the fix, not another WireGuard endpoint. Only once per
            // connect session, and only when the user did not already
            // select MASQUE (then it was already tried at step 3b and
            // failed). A MASQUE failure falls through to the Error below —
            // it never fails the whole connect by itself.
            if (!userRequestedDisconnect && account != null &&
                settings.tunEnabled &&
                settings.tunnelEngine != TunnelEngine.MASQUE &&
                !masqueAutoFailoverTried
            ) {
                masqueAutoFailoverTried = true
                persistConnectSession()
                VpnStateHub.logEvent("WireGuard endpoints exhausted — trying MASQUE (QUIC/443) once")
                stopLibboxCore()
                delay(150)
                if (!userRequestedDisconnect &&
                    startMasqueTunnel(repo, account, settings, endpoint)
                ) {
                    markMasqueConnected(endpoint)
                    // The MASQUE path runs no local sing-box proxies, so
                    // the trace check must not use the proxy ports.
                    verifyConnectivityThroughTunnel(
                        endpoint,
                        settings.copy(socksProxyEnabled = false, httpProxyEnabled = false),
                        repo,
                        account,
                        verifiedViaMasque = true
                    )
                    return@launch
                }
                VpnStateHub.logEvent("MASQUE auto-failover failed — stopping tunnel")
            }

            // Every failover endpoint was tried and none carried traffic: report
            // a real Error instead of leaving the UI stuck on Connected with no
            // internet, and stop the tunnel so the next tap starts clean.
            VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.DEGRADED)
            if (!userRequestedDisconnect) {
                VpnStateHub.logEvent("No endpoint carried traffic after failover — stopping tunnel")
                updateStateAndNotify(
                    VpnConnectionState.Error(getString(R.string.error_verify_failed))
                )
                stopLibboxCore()
                stopForegroundSafely()
                stopSelf()
            }
        }
        previousVerifyJob?.cancel()
    }

    private fun fetchTraceViaProxy(proxy: java.net.Proxy): Result<com.gora.vpn.data.model.TraceInfo> {
        return runCatching {
            val client = OkHttpClient.Builder()
                .proxy(proxy)
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url("https://cloudflare.com/cdn-cgi/trace")
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val map = body.lines()
                    .mapNotNull { line ->
                        val idx = line.indexOf('=')
                        if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                    }.toMap()
                com.gora.vpn.data.model.TraceInfo(
                    ip = map["ip"].orEmpty(),
                    countryCode = map["loc"].orEmpty(),
                    colo = map["colo"].orEmpty(),
                    warpStatus = map["warp"].orEmpty(),
                    fetchedAtMs = System.currentTimeMillis()
                )
            }
        }
    }

    private fun probeUrl(url: String, proxy: java.net.Proxy? = null): Boolean {
        return runCatching {
            val client = OkHttpClient.Builder()
                .apply { if (proxy != null) proxy(proxy) }
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(req).execute().use { it.code == 204 }
        }.getOrDefault(false)
    }

    private fun handlePhysicalNetworkChange(network: Network?, interfaceName: String) {
        val netType = resolveNetworkType(network)
        VpnStateHub.setNetworkType(netType)
        VpnStateHub.updateStats { it.copy(activeInterfaceName = interfaceName) }

        val netHandle = network?.networkHandle ?: -1L
        val interfaceSwitched = lastInterfaceName.isNotBlank() &&
            interfaceName.isNotBlank() && interfaceName != lastInterfaceName
        val handleSwitched = lastNetworkHandle != -1L &&
            netHandle != -1L && netHandle != lastNetworkHandle

        if (interfaceName.isNotBlank()) lastInterfaceName = interfaceName
        if (netHandle != -1L) lastNetworkHandle = netHandle

        // Ignore startup settle callbacks during the first 4 seconds so we never cause a reconnect loop
        val settled = System.currentTimeMillis() - connectedAtMs > 4_000L
        if (settled && network != null && (interfaceSwitched || handleSwitched) &&
            !userRequestedDisconnect &&
            VpnStateHub.connectionState.value is VpnConnectionState.Connected
        ) {
            VpnStateHub.logEvent("Network changed ($interfaceName) — resetting sockets")
            runCatching { commandServer?.resetNetwork() }
        }
    }

    private fun startStatsClient() {
        runCatching {
            commandClient?.disconnect()
            val opts = CommandClientOptions().apply {
                addCommand(Libbox.CommandStatus)
                statusInterval = 1_000_000_000L
            }
            val client = Libbox.newCommandClient(statusHandler, opts)
            commandClient = client
            serviceScope.launch {
                delay(500)
                runCatching { client.connect() }
            }
        }
    }

    private fun restartTunnelForHandover(overrideEndpoint: String? = null) {
        connectJob?.cancel()
        reconnectJob?.cancel()
        verifyJob?.cancel()
        connectJob = serviceScope.launch {
            // v1.0.17: never start another failover round once the total
            // tunnel deadline has passed — end in a real Error instead.
            // (A manual refresh while Connected is unaffected: the
            // deadline is cleared when a tunnel verifies.)
            if (tunnelDeadlineExceeded()) {
                VpnStateHub.logEvent(
                    "Tunnel deadline (${TUNNEL_TOTAL_TIMEOUT_MS / 1000}s) exceeded — stopping instead of another failover"
                )
                updateStateAndNotify(VpnConnectionState.Error(getString(R.string.error_verify_failed)))
                stopLibboxCore()
                stopForegroundSafely()
                stopSelf()
                return@launch
            }
            reconnectAttempt += 1
            updateStateAndNotify(VpnConnectionState.Reconnecting(reconnectAttempt))
            stopLibboxCore()
            // Back off between failovers so a flapping network does not hammer
            // Cloudflare: 500ms, 1s, 1.5s, 2s, capped at 2s.
            delay((500L * reconnectAttempt).coerceAtMost(2000L))
            if (!userRequestedDisconnect) {
                executeConnect(overrideEndpoint ?: activeEndpoint.ifBlank { null })
            }
        }
    }

    private fun disconnect() {
        verifyJob?.cancel()
        connectJob?.cancel()
        reconnectJob?.cancel()
        // v1.0.17: disconnect ends the connect session.
        resetConnectSession()
        // Track the teardown job so connect() can cancel a stale one
        // before it clears persisted state or stops a new tunnel.
        disconnectJob?.cancel()
        disconnectJob = serviceScope.launch {
            // Await the persisted clear before any later state transition:
            // an in-flight persist that lands after this clear would
            // re-poison the session for the next connect.
            clearConnectSessionPersisted()
            updateStateAndNotify(VpnConnectionState.Disconnecting)
            stopLibboxCore()
            connectedAtMs = 0L
            VpnStateHub.resetSessionStats(keepTrace = false)
            VpnStateHub.logEvent("Tunnel disconnected")
            updateStateAndNotify(VpnConnectionState.Disconnected)
            stopForegroundSafely()
            stopSelf()
        }
    }

    private fun stopLibboxCore() {
        stopMasqueEngine()
        runCatching { commandClient?.disconnect() }
        commandClient = null
        runCatching { commandServer?.closeService() }
        runCatching { commandServer?.close() }
        commandServer = null
        // Unregister the default-interface NetworkCallback: without this
        // the callback (and its ConnectivityManager registration) leaks
        // once per connect.
        runCatching { platformInterface?.closeDefaultInterfaceMonitor() }
        runCatching { platformInterface?.closeTun() }
        platformInterface = null
    }

    private suspend fun resolveEndpoint(
        overrideEndpoint: String?,
        settings: AppSettings,
        repo: com.gora.vpn.data.repository.GoraRepository
    ): String {
        if (!overrideEndpoint.isNullOrBlank() && overrideEndpoint != AppSettings.AUTO_ENDPOINT) {
            VpnStateHub.logEvent("Endpoint: manual override $overrideEndpoint")
            return overrideEndpoint
        }
        if (settings.selectedEndpoint != AppSettings.AUTO_ENDPOINT) {
            VpnStateHub.logEvent("Endpoint: user-selected ${settings.selectedEndpoint}")
            return settings.selectedEndpoint
        }
        // Exclude this session's failed endpoints so a redelivered
        // connect never re-picks the endpoint that just failed.
        val picked = repo.pickBestEndpoint(
            allowPremium = settings.isPremiumPoolUnlocked,
            excludeAddresses = failedEndpointsInSession
        )
        // v1.0.19: on these networks every hardcoded anycast IP was
        // unreachable (162.159.192.1/193.1 :2408/:4500/:500/:443) while
        // Usque connected via engage.cloudflareclient.com:2408, so for a
        // fresh AUTO pick resolve that hostname via DNS and dial the
        // address the network itself returns. A previously verified
        // working endpoint is never displaced by DNS, and when DNS fails
        // or times out the hardcoded pick is used exactly as before.
        // (Manual overrides and user-selected endpoints return above
        // and are untouched by DNS.)
        val lastWorking = repo.preferences.getLastWorkingEndpoint()
        if (picked != lastWorking) {
            val resolved = resolveEngageEndpoint()
            if (resolved != null) {
                dnsResolvedEngageEndpoint = resolved
                VpnStateHub.logEvent(
                    "Endpoint: DNS-resolved $ENGAGE_HOST → $resolved " +
                        "(hardcoded fallback would have been $picked)"
                )
                return resolved
            }
        }
        VpnStateHub.logEvent("Endpoint: auto pickBestEndpoint → $picked")
        return picked
    }

    /**
     * v1.0.19: resolve `engage.cloudflareclient.com` to an IPv4 address
     * on the physical network's own DNS and return it as a
     * `"<ip>:2408"` WireGuard endpoint — the address Usque connects
     * through on networks where Gora's hardcoded anycast IPs
     * (162.159.192.1 / 162.159.193.1) never answer. Returns null when
     * DNS fails, times out ([ENGAGE_DNS_TIMEOUT_MS]) or answers IPv6
     * only, so the caller falls back to the hardcoded endpoints.
     * Only IPv4 is used: a bare IPv6 address would not survive the
     * `host:port` parsing in [SingBoxConfigFactory].
     */
    private suspend fun resolveEngageEndpoint(): String? {
        val ip = withTimeoutOrNull(ENGAGE_DNS_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                runCatching {
                    InetAddress.getAllByName(ENGAGE_HOST)
                        .firstOrNull { it is Inet4Address }
                        ?.hostAddress
                }.getOrNull()
            }
        }
        if (ip.isNullOrBlank()) {
            VpnStateHub.logEvent(
                "Endpoint: DNS resolution of $ENGAGE_HOST failed or timed out " +
                    "(${ENGAGE_DNS_TIMEOUT_MS / 1000}s) — using hardcoded endpoints"
            )
            return null
        }
        return "$ip:$ENGAGE_PORT"
    }

    private fun updateStateAndNotify(state: VpnConnectionState, subtitle: String = "") {
        VpnStateHub.setState(state)
        requestTileUpdate()
        val title = when (state) {
            is VpnConnectionState.Connected -> getString(R.string.notification_connected_title)
            is VpnConnectionState.Reconnecting -> getString(R.string.notification_reconnecting_title)
            is VpnConnectionState.Connecting,
            is VpnConnectionState.Registering,
            is VpnConnectionState.Scanning -> getString(R.string.notification_connecting_title)
            else -> return
        }
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(title, subtitle))
        }
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
                )
            }.onFailure {
                runCatching { startForeground(NOTIFICATION_ID, notification) }
            }
        } else {
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    private fun stopForegroundSafely() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, GoraVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gora_tile)
            .setContentTitle(title)
            .setContentText(subtitle.ifBlank { getString(R.string.brand_tagline) })
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                R.drawable.ic_gora_tile,
                getString(R.string.notification_disconnect_action),
                disconnectIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun resolveActiveNetworkType(): ActiveNetworkType {
        return resolveNetworkType(connectivityManager.activeNetwork)
    }

    private fun resolveNetworkType(network: Network?): ActiveNetworkType {
        if (network == null) return ActiveNetworkType.NONE
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return ActiveNetworkType.NONE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ActiveNetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ActiveNetworkType.MOBILE
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> ActiveNetworkType.OTHER
            else -> ActiveNetworkType.NONE
        }
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, GoraTileService::class.java)
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "gora_vpn_status"
        const val NOTIFICATION_ID = 1001
        const val MAX_FAILOVER_ENDPOINTS = 5
        // Hard deadline for the whole WARP registration step (all retries
        // included). Without this, a stalled registration left the UI on
        // "Registering..." forever; now it always ends in Connected or a
        // clear Error within 60 seconds.
        const val REGISTRATION_TOTAL_TIMEOUT_MS = 60_000L
        // v1.0.17: hard deadline for a whole connect session, counted from
        // the first Connecting state (registration excluded — it has its
        // own 60s cap). Without this, a START_STICKY restart that resets
        // the failover cap could cycle through endpoints forever; now a
        // session always ends in Connected or a real Error within ~2 min.
        const val TUNNEL_TOTAL_TIMEOUT_MS = 120_000L
        // v1.0.19: the WARP endpoint host Usque connects through. Gora
        // used to dial only hardcoded anycast IPs (162.159.192.1 /
        // 162.159.193.1); on the user's networks every one of those was
        // unreachable while Usque connected via this hostname, so the
        // connect flow now resolves it via DNS first (see
        // [GoraVpnService.resolveEngageEndpoint]) and only falls back to
        // the hardcoded IPs when DNS itself fails.
        const val ENGAGE_HOST = "engage.cloudflareclient.com"
        const val ENGAGE_PORT = 2408
        // DNS must never stall a connect: 3s, then the hardcoded
        // endpoints are used exactly as before.
        const val ENGAGE_DNS_TIMEOUT_MS = 3_000L

        const val ACTION_CONNECT = "com.gora.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "com.gora.vpn.action.DISCONNECT"
        const val ACTION_REFRESH_CONFIG = "com.gora.vpn.action.REFRESH_CONFIG"
        const val ACTION_SWITCH_NEXT_NODE = "com.gora.vpn.action.SWITCH_NEXT_NODE"
        const val EXTRA_ENDPOINT = "extra_endpoint"

        fun startConnect(context: Context, endpoint: String? = null) {
            val intent = Intent(context, GoraVpnService::class.java).apply {
                action = ACTION_CONNECT
                if (!endpoint.isNullOrBlank()) putExtra(EXTRA_ENDPOINT, endpoint)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startDisconnect(context: Context) {
            val intent = Intent(context, GoraVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }

        fun switchToNextNode(context: Context) {
            val intent = Intent(context, GoraVpnService::class.java).apply {
                action = ACTION_SWITCH_NEXT_NODE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun refreshConfig(context: Context, endpoint: String? = null) {
            val intent = Intent(context, GoraVpnService::class.java).apply {
                action = ACTION_REFRESH_CONFIG
                if (!endpoint.isNullOrBlank()) putExtra(EXTRA_ENDPOINT, endpoint)
            }
            context.startService(intent)
        }
    }
}

