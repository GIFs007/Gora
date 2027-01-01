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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gora.vpn.monetization.AppConfig
import com.gora.vpn.monetization.Ed25519LicenseVerifier
import com.gora.vpn.monetization.EntitlementState
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import java.text.DateFormat
import java.util.Date

/**
 * Gora Pro ("Remove ads") paywall screen (FR-MON-05, FR-MON-06, FR-MON-08, SEC-14/15).
 *
 * - NO Google Play Billing: opens configured external checkout URL in a Custom Tab.
 * - Offline Ed25519 license code activation ("I have a code").
 * - No ads on this screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallScreen(
    entitlement: EntitlementState,
    errorCode: Ed25519LicenseVerifier.ErrorCode?,
    onBack: () -> Unit,
    onOpenCheckout: () -> Unit,
    onActivateCode: (String) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    var showCodeInput by remember { mutableStateOf(false) }
    var codeText by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("Gora Pro — Remove ads") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("paywall_back_button")) {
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (entitlement.removeAds) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = goraColors.connectedContainer,
                    border = BorderStroke(1.dp, goraColors.connected.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = goraColors.connected,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Gora Pro — ads removed",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.onSurface
                            )
                        }
                        Text(
                            text = "Thank you for supporting Gora. All banner ads are permanently disabled on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                        if (entitlement.codeFingerprint.isNotBlank()) {
                            Text(
                                text = "Fingerprint: ${entitlement.codeFingerprint.take(8).uppercase()}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = colors.primary
                            )
                        }
                        if (entitlement.activatedAtMs > 0L) {
                            val formatted = remember(entitlement.activatedAtMs) {
                                DateFormat.getDateInstance(DateFormat.MEDIUM)
                                    .format(Date(entitlement.activatedAtMs))
                            }
                            Text(
                                text = "Activated: $formatted",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = AppConfig.priceLabel,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = colors.primary
                            )
                        }
                        Text(
                            text = "One-time purchase — removes all ads forever.",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface
                        )
                        Text(
                            text = "Every VPN, TUN, proxy, routing, DNS, diagnostics, and scene feature in Gora is already free for everyone. Purchasing Gora Pro removes all banner ads permanently via an offline-verified license code.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                        if (!entitlement.revocationReason.isNullOrBlank()) {
                            Text(
                                text = "Previous license inactive: ${entitlement.revocationReason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.error
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onOpenCheckout,
                            enabled = AppConfig.isCheckoutConfigured,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("continue_checkout_button")
                        ) {
                            Text("Continue to checkout (${AppConfig.storeName})")
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (!AppConfig.isCheckoutConfigured) {
                            Text(
                                text = "Test build: checkout URL is not configured yet. Configure GORA_CHECKOUT_URL and GORA_LICENSE_PUBLIC_KEY in release build properties.",
                                style = MaterialTheme.typography.labelSmall,
                                color = goraColors.warning
                            )
                        }
                        OutlinedButton(
                            onClick = { showCodeInput = !showCodeInput },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("toggle_license_code_button")
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("I have a license code")
                        }
                    }
                }

                if (showCodeInput) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, goraColors.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Activate Gora Pro",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Paste your GORA1 license code. Verification runs completely offline against Gora's pinned Ed25519 key.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = codeText,
                                onValueChange = {
                                    codeText = it
                                    if (errorCode != null) onClearError()
                                },
                                label = { Text("License code (GORA1.…)") },
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                minLines = 3,
                                maxLines = 6,
                                isError = errorCode != null,
                                supportingText = if (errorCode != null) {
                                    { Text(localizedLicenseError(errorCode)) }
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gora_license_code_input")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { showCodeInput = false }) { Text("Cancel") }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = { onActivateCode(codeText) },
                                    enabled = codeText.isNotBlank(),
                                    modifier = Modifier.testTag("activate_license_code_button")
                                ) {
                                    Text("Activate")
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceVariant.copy(alpha = 0.4f)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Your license code is never logged, backed up, or sent to any ad SDK. Clear all data resets local activation — keep your code to re-activate offline anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun localizedLicenseError(code: Ed25519LicenseVerifier.ErrorCode): String = when (code) {
    Ed25519LicenseVerifier.ErrorCode.MALFORMED -> "Malformed license code. Check that you copied the full GORA1 token."
    Ed25519LicenseVerifier.ErrorCode.BAD_SIGNATURE -> "Invalid signature. This code was not signed by the pinned Gora key."
    Ed25519LicenseVerifier.ErrorCode.WRONG_PRODUCT -> "This code is not for Gora Pro (remove_ads)."
    Ed25519LicenseVerifier.ErrorCode.UNSUPPORTED_VERSION -> "Unsupported license code version. Update Gora and try again."
    Ed25519LicenseVerifier.ErrorCode.EXPIRED -> "This license code has expired."
    Ed25519LicenseVerifier.ErrorCode.TOO_LARGE -> "License code exceeds maximum allowed length."
    Ed25519LicenseVerifier.ErrorCode.KEY_UNCONFIGURED -> "License verification public key is not configured in this build."
}
