package com.gora.vpn.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.data.model.VpnStats
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.ui.util.FormatUtils

/**
 * Network Quality screen (FR-DIA-02):
 * Displays latency, availability, throughput counters, and in-memory 60-second trends.
 * Never persists telemetry or starts extra active probes from the UI.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkQualityScreen(
    connectionState: VpnConnectionState,
    stats: VpnStats,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    val isConnected = connectionState is VpnConnectionState.Connected

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("Network Quality") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("quality_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricBox(
                    label = "Availability",
                    value = when {
                        !isConnected -> "Disconnected"
                        stats.connectivityCheck == ConnectivityCheckStatus.VERIFIED -> "Verified"
                        stats.connectivityCheck == ConnectivityCheckStatus.CHECKING -> "Checking"
                        else -> "Degraded"
                    },
                    modifier = Modifier.weight(1f)
                )
                MetricBox(
                    label = "Endpoint RTT",
                    value = stats.latencyMs?.let { "$it ms" } ?: "—",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricBox(
                    label = "Downlink",
                    value = if (isConnected) "${FormatUtils.formatBytes(stats.rxRateBytesPerSec)}/s" else "—",
                    modifier = Modifier.weight(1f)
                )
                MetricBox(
                    label = "Uplink",
                    value = if (isConnected) "${FormatUtils.formatBytes(stats.txRateBytesPerSec)}/s" else "—",
                    modifier = Modifier.weight(1f)
                )
            }

            // In-memory trend chart (download & upload)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, goraColors.cardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Live Session Trend (in-memory only)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (stats.history.isEmpty()) "No samples yet — connect to observe traffic" else "${stats.history.size} samples captured",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    val rxColor = goraColors.connected
                    val txColor = goraColors.warning
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                    ) {
                        val samples = stats.history
                        if (samples.size < 2) {
                            drawLine(
                                color = rxColor.copy(alpha = 0.25f),
                                start = Offset(0f, size.height / 2),
                                end = Offset(size.width, size.height / 2),
                                strokeWidth = 2f
                            )
                            return@Canvas
                        }
                        val maxVal = samples.maxOf { maxOf(it.rxBytesPerSec, it.txBytesPerSec) }.coerceAtLeast(1024L).toFloat()
                        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
                        val rxPath = Path()
                        val txPath = Path()
                        samples.forEachIndexed { idx, s ->
                            val x = idx * stepX
                            val ry = size.height - (s.rxBytesPerSec / maxVal) * size.height * 0.9f
                            val ty = size.height - (s.txBytesPerSec / maxVal) * size.height * 0.9f
                            if (idx == 0) {
                                rxPath.moveTo(x, ry); txPath.moveTo(x, ty)
                            } else {
                                rxPath.lineTo(x, ry); txPath.lineTo(x, ty)
                            }
                        }
                        drawPath(rxPath, color = rxColor, style = Stroke(width = 3.5f))
                        drawPath(txPath, color = txColor, style = Stroke(width = 2.5f))
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceVariant.copy(alpha = 0.35f)
            ) {
                Text(
                    text = "Packet loss and PMTU counters are unavailable in WireGuard/libbox mode by design. Quality history stays in memory only and is cleared when the app closes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalGoraColors.current.cardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
