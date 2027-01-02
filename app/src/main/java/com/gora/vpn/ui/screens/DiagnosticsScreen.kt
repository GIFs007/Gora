package com.gora.vpn.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.VpnStats
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.components.GoraCard
import com.gora.vpn.ui.components.GoraScreenEnter
import com.gora.vpn.ui.components.GoraTopBar
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.vpn.DiagnosticLogEntry

/**
 * Full-screen diagnostics log (replaces the old DiagnosticsSheet).
 * Shows a state summary header plus the in-memory log, newest first,
 * with Copy / Share / Clear. The log is redacted by construction: no
 * keys, tokens, full account IDs, or IPs are ever logged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    logs: List<DiagnosticLogEntry>,
    settings: AppSettings,
    stats: VpnStats,
    account: WarpAccount?,
    masqueIdentityCached: Boolean,
    onBack: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            GoraTopBar(
                title = stringResource(R.string.diagnostics_title),
                onBack = onBack,
                backTestTag = "diagnostics_back_button"
            )
        }
    ) { padding ->
        GoraScreenEnter {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            // State summary header
            item {
                GoraCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        SummaryRow(
                            label = "App version",
                            value = BuildConfig.VERSION_NAME
                        )
                        SummaryRow(
                            label = "Tunnel engine",
                            value = settings.tunnelEngine.label
                        )
                        SummaryRow(
                            label = "Endpoint",
                            value = stats.activeEndpoint.ifBlank { "—" }
                        )
                        SummaryRow(
                            label = "WARP account",
                            value = if (account == null) "Not registered"
                            else "Registered (device ${account.deviceId.take(8)}…)"
                        )
                        SummaryRow(
                            label = "MASQUE identity",
                            value = if (masqueIdentityCached) "Cached" else "Not cached"
                        )
                        SummaryRow(
                            label = "Core",
                            value = stats.coreVersion.ifBlank { "—" }.let { "sing-box $it" }
                        )
                        SummaryRow(
                            label = "Log entries",
                            value = "${logs.size}",
                            last = true
                        )
                    }
                }
            }

            // Copy / Share / Clear
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onCopy,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.testTag("diagnostics_copy_button")
                    ) {
                        Text(stringResource(R.string.diagnostics_copy))
                    }
                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("diagnostics_share_button")
                    ) {
                        Text(stringResource(R.string.diagnostics_share))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("diagnostics_clear_button")
                    ) {
                        Text(stringResource(R.string.diagnostics_clear))
                    }
                }
            }

            // Log lines, newest first (monospace, as in the old sheet).
            // Lazy items, so a full 500-entry log stays cheap to scroll.
            if (logs.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.diagnostics_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            } else {
                items(logs.asReversed()) { entry ->
                    Text(
                        text = entry.formatLine(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp
                        ),
                        color = colors.onSurface,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, last: Boolean = false) {
    // Long values (e.g. "Registered (device acfdbd25…)") must never
    // collide with the label: the label takes its own space, the value
    // gets the rest, wraps to two lines and ellipsizes.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 12.dp, top = 2.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
    if (!last) {
        androidx.compose.material3.HorizontalDivider(
            color = LocalGoraColors.current.cardBorder.copy(alpha = 0.7f)
        )
    }
}
