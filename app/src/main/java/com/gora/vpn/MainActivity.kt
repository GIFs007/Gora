package com.gora.vpn

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.gora.vpn.data.model.AppLanguage
import com.gora.vpn.monetization.AppConfig
import com.gora.vpn.ui.GoraViewModel
import com.gora.vpn.ui.UiFeedback
import com.gora.vpn.ui.components.GoraScreenEnter
import com.gora.vpn.ui.screens.AboutScreen
import com.gora.vpn.ui.screens.AccountsScreen
import com.gora.vpn.ui.screens.DiagnosticsScreen
import com.gora.vpn.ui.screens.HomeScreen
import com.gora.vpn.ui.screens.NetworkQualityScreen
import com.gora.vpn.ui.screens.OnboardingScreen
import com.gora.vpn.ui.screens.PaywallScreen
import com.gora.vpn.ui.screens.ProfilesScreen
import com.gora.vpn.ui.screens.RulesScreen
import com.gora.vpn.ui.screens.ServersScreen
import com.gora.vpn.ui.screens.SettingsScreen
import com.gora.vpn.ui.theme.GoraTheme
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.vpn.GoraVpnService
import java.util.Locale

private enum class GoraTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    // Simple outlined icons throughout: the selected tab is shown by
    // its pill background and white icon, not by a filled icon.
    HOME("home", "Home", Icons.Outlined.Dashboard, Icons.Outlined.Dashboard),
    PROFILES("profiles", "Profiles", Icons.Outlined.Layers, Icons.Outlined.Layers),
    PROXY("proxy", "Proxy", Icons.Outlined.AltRoute, Icons.Outlined.AltRoute),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings, Icons.Outlined.Settings)
}

private enum class GoraSubpage {
    NONE,
    ACCOUNTS,
    NODES,
    PAYWALL,
    NETWORK_QUALITY,
    ABOUT,
    DIAGNOSTICS
}

class MainActivity : ComponentActivity() {

    private var pendingIntentRef: Intent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingIntentRef = intent
        installDynamicShortcuts()
        handleShortcutAction(intent)

        val container = (application as GoraApplication).container

        setContent {
            val viewModel: GoraViewModel = viewModel(
                factory = GoraViewModel.Factory(applicationContext, container)
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                pendingIntentRef?.let { viewModel.handleZeroTrustCallback(it) }
                pendingIntentRef = null
            }

            val baseContext = LocalContext.current
            val localizedContext = remember(baseContext, settings.language) {
                wrapContextWithLocale(baseContext, settings.language)
            }

            CompositionLocalProvider(LocalContext provides localizedContext) {
                GoraTheme(themeMode = settings.themeMode, accent = settings.accentColor) {
                    GoraRootApp(
                        activity = this@MainActivity,
                        viewModel = viewModel,
                        startOnProfiles = intent?.action == ACTION_SHORTCUT_PROFILES
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutAction(intent)
        pendingIntentRef = intent
    }

    private fun handleShortcutAction(intent: Intent?) {
        when (intent?.action) {
            ACTION_SHORTCUT_CONNECT -> {
                if (VpnService.prepare(this) == null) GoraVpnService.startConnect(this)
            }
            ACTION_SHORTCUT_DISCONNECT -> GoraVpnService.startDisconnect(this)
        }
    }

    private fun installDynamicShortcuts() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        runCatching {
            val sm = getSystemService(ShortcutManager::class.java) ?: return
            val icon = Icon.createWithResource(this, R.drawable.ic_gora_tile)
            val list = listOf(
                ShortcutInfo.Builder(this, "gora_connect")
                    .setShortLabel("Connect")
                    .setLongLabel("Connect Gora VPN")
                    .setIcon(icon)
                    .setIntent(Intent(this, MainActivity::class.java).apply {
                        action = ACTION_SHORTCUT_CONNECT
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }).build(),
                ShortcutInfo.Builder(this, "gora_disconnect")
                    .setShortLabel("Disconnect")
                    .setLongLabel("Disconnect Gora VPN")
                    .setIcon(icon)
                    .setIntent(Intent(this, MainActivity::class.java).apply {
                        action = ACTION_SHORTCUT_DISCONNECT
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }).build(),
                ShortcutInfo.Builder(this, "gora_profiles")
                    .setShortLabel("Profiles")
                    .setLongLabel("Open Profiles & Scenes")
                    .setIcon(icon)
                    .setIntent(Intent(this, MainActivity::class.java).apply {
                        action = ACTION_SHORTCUT_PROFILES
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }).build()
            )
            sm.dynamicShortcuts = list
        }
    }

    private fun wrapContextWithLocale(context: Context, language: AppLanguage): Context {
        if (language == AppLanguage.SYSTEM) return context
        val locale = Locale.forLanguageTag(language.tag)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    companion object {
        const val ACTION_SHORTCUT_CONNECT = "com.gora.vpn.SHORTCUT_CONNECT"
        const val ACTION_SHORTCUT_DISCONNECT = "com.gora.vpn.SHORTCUT_DISCONNECT"
        const val ACTION_SHORTCUT_PROFILES = "com.gora.vpn.SHORTCUT_PROFILES"
    }
}

@Composable
private fun GoraRootApp(
    activity: Activity,
    viewModel: GoraViewModel,
    startOnProfiles: Boolean
) {
    val context = LocalContext.current
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val specLoaded by viewModel.specLoaded.collectAsStateWithLifecycle()
    val specState by viewModel.specState.collectAsStateWithLifecycle()
    val account by viewModel.warpAccount.collectAsStateWithLifecycle()
    val endpoints by viewModel.endpoints.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val sessionSeconds by viewModel.sessionSeconds.collectAsStateWithLifecycle()
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()
    val licenseError by viewModel.licenseError.collectAsStateWithLifecycle()
    val canRequestAds by viewModel.canRequestAds.collectAsStateWithLifecycle()
    val privacyOptionsRequired by viewModel.privacyOptionsRequired.collectAsStateWithLifecycle()
    val nativeAd by viewModel.nativeAd.collectAsStateWithLifecycle()
    val isRewardedLoading by viewModel.isRewardedLoading.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isBatteryExempted by viewModel.isBatteryExempted.collectAsStateWithLifecycle()
    val customEndpointError by viewModel.customEndpointError.collectAsStateWithLifecycle()
    val premiumCountdown by viewModel.premiumCountdownSeconds.collectAsStateWithLifecycle()
    val diagnosticEntries by viewModel.diagnosticEntries.collectAsStateWithLifecycle()
    val masqueIdentityCached by viewModel.masqueIdentityCached.collectAsStateWithLifecycle()
    val importedFileName by viewModel.importedFileName.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(if (startOnProfiles) GoraTab.PROFILES else GoraTab.HOME) }
    var subpage by rememberSaveable { mutableStateOf(GoraSubpage.NONE) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Trigger UMP consent flow STRICTLY after onboarding completes (FR-MON-02/03)
    LaunchedEffect(specState.onboardingCompleted, entitlement.removeAds) {
        if (specState.onboardingCompleted) {
            viewModel.applyRecentsVisibility(activity, specState.hideFromRecents)
            viewModel.gatherConsentIfReady(activity)
        }
    }

    // SAF OpenDocument for config.json import
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "config.json"
                val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size > 1_048_576) return@use ""
                    String(bytes, Charsets.UTF_8)
                }.orEmpty()
                if (content.isNotEmpty()) viewModel.importConfigJson(fileName, content)
            }
        }
    }

    // SAF CreateDocument for config.json export
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val json = viewModel.buildExportConfigJson() ?: return@rememberLauncherForActivityResult
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnAfterPermission()
        }
    }

    val licenseSuccessText = stringResource(R.string.license_dialog_success)
    val licenseFailureText = stringResource(R.string.license_dialog_error)

    LaunchedEffect(viewModel) {
        viewModel.feedback.collect { event ->
            when (event) {
                is UiFeedback.RequestVpnPermission -> {
                    val intent = VpnService.prepare(context)
                    if (intent != null) vpnPermissionLauncher.launch(intent)
                    else viewModel.startVpnAfterPermission()
                }
                is UiFeedback.Toast -> snackbarHostState.showSnackbar(event.message)
                is UiFeedback.LicenseSuccess -> snackbarHostState.showSnackbar(licenseSuccessText)
                is UiFeedback.LicenseFailure -> snackbarHostState.showSnackbar(licenseFailureText)
            }
        }
    }

    // Hold a blank themed frame until DataStore hydrates so returning users never flash Onboarding
    if (!specLoaded && !specState.onboardingCompleted) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {}
        return
    }

    // First-run 4-step onboarding (NO ads, NO VPN consent)
    if (!specState.onboardingCompleted) {
        OnboardingScreen(
            onOpenUrl = { url -> viewModel.openExternalUrl(activity, url) },
            onPickConfigJson = { importLauncher.launch(arrayOf("application/json", "*/*")) },
            importedFileName = importedFileName,
            onCompleteWithRegistration = { key -> viewModel.completeOnboarding(key) },
            onCompleteSkipForNow = { viewModel.completeOnboarding(null) }
        )
        return
    }

    // Full-screen subpages (hide bottom nav bar per FR-UI-01).
    // Directional, like the tab transitions: entering a subpage slides
    // forward (in from the right), going back to the main tabs slides
    // backward (in from the left) — never the wrong way.
    AnimatedContent(
        targetState = subpage,
        transitionSpec = {
            val forward = initialState == GoraSubpage.NONE || targetState != GoraSubpage.NONE
            (fadeIn(animationSpec = tween(260)) +
                slideInHorizontally(
                    animationSpec = tween(260),
                    initialOffsetX = { if (forward) it / 8 else -it / 8 }
                )) togetherWith
                (fadeOut(animationSpec = tween(200)) +
                    slideOutHorizontally(
                        animationSpec = tween(200),
                        targetOffsetX = { if (forward) -it / 8 else it / 8 }
                    ))
        },
        label = "subpageTransition",
        modifier = Modifier.fillMaxSize()
    ) { page ->
        when (page) {
            GoraSubpage.PAYWALL -> {
                GoraScreenEnter {
                    PaywallScreen(
                        entitlement = entitlement,
                        errorCode = licenseError,
                        onBack = { subpage = GoraSubpage.NONE },
                        onOpenCheckout = { viewModel.openExternalUrl(activity, AppConfig.checkoutUrl) },
                        onActivateCode = viewModel::activateLicenseCode,
                        onClearError = viewModel::clearLicenseError
                    )
                }
            }
            GoraSubpage.ACCOUNTS -> {
                GoraScreenEnter {
                    AccountsScreen(
                        account = account,
                        onBack = { subpage = GoraSubpage.NONE },
                        onRotateKeys = viewModel::rotateKeys,
                        onApplyLicense = viewModel::applyWarpPlusLicense,
                        onImportConfigJson = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        onExportConfigJson = { exportLauncher.launch("config.json") },
                        onStartZeroTrustLogin = { team -> viewModel.startZeroTrustLogin(activity, team) }
                    )
                }
            }
            GoraSubpage.NODES -> {
                BackHandler { subpage = GoraSubpage.NONE }
                GoraScreenEnter {
                    Scaffold(
                        contentWindowInsets = WindowInsets.safeDrawing,
                        containerColor = MaterialTheme.colorScheme.background
                    ) { pad ->
                        ServersScreen(
                            endpoints = endpoints,
                            settings = settings,
                            scanState = scanState,
                            premiumCountdownSeconds = premiumCountdown,
                            customEndpointError = customEndpointError,
                            nativeAd = nativeAd,
                            isRewardedLoading = isRewardedLoading,
                            onScanAll = viewModel::scanEndpoints,
                            onSelectAuto = viewModel::selectAutoEndpoint,
                            onSelectEndpoint = viewModel::selectEndpoint,
                            onAddCustomEndpoint = viewModel::addCustomEndpoint,
                            onClearCustomError = viewModel::clearCustomEndpointError,
                            onRemoveCustomEndpoint = viewModel::removeCustomEndpoint,
                            onWatchRewardedAd = viewModel::watchRewardedAdToUnlock,
                            onBack = { subpage = GoraSubpage.NONE },
                            modifier = Modifier.padding(pad)
                        )
                    }
                }
            }
            GoraSubpage.NETWORK_QUALITY -> {
                GoraScreenEnter {
                    NetworkQualityScreen(
                        connectionState = connectionState,
                        stats = stats,
                        onBack = { subpage = GoraSubpage.NONE }
                    )
                }
            }
            GoraSubpage.ABOUT -> {
                GoraScreenEnter {
                    AboutScreen(
                        onBack = { subpage = GoraSubpage.NONE },
                        onOpenUrl = { url -> viewModel.openExternalUrl(activity, url) },
                        onClearAllData = {
                            subpage = GoraSubpage.NONE
                            viewModel.clearAllData(activity)
                        }
                    )
                }
            }
            GoraSubpage.DIAGNOSTICS -> {
                GoraScreenEnter {
                    DiagnosticsScreen(
                        logs = diagnosticEntries,
                        settings = settings,
                        stats = stats,
                        account = account,
                        masqueIdentityCached = masqueIdentityCached,
                        onBack = { subpage = GoraSubpage.NONE },
                        onCopy = viewModel::copyDiagnosticsLogs,
                        onShare = { viewModel.shareDiagnosticsLogs(activity) },
                        onClear = viewModel::clearLogs
                    )
                }
            }
            GoraSubpage.NONE -> {
                BackHandler(enabled = currentTab != GoraTab.HOME) {
                    currentTab = GoraTab.HOME
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useNavRail = maxWidth >= 600.dp

                    Scaffold(
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        containerColor = MaterialTheme.colorScheme.background
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                if (useNavRail) {
                                    NavigationRail(
                                        modifier = Modifier.fillMaxHeight(),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        GoraTab.entries.forEach { tab ->
                                            val selected = currentTab == tab
                                            NavigationRailItem(
                                                selected = selected,
                                                colors = NavigationRailItemDefaults.colors(
                                                    indicatorColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                                    selectedTextColor = MaterialTheme.colorScheme.onSurface
                                                ),
                                                onClick = {
                                                    currentTab = tab
                                                    if (tab == GoraTab.SETTINGS) viewModel.refreshBatteryExemption()
                                                },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label
                                                    )
                                                },
                                                label = { Text(tab.label) },
                                                modifier = Modifier.testTag("nav_${tab.route}")
                                            )
                                        }
                                    }
                                }

                                AnimatedContent(
                                    targetState = currentTab,
                                    transitionSpec = {
                                        // Directional: a later tab slides in from the
                                        // right, an earlier tab from the left — so
                                        // going back (e.g. Profiles → Home) never
                                        // animates forward.
                                        val forward = targetState.ordinal > initialState.ordinal
                                        (fadeIn(animationSpec = tween(260)) +
                                            slideInHorizontally(
                                                animationSpec = tween(260),
                                                initialOffsetX = { if (forward) it / 10 else -it / 10 }
                                            )) togetherWith
                                            (fadeOut(animationSpec = tween(200)) +
                                                slideOutHorizontally(
                                                    animationSpec = tween(200),
                                                    targetOffsetX = { if (forward) -it / 10 else it / 10 }
                                                ))
                                    },
                                    label = "tabTransition",
                                    modifier = Modifier.weight(1f)
                                ) { tab ->
                                    when (tab) {
                                        GoraTab.HOME -> HomeScreen(
                                            connectionState = connectionState,
                                            stats = stats,
                                            settings = settings,
                                            account = account,
                                            sessionSeconds = sessionSeconds,
                                            onToggleVpn = { viewModel.onToggleVpn() },
                                            onSwitchNextNode = viewModel::switchToNextNode,
                                            onRefreshTrace = viewModel::refreshExitTrace,
                                            onOpenServers = { subpage = GoraSubpage.NODES },
                                            onOpenRules = { currentTab = GoraTab.PROXY },
                                            onToggleTun = { viewModel.setTunEnabled(!settings.tunEnabled) },
                                            onToggleSocks = { viewModel.setSocksProxy(!settings.socksProxyEnabled) },
                                            onToggleHttp = { viewModel.setHttpProxy(!settings.httpProxyEnabled) },
                                            onToggleAdBlock = { viewModel.setAdBlockEnabled(!settings.adBlockEnabled) },
                                            onCopyText = viewModel::copyToClipboard,
                                            onCopyDiagnostics = viewModel::copyDiagnosticsLogs,
                                            onShareDiagnostics = { viewModel.shareDiagnosticsLogs(activity) },
                                            onOpenDiagnostics = {
                                                viewModel.refreshMasqueIdentityCached()
                                                subpage = GoraSubpage.DIAGNOSTICS
                                            },
                                            canRequestAds = canRequestAds,
                                            isProActive = entitlement.removeAds
                                        )

                                        GoraTab.PROFILES -> ProfilesScreen(
                                            scenes = specState.scenes,
                                            activeSceneId = specState.activeSceneId,
                                            activeAccount = account,
                                            canRequestAds = canRequestAds,
                                            isProActive = entitlement.removeAds,
                                            suppressAdForError = false,
                                            onUseScene = viewModel::useScene,
                                            onSaveScene = viewModel::saveScene,
                                            onDeleteScene = viewModel::deleteScene,
                                            onOpenAccounts = { subpage = GoraSubpage.ACCOUNTS },
                                            onOpenNodes = { subpage = GoraSubpage.NODES }
                                        )

                                        GoraTab.PROXY -> RulesScreen(
                                            settings = settings,
                                            onSetTunEnabled = viewModel::setTunEnabled,
                                            onSetTunStack = viewModel::setTunStack,
                                            onSetSocksProxy = viewModel::setSocksProxy,
                                            onSetHttpProxy = viewModel::setHttpProxy,
                                            onSetDnsTransport = viewModel::setDnsTransport,
                                            onSetAdBlock = viewModel::setAdBlockEnabled,
                                            onSaveChainProxy = viewModel::saveChainProxy,
                                            onAddRule = viewModel::addRoutingRule,
                                            onToggleRule = viewModel::toggleRoutingRule,
                                            onRemoveRule = viewModel::removeRoutingRule,
                                            onCopyAddress = viewModel::copyToClipboard
                                        )

                                        GoraTab.SETTINGS -> SettingsScreen(
                                            settings = settings,
                                            account = account,
                                            entitlement = entitlement,
                                            privacyOptionsRequired = privacyOptionsRequired,
                                            hideFromRecents = specState.hideFromRecents,
                                            autoCheckUpdates = specState.autoCheckUpdates,
                                            isBatteryExempted = isBatteryExempted,
                                            installedApps = installedApps,
                                            onOpenPaywall = { subpage = GoraSubpage.PAYWALL },
                                            onShowPrivacyOptions = { viewModel.showPrivacyOptions(activity) },
                                            onOpenAccounts = { subpage = GoraSubpage.ACCOUNTS },
                                            onOpenNetworkQuality = { subpage = GoraSubpage.NETWORK_QUALITY },
                                            onOpenDiagnostics = {
                                                viewModel.refreshMasqueIdentityCached()
                                                subpage = GoraSubpage.DIAGNOSTICS
                                            },
                                            onOpenAbout = { subpage = GoraSubpage.ABOUT },
                                            onSetHideFromRecents = { hide -> viewModel.setHideFromRecents(activity, hide) },
                                            onSetAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                                            onCheckUpdatesNow = { viewModel.checkForUpdates(silentOnFailure = false) },
                                            onRequestAddTile = { viewModel.requestAddQuickSettingsTile(activity) },
                                            onApplyWarpPlusLicense = viewModel::applyWarpPlusLicense,
                                            onRotateKeys = viewModel::rotateKeys,
                                            onSetDnsMode = viewModel::setDnsMode,
                                            onSetKillSwitch = viewModel::setKillSwitch,
                                            onOpenVpnSettings = {
                                                runCatching { context.startActivity(viewModel.buildVpnSettingsIntent()) }
                                            },
                                            onLoadInstalledApps = viewModel::loadInstalledAppsIfNeeded,
                                            onSaveSplitTunnel = viewModel::saveSplitTunnel,
                                            onSetIpv6 = viewModel::setIpv6Enabled,
                                            onSetTunnelEngine = viewModel::setTunnelEngine,
                                            onSetMtu = viewModel::setMtu,
                                            onSetAutoBoot = viewModel::setAutoConnectOnBoot,
                                            onSetAutoWifi = viewModel::setAutoConnectUntrustedWifi,
                                            onRequestBatteryExemption = {
                                                runCatching { context.startActivity(viewModel.buildBatteryOptimizationIntent()) }
                                            },
                                            onSetThemeMode = viewModel::setThemeMode,
                                            onSetAccentColor = viewModel::setAccentColor,
                                            onSetLanguage = viewModel::setLanguage
                                        )
                                    }
                                }
                            }

                            if (!useNavRail) {
                                MinimalBottomNavBar(
                                    currentTab = currentTab,
                                    onSelectTab = { tab ->
                                        currentTab = tab
                                        if (tab == GoraTab.SETTINGS) viewModel.refreshBatteryExemption()
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Floating pill bottom navigation: a soft, elevated pill that hovers
 * above the content, with a dark tonal pill behind the selected tab.
 * The selected tab shows a white outlined icon and label; inactive
 * tabs stay gray. The accent color is never used for the nav itself,
 * so the bar reads the same under every accent choice.
 */
@Composable
private fun MinimalBottomNavBar(
    currentTab: GoraTab,
    onSelectTab: (GoraTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(32.dp),
            color = colors.surfaceContainerHigh,
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                GoraTab.entries.forEach { tab ->
                    val selected = currentTab == tab
                    val tint by animateColorAsState(
                        targetValue = if (selected) colors.onSurface else colors.onSurfaceVariant,
                        animationSpec = tween(250),
                        label = "navTint"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.15f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "navIconScale"
                    )
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) colors.surfaceContainerHighest else Color.Transparent,
                        animationSpec = tween(250),
                        label = "navPill"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(24.dp))
                            .background(pillColor, RoundedCornerShape(24.dp))
                            .clickable { onSelectTab(tab) }
                            .testTag("nav_${tab.route}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier
                                .size(22.dp)
                                .scale(iconScale)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 11.sp
                            ),
                            color = tint,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
