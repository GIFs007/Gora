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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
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
    private var lastInterfaceName: String = ""
    private var lastNetworkHandle: Long = -1L
    private var reconnectAttempt = 0
    private var libboxInitialized = false
    private val failedEndpointsInSession = LinkedHashSet<String>()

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
                reconnectAttempt = 0
                failedEndpointsInSession.clear()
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
        connectJob?.cancel()
        reconnectJob?.cancel()
        verifyJob?.cancel()

        connectJob = serviceScope.launch {
            executeConnect(overrideEndpoint)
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
            val next = repo.buildFallbackCandidates(
                excludeAddresses = failedEndpointsInSession,
                allowPremium = settings.isPremiumPoolUnlocked,
                maxCandidates = 1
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

            // 3. Pick endpoint
            val chosenEndpoint = resolveEndpoint(overrideEndpoint, settings, repo)
            activeEndpoint = chosenEndpoint

            updateStateAndNotify(VpnConnectionState.Connecting)
            VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.IDLE)

            // 3b. MASQUE (experimental, step 2): if the user selected it, try
            // the Rust engine first. On ANY failure, fall back to WireGuard
            // below — a MASQUE failure must never fail the whole connect.
            if (settings.tunnelEngine == TunnelEngine.MASQUE && settings.tunEnabled) {
                if (startMasqueTunnel(repo, account, settings, chosenEndpoint)) {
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
                            tunActive = true,
                            history = emptyList()
                        )
                    }
                    // The MASQUE path runs no local sing-box proxies, so the
                    // trace check must not use the proxy ports.
                    verifyConnectivityThroughTunnel(
                        chosenEndpoint,
                        settings.copy(socksProxyEnabled = false, httpProxyEnabled = false),
                        repo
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
            verifyConnectivityThroughTunnel(chosenEndpoint, settings, repo)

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
        VpnStateHub.logEvent("Enrolling MASQUE identity…")
        val identityResult = repo.ensureMasqueIdentity(account)
        val identity = identityResult.getOrElse {
            VpnStateHub.logEvent(
                "MASQUE identity enrollment failed: ${it.message?.take(120)} — falling back to WireGuard"
            )
            return false
        }
        VpnStateHub.logEvent("MASQUE identity ready for device ${account.deviceId.take(8)}…")
        return try {
            val builder = Builder().apply {
                setSession("Gora MASQUE")
                setMtu(settings.mtu.coerceIn(1200, 1420))
                runCatching { setUnderlyingNetworks(null) }
                if (account.ipv4.isNotBlank()) addAddress(account.ipv4, 32)
                if (settings.ipv6Enabled && account.ipv6.isNotBlank()) addAddress(account.ipv6, 128)
                addRoute("0.0.0.0", 0)
                if (settings.ipv6Enabled) addRoute("::", 0)
                addDnsServer("1.1.1.1")
            }
            val pfd = builder.establish()
                ?: run { VpnStateHub.logEvent("MASQUE: TUN establish returned null"); return false }
            val tunFd = pfd.detachFd()
            val profileJson = JSONObject().apply {
                put("host", "engage.cloudflareclient.com")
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

    /** Stop the MASQUE engine (if running) and close its TUN fd. */
    private fun stopMasqueEngine() {
        runCatching { MasqueEngine.stop() }
        runCatching { masqueTunPfd?.close() }
        masqueTunPfd = null
    }

    private fun verifyConnectivityThroughTunnel(
        endpoint: String,
        settings: AppSettings,
        repo: com.gora.vpn.data.repository.GoraRepository
    ) {
        verifyJob?.cancel()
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
                    repo.preferences.setLastWorkingEndpoint(endpoint)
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
            val canAutoFailover = !userRequestedDisconnect &&
                settings.selectedEndpoint == AppSettings.AUTO_ENDPOINT &&
                failedEndpointsInSession.size < MAX_FAILOVER_ENDPOINTS

            if (canAutoFailover) {
                val nextEndpoint = repo.buildFallbackCandidates(
                    excludeAddresses = failedEndpointsInSession,
                    allowPremium = settings.isPremiumPoolUnlocked,
                    maxCandidates = 1
                ).firstOrNull()
                if (nextEndpoint != null) {
                    VpnStateHub.logEvent("Node $endpoint unreachable — trying $nextEndpoint")
                    restartTunnelForHandover(nextEndpoint)
                    return@launch
                }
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
        serviceScope.launch {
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
        runCatching { platformInterface?.closeTun() }
        platformInterface = null
    }

    private suspend fun resolveEndpoint(
        overrideEndpoint: String?,
        settings: AppSettings,
        repo: com.gora.vpn.data.repository.GoraRepository
    ): String {
        if (!overrideEndpoint.isNullOrBlank() && overrideEndpoint != AppSettings.AUTO_ENDPOINT) {
            return overrideEndpoint
        }
        if (settings.selectedEndpoint != AppSettings.AUTO_ENDPOINT) {
            return settings.selectedEndpoint
        }
        return repo.pickBestEndpoint(allowPremium = settings.isPremiumPoolUnlocked)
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
