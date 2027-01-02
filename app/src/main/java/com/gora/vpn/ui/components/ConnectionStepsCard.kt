package com.gora.vpn.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.VpnConnectionState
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
 * Failover re-runs executeConnect(), which logs "WARP account ready"
 * again, so the derivation is scoped to the entries after the last
 * session-start line and restarts cleanly on every new attempt.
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
    val sessionStart = entries.indexOfLast { entry ->
        entry.message.startsWith("WARP account ready") ||
            entry.message == "Registering anonymous WARP device…"
    }.let { if (it < 0) 0 else it }
    val session = entries.drop(sessionStart)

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
 * Muse-style progress card: one quiet card, five short rows, a small
 * status dot per step. Same surface, hairline border, teal accent and
 * typography as the rest of Home — no new palette, no extra clutter.
 * Shown while connecting; kept on error so the user sees where it
 * stopped; hidden once connected or idle (the status label covers
 * those cases).
 */
@Composable
fun ConnectionStepsCard(
    steps: List<ConnectionStep>,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("connection_steps_card"),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, goraColors.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            steps.forEachIndexed { index, step ->
                ConnectionStepRow(
                    label = stringResource(step.labelRes),
                    status = step.status,
                    isLast = index == steps.lastIndex
                )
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

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        when (status) {
                            ConnectionStepStatus.DONE -> goraColors.connected
                            ConnectionStepStatus.FAILED -> colors.error
                            else -> colors.surface
                        }
                    )
                    .border(
                        width = 1.dp,
                        color = when (status) {
                            ConnectionStepStatus.DONE -> goraColors.connected
                            ConnectionStepStatus.FAILED -> colors.error
                            ConnectionStepStatus.ACTIVE -> colors.primary
                            ConnectionStepStatus.PENDING -> goraColors.cardBorder
                        },
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                when (status) {
                    ConnectionStepStatus.DONE -> Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                    ConnectionStepStatus.FAILED -> Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = colors.onError,
                        modifier = Modifier.size(12.dp)
                    )
                    ConnectionStepStatus.ACTIVE -> CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = colors.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    ConnectionStepStatus.PENDING -> {}
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(10.dp)
                        .background(goraColors.cardBorder)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = when (status) {
                    ConnectionStepStatus.ACTIVE,
                    ConnectionStepStatus.FAILED -> FontWeight.SemiBold
                    else -> FontWeight.Normal
                }
            ),
            color = when (status) {
                ConnectionStepStatus.DONE -> colors.onSurface
                ConnectionStepStatus.ACTIVE -> colors.onSurface
                ConnectionStepStatus.FAILED -> colors.error
                ConnectionStepStatus.PENDING -> colors.onSurfaceVariant.copy(alpha = 0.55f)
            },
            maxLines = 1
        )
    }
}
