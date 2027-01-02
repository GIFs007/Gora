package com.gora.vpn.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.gora.vpn.data.model.ActiveNetworkType
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.data.model.VpnStats
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.ui.components.AdBannerSlot
import com.gora.vpn.ui.components.ConnectionStepsCard
import com.gora.vpn.ui.components.GoraCard
import com.gora.vpn.ui.components.GoraIconTile
import com.gora.vpn.ui.components.deriveConnectionAnalysis
import com.gora.vpn.ui.components.deriveConnectionSteps
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.ui.util.FormatUtils
import com.gora.vpn.vpn.VpnStateHub
import kotlinx.coroutines.delay

/**
 * Minimalist, high-performance, flexible-aspect-ratio Home Screen:
 * - Adapts seamlessly to compact 16:9, tall 20:9/21:9 phones, foldables, and tablets.
 * - Zero unnecessary idle animations (breathing halo composes only while active/connecting).
 * - One-tap power control + one-tap Switch Node recovery whenever a node stalls or fails.
 * - Single clean grouped hairline card for Exit IP, Endpoint + ping, and live speed/DNS.
 */
@Composable
fun HomeScreen(
    connectionState: VpnConnectionState,
    stats: VpnStats,
    settings: AppSettings,
    account: WarpAccount?,
    sessionSeconds: Long,
    onToggleVpn: () -> Unit,
    onSwitchNextNode: () -> Unit,
    onRefreshTrace: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenRules: () -> Unit,
    onToggleTun: () -> Unit,
    onToggleSocks: () -> Unit,
    onToggleHttp: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onCopyDiagnostics: () -> Unit,
    onShareDiagnostics: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    canRequestAds: Boolean = false,
    isProActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    val isConnected = connectionState is VpnConnectionState.Connected
    val isBusy = connectionState is VpnConnectionState.Connecting ||
        connectionState is VpnConnectionState.Registering ||
        connectionState is VpnConnectionState.Scanning ||
        connectionState is VpnConnectionState.Reconnecting ||
        connectionState is VpnConnectionState.Disconnecting

    // Connection progress steps: derived only from state
    // the app already has — connectionState, the diagnostics log, and
    // the connectivity check. Shown while connecting and kept on error
    // so the user sees where it stopped; hidden once connected or idle.
    val diagnosticEntries by VpnStateHub.diagnosticEntries.collectAsStateWithLifecycle()

    val connectionSteps = remember(connectionState, diagnosticEntries, stats.connectivityCheck) {
        deriveConnectionSteps(connectionState, diagnosticEntries, stats.connectivityCheck)
    }

    // Analysis for the expandable box on the steps card: derived only
    // from state the app already has — same inputs as the steps.
    val connectionAnalysis = remember(
        connectionState, diagnosticEntries, connectionSteps,
        settings.tunnelEngine, stats.activeEndpoint
    ) {
        deriveConnectionAnalysis(
            state = connectionState,
            entries = diagnosticEntries,
            steps = connectionSteps,
            engineLabel = settings.tunnelEngine.label,
            fallbackEndpoint = stats.activeEndpoint
        )
    }

    val showConnectionSteps = connectionState is VpnConnectionState.Registering ||
        connectionState is VpnConnectionState.Scanning ||
        connectionState is VpnConnectionState.Connecting ||
        connectionState is VpnConnectionState.Reconnecting ||
        connectionState is VpnConnectionState.Error

    // Elapsed time while registering, so a slow registration is visible
    // instead of a silent endless spinner. Resets when leaving Registering.
    val isRegistering = connectionState is VpnConnectionState.Registering
    var registeringSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(isRegistering) {
        registeringSeconds = 0
        if (isRegistering) {
            while (true) {
                delay(1000)
                registeringSeconds++
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val minContentHeight = maxHeight
        val isShortScreen = maxHeight < 640.dp
        val isWideScreen = maxWidth >= 600.dp

        val scrollBottomPad = if (isWideScreen) 24.dp else 82.dp
        val powerSize = if (isShortScreen) 132.dp else 156.dp
        val haloContainerSize = if (isShortScreen) 168.dp else 196.dp
        val topGap = if (isShortScreen) 16.dp else 28.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = minContentHeight)
                .padding(horizontal = if (isWideScreen) 40.dp else 20.dp)
                .padding(top = 14.dp, bottom = scrollBottomPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MinimalTopHeader(
                    networkType = stats.networkType,
                    isPro = settings.isProActive,
                    isWarpPlus = account?.isWarpPlus == true
                )
            }

            // Center hero (power button + status + timer) — floats symmetrically on any aspect ratio
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(vertical = topGap),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularPowerButton(
                    isConnected = isConnected,
                    isActive = connectionState.isActiveOrTransitioning,
                    isBusy = isBusy,
                    isError = connectionState is VpnConnectionState.Error,
                    buttonSize = powerSize,
                    containerSize = haloContainerSize,
                    onClick = onToggleVpn
                )

                Spacer(modifier = Modifier.height(18.dp))

                val statusLabel = when (connectionState) {
                    is VpnConnectionState.Disconnected -> stringResource(R.string.status_disconnected)
                    is VpnConnectionState.Registering -> stringResource(R.string.status_registering)
                    is VpnConnectionState.Scanning -> stringResource(R.string.status_scanning)
                    is VpnConnectionState.Connecting -> stringResource(R.string.status_connecting)
                    is VpnConnectionState.Reconnecting -> stringResource(R.string.status_reconnecting)
                    is VpnConnectionState.Connected -> stringResource(R.string.status_connected)
                    is VpnConnectionState.Disconnecting -> stringResource(R.string.status_disconnecting)
                    is VpnConnectionState.Error -> stringResource(R.string.status_error)
                }

                AnimatedContent(
                    targetState = statusLabel,
                    label = "statusLabel",
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(250)) +
                            slideInVertically(
                                animationSpec = tween(250),
                                initialOffsetY = { it / 4 }
                            )) togetherWith
                            (fadeOut(animationSpec = tween(180)) +
                                slideOutVertically(
                                    animationSpec = tween(180),
                                    targetOffsetY = { -it / 4 }
                                ))
                    }
                ) { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp
                        ),
                        color = when {
                            isConnected -> goraColors.connected
                            connectionState is VpnConnectionState.Error -> colors.error
                            else -> colors.onBackground
                        }
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = if (isConnected) FormatUtils.formatDuration(sessionSeconds) else "00:00:00",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.5.sp
                    ),
                    color = if (isConnected) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.testTag("session_timer")
                )

                Spacer(modifier = Modifier.height(8.dp))

                val (checkText, checkColor) = when {
                    isConnected && stats.connectivityCheck == ConnectivityCheckStatus.VERIFIED ->
                        stringResource(R.string.conn_check_verified) to goraColors.connected
                    isConnected && stats.connectivityCheck == ConnectivityCheckStatus.CHECKING ->
                        stringResource(R.string.conn_check_checking) to goraColors.warning
                    isConnected && stats.connectivityCheck == ConnectivityCheckStatus.DEGRADED ->
                        stringResource(R.string.conn_check_degraded) to goraColors.warning
                    isBusy -> stringResource(R.string.tap_to_disconnect) to colors.onSurfaceVariant
                    else -> stringResource(R.string.tap_to_connect) to colors.onSurfaceVariant
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(checkColor.copy(alpha = if (isConnected || isBusy) 1f else 0.45f))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = checkText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isConnected) checkColor else colors.onSurfaceVariant
                    )
                }

                if (showConnectionSteps) {
                    Spacer(modifier = Modifier.height(14.dp))
                    ConnectionStepsCard(
                        steps = connectionSteps,
                        analysis = connectionAnalysis,
                        onCopyAnalysis = onCopyDiagnostics,
                        onShareAnalysis = onShareDiagnostics,
                        onOpenDiagnostics = onOpenDiagnostics,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Elapsed registration time + Cancel, so the user is never
                // stuck watching a silent spinner with no way out.
                if (isRegistering) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.registering_elapsed, registeringSeconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    TextButton(
                        onClick = onToggleVpn,
                        modifier = Modifier.testTag("cancel_registering_button")
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.error
                        )
                    }
                }

                // One-tap recovery pill when degraded or errored (low user effort!)
                val showSwitchNode = (isConnected && stats.connectivityCheck == ConnectivityCheckStatus.DEGRADED) ||
                    connectionState is VpnConnectionState.Error
                if (connectionState is VpnConnectionState.Error) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colors.errorContainer,
                        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = colors.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = connectionState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (showSwitchNode) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = onSwitchNextNode,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("switch_next_node_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (connectionState is VpnConnectionState.Error && account == null) {
                                    R.string.action_retry_registration
                                } else {
                                    R.string.action_switch_node
                                }
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary
                        )
                    }
                }
            }

            // Bottom section: Grouped Summary Card + Compact Mode Row + Banner Ad
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GoraCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Row 1: Exit IP & Country
                        val trace = stats.trace
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onRefreshTrace)
                                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                                .testTag("exit_ip_card"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GoraIconTile(
                                icon = Icons.Rounded.Public,
                                tint = if (trace?.warpStatus == "on" || trace?.warpStatus == "plus") {
                                    goraColors.connected
                                } else colors.onSurfaceVariant,
                                containerColor = colors.surfaceVariant
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.exit_ip_title),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                                Text(
                                    text = if (trace != null && trace.ip.isNotBlank()) {
                                        buildString {
                                            append(FormatUtils.countryCodeToFlag(trace.countryCode))
                                            append(" ")
                                            append(trace.ip)
                                            if (trace.colo.isNotBlank()) append(" · ${trace.colo}")
                                        }
                                    } else stringResource(R.string.exit_ip_unknown),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = if (trace?.ip?.isNotBlank() == true) JetBrainsMonoFontFamily else null,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = onRefreshTrace,
                                modifier = Modifier.testTag("refresh_trace_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.action_refresh_trace),
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        HorizontalDivider(
                            color = goraColors.cardBorder,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        // Row 2: Active Endpoint + Ping dot
                        val endpointDisplay = when {
                            stats.activeEndpoint.isNotBlank() && isConnected -> stats.activeEndpoint
                            settings.selectedEndpoint == AppSettings.AUTO_ENDPOINT ->
                                stringResource(R.string.endpoint_auto_best)
                            else -> settings.selectedEndpoint
                        }
                        val latencyColor = when (stats.latencyMs) {
                            null -> colors.onSurfaceVariant
                            in 0..80 -> goraColors.connected
                            in 81..160 -> goraColors.warning
                            else -> colors.error
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenServers)
                                .padding(horizontal = 16.dp, vertical = 13.dp)
                                .testTag("home_endpoint_chip"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GoraIconTile(
                                icon = Icons.Rounded.Router,
                                tint = colors.primary,
                                containerColor = colors.surfaceVariant
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.active_endpoint_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                                Text(
                                    text = endpointDisplay,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            stats.latencyMs?.let { ms ->
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(latencyColor)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$ms ms",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = latencyColor
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        HorizontalDivider(
                            color = goraColors.cardBorder,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        // Row 3: Live Throughput & DNS
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenRules)
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GoraIconTile(
                                icon = Icons.Rounded.Dns,
                                tint = colors.tertiary,
                                containerColor = colors.tertiaryContainer
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = settings.dnsMode.primaryIpv4,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = colors.onSurface
                                )
                                Text(
                                    text = if (settings.socksProxyEnabled || settings.httpProxyEnabled) {
                                        "Proxy ${if (settings.socksProxyEnabled) ":${settings.socksProxyPort}" else ""}${if (settings.socksProxyEnabled && settings.httpProxyEnabled) " · " else ""}${if (settings.httpProxyEnabled) ":${settings.httpProxyPort}" else ""}"
                                    } else {
                                        stringResource(R.string.dns_badge_label)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MiniRateBadge(
                                    icon = Icons.Rounded.ArrowDownward,
                                    color = goraColors.connected,
                                    value = if (isConnected) FormatUtils.formatRate(stats.rxRateBytesPerSec) else "0 B/s"
                                )
                                MiniRateBadge(
                                    icon = Icons.Rounded.ArrowUpward,
                                    color = goraColors.uplinkSeries,
                                    value = if (isConnected) FormatUtils.formatRate(stats.txRateBytesPerSec) else "0 B/s"
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Compact minimalist mode toggle strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MinimalModeChip(
                        label = stringResource(R.string.mode_tun),
                        icon = Icons.Rounded.VpnKey,
                        active = settings.tunEnabled,
                        onClick = onToggleTun,
                        modifier = Modifier.weight(1f)
                    )
                    MinimalModeChip(
                        label = stringResource(R.string.mode_socks),
                        icon = Icons.Rounded.Lan,
                        active = settings.socksProxyEnabled,
                        onClick = onToggleSocks,
                        modifier = Modifier.weight(1f)
                    )
                    MinimalModeChip(
                        label = stringResource(R.string.mode_http),
                        icon = Icons.Rounded.Http,
                        active = settings.httpProxyEnabled,
                        onClick = onToggleHttp,
                        modifier = Modifier.weight(1f)
                    )
                    MinimalModeChip(
                        label = stringResource(R.string.mode_adblock),
                        icon = Icons.Rounded.Block,
                        active = settings.adBlockEnabled,
                        onClick = onToggleAdBlock,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (settings.socksProxyEnabled || settings.httpProxyEnabled) {
                    val proxyAddr = if (settings.socksProxyEnabled) {
                        "127.0.0.1:${settings.socksProxyPort}"
                    } else {
                        "127.0.0.1:${settings.httpProxyPort}"
                    }
                    Text(
                        text = "$proxyAddr · tap to copy",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp
                        ),
                        color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onCopyText("Gora Proxy", proxyAddr) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Consent-gated collapsible banner ad (FR-MON-01 — Home allowed slot)
                AdBannerSlot(
                    canRequestAds = canRequestAds,
                    isProActive = isProActive,
                    suppressForError = connectionState is VpnConnectionState.Error
                )
            }
        }
    }
}

@Composable
private fun MinimalTopHeader(
    networkType: ActiveNetworkType,
    isPro: Boolean,
    isWarpPlus: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.app_name).lowercase(),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                ),
                color = colors.onBackground
            )
            if (isPro || isWarpPlus) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = colors.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = if (isPro) "PRO" else "WARP+",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        val (netIcon, netLabel) = when (networkType) {
            ActiveNetworkType.WIFI -> Icons.Rounded.Wifi to stringResource(R.string.network_wifi)
            ActiveNetworkType.MOBILE -> Icons.Rounded.SignalCellularAlt to stringResource(R.string.network_mobile)
            ActiveNetworkType.OTHER -> Icons.Rounded.CellTower to stringResource(R.string.network_other)
            ActiveNetworkType.NONE -> Icons.Rounded.WifiOff to stringResource(R.string.network_none)
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = colors.surfaceContainerHigh
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = netIcon,
                    contentDescription = netLabel,
                    tint = if (networkType == ActiveNetworkType.NONE) colors.error else goraColors.connected,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = netLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurface
                )
            }
        }
    }
}

@Composable
private fun CircularPowerButton(
    isConnected: Boolean,
    isActive: Boolean,
    isBusy: Boolean,
    isError: Boolean,
    buttonSize: androidx.compose.ui.unit.Dp,
    containerSize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    val accentColor by animateColorAsState(
        targetValue = when {
            isConnected -> goraColors.connected
            isBusy -> goraColors.warning
            isError -> colors.error
            else -> colors.onSurfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(280),
        label = "powerAccent"
    )

    val ringFill by animateColorAsState(
        targetValue = when {
            isConnected -> goraColors.connected.copy(alpha = 0.14f)
            isBusy -> goraColors.warning.copy(alpha = 0.12f)
            isError -> colors.error.copy(alpha = 0.10f)
            else -> colors.surface
        },
        animationSpec = tween(280),
        label = "powerFill"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(containerSize)
    ) {
        // Compose infinite halos ONLY when active or connecting (zero idle GPU/CPU overhead).
        // Two rings at different speeds give the button a living, breathing glow.
        if (isConnected || isBusy) {
            ActiveHaloRing(
                color = accentColor,
                size = buttonSize + 34.dp,
                fast = isBusy
            )
            ActiveHaloRing(
                color = accentColor,
                size = buttonSize + 18.dp,
                fast = isBusy
            )
        }

        Surface(
            modifier = Modifier
                .size(buttonSize)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .testTag("vpn_power_button"),
            shape = CircleShape,
            color = ringFill,
            border = BorderStroke(
                width = if (isConnected || isBusy) 2.dp else 1.25.dp,
                color = if (isConnected || isBusy || isError) accentColor.copy(alpha = 0.85f) else goraColors.cardBorder
            ),
            shadowElevation = if (isConnected || isBusy) 12.dp else 4.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = when {
                        isBusy -> "busy"
                        isConnected -> "connected"
                        isError -> "error"
                        else -> "idle"
                    },
                    label = "powerIcon",
                    transitionSpec = {
                        fadeIn(animationSpec = tween(220)) togetherWith
                            fadeOut(animationSpec = tween(180))
                    }
                ) { state ->
                    when (state) {
                        "busy" -> CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(52.dp),
                            color = accentColor
                        )
                        "connected" -> Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.tap_to_disconnect),
                            tint = goraColors.connected,
                            modifier = Modifier.size(56.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = stringResource(
                                if (isActive) R.string.tap_to_disconnect else R.string.tap_to_connect
                            ),
                            tint = if (state == "error") colors.error else colors.onSurface,
                            modifier = Modifier.size(50.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveHaloRing(
    color: Color,
    size: androidx.compose.ui.unit.Dp,
    fast: Boolean
) {
    val infiniteTransition = rememberInfiniteTransition(label = "activeHalo")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (fast) 850 else 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloScale"
    )
    Box(
        modifier = Modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(color.copy(alpha = if (fast) 0.11f else 0.08f))
    )
}

@Composable
private fun MiniRateBadge(
    icon: ImageVector,
    color: Color,
    value: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun MinimalModeChip(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    val chipColor by animateColorAsState(
        targetValue = if (active) colors.primary else colors.surfaceContainerHigh,
        animationSpec = tween(250),
        label = "modeChipFill"
    )
    val contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant

    Surface(
        modifier = modifier
            .height(56.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = chipColor,
        shadowElevation = if (active) 4.dp else 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
