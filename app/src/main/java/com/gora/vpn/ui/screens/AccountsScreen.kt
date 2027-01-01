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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.ui.util.FormatUtils

/**
 * Accounts subpage: Consumer WARP, WARP+ license, Zero Trust login (experimental),
 * and upstream `usque`-compatible `config.json` import/export (FR-ACC-01..05, Appendix B.2/B.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    account: WarpAccount?,
    onBack: () -> Unit,
    onRotateKeys: () -> Unit,
    onApplyLicense: (String) -> Unit,
    onImportConfigJson: () -> Unit,
    onExportConfigJson: () -> Unit,
    onStartZeroTrustLogin: (teamName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    var showExportWarning by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showZeroTrustDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("Accounts") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("accounts_back_button")) {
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
            // Active Account Summary
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, goraColors.cardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = if (account?.isWarpPlus == true) goraColors.connected else colors.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                account == null -> "Not registered yet"
                                account.isWarpPlus -> "WARP+ Enhanced"
                                else -> "WARP Free (Unlimited)"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface
                        )
                    }
                    if (account != null) {
                        Text(
                            text = "Device ID: ${FormatUtils.maskDeviceId(account.deviceId)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            text = "Tunnel IPv4: ${account.ipv4}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            text = "WARP reserved tag: [${account.reservedBytes().joinToString(", ")}]",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = colors.primary
                        )
                    }
                }
            }

            // Consumer WARP Actions
            OutlinedButton(
                onClick = { showLicenseDialog = true },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.Key, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Apply WARP+ License Key")
            }

            OutlinedButton(
                onClick = onRotateKeys,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Rotate Keys & Re-register")
            }

            // Zero Trust (Experimental)
            OutlinedButton(
                onClick = { showZeroTrustDialog = true },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("zero_trust_login_button")
            ) {
                Icon(Icons.Rounded.Business, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Zero Trust Sign-In (Experimental)")
            }

            // Upstream config.json Import / Export
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, goraColors.cardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("config.json Transfer (usque-compatible)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Import strictly validates JSON size (<= 1 MiB), rejects duplicate keys, and accepts only trusted files. Export writes plaintext credentials — never share the file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onImportConfigJson,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("import_config_json_btn")
                        ) {
                            Icon(Icons.Rounded.UploadFile, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import")
                        }
                        OutlinedButton(
                            onClick = { showExportWarning = true },
                            enabled = account != null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("export_config_json_btn")
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export")
                        }
                    }
                }
            }
        }
    }

    if (showExportWarning) {
        AlertDialog(
            onDismissRequest = { showExportWarning = false },
            title = { Text("Export Plaintext Credentials?") },
            text = {
                Text("The exported config.json contains your private WireGuard/MASQUE key and device access token in plaintext (license keys are omitted). Save it only to a trusted location.")
            },
            confirmButton = {
                Button(onClick = {
                    showExportWarning = false
                    onExportConfigJson()
                }) { Text("Confirm Export") }
            },
            dismissButton = {
                TextButton(onClick = { showExportWarning = false }) { Text("Cancel") }
            }
        )
    }

    if (showLicenseDialog) {
        var key by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("WARP+ License Key") },
            text = {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    placeholder = { Text("XXXXXXXX-XXXXXXXX-XXXXXXXX") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = key.trim().length >= 10,
                    onClick = {
                        showLicenseDialog = false
                        onApplyLicense(key.trim())
                    }
                ) { Text("Activate") }
            },
            dismissButton = { TextButton(onClick = { showLicenseDialog = false }) { Text("Cancel") } }
        )
    }

    if (showZeroTrustDialog) {
        var team by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showZeroTrustDialog = false },
            title = { Text("Zero Trust Sign-In (Experimental)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Enter your Cloudflare Access team name. Gora opens https://<team>.cloudflareaccess.com/warp in your browser and listens for the callback deep link.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = team,
                        onValueChange = { team = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' } },
                        label = { Text("Team name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = team.isNotBlank(),
                    onClick = {
                        showZeroTrustDialog = false
                        onStartZeroTrustLogin(team.trim())
                    }
                ) { Text("Open Browser Login") }
            },
            dismissButton = { TextButton(onClick = { showZeroTrustDialog = false }) { Text("Cancel") } }
        )
    }
}
