package com.gora.vpn.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.gora.vpn.monetization.AppConfig
import com.gora.vpn.ui.components.GoraCard
import com.gora.vpn.ui.components.GoraScreenEnter
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.ui.components.GoraTopBar

/**
 * About Gora screen (FR-UI-05, FR-MON-10, FR-AND-10):
 * Unofficial notice, trademark attribution, Cloudflare & Google privacy links,
 * bundled OSS license registry, and Clear all data confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onClearAllData: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    var showClearConfirm by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            GoraTopBar(
                title = "About Gora",
                onBack = onBack,
                backTestTag = "about_back_button"
            )
        }
    ) { padding ->
        GoraScreenEnter {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp)
                    .widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                GoraCard {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.gora.vpn.ui.components.GoraIconTile(
                                icon = Icons.Outlined.Shield,
                                tint = colors.primary,
                                size = 44.dp,
                                iconSize = 22.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Gora", style = MaterialTheme.typography.headlineMedium)
                                Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Text(
                            text = "Unofficial Android client compatible with Cloudflare WARP. Not affiliated with, sponsored by, or endorsed by Cloudflare, Inc. Cloudflare, WARP, and Cloudflare One are trademarks of Cloudflare, Inc.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }

                // Privacy & Ads Disclosure (FR-MON-10)
                GoraCard {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Privacy & Advertising Disclosure", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "The free tier uses Google Mobile Ads (AdMob) banner ads gated by Google User Messaging Platform (UMP) consent. Tunnel traffic, credentials, profiles, endpoints, diagnostics, and license codes are NEVER sent to the ad SDK. No separate behavioral analytics SDK is included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        listOf(
                            "Cloudflare Terms" to AppConfig.CLOUDFLARE_TERMS_URL,
                            "Cloudflare WARP Privacy" to AppConfig.CLOUDFLARE_PRIVACY_URL,
                            "Google Privacy Policy" to AppConfig.GOOGLE_PRIVACY_URL,
                            "Source Repository" to AppConfig.SOURCE_REPO_URL
                        ).forEach { (label, url) ->
                            OutlinedButton(
                                onClick = { onOpenUrl(url) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().height(52.dp)
                            ) {
                                Text(label, modifier = Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Open-source Licenses Registry
                GoraCard {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Bundled Open-Source Notices", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        listOf(
                            "sing-box / libbox — GPL-3.0 / custom",
                            "WireGuard Android Tunnel — Apache-2.0",
                            "BouncyCastle (Ed25519) — MIT",
                            "OkHttp / Retrofit / Moshi — Apache-2.0",
                            "AndroidX Compose / Material 3 / DataStore / Browser — Apache-2.0",
                            "Google Mobile Ads SDK & UMP — Google Terms"
                        ).forEach {
                            Text("• $it", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }

                // Clear all data (FR-AND-10)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = colors.errorContainer.copy(alpha = 0.35f)
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Clear All Data", style = MaterialTheme.typography.titleMedium, color = colors.error)
                        Text(
                            text = "Erases Keystore-sealed credentials, profiles, scenes, settings, Gora Pro local entitlement (re-activate offline anytime with your code), logs, and returns to Onboarding.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Button(
                            onClick = { showClearConfirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.error),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("clear_all_data_button")
                        ) {
                            Icon(Icons.Outlined.DeleteForever, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Clear All Data")
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Erase Everything?") },
            text = { Text("This cannot be undone. Keep your WARP+ or Gora Pro code if you plan to re-activate.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error),
                    onClick = {
                        showClearConfirm = false
                        onClearAllData()
                    }
                ) { Text("Erase All") }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") } }
        )
    }
}
