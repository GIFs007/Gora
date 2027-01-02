package com.gora.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.WifiProtectedSetup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.gora.vpn.data.model.AppLanguage
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.AppThemeMode
import com.gora.vpn.data.model.DnsMode
import com.gora.vpn.data.model.InstalledAppInfo
import com.gora.vpn.data.model.SplitTunnelMode
import com.gora.vpn.data.model.TunnelEngine
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.monetization.EntitlementState
import com.gora.vpn.ui.components.DiagnosticsSheet
import com.gora.vpn.ui.components.SplitTunnelSheet
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.ui.util.FormatUtils

@Composable
fun SettingsScreen(
    settings: AppSettings,
    account: WarpAccount?,
    entitlement: EntitlementState,
    privacyOptionsRequired: Boolean,
    hideFromRecents: Boolean,
    autoCheckUpdates: Boolean,
    isBatteryExempted: Boolean,
    installedApps: List<InstalledAppInfo>,
    diagnosticLogs: List<String>,
    coreVersion: String,
    onClearLogs: () -> Unit,
    onOpenPaywall: () -> Unit,
    onShowPrivacyOptions: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenNetworkQuality: () -> Unit,
    onOpenAbout: () -> Unit,
    onSetHideFromRecents: (Boolean) -> Unit,
    onSetAutoCheckUpdates: (Boolean) -> Unit,
    onCheckUpdatesNow: () -> Unit,
    onRequestAddTile: () -> Unit,
    onApplyWarpPlusLicense: (String) -> Unit,
    onRotateKeys: () -> Unit,
    onSetDnsMode: (DnsMode) -> Unit,
    onSetKillSwitch: (Boolean) -> Unit,
    onOpenVpnSettings: () -> Unit,
    onLoadInstalledApps: () -> Unit,
    onSaveSplitTunnel: (SplitTunnelMode, Set<String>) -> Unit,
    onSetIpv6: (Boolean) -> Unit,
    onSetTunnelEngine: (TunnelEngine) -> Unit,
    onSetMtu: (Int) -> Unit,
    onSetAutoBoot: (Boolean) -> Unit,
    onSetAutoWifi: (Boolean) -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    var showLicenseDialog by remember { mutableStateOf(false) }
    var showSplitSheet by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onBackground
                )
            }

            // Gora Pro (Remove ads) — external checkout + offline Ed25519 license code
            item {
                SectionLabel("Gora Pro")
                SettingsCard {
                    SettingsActionRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Remove ads",
                        subtitle = if (entitlement.removeAds) "Gora Pro — ads removed" else "Free — ads shown (tap to unlock)",
                        onClick = onOpenPaywall,
                        modifier = Modifier.testTag("open_paywall_row")
                    )
                    if (privacyOptionsRequired) {
                        CardDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Security,
                            title = "Privacy options",
                            subtitle = "Manage ad consent preferences",
                            onClick = onShowPrivacyOptions,
                            modifier = Modifier.testTag("privacy_options_row")
                        )
                    }
                }
            }

            // WARP Account Section
            item {
                SectionLabel(stringResource(R.string.settings_section_account))
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.account_type_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Text(
                                text = when {
                                    account == null -> stringResource(R.string.account_type_not_registered)
                                    account.isWarpPlus -> stringResource(R.string.account_type_plus)
                                    else -> stringResource(R.string.account_type_free)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (account?.isWarpPlus == true) goraColors.connected else colors.onSurface
                            )
                            if (account != null) {
                                Text(
                                    text = "${stringResource(R.string.account_device_id)}: ${FormatUtils.maskDeviceId(account.deviceId)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                                Text(
                                    text = "${stringResource(R.string.account_reserved_label)}: [${account.reservedBytes().joinToString(", ")}]",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = colors.primary
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = if (account?.isWarpPlus == true) goraColors.connected else colors.primary
                        )
                    }
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Manage accounts",
                        subtitle = "WARP+, Zero Trust & config.json import/export",
                        onClick = onOpenAccounts,
                        modifier = Modifier.testTag("manage_accounts_row")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Key,
                        title = stringResource(R.string.account_warp_plus_btn),
                        onClick = { showLicenseDialog = true },
                        modifier = Modifier.testTag("warp_plus_license_row")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Refresh,
                        title = stringResource(R.string.account_reregister_btn),
                        onClick = onRotateKeys,
                        modifier = Modifier.testTag("rotate_keys_row")
                    )
                }
            }

            // Connection & Security
            item {
                SectionLabel(stringResource(R.string.settings_section_connection))
                SettingsCard {
                    SettingsSwitchRow(
                        icon = Icons.Rounded.Block,
                        title = stringResource(R.string.setting_kill_switch),
                        subtitle = stringResource(R.string.setting_kill_switch_desc),
                        checked = settings.killSwitchEnabled,
                        onCheckedChange = onSetKillSwitch,
                        modifier = Modifier.testTag("kill_switch_toggle")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Security,
                        title = stringResource(R.string.setting_always_on),
                        subtitle = stringResource(R.string.setting_always_on_desc),
                        onClick = onOpenVpnSettings,
                        modifier = Modifier.testTag("always_on_settings_row")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Apps,
                        title = stringResource(R.string.setting_split_tunnel),
                        subtitle = stringResource(
                            R.string.setting_split_tunnel_desc,
                            stringResource(settings.splitTunnelMode.labelRes),
                            settings.splitTunnelApps.size
                        ),
                        onClick = {
                            onLoadInstalledApps()
                            showSplitSheet = true
                        },
                        modifier = Modifier.testTag("split_tunnel_row")
                    )
                    CardDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.SettingsEthernet,
                        title = stringResource(R.string.setting_ipv6),
                        subtitle = stringResource(R.string.setting_ipv6_desc),
                        checked = settings.ipv6Enabled,
                        onCheckedChange = onSetIpv6,
                        modifier = Modifier.testTag("ipv6_toggle")
                    )
                    CardDivider()
                    // MASQUE engine (experimental): when enabled, the
                    // connect flow uses the MASQUE engine (Rust/QUIC) once
                    // a WARP account is registered, and falls back to
                    // WireGuard if MASQUE fails.
                    SettingsSwitchRow(
                        icon = Icons.Rounded.SettingsEthernet,
                        title = stringResource(R.string.setting_masque_engine),
                        subtitle = stringResource(R.string.setting_masque_engine_desc),
                        checked = settings.tunnelEngine == TunnelEngine.MASQUE,
                        onCheckedChange = { enabled ->
                            onSetTunnelEngine(if (enabled) TunnelEngine.MASQUE else TunnelEngine.WIREGUARD)
                        },
                        modifier = Modifier.testTag("masque_engine_toggle")
                    )
                    CardDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.setting_mtu),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface
                        )
                        Text(
                            text = stringResource(R.string.setting_mtu_desc, settings.mtu),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                1280 to R.string.setting_mtu_mobile_preset,
                                1380 to R.string.setting_mtu_balanced_preset,
                                1420 to R.string.setting_mtu_standard_preset
                            ).forEach { (mtuVal, labelRes) ->
                                FilterChip(
                                    selected = settings.mtu == mtuVal,
                                    onClick = { onSetMtu(mtuVal) },
                                    label = {
                                        Text(
                                            text = stringResource(labelRes),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // DNS Protection (1.1.1.1 / 1.1.1.2 / 1.1.1.3)
            item {
                SectionLabel(stringResource(R.string.settings_section_dns))
                SettingsCard {
                    DnsMode.entries.forEachIndexed { idx, mode ->
                        if (idx > 0) CardDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSetDnsMode(mode) }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("dns_mode_${mode.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.dnsMode == mode,
                                onClick = { onSetDnsMode(mode) }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(mode.titleRes),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.onSurface
                                )
                                Text(
                                    text = stringResource(mode.descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            Text(
                                text = mode.primaryIpv4,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.primary
                            )
                        }
                    }
                }
            }

            // Automation
            item {
                SectionLabel(stringResource(R.string.settings_section_automation))
                SettingsCard {
                    SettingsSwitchRow(
                        icon = Icons.Rounded.PowerSettingsNew,
                        title = stringResource(R.string.setting_auto_boot),
                        subtitle = stringResource(R.string.setting_auto_boot_desc),
                        checked = settings.autoConnectOnBoot,
                        onCheckedChange = onSetAutoBoot,
                        modifier = Modifier.testTag("auto_boot_toggle")
                    )
                    CardDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.WifiProtectedSetup,
                        title = stringResource(R.string.setting_auto_wifi),
                        subtitle = stringResource(R.string.setting_auto_wifi_desc),
                        checked = settings.autoConnectUntrustedWifi,
                        onCheckedChange = onSetAutoWifi,
                        modifier = Modifier.testTag("auto_wifi_toggle")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.BatteryChargingFull,
                        title = stringResource(R.string.setting_battery_opt),
                        subtitle = stringResource(
                            if (isBatteryExempted) R.string.setting_battery_exempted
                            else R.string.setting_battery_restricted
                        ),
                        onClick = onRequestBatteryExemption,
                        modifier = Modifier.testTag("battery_opt_row")
                    )
                }
            }

            // Appearance & Language (English + Burmese)
            item {
                SectionLabel(stringResource(R.string.settings_section_language))
                SettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.setting_theme),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = { Text(stringResource(mode.labelRes)) }
                                )
                            }
                        }
                    }
                    CardDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.setting_language),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = settings.language == lang,
                                    onClick = { onSetLanguage(lang) },
                                    label = { Text(stringResource(lang.labelRes)) },
                                    modifier = Modifier.testTag("lang_chip_${lang.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Tools & Diagnostics (FR-DIA-01/02)
            item {
                SectionLabel("Tools & Diagnostics")
                SettingsCard {
                    SettingsActionRow(
                        icon = Icons.Rounded.Speed,
                        title = "Network Quality",
                        subtitle = "Latency, throughput & in-memory 60 s trends",
                        onClick = onOpenNetworkQuality,
                        modifier = Modifier.testTag("network_quality_row")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Terminal,
                        title = stringResource(R.string.diagnostics_title),
                        subtitle = stringResource(R.string.diagnostics_subtitle),
                        onClick = { showDiagnosticsSheet = true },
                        modifier = Modifier.testTag("diagnostics_row")
                    )
                }
            }

            // Application Extras (FR-AND-01/04/07, FR-UI-05)
            item {
                SectionLabel("Application")
                SettingsCard {
                    SettingsSwitchRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "Hide from recent tasks",
                        subtitle = "Removes Gora card from Android Recents immediately",
                        checked = hideFromRecents,
                        onCheckedChange = onSetHideFromRecents,
                        modifier = Modifier.testTag("hide_recents_toggle")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Widgets,
                        title = "Add Quick Settings tile",
                        subtitle = "Pin Gora toggle to notification shade",
                        onClick = onRequestAddTile,
                        modifier = Modifier.testTag("add_qs_tile_row")
                    )
                    CardDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.SystemUpdate,
                        title = "Check updates automatically",
                        subtitle = "Checks GitHub releases silently once per launch",
                        checked = autoCheckUpdates,
                        onCheckedChange = onSetAutoCheckUpdates,
                        modifier = Modifier.testTag("auto_update_toggle")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Refresh,
                        title = "Check for updates now",
                        subtitle = "Current: v${BuildConfig.VERSION_NAME}",
                        onClick = onCheckUpdatesNow,
                        modifier = Modifier.testTag("check_updates_now_row")
                    )
                    CardDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Shield,
                        title = "About Gora",
                        subtitle = "Notices, privacy disclosure, licenses & Clear data",
                        onClick = onOpenAbout,
                        modifier = Modifier.testTag("about_gora_row")
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(76.dp)) }
        }
    }

    if (showLicenseDialog) {
        WarpPlusLicenseDialog(
            onDismiss = { showLicenseDialog = false },
            onApply = { key ->
                showLicenseDialog = false
                onApplyWarpPlusLicense(key)
            }
        )
    }

    if (showSplitSheet) {
        SplitTunnelSheet(
            currentMode = settings.splitTunnelMode,
            currentSelected = settings.splitTunnelApps,
            apps = installedApps,
            onDismiss = { showSplitSheet = false },
            onSave = { mode, selected ->
                showSplitSheet = false
                onSaveSplitTunnel(mode, selected)
            }
        )
    }

    if (showDiagnosticsSheet) {
        DiagnosticsSheet(
            logs = diagnosticLogs,
            coreVersion = coreVersion,
            onClear = onClearLogs,
            onDismiss = { showDiagnosticsSheet = false }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalGoraColors.current.cardBorder)
    ) {
        Column { content() }
    }
}

@Composable
private fun CardDivider() {
    HorizontalDivider(
        color = LocalGoraColors.current.cardBorder.copy(alpha = 0.7f),
        modifier = Modifier.padding(horizontal = 14.dp)
    )
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun WarpPlusLicenseDialog(
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.license_dialog_title)) },
        text = {
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                placeholder = { Text(stringResource(R.string.license_dialog_hint)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("license_key_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onApply(key) },
                enabled = key.trim().length >= 10,
                modifier = Modifier.testTag("license_apply_button")
            ) {
                Text(stringResource(R.string.license_dialog_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
