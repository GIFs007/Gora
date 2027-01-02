package com.gora.vpn.ui

import android.app.Activity
import android.app.ActivityManager
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.google.android.gms.ads.nativead.NativeAd
import com.gora.vpn.data.model.AccentColor
import com.gora.vpn.data.model.AppLanguage
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.AppThemeMode
import com.gora.vpn.data.model.ChainProxyConfig
import com.gora.vpn.data.model.ConnectionScene
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.DnsMode
import com.gora.vpn.data.model.DnsTransport
import com.gora.vpn.data.model.EndpointEntry
import com.gora.vpn.data.model.InstalledAppInfo
import com.gora.vpn.data.model.RoutingRule
import com.gora.vpn.data.model.RuleAction
import com.gora.vpn.data.model.RuleMatchType
import com.gora.vpn.data.model.SplitTunnelMode
import com.gora.vpn.data.model.TunnelEngine
import com.gora.vpn.data.model.TunStack
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.data.model.VpnStats
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.data.network.EndpointDefaults
import com.gora.vpn.data.preferences.SpecAppState
import com.gora.vpn.data.repository.GoraRepository
import com.gora.vpn.data.transfer.UpstreamConfigCodec
import com.gora.vpn.di.AppContainer
import com.gora.vpn.monetization.ActivationResult
import com.gora.vpn.monetization.AppConfig
import com.gora.vpn.monetization.Ed25519LicenseVerifier
import com.gora.vpn.monetization.EntitlementState
import com.gora.vpn.service.GoraTileService
import com.gora.vpn.update.UpdateChecker
import com.gora.vpn.vpn.DiagnosticLogEntry
import com.gora.vpn.vpn.GoraVpnService
import com.gora.vpn.vpn.VpnStateHub
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class ScanUiState(
    val isScanning: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0
)

sealed interface UiFeedback {
    data class Toast(val message: String) : UiFeedback
    data object RequestVpnPermission : UiFeedback
    data object LicenseSuccess : UiFeedback
    data object LicenseFailure : UiFeedback
}

class GoraViewModel(
    private val context: Context,
    private val container: AppContainer
) : ViewModel() {

    private val repo = container.repository
    private val prefs = repo.preferences
    private val specPrefs = container.specPreferences
    private val secretStore = container.secretStore
    private val adMob = container.adMobManager
    private val entitlementManager = container.entitlementManager
    private val consentManager = container.consentManager
    private val updateChecker = container.updateChecker

    val connectionState: StateFlow<VpnConnectionState> = VpnStateHub.connectionState
    val stats: StateFlow<VpnStats> = VpnStateHub.stats
    val diagnosticLogs: StateFlow<List<String>> = VpnStateHub.diagnosticLogs
    val diagnosticEntries: StateFlow<List<DiagnosticLogEntry>> = VpnStateHub.diagnosticEntries

    val settings: StateFlow<AppSettings> = repo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _specLoaded = MutableStateFlow(specPrefs.isOnboardingCompletedSync())
    val specLoaded: StateFlow<Boolean> = _specLoaded.asStateFlow()

    val specState: StateFlow<SpecAppState> = specPrefs.stateFlow
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            SpecAppState(onboardingCompleted = specPrefs.isOnboardingCompletedSync())
        )

    val warpAccount: StateFlow<WarpAccount?> = repo.warpAccountFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val endpoints: StateFlow<List<EndpointEntry>> = repo.endpointsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val entitlement: StateFlow<EntitlementState> = entitlementManager.state
    val canRequestAds: StateFlow<Boolean> = consentManager.canRequestAds
    val privacyOptionsRequired: StateFlow<Boolean> = consentManager.privacyOptionsRequired
    val nativeAd: StateFlow<NativeAd?> = adMob.nativeAd
    val isRewardedLoading: StateFlow<Boolean> = adMob.isRewardedLoading

    private val _licenseError = MutableStateFlow<Ed25519LicenseVerifier.ErrorCode?>(null)
    val licenseError: StateFlow<Ed25519LicenseVerifier.ErrorCode?> = _licenseError.asStateFlow()

    private val _importedFileName = MutableStateFlow<String?>(null)
    val importedFileName: StateFlow<String?> = _importedFileName.asStateFlow()

    private val _scanState = MutableStateFlow(ScanUiState())
    val scanState: StateFlow<ScanUiState> = _scanState.asStateFlow()

    // Diagnostics screen: whether a MASQUE identity is already cached
    // for the current WARP account. Refreshed when the screen opens
    // (see refreshMasqueIdentityCached) — the read never enrolls.
    private val _masqueIdentityCached = MutableStateFlow(false)
    val masqueIdentityCached: StateFlow<Boolean> = _masqueIdentityCached.asStateFlow()

    private val _sessionSeconds = MutableStateFlow(0L)
    val sessionSeconds: StateFlow<Long> = _sessionSeconds.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _isBatteryExempted = MutableStateFlow(checkBatteryExempt())
    val isBatteryExempted: StateFlow<Boolean> = _isBatteryExempted.asStateFlow()

    private val _customEndpointError = MutableStateFlow(false)
    val customEndpointError: StateFlow<Boolean> = _customEndpointError.asStateFlow()

    private val _feedback = MutableSharedFlow<UiFeedback>(extraBufferCapacity = 8)
    val feedback: SharedFlow<UiFeedback> = _feedback.asSharedFlow()

    private val _premiumCountdownSeconds = MutableStateFlow(0L)
    val premiumCountdownSeconds: StateFlow<Long> = _premiumCountdownSeconds.asStateFlow()

    private var wifiWatcherRegistered = false
    private var autoUpdateChecked = false
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    private val untrustedWifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val currentSettings = settings.value
            if (!currentSettings.autoConnectUntrustedWifi) return
            if (VpnStateHub.connectionState.value.isActiveOrTransitioning) return
            val caps = connectivityManager.getNetworkCapabilities(network) ?: return
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
            viewModelScope.launch {
                val trusted = prefs.isWifiTrusted(network.networkHandle.toString())
                if (!trusted && (!currentSettings.tunEnabled || VpnService.prepare(context) == null)) {
                    GoraVpnService.startConnect(context)
                }
            }
        }
    }

    init {
        startTimers()
        registerUntrustedWifiWatcher()
        viewModelScope.launch { repo.syncRemoteConfig() }
        // Sync entitlement flag with GoraPreferences so existing Pro checks honor Ed25519 license
        viewModelScope.launch {
            entitlement.collect { ent ->
                prefs.setProActive(ent.removeAds)
            }
        }
        // Keep synchronous boot flag in sync with DataStore and mark hydrated
        viewModelScope.launch {
            specPrefs.stateFlow.collect { st ->
                specPrefs.syncOnboardingFlag(st.onboardingCompleted)
                _specLoaded.value = true
                if (!autoUpdateChecked && st.onboardingCompleted && st.autoCheckUpdates) {
                    autoUpdateChecked = true
                    checkForUpdates(silentOnFailure = true)
                }
            }
        }
    }

    private fun startTimers() {
        viewModelScope.launch {
            while (isActive) {
                val state = connectionState.value
                val since = stats.value.connectedSinceMs
                _sessionSeconds.value = if (state is VpnConnectionState.Connected && since > 0L) {
                    ((System.currentTimeMillis() - since) / 1000L).coerceAtLeast(0L)
                } else 0L

                val remaining = ((settings.value.premiumUnlockUntilMs - System.currentTimeMillis()) / 1000L)
                    .coerceAtLeast(0L)
                _premiumCountdownSeconds.value = remaining
                delay(1000L)
            }
        }
    }

    // --- Onboarding & UMP Consent (FR-ONB-*, FR-MON-02/03) ---

    fun completeOnboarding(licenseKey: String? = null) {
        viewModelScope.launch {
            specPrefs.completeOnboarding()
            if (!licenseKey.isNullOrBlank()) {
                repo.getOrRegisterWarpAccount().onSuccess {
                    repo.applyWarpPlusLicense(licenseKey)
                }
            }
        }
    }

    fun gatherConsentIfReady(activity: Activity) {
        if (!specState.value.onboardingCompleted) return
        val adsAllowed = AppConfig.adsEnabled && !entitlement.value.removeAds
        consentManager.gatherConsentAndInitIfNeeded(activity, adsAllowedByApp = adsAllowed)
    }

    fun showPrivacyOptions(activity: Activity) {
        consentManager.showPrivacyOptionsForm(activity)
    }

    // --- Gora Pro Paywall & Ed25519 License (FR-MON-04..09) ---

    fun activateLicenseCode(rawCode: String) {
        _licenseError.value = null
        viewModelScope.launch {
            when (val res = entitlementManager.activateCode(rawCode)) {
                is ActivationResult.Activated -> {
                    prefs.setProActive(res.entitlement.removeAds)
                    _feedback.tryEmit(UiFeedback.Toast("Gora Pro activated — all ads removed."))
                }
                is ActivationResult.Failed -> {
                    _licenseError.value = res.error
                }
            }
        }
    }

    fun clearLicenseError() {
        _licenseError.value = null
    }

    fun openExternalUrl(activity: Activity, url: String) {
        if (!url.startsWith("https://", ignoreCase = true)) return
        runCatching {
            val intent = CustomTabsIntent.Builder().build()
            intent.launchUrl(activity, url.toUri())
        }.onFailure {
            runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            }
        }
    }

    // --- config.json Import / Export & Zero Trust (FR-ACC-03/05) ---

    fun importConfigJson(fileName: String, rawJson: String) {
        viewModelScope.launch {
            when (val res = UpstreamConfigCodec.importConfig(rawJson, fileName)) {
                is UpstreamConfigCodec.ImportResult.Success -> {
                    val imported = res.config
                    prefs.saveWarpAccount(imported.account)
                    secretStore.put(
                        com.gora.vpn.security.SecureSecretStore.profileSecretKey(imported.account.deviceId),
                        imported.account.token
                    )
                    _importedFileName.value = fileName
                    if (imported.hasCustomConsumerEndpoint) {
                        val scene = ConnectionScene(
                            id = UUID.randomUUID().toString(),
                            name = "Imported (${imported.endpointV4})",
                            endpointMode = com.gora.vpn.data.model.EndpointSelectionMode.CUSTOM,
                            customEndpointV4 = imported.endpointV4.substringBefore(':'),
                            endpointPort = imported.endpointV4.substringAfter(':', "443").toIntOrNull() ?: 443,
                            isApplied = false
                        )
                        specPrefs.saveScenes(specState.value.scenes + scene)
                        _feedback.tryEmit(UiFeedback.Toast("Imported $fileName and saved custom scene."))
                    } else {
                        _feedback.tryEmit(UiFeedback.Toast("Imported $fileName successfully."))
                    }
                }
                is UpstreamConfigCodec.ImportResult.Error -> {
                    _feedback.tryEmit(UiFeedback.Toast(res.reason))
                }
            }
        }
    }

    fun buildExportConfigJson(): String? {
        val acc = warpAccount.value ?: return null
        return UpstreamConfigCodec.exportConfig(acc)
    }

    fun startZeroTrustLogin(activity: Activity, teamName: String) {
        val clean = teamName.trim().lowercase()
        if (clean.isEmpty()) return
        val loginUrl = "https://$clean.cloudflareaccess.com/warp"
        openExternalUrl(activity, loginUrl)
        _feedback.tryEmit(UiFeedback.Toast("Complete sign-in in browser to return to Gora."))
    }

    fun handleZeroTrustCallback(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "com.cloudflare.warp") return
        val host = data.host.orEmpty()
        if (!host.endsWith(".cloudflareaccess.com")) return
        val token = data.getQueryParameter("token")
        if (!token.isNullOrBlank()) {
            // Never log raw JWT assertion (FR-AND-08, SEC-11)
            VpnStateHub.logEvent("Zero Trust callback received (token redacted)")
            _feedback.tryEmit(UiFeedback.Toast("Zero Trust callback received securely."))
        }
    }

    // --- Scenes (FR-SCN-01..03) ---

    fun saveScene(scene: ConnectionScene) {
        viewModelScope.launch {
            val current = specState.value.scenes
            val exists = current.any { it.id == scene.id }
            val updated = if (exists) current.map { if (it.id == scene.id) scene else it } else current + scene
            specPrefs.saveScenes(updated)
        }
    }

    fun useScene(sceneId: String) {
        viewModelScope.launch {
            val updated = specState.value.scenes.map { it.copy(isApplied = it.id == sceneId) }
            specPrefs.saveScenes(updated, activeId = sceneId)
        }
    }

    fun deleteScene(sceneId: String) {
        viewModelScope.launch {
            val remaining = specState.value.scenes.filterNot { it.id == sceneId }
            if (remaining.isEmpty()) return@launch
            val nextActive = if (specState.value.activeSceneId == sceneId) remaining.first().id else specState.value.activeSceneId
            specPrefs.saveScenes(remaining, activeId = nextActive)
        }
    }

    // --- Android Extras: Hide Recents, QS Tile, Updates, Clear Data ---

    fun setHideFromRecents(activity: Activity, hide: Boolean) {
        viewModelScope.launch {
            specPrefs.setHideFromRecents(hide)
            applyRecentsVisibility(activity, hide)
        }
    }

    fun applyRecentsVisibility(activity: Activity, hide: Boolean) {
        runCatching {
            val am = activity.getSystemService(ActivityManager::class.java)
            am?.appTasks?.forEach { task -> task.setExcludeFromRecents(hide) }
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { specPrefs.setAutoCheckUpdates(enabled) }
    }

    fun checkForUpdates(silentOnFailure: Boolean = false) {
        viewModelScope.launch {
            when (val res = updateChecker.checkLatest(BuildConfig.VERSION_NAME)) {
                is UpdateChecker.CheckResult.UpToDate -> {
                    if (!silentOnFailure) _feedback.tryEmit(UiFeedback.Toast("Gora is up to date (v${BuildConfig.VERSION_NAME})."))
                }
                is UpdateChecker.CheckResult.Available -> {
                    _feedback.tryEmit(UiFeedback.Toast("Update available: v${res.release.version}"))
                }
                is UpdateChecker.CheckResult.Failure -> {
                    if (!silentOnFailure) {
                        val msg = when (res.error) {
                            UpdateChecker.ErrorKind.NETWORK -> "Network error checking updates."
                            UpdateChecker.ErrorKind.RATE_LIMITED -> "GitHub API rate limit reached — try later."
                            UpdateChecker.ErrorKind.UNAVAILABLE -> "Release info unavailable."
                            UpdateChecker.ErrorKind.OVERSIZED -> "Update manifest exceeded 512 KiB limit."
                            UpdateChecker.ErrorKind.INVALID -> "Invalid update response."
                        }
                        _feedback.tryEmit(UiFeedback.Toast(msg))
                    }
                }
            }
        }
    }

    fun requestAddQuickSettingsTile(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = activity.getSystemService(StatusBarManager::class.java)
            val component = ComponentName(activity, GoraTileService::class.java)
            sbm?.requestAddTileService(
                component,
                activity.getString(R.string.app_name),
                Icon.createWithResource(activity, R.drawable.ic_gora_tile),
                activity.mainExecutor
            ) {}
        } else {
            _feedback.tryEmit(UiFeedback.Toast("Pull down Quick Settings and drag Gora tile manually."))
        }
    }

    fun clearAllData(activity: Activity) {
        viewModelScope.launch {
            if (connectionState.value.isActiveOrTransitioning) {
                GoraVpnService.startDisconnect(context)
            }
            secretStore.clearAll()
            entitlementManager.clearActivation()
            prefs.clearAll()
            specPrefs.clearAll()
            VpnStateHub.clearLogs()
            applyRecentsVisibility(activity, false)
            _feedback.tryEmit(UiFeedback.Toast("All local data erased."))
        }
    }

    // --- VPN / Tunnel / Scanner / Rules / Chain controls ---

    fun onToggleVpn(overrideEndpoint: String? = null) {
        val current = connectionState.value
        if (current.isActiveOrTransitioning && overrideEndpoint == null) {
            GoraVpnService.startDisconnect(context)
            return
        }
        if (settings.value.tunEnabled) {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                _feedback.tryEmit(UiFeedback.RequestVpnPermission)
                return
            }
        }
        GoraVpnService.startConnect(context, overrideEndpoint)
    }

    fun startVpnAfterPermission(overrideEndpoint: String? = null) {
        GoraVpnService.startConnect(context, overrideEndpoint)
    }

    fun switchToNextNode() {
        if (settings.value.tunEnabled && VpnService.prepare(context) != null) {
            _feedback.tryEmit(UiFeedback.RequestVpnPermission)
            return
        }
        GoraVpnService.switchToNextNode(context)
    }

    fun refreshExitTrace() {
        viewModelScope.launch {
            VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.CHECKING)
            val s = settings.value
            val proxy = if (connectionState.value is VpnConnectionState.Connected) {
                when {
                    s.httpProxyEnabled -> java.net.Proxy(
                        java.net.Proxy.Type.HTTP,
                        java.net.InetSocketAddress("127.0.0.1", s.httpProxyPort)
                    )
                    s.socksProxyEnabled -> java.net.Proxy(
                        java.net.Proxy.Type.SOCKS,
                        java.net.InetSocketAddress("127.0.0.1", s.socksProxyPort)
                    )
                    else -> null
                }
            } else null

            repo.fetchRealExitTraceViaProxy(proxy).onSuccess { trace ->
                VpnStateHub.setTrace(trace)
                VpnStateHub.setConnectivityCheck(
                    if (trace.ip.isNotBlank()) ConnectivityCheckStatus.VERIFIED
                    else ConnectivityCheckStatus.DEGRADED
                )
            }.onFailure {
                VpnStateHub.setConnectivityCheck(ConnectivityCheckStatus.DEGRADED)
            }
        }
    }

    fun scanEndpoints() {
        if (_scanState.value.isScanning) return
        viewModelScope.launch {
            val total = endpoints.value.size
            _scanState.value = ScanUiState(isScanning = true, completed = 0, total = total)
            val scanned = repo.scanAllEndpoints { progress ->
                _scanState.value = ScanUiState(true, progress.completed, progress.total)
            }
            val reachable = scanned.count { it.latencyMs != null }
            _scanState.value = ScanUiState(isScanning = false, completed = total, total = total)
            val msg = if (reachable > 0) {
                "Scan complete: $reachable reachable endpoints (port 2408 prioritized)."
            } else {
                "No probe replies on this network — keeping current working endpoint."
            }
            _feedback.tryEmit(UiFeedback.Toast(msg))
        }
    }

    fun selectEndpoint(entry: EndpointEntry) {
        viewModelScope.launch {
            prefs.setSelectedEndpoint(entry.address)
            VpnStateHub.updateStats { it.copy(latencyMs = entry.latencyMs) }
            reloadIfActive(entry.address)
        }
    }

    fun selectAutoEndpoint() {
        viewModelScope.launch {
            prefs.setSelectedEndpoint(AppSettings.AUTO_ENDPOINT)
            if (connectionState.value is VpnConnectionState.Connected) {
                val best = repo.pickBestEndpoint(allowPremium = settings.value.isPremiumPoolUnlocked)
                GoraVpnService.refreshConfig(context, best)
            }
        }
    }

    fun addCustomEndpoint(rawInput: String): Boolean {
        val valid = EndpointDefaults.parseCustomEndpoint(rawInput) != null
        _customEndpointError.value = !valid
        if (!valid) return false
        viewModelScope.launch {
            val added = repo.addCustomEndpoint(rawInput)
            if (added != null) reloadIfActive(added.address)
        }
        return true
    }

    fun clearCustomEndpointError() { _customEndpointError.value = false }
    fun removeCustomEndpoint(address: String) { viewModelScope.launch { repo.removeCustomEndpoint(address) } }
    fun setTunEnabled(enabled: Boolean) { viewModelScope.launch { prefs.setTunEnabled(enabled); reloadIfActive() } }
    fun setTunStack(stack: TunStack) { viewModelScope.launch { prefs.setTunStack(stack); reloadIfActive() } }
    // MASQUE engine preference: the connect flow reads tunnelEngine at
    // connect time (MASQUE when enabled and a registered account exists,
    // WireGuard fallback), so no reload here.
    fun setTunnelEngine(engine: TunnelEngine) { viewModelScope.launch { prefs.setTunnelEngine(engine) } }
    fun setSocksProxy(enabled: Boolean, port: Int? = null) { viewModelScope.launch { prefs.setSocksProxy(enabled, port); reloadIfActive() } }
    fun setHttpProxy(enabled: Boolean, port: Int? = null) { viewModelScope.launch { prefs.setHttpProxy(enabled, port); reloadIfActive() } }
    fun setDnsTransport(transport: DnsTransport) { viewModelScope.launch { prefs.setDnsTransport(transport); reloadIfActive() } }
    fun setAdBlockEnabled(enabled: Boolean) { viewModelScope.launch { prefs.setAdBlockEnabled(enabled); reloadIfActive() } }

    fun addRoutingRule(value: String, matchType: RuleMatchType, action: RuleAction) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val rule = RoutingRule(UUID.randomUUID().toString(), trimmed, matchType, action, true)
            prefs.saveRoutingRules(listOf(rule) + settings.value.routingRules)
            reloadIfActive()
        }
    }

    fun toggleRoutingRule(ruleId: String) {
        viewModelScope.launch {
            val updated = settings.value.routingRules.map { if (it.id == ruleId) it.copy(enabled = !it.enabled) else it }
            prefs.saveRoutingRules(updated)
            reloadIfActive()
        }
    }

    fun removeRoutingRule(ruleId: String) {
        viewModelScope.launch {
            prefs.saveRoutingRules(settings.value.routingRules.filterNot { it.id == ruleId })
            reloadIfActive()
        }
    }

    fun saveChainProxy(config: ChainProxyConfig) { viewModelScope.launch { prefs.saveChainProxy(config); reloadIfActive() } }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        _feedback.tryEmit(UiFeedback.Toast("Copied $text"))
    }

    // Diagnostics: copy the whole log as dated share text. Deliberately
    // NOT copyToClipboard(): that toasts the pasted text, which here
    // would be the entire log.
    fun copyDiagnosticsLogs() {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(
            ClipData.newPlainText("Gora diagnostics", VpnStateHub.buildShareText())
        )
        _feedback.tryEmit(UiFeedback.Toast(context.getString(R.string.diagnostics_copied)))
    }

    // Diagnostics: share the log as plain text. No file, no FileProvider,
    // no manifest change, no permission — ACTION_SEND with text/plain.
    fun shareDiagnosticsLogs(activity: Activity) {
        runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Gora diagnostics")
                putExtra(Intent.EXTRA_TEXT, VpnStateHub.buildShareText())
            }
            activity.startActivity(
                Intent.createChooser(sendIntent, context.getString(R.string.diagnostics_share))
            )
        }
    }

    /** Refreshes [masqueIdentityCached] for the current WARP account. */
    fun refreshMasqueIdentityCached() {
        viewModelScope.launch {
            val account = warpAccount.value ?: return@launch
            _masqueIdentityCached.value = repo.hasMasqueIdentityCached(account.deviceId)
        }
    }

    fun clearLogs() = VpnStateHub.clearLogs()
    fun watchRewardedAdToUnlock(activity: Activity) {} // Deprecated: all features free per spec v1.1

    fun applyWarpPlusLicense(licenseKey: String) {
        viewModelScope.launch {
            repo.applyWarpPlusLicense(licenseKey)
                .onSuccess { _feedback.tryEmit(UiFeedback.LicenseSuccess) }
                .onFailure { _feedback.tryEmit(UiFeedback.LicenseFailure) }
        }
    }

    fun rotateKeys() {
        viewModelScope.launch {
            val wasConnected = connectionState.value is VpnConnectionState.Connected
            if (wasConnected) GoraVpnService.startDisconnect(context)
            repo.rotateKeysAndReregister().onSuccess {
                if (wasConnected) GoraVpnService.startConnect(context)
            }
        }
    }

    fun setDnsMode(mode: DnsMode) { viewModelScope.launch { prefs.setDnsMode(mode); reloadIfActive() } }
    fun setKillSwitch(enabled: Boolean) { viewModelScope.launch { prefs.setKillSwitch(enabled) } }
    fun setIpv6Enabled(enabled: Boolean) { viewModelScope.launch { prefs.setIpv6Enabled(enabled); reloadIfActive() } }
    fun setMtu(mtu: Int) { viewModelScope.launch { prefs.setMtu(mtu); reloadIfActive() } }
    fun setAutoConnectOnBoot(enabled: Boolean) { viewModelScope.launch { prefs.setAutoConnectOnBoot(enabled) } }
    fun setAutoConnectUntrustedWifi(enabled: Boolean) { viewModelScope.launch { prefs.setAutoConnectUntrustedWifi(enabled) } }
    fun setThemeMode(mode: AppThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }
    fun setAccentColor(accent: AccentColor) { viewModelScope.launch { prefs.setAccentColor(accent) } }
    fun setLanguage(language: AppLanguage) { viewModelScope.launch { prefs.setLanguage(language) } }

    fun loadInstalledAppsIfNeeded() {
        if (_installedApps.value.isNotEmpty()) return
        viewModelScope.launch { _installedApps.value = repo.loadInstalledLaunchableApps() }
    }

    fun saveSplitTunnel(mode: SplitTunnelMode, apps: Set<String>) {
        viewModelScope.launch { prefs.setSplitTunnel(mode, apps); reloadIfActive() }
    }

    fun refreshBatteryExemption() { _isBatteryExempted.value = checkBatteryExempt() }

    fun buildBatteryOptimizationIntent(): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
            .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    fun buildVpnSettingsIntent(): Intent =
        Intent(Settings.ACTION_VPN_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    private fun reloadIfActive(endpoint: String? = null) {
        if (connectionState.value is VpnConnectionState.Connected) {
            GoraVpnService.refreshConfig(context, endpoint)
        }
    }

    private fun checkBatteryExempt(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun registerUntrustedWifiWatcher() {
        if (wifiWatcherRegistered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, untrustedWifiCallback)
            wifiWatcherRegistered = true
        }
    }

    override fun onCleared() {
        if (wifiWatcherRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(untrustedWifiCallback) }
            wifiWatcherRegistered = false
        }
        adMob.releaseNativeAd()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GoraViewModel(context.applicationContext, container) as T
        }
    }
}
