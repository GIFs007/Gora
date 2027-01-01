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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.ChainProxyConfig
import com.gora.vpn.data.model.ChainProxyType
import com.gora.vpn.data.model.DnsTransport
import com.gora.vpn.data.model.RuleAction
import com.gora.vpn.data.model.RuleMatchType
import com.gora.vpn.data.model.TunStack
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors

/**
 * Proxy & Routing Studio matching usque-app's core power features:
 * - Concurrent TUN (System VPN), SOCKS5, and HTTP proxy inbounds sharing one WARP tunnel
 * - TUN Stack selector (gVisor / Mixed / System)
 * - Encrypted DNS Transport (DoH / DoT) & Ad-Blocking toggle
 * - Optional Upstream Chain Proxy (SOCKS5 / HTTP)
 * - Custom Domain & CIDR routing rules (PROXY / DIRECT / REJECT)
 */
@Composable
fun RulesScreen(
    settings: AppSettings,
    onSetTunEnabled: (Boolean) -> Unit,
    onSetTunStack: (TunStack) -> Unit,
    onSetSocksProxy: (Boolean, Int?) -> Unit,
    onSetHttpProxy: (Boolean, Int?) -> Unit,
    onSetDnsTransport: (DnsTransport) -> Unit,
    onSetAdBlock: (Boolean) -> Unit,
    onSaveChainProxy: (ChainProxyConfig) -> Unit,
    onAddRule: (String, RuleMatchType, RuleAction) -> Unit,
    onToggleRule: (String) -> Unit,
    onRemoveRule: (String) -> Unit,
    onCopyAddress: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    var chainType by remember(settings.chainProxy.type) { mutableStateOf(settings.chainProxy.type) }
    var chainHost by remember(settings.chainProxy.host) { mutableStateOf(settings.chainProxy.host) }
    var chainPort by remember(settings.chainProxy.port) { mutableStateOf(settings.chainProxy.port.toString()) }
    var chainUser by remember(settings.chainProxy.username) { mutableStateOf(settings.chainProxy.username) }
    var chainPass by remember(settings.chainProxy.password) { mutableStateOf(settings.chainProxy.password) }

    var newRuleValue by remember { mutableStateOf("") }
    var newRuleType by remember { mutableStateOf(RuleMatchType.DOMAIN_SUFFIX) }
    var newRuleAction by remember { mutableStateOf(RuleAction.DIRECT) }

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
                Column {
                    Text(
                        text = stringResource(R.string.rules_title),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onBackground
                    )
                    Text(
                        text = stringResource(R.string.rules_apply_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            // Concurrent Modes: TUN + SOCKS5 + HTTP
            item {
                RulesSectionHeader(stringResource(R.string.rules_section_modes))
                RulesCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.rules_tun_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = stringResource(R.string.rules_tun_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.tunEnabled,
                            onCheckedChange = onSetTunEnabled,
                            modifier = Modifier.testTag("rules_tun_switch")
                        )
                    }

                    if (settings.tunEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .padding(bottom = 12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.rules_stack_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TunStack.entries.forEach { stack ->
                                    FilterChip(
                                        selected = settings.tunStack == stack,
                                        onClick = { onSetTunStack(stack) },
                                        label = { Text(stack.label) }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = goraColors.cardBorder.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 14.dp))

                    // SOCKS5 Proxy
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onCopyAddress("SOCKS5", "127.0.0.1:${settings.socksProxyPort}")
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lan,
                            contentDescription = null,
                            tint = colors.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.rules_socks_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = stringResource(R.string.rules_local_endpoint, settings.socksProxyPort),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.socksProxyEnabled,
                            onCheckedChange = { onSetSocksProxy(it, null) },
                            modifier = Modifier.testTag("rules_socks_switch")
                        )
                    }

                    HorizontalDivider(color = goraColors.cardBorder.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 14.dp))

                    // HTTP Proxy
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onCopyAddress("HTTP", "127.0.0.1:${settings.httpProxyPort}")
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Http,
                            contentDescription = null,
                            tint = colors.tertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.rules_http_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = stringResource(R.string.rules_local_endpoint, settings.httpProxyPort),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.httpProxyEnabled,
                            onCheckedChange = { onSetHttpProxy(it, null) },
                            modifier = Modifier.testTag("rules_http_switch")
                        )
                    }
                }
            }

            // Encrypted DNS & Ad-Block
            item {
                RulesSectionHeader(stringResource(R.string.rules_section_dns))
                RulesCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.rules_dns_transport),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DnsTransport.entries.forEach { transport ->
                                FilterChip(
                                    selected = settings.dnsTransport == transport,
                                    onClick = { onSetDnsTransport(transport) },
                                    label = { Text(transport.label) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = goraColors.cardBorder.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSetAdBlock(!settings.adBlockEnabled) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = null,
                            tint = colors.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.rules_adblock_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = stringResource(R.string.rules_adblock_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.adBlockEnabled,
                            onCheckedChange = onSetAdBlock,
                            modifier = Modifier.testTag("rules_adblock_switch")
                        )
                    }
                }
            }

            // Chain Proxy (Upstream)
            item {
                RulesSectionHeader(stringResource(R.string.rules_section_chain))
                RulesCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = colors.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.rules_chain_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChainProxyType.entries.forEach { t ->
                                FilterChip(
                                    selected = chainType == t,
                                    onClick = { chainType = t },
                                    label = { Text(t.label) }
                                )
                            }
                        }

                        if (chainType != ChainProxyType.NONE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = chainHost,
                                    onValueChange = { chainHost = it },
                                    label = { Text(stringResource(R.string.rules_chain_host)) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = chainPort,
                                    onValueChange = { chainPort = it.filter(Char::isDigit).take(5) },
                                    label = { Text(stringResource(R.string.rules_chain_port)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    modifier = Modifier.width(96.dp)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = chainUser,
                                    onValueChange = { chainUser = it },
                                    label = { Text(stringResource(R.string.rules_chain_user)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = chainPass,
                                    onValueChange = { chainPass = it },
                                    label = { Text(stringResource(R.string.rules_chain_pass)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Button(
                            onClick = {
                                onSaveChainProxy(
                                    ChainProxyConfig(
                                        type = chainType,
                                        host = chainHost.trim(),
                                        port = chainPort.toIntOrNull()?.coerceIn(1, 65535) ?: 1080,
                                        username = chainUser.trim(),
                                        password = chainPass
                                    )
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(stringResource(R.string.rules_chain_save))
                        }
                    }
                }
            }

            // Custom Domain & CIDR Routing Rules
            item {
                RulesSectionHeader(stringResource(R.string.rules_section_custom))
                RulesCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Rule,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.rules_add_btn),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RuleMatchType.entries.forEach { mt ->
                                FilterChip(
                                    selected = newRuleType == mt,
                                    onClick = { newRuleType = mt },
                                    label = { Text(mt.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            RuleAction.entries.forEach { act ->
                                FilterChip(
                                    selected = newRuleAction == act,
                                    onClick = { newRuleAction = act },
                                    label = { Text(act.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newRuleValue,
                                onValueChange = { newRuleValue = it },
                                placeholder = { Text(stringResource(R.string.rules_add_hint), style = MaterialTheme.typography.bodySmall) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("new_rule_input")
                            )
                            Button(
                                onClick = {
                                    if (newRuleValue.isNotBlank()) {
                                        onAddRule(newRuleValue, newRuleType, newRuleAction)
                                        newRuleValue = ""
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("add_rule_button")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                            }
                        }
                    }
                }
            }

            if (settings.routingRules.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.rules_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            } else {
                items(settings.routingRules, key = { it.id }) { rule ->
                    val badgeColor = when (rule.action) {
                        RuleAction.PROXY -> goraColors.connected
                        RuleAction.DIRECT -> colors.tertiary
                        RuleAction.REJECT -> colors.error
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, goraColors.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = rule.enabled,
                                onCheckedChange = { onToggleRule(rule.id) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.value,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = rule.matchType.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            Surface(
                                color = badgeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = rule.action.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                            IconButton(onClick = { onRemoveRule(rule.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete rule",
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(76.dp)) }
        }
    }
}

@Composable
private fun RulesSectionHeader(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun RulesCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalGoraColors.current.cardBorder)
    ) {
        Column { content() }
    }
}
