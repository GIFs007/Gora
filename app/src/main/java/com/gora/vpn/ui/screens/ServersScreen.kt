package com.gora.vpn.ui.screens

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.google.android.gms.ads.nativead.NativeAd
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.EndpointEntry
import com.gora.vpn.ui.ScanUiState
import com.gora.vpn.ui.theme.JetBrainsMonoFontFamily
import com.gora.vpn.ui.theme.LocalGoraColors
import com.gora.vpn.ui.util.FormatUtils

@Composable
fun ServersScreen(
    endpoints: List<EndpointEntry>,
    settings: AppSettings,
    scanState: ScanUiState,
    premiumCountdownSeconds: Long,
    customEndpointError: Boolean,
    nativeAd: NativeAd?,
    isRewardedLoading: Boolean,
    onScanAll: () -> Unit,
    onSelectAuto: () -> Unit,
    onSelectEndpoint: (EndpointEntry) -> Unit,
    onAddCustomEndpoint: (String) -> Boolean,
    onClearCustomError: () -> Unit,
    onRemoveCustomEndpoint: (String) -> Unit,
    onWatchRewardedAd: (Activity) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    val activity = LocalActivity.current
    var customInput by rememberSaveable { mutableStateOf("") }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Scan All Button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("servers_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                tint = colors.onBackground
                            )
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.servers_title),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onBackground
                        )
                        val syncText = if (settings.remoteConfigSynced) {
                            stringResource(R.string.remote_config_synced)
                        } else {
                            stringResource(R.string.remote_config_fallback)
                        }
                        val lastScan = if (settings.lastScanTimeMs > 0L) {
                            " • " + stringResource(
                                R.string.endpoint_last_scanned,
                                FormatUtils.formatTimeAgo(settings.lastScanTimeMs)
                            )
                        } else ""
                        Text(
                            text = syncText + lastScan,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onScanAll,
                        enabled = !scanState.isScanning,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("scan_endpoints_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.scan_endpoints))
                    }
                }
            }

            // Live Scan Progress
            item {
                AnimatedVisibility(visible = scanState.isScanning) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val progress = if (scanState.total > 0) {
                            scanState.completed.toFloat() / scanState.total.toFloat()
                        } else 0f
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(
                                R.string.scanning_progress,
                                scanState.completed,
                                scanState.total
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary
                        )
                    }
                }
            }

            // Honest Best-Effort Banner
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.servers_honest_banner_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.servers_honest_banner_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Rewarded Ad / Gora Pro Unlock Banner for Fastest Pool
            if (!settings.isProActive) {
                item {
                    val unlocked = settings.isPremiumPoolUnlocked
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (unlocked) goraColors.connectedContainer else colors.surface,
                        border = BorderStroke(
                            1.dp,
                            if (unlocked) goraColors.connected.copy(alpha = 0.5f) else goraColors.warning.copy(alpha = 0.5f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (unlocked) {
                                        goraColors.connected.copy(alpha = 0.2f)
                                    } else {
                                        goraColors.warningContainer
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (unlocked) Icons.Rounded.AutoAwesome else Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            tint = if (unlocked) goraColors.connected else goraColors.warning,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.endpoint_locked_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = colors.onSurface
                                    )
                                    Text(
                                        text = if (unlocked) {
                                            stringResource(
                                                R.string.endpoint_unlocked_timer,
                                                FormatUtils.formatCountdown(premiumCountdownSeconds)
                                            )
                                        } else {
                                            stringResource(R.string.endpoint_locked_desc)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                            if (!unlocked) {
                                Spacer(modifier = Modifier.width(10.dp))
                                Button(
                                    onClick = { activity?.let(onWatchRewardedAd) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = goraColors.warning,
                                        contentColor = colors.background
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.testTag("watch_ad_unlock_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isRewardedLoading) {
                                            stringResource(R.string.unlock_ad_loading)
                                        } else {
                                            stringResource(R.string.watch_ad_unlock)
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Custom Endpoint Input Card
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, goraColors.cardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.custom_endpoint_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = customInput,
                                onValueChange = {
                                    customInput = it
                                    if (customEndpointError) onClearCustomError()
                                },
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.custom_endpoint_placeholder),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                isError = customEndpointError,
                                supportingText = if (customEndpointError) {
                                    { Text(stringResource(R.string.custom_endpoint_invalid)) }
                                } else null,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (onAddCustomEndpoint(customInput)) customInput = ""
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("custom_endpoint_input")
                            )
                            Button(
                                onClick = {
                                    if (onAddCustomEndpoint(customInput)) customInput = ""
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("custom_endpoint_apply_button")
                            ) {
                                Text(stringResource(R.string.custom_endpoint_apply))
                            }
                        }
                    }
                }
            }

            // Auto (Fastest) Selector Card
            item {
                val isSelected = settings.selectedEndpoint == AppSettings.AUTO_ENDPOINT
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onSelectAuto)
                        .testTag("endpoint_auto_card"),
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) colors.primaryContainer.copy(alpha = 0.5f) else colors.surface,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) colors.primary else goraColors.cardBorder
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.endpoint_auto_best),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.endpoint_never_scanned),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // Sorted Endpoint List + Mid-list Native Ad for free users
            itemsIndexed(
                items = endpoints,
                key = { _, item -> item.address }
            ) { index, endpoint ->
                val locked = endpoint.isPremium && !settings.isPremiumPoolUnlocked
                val isSelected = settings.selectedEndpoint == endpoint.address

                EndpointRowCard(
                    endpoint = endpoint,
                    isSelected = isSelected,
                    isLocked = locked,
                    onClick = { onSelectEndpoint(endpoint) },
                    onRemove = if (endpoint.isCustom) {
                        { onRemoveCustomEndpoint(endpoint.address) }
                    } else null
                )
            }

            item { Spacer(modifier = Modifier.height(96.dp)) }
        }
    }
}

@Composable
private fun EndpointRowCard(
    endpoint: EndpointEntry,
    isSelected: Boolean,
    isLocked: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    val pingColor = when (val ms = endpoint.latencyMs) {
        null -> colors.onSurfaceVariant
        in 0..80 -> goraColors.connected
        in 81..160 -> goraColors.warning
        else -> colors.error
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !isLocked, onClick = onClick)
            .testTag("endpoint_row_${endpoint.host}_${endpoint.port}"),
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) colors.primaryContainer.copy(alpha = 0.4f) else colors.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) colors.primary else goraColors.cardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.Router,
                    contentDescription = null,
                    tint = when {
                        isLocked -> goraColors.warning
                        isSelected -> colors.primary
                        else -> colors.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = endpoint.label,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (endpoint.isPremium) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = goraColors.warningContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.endpoint_premium_badge),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = goraColors.warning,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = endpoint.address,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (endpoint.latencyMs != null) {
                    Surface(
                        color = pingColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.endpoint_ms, endpoint.latencyMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = pingColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                } else if (endpoint.lastTestedMs != null) {
                    Text(
                        text = stringResource(R.string.endpoint_unreachable),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error
                    )
                }

                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove custom endpoint",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else if (isSelected) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
