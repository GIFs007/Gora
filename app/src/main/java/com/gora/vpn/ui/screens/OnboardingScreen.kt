package com.gora.vpn.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gora.vpn.monetization.AppConfig
import com.gora.vpn.ui.components.GoraCard
import com.gora.vpn.ui.components.GoraIconTile
import com.gora.vpn.ui.components.GoraScreenEnter
import com.gora.vpn.ui.theme.LocalGoraColors

/**
 * 4-step first-run onboarding wizard (FR-ONB-01..07).
 *
 * Steps: Welcome -> System permissions (optional POST_NOTIFICATIONS only; NEVER VPN consent)
 *        -> Terms (browser links + acknowledgement) -> Account setup (Register / Import config.json).
 * Zero ads are rendered anywhere in onboarding (FR-MON-01/03).
 */
@Composable
fun OnboardingScreen(
    onOpenUrl: (String) -> Unit,
    onPickConfigJson: () -> Unit,
    importedFileName: String?,
    onCompleteWithRegistration: (licenseKey: String?) -> Unit,
    onCompleteSkipForNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    val context = LocalContext.current

    var step by remember { mutableIntStateOf(0) }
    var termsAccepted by remember { mutableStateOf(false) }
    var licenseInput by remember { mutableStateOf("") }
    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> notificationsGranted = granted }

    val nextLabel = when (step) {
        0 -> "Next: Permissions"
        1 -> "Next: Terms & Privacy"
        2 -> "Next: Account Setup"
        else -> "Finish & Open Cockpit"
    }

    GoraScreenEnter {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = colors.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Progress header
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Step ${step + 1} of 4",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.primary
                        )
                        Text(
                            text = nextLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (step + 1) / 4f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                // Step content
                AnimatedContent(
                    targetState = step,
                    label = "onboardingStep",
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 24.dp)
                ) { current ->
                    when (current) {
                        0 -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            GoraIconTile(
                                icon = Icons.Outlined.Shield,
                                tint = colors.primary,
                                size = 64.dp,
                                iconSize = 32.dp
                            )
                            Text(
                                text = "Welcome to Gora",
                                style = MaterialTheme.typography.headlineLarge,
                                color = colors.onBackground
                            )
                            Text(
                                text = "Gora is an unofficial Android client compatible with Cloudflare WARP, built with real TUN VPN, local SOCKS5/HTTP proxies, encrypted DNS, and custom routing rules.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.onSurfaceVariant
                            )
                            GoraCard {
                                Text(
                                    text = "Unofficial client notice: Gora is not affiliated with, sponsored by, or endorsed by Cloudflare, Inc. Cloudflare, WARP, and Cloudflare One are trademarks of Cloudflare, Inc.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }

                        1 -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            GoraIconTile(
                                icon = Icons.Outlined.NotificationsActive,
                                tint = colors.primary,
                                size = 56.dp,
                                iconSize = 28.dp
                            )
                            Text(
                                text = "System Permissions",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.onBackground
                            )
                            Text(
                                text = "Gora optionally requests notification access solely to display the persistent tunnel status notification while connected. No marketing or alert notifications are ever sent. Android VPN permission is requested only when you tap Connect.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                if (notificationsGranted) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.CheckCircle, null, tint = goraColors.connected)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Notifications enabled", color = goraColors.connected)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("onboarding_notif_button")
                                    ) {
                                        Text("Allow notifications (optional)")
                                    }
                                }
                            } else {
                                Text(
                                    text = "No runtime permission is required on your Android version.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = goraColors.connected
                                )
                            }
                        }

                        2 -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            GoraIconTile(
                                icon = Icons.Outlined.Policy,
                                tint = colors.primary,
                                size = 56.dp,
                                iconSize = 28.dp
                            )
                            Text(
                                text = "Terms & Privacy",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.onBackground
                            )
                            Text(
                                text = "Use of Cloudflare WARP services is governed by Cloudflare's terms and privacy policies. Credentials stay sealed on this device via Android Keystore.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                            listOf(
                                "Cloudflare Application Terms" to AppConfig.CLOUDFLARE_TERMS_URL,
                                "WARP Privacy Policy" to AppConfig.CLOUDFLARE_PRIVACY_URL,
                                "Zero Trust Privacy Policy" to AppConfig.CLOUDFLARE_ZT_PRIVACY_URL
                            ).forEach { (label, url) ->
                                OutlinedButton(
                                    onClick = { onOpenUrl(url) },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(label, modifier = Modifier.weight(1f))
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp)
                            ) {
                                Checkbox(
                                    checked = termsAccepted,
                                    onCheckedChange = { termsAccepted = it },
                                    modifier = Modifier.testTag("onboarding_terms_checkbox")
                                )
                                Text(
                                    text = "I understand Gora is an unofficial client and accept Cloudflare's terms.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface
                                )
                            }
                        }

                        else -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            GoraIconTile(
                                icon = Icons.Outlined.AccountBalanceWallet,
                                tint = colors.primary,
                                size = 56.dp,
                                iconSize = 28.dp
                            )
                            Text(
                                text = "Account Setup",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.onBackground
                            )
                            Text(
                                text = "Register an anonymous free Cloudflare WARP account (optionally with a WARP+ key), or import an existing config.json file.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = licenseInput,
                                onValueChange = { licenseInput = it },
                                label = { Text("WARP+ License Key (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = onPickConfigJson,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("onboarding_import_config_button")
                            ) {
                                Icon(Icons.Outlined.UploadFile, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(importedFileName?.let { "Selected: $it" } ?: "Import config.json")
                            }
                            TextButton(
                                onClick = onCompleteSkipForNow,
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("Set up later (register on connect)")
                            }
                        }
                    }
                }

                // Bottom action bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step-- },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.height(56.dp)
                        ) { Text("Back") }
                    }
                    Button(
                        onClick = {
                            when {
                                step < 3 -> step++
                                else -> onCompleteWithRegistration(licenseInput.trim().ifBlank { null })
                            }
                        },
                        enabled = step != 2 || termsAccepted,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .testTag("onboarding_continue_button")
                    ) {
                        Text(
                            text = if (step == 3) "Start using Gora" else "Continue",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
