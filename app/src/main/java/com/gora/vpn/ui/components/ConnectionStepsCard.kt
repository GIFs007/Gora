package com.gora.vpn.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.vpn.DiagnosticLogEntry

/** Where one connection step stands. */
enum class ConnectionStepStatus {
    DONE,
    ACTIVE,
    PENDING,
    FAILED
}

/** One row of the connection progress card. */
data class ConnectionStep(
    val labelRes: Int,
    val status: ConnectionStepStatus
)

/**
 * Log entries of the current connect attempt only. Failover re-runs
 * executeConnect(), which logs "WARP account ready" again, so the
 * derivation is scoped to the entries after the last session-start
 * line and restarts cleanly on every new attempt.
 */
private fun currentSessionEntries(entries: List<DiagnosticLogEntry>): List<DiagnosticLogEntry> {
    val sessionStart = entries.indexOfLast { entry ->
        entry.message.startsWith("WARP account ready") ||
            entry.message == "Registering anonymous WARP device…"
    }.let { if (it < 0) 0 else it }
    return entries.drop(sessionStart)
}

/**
 * Derives the five connection steps — Registering, Finding fastest
 * endpoint, Connecting, Verifying, Connected — from state the app
 * already has: [VpnConnectionState], the in-memory diagnostics log
 * ([DiagnosticLogEntry]s from VpnStateHub), and the connectivity
 * check. No new engine plumbing: the service already logs every
 * milestone the steps need.
 *
 * Mapping (see GoraVpnService.executeConnect / verifyConnectivityThroughTunnel):
 * - Registering — the Registering state; done once "WARP account
 *   ready" is logged. Skipped entirely when a saved account is
 *   reused, so then the step is already done.
 * - Finding fastest endpoint — the Scanning state, or the
 *   "Endpoint: DNS-resolved …" / "Endpoint: manual override …" /
 *   "Tunnel engine: …" log, i.e. an endpoint has been picked.
 * - Connecting — Connecting/Reconnecting once an endpoint is picked;
 *   done once the TUN is up ("TUN established" for WireGuard,
 *   "MASQUE start:" for MASQUE, whose TUN is built before that line).
 * - Verifying — the tunnel is up and traffic is being probed; done on
 *   "Verified …" or a VERIFIED connectivity check. Every post-tunnel
 *   failure lands here: if the tunnel started but never carried
 *   traffic, the verify step is what failed.
 * - Connected — the Connected state only.
 *
 * On Error, the failed step is the first step that never completed.
 *
 * Known limit: if an Error is set without the service logging
 * anything for that attempt (e.g. VPN permission denied before the
 * service starts), the previous attempt’s log lines are still in the
 * buffer and the failed step may point at the old attempt. The error
 * message under the card still states the real reason.
 */
fun deriveConnectionSteps(
    state: VpnConnectionState,
    entries: List<DiagnosticLogEntry>,
    connectivityCheck: ConnectivityCheckStatus
): List<ConnectionStep> {
    // Scope to the current connect attempt (see the doc above).
    val session = currentSessionEntries(entries)

    val registered = session.any {
        it.message.startsWith("WARP account ready") ||
            it.message.startsWith("WARP registration succeeded")
    }
    val endpointPicked = session.any {
        it.message.startsWith("Endpoint:") ||
            it.message.startsWith("Tunnel engine:")
    }
    val tunUp = session.any {
        it.message.startsWith("TUN established") ||
            it.message.startsWith("MASQUE start:")
    }
    val verified = session.any { it.message.startsWith("Verified") } ||
        connectivityCheck == ConnectivityCheckStatus.VERIFIED

    // How many steps completed, in order.
    val reached = when {
        verified -> 4
        tunUp -> 3
        endpointPicked -> 2
        registered -> 1
        else -> 0
    }

    val isError = state is VpnConnectionState.Error
    val isConnected = state is VpnConnectionState.Connected
    // The manual endpoint scan never runs inside a connect, but if the
    // state ever is Scanning the endpoint step is the active one.
    val effectiveReached =
        if (state is VpnConnectionState.Scanning) maxOf(reached, 1) else reached
    // On Error the step the flow stopped on is the first incomplete one.
    // (If verified, the Error cannot be about a step — nothing fails.)
    val failedIndex = if (isError && !verified) effectiveReached else -1

    val labels = listOf(
        R.string.conn_step_registering,
        R.string.conn_step_finding_endpoint,
        R.string.conn_step_connecting,
        R.string.conn_step_verifying,
        R.string.conn_step_connected
    )
    return labels.mapIndexed { index, labelRes ->
        val status = when {
            isConnected -> ConnectionStepStatus.DONE
            index == failedIndex -> ConnectionStepStatus.FAILED
            index < effectiveReached -> ConnectionStepStatus.DONE
            index == effectiveReached -> ConnectionStepStatus.ACTIVE
            else -> ConnectionStepStatus.PENDING
        }
        ConnectionStep(labelRes, status)
    }
}

/**
 * What the expandable analysis box shows, derived only from existing
 * state — the same session log [deriveConnectionSteps] uses, plus the
 * connection state. Nothing here is invented: [doingText],
 * [triedEndpoints] and [failureLines] are verbatim lines the service
 * already logged, and [errorMessage] is the state's own message.
 */
data class ConnectionAnalysis(
    /** The step the connection is on now (ACTIVE, or FAILED on error). */
    val currentStep: ConnectionStep,
    /** What the app is doing at the current step, as logged. */
    val doingText: String?,
    /** The endpoint being connected to, e.g. "162.159.192.1:2408". */
    val endpoint: String?,
    /** The tunnel engine, e.g. "WireGuard" or "MASQUE". */
    val engine: String?,
    /** Endpoints tried this attempt and found unreachable. */
    val triedEndpoints: List<String>,
    /** Verbatim failure lines from the log (MASQUE error, no-traffic …). */
    val failureLines: List<String>,
    /** The connection error message, when the state is Error. */
    val errorMessage: String?
)

/**
 * Derives [ConnectionAnalysis] from the same inputs as
 * [deriveConnectionSteps], plus the engine label from settings and the
 * active endpoint from stats as fallbacks when the log has not
 * recorded them yet for this attempt.
 */
fun deriveConnectionAnalysis(
    state: VpnConnectionState,
    entries: List<DiagnosticLogEntry>,
    steps: List<ConnectionStep>,
    engineLabel: String,
    fallbackEndpoint: String
): ConnectionAnalysis {
    val session = currentSessionEntries(entries)

    val currentStep = steps.firstOrNull {
        it.status == ConnectionStepStatus.ACTIVE || it.status == ConnectionStepStatus.FAILED
    } ?: steps.lastOrNull { it.status == ConnectionStepStatus.DONE }
        ?: steps.firstOrNull()
        ?: ConnectionStep(R.string.conn_step_registering, ConnectionStepStatus.PENDING)
    val currentIndex = steps.indexOf(currentStep)

    // What the app is doing at the current step: the last log line
    // that belongs to that stage, falling back to the newest line.
    val doingText = when (currentIndex) {
        0 -> session.lastOrNull {
            it.message.startsWith("Registering") ||
                it.message.startsWith("WARP registration")
        }?.message
        1 -> session.lastOrNull { it.message.startsWith("Endpoint:") }?.message
        2 -> session.lastOrNull { it.message.startsWith("Starting tunnel") }?.message
        3 -> session.lastOrNull {
            it.message.startsWith("Verified") ||
                it.message.startsWith("TUN established") ||
                it.message.startsWith("MASQUE start:")
        }?.message
        4 -> session.lastOrNull { it.message.startsWith("Verified") }?.message
        else -> null
    } ?: session.lastOrNull()?.message

    // Endpoint: from the last "Starting tunnel • <endpoint> • …" line,
    // else from the last "Endpoint: …" line, else the stats fallback.
    val endpoint = session.lastOrNull { it.message.startsWith("Starting tunnel") }
        ?.message
        ?.substringAfter("• ", "")
        ?.substringBefore(" •", "")
        ?.takeIf { it.isNotBlank() }
        ?: session.lastOrNull { it.message.startsWith("Endpoint:") }?.message?.let { line ->
            line.substringAfter("→ ", "").substringBefore(" (", "").ifBlank {
                line.substringAfter("Endpoint: manual override ", "")
            }.takeIf { it.isNotBlank() }
        }
        ?: fallbackEndpoint.takeIf { it.isNotBlank() }

    val engine = session.lastOrNull { it.message.startsWith("Tunnel engine:") }
        ?.message
        ?.substringAfter("Tunnel engine: ")
        ?.takeIf { it.isNotBlank() }
        ?: engineLabel.takeIf { it.isNotBlank() }

    val triedEndpoints = session.mapNotNull { entry ->
        val msg = entry.message
        if (msg.startsWith("Node ") && msg.contains(" unreachable")) {
            msg.substringAfter("Node ").substringBefore(" unreachable")
                .takeIf { it.isNotBlank() }
        } else null
    }.distinct()

    val failureLines = session.filter { entry ->
        entry.message.startsWith("MASQUE start failed") ||
            entry.message.startsWith("No endpoint carried traffic") ||
            entry.message.startsWith("MASQUE auto-failover failed") ||
            entry.message.startsWith("WireGuard endpoints exhausted")
    }.map { it.formatLine() }

    return ConnectionAnalysis(
        currentStep = currentStep,
        doingText = doingText,
        endpoint = endpoint,
        engine = engine,
        triedEndpoints = triedEndpoints,
        failureLines = failureLines,
        errorMessage = (state as? VpnConnectionState.Error)?.message
    )
}

/**
 * Design-update progress card: one tonal card, five roomy rows, a
 * large status dot per step. Dots, connectors and labels all animate
 * (color crossfade, icon swap, connector fill) as the connection
 * moves through the steps — the same 5 steps and behavior as before,
 * restyled to the new language. Shown while connecting; kept on
 * error so the user sees where it stopped; hidden once connected or
 * idle (the status label covers those cases).
 *
 * Tapping the card expands an analysis box below the steps: which
 * step the connection is on and what the app is doing there, the
 * endpoint and engine, and — when it failed — why, in the log's own
 * words. The box has Copy / Share (the same diagnostics log actions),
 * a close button, and a link to the full Engine Diagnostics log.
 * Tap the card again, or the close button, to collapse it.
 */
@Composable
fun ConnectionStepsCard(
    steps: List<ConnectionStep>,
    analysis: ConnectionAnalysis,
    onCopyAnalysis: () -> Unit,
    onShareAnalysis: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    GoraCard(
        modifier = modifier.testTag("connection_steps_card"),
        onClick = { expanded = !expanded }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            // Header: title + expand/collapse chevron.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.conn_analysis_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                AnimatedContent(
                    targetState = expanded,
                    label = "analysisChevron"
                ) { isExpanded ->
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp
                        else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(
                            if (isExpanded) R.string.conn_analysis_collapse
                            else R.string.conn_analysis_expand
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            steps.forEachIndexed { index, step ->
                ConnectionStepRow(
                    label = stringResource(step.labelRes),
                    status = step.status,
                    isLast = index == steps.lastIndex
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(280)) +
                    fadeIn(animationSpec = tween(200)),
                exit = shrinkVertically(animationSpec = tween(220)) +
                    fadeOut(animationSpec = tween(180))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    GoraDivider()
                    Spacer(modifier = Modifier.height(12.dp))
                    ConnectionAnalysisContent(
                        analysis = analysis,
                        onCopy = onCopyAnalysis,
                        onShare = onShareAnalysis,
                        onOpenDiagnostics = onOpenDiagnostics,
                        onClose = { expanded = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionStepRow(
    label: String,
    status: ConnectionStepStatus,
    isLast: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    val dotFill by animateColorAsState(
        targetValue = when (status) {
            ConnectionStepStatus.DONE -> goraColors.connected
            ConnectionStepStatus.FAILED -> colors.error
            ConnectionStepStatus.ACTIVE -> colors.primaryContainer
            ConnectionStepStatus.PENDING -> colors.surfaceContainerHigh
        },
        animationSpec = tween(300),
        label = "stepDotFill"
    )
    val dotBorder by animateColorAsState(
        targetValue = when (status) {
            ConnectionStepStatus.DONE -> goraColors.connected
            ConnectionStepStatus.FAILED -> colors.error
            ConnectionStepStatus.ACTIVE -> colors.primary
            ConnectionStepStatus.PENDING -> goraColors.cardBorder
        },
        animationSpec = tween(300),
        label = "stepDotBorder"
    )
    val connectorColor by animateColorAsState(
        targetValue = if (status == ConnectionStepStatus.DONE) goraColors.connected
        else goraColors.cardBorder,
        animationSpec = tween(300),
        label = "stepConnector"
    )
    val labelColor by animateColorAsState(
        targetValue = when (status) {
            ConnectionStepStatus.DONE -> colors.onSurface
            ConnectionStepStatus.ACTIVE -> colors.onSurface
            ConnectionStepStatus.FAILED -> colors.error
            ConnectionStepStatus.PENDING -> colors.onSurfaceVariant.copy(alpha = 0.55f)
        },
        animationSpec = tween(300),
        label = "stepLabel"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(dotFill)
                    .border(width = 1.5.dp, color = dotBorder, shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = status,
                    label = "stepIcon"
                ) { current ->
                    when (current) {
                        ConnectionStepStatus.DONE -> Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        ConnectionStepStatus.FAILED -> Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = colors.onError,
                            modifier = Modifier.size(15.dp)
                        )
                        ConnectionStepStatus.ACTIVE -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = colors.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        ConnectionStepStatus.PENDING -> {}
                    }
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(12.dp)
                        .background(connectorColor, shape = CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = when (status) {
                    ConnectionStepStatus.ACTIVE,
                    ConnectionStepStatus.FAILED -> FontWeight.SemiBold
                    else -> FontWeight.Normal
                }
            ),
            color = labelColor,
            maxLines = 1,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

/** One label-above-value row inside the analysis box. */
@Composable
private fun AnalysisRow(
    label: String,
    value: String,
    mono: Boolean = false
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.bodySmall.copy(
                    fontFamily = JetBrainsMonoFontFamily
                )
            } else {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            },
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * The expanded analysis box: current step and what the app is doing,
 * endpoint and engine, endpoints tried, and — on failure — why it
 * failed, in the log's own words. Copy / Share reuse the diagnostics
 * log actions; the link opens the full Engine Diagnostics log screen.
 */
@Composable
private fun ConnectionAnalysisContent(
    analysis: ConnectionAnalysis,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("connection_analysis_box")
    ) {
        AnalysisRow(
            label = stringResource(R.string.conn_analysis_now),
            value = stringResource(analysis.currentStep.labelRes)
        )
        analysis.doingText?.let { doing ->
            AnalysisRow(
                label = stringResource(R.string.conn_analysis_doing),
                value = doing,
                mono = true
            )
        }
        analysis.endpoint?.let { endpoint ->
            AnalysisRow(
                label = stringResource(R.string.conn_analysis_endpoint),
                value = endpoint,
                mono = true
            )
        }
        analysis.engine?.let { engine ->
            AnalysisRow(
                label = stringResource(R.string.conn_analysis_engine),
                value = engine
            )
        }

        if (analysis.triedEndpoints.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.conn_analysis_tried),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            analysis.triedEndpoints.forEach { endpoint ->
                Text(
                    text = "• $endpoint — ${stringResource(R.string.conn_analysis_unreachable)}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }

        if (analysis.errorMessage != null || analysis.failureLines.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.conn_analysis_why_failed),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.error
            )
            Spacer(modifier = Modifier.height(4.dp))
            analysis.errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
            analysis.failureLines.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp
                    ),
                    color = colors.onSurface,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onCopy,
                modifier = Modifier.testTag("connection_analysis_copy_button")
            ) {
                Text(stringResource(R.string.diagnostics_copy))
            }
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier.testTag("connection_analysis_share_button")
            ) {
                Text(stringResource(R.string.diagnostics_share))
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("connection_analysis_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.conn_analysis_close),
                    tint = colors.onSurfaceVariant
                )
            }
        }
        TextButton(
            onClick = onOpenDiagnostics,
            modifier = Modifier.testTag("connection_analysis_open_diagnostics_button")
        ) {
            Text(stringResource(R.string.conn_analysis_open_diagnostics))
        }
    }
}
