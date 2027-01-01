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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gora.vpn.data.model.ConnectionScene
import com.gora.vpn.data.model.EndpointSelectionMode
import com.gora.vpn.data.model.TransportPreference
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.ui.components.AdBannerSlot
import com.gora.vpn.ui.theme.LocalGoraColors
import java.util.UUID

/**
 * Profiles root tab: Scenes (connection setups) + Manage accounts + WARP Nodes entry.
 * Per FR-MON-01, this is one of ONLY two screens allowed to display a collapsible banner ad.
 */
@Composable
fun ProfilesScreen(
    scenes: List<ConnectionScene>,
    activeSceneId: String,
    activeAccount: WarpAccount?,
    canRequestAds: Boolean,
    isProActive: Boolean,
    suppressAdForError: Boolean,
    onUseScene: (String) -> Unit,
    onSaveScene: (ConnectionScene) -> Unit,
    onDeleteScene: (String) -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenNodes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current
    var editingScene by remember { mutableStateOf<ConnectionScene?>(null) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Profiles & Scenes",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onBackground
                    )
                    Button(
                        onClick = {
                            editingScene = ConnectionScene(
                                id = UUID.randomUUID().toString(),
                                name = "Scene ${scenes.size + 1}"
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("new_scene_button")
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New")
                    }
                }
            }

            // Manage Accounts shortcut card
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenAccounts)
                        .testTag("manage_accounts_card"),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, goraColors.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ManageAccounts, null, tint = colors.primary, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Manage accounts", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(
                                text = when {
                                    activeAccount == null -> "No account registered yet — tap to set up or import"
                                    activeAccount.isWarpPlus -> "Active: WARP+ account"
                                    else -> "Active: WARP Free account"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
                    }
                }
            }

            // WARP Nodes scanner shortcut card
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenNodes)
                        .testTag("open_nodes_scanner_card"),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, goraColors.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Radar, null, tint = colors.primary, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("WARP Nodes & Latency Scanner", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(
                                text = "Measure real RTT, add custom IP:port endpoints",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
                    }
                }
            }

            item {
                Text(
                    text = "SCENES (${scenes.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                )
            }

            items(scenes, key = { it.id }) { scene ->
                val isSelected = scene.id == activeSceneId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onUseScene(scene.id) }
                        .testTag("scene_card_${scene.id}"),
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surface,
                    border = BorderStroke(
                        if (isSelected) 1.5.dp else 1.dp,
                        if (isSelected) colors.primary else goraColors.cardBorder
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = if (isSelected) colors.primary else colors.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(scene.name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                                Text(
                                    text = "${scene.endpointMode.label} • ${scene.transport.label} • ${if (scene.ipv4Only) "IPv4-only" else "Dual-stack"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.primary.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = if (scene.isApplied) "Applied" else "Selected",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = colors.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { editingScene = scene },
                                modifier = Modifier.height(48.dp)
                            ) { Text("Edit") }
                            IconButton(
                                onClick = {
                                    onSaveScene(
                                        scene.copy(
                                            id = UUID.randomUUID().toString(),
                                            name = "${scene.name} Copy",
                                            isApplied = false
                                        )
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate scene", modifier = Modifier.size(18.dp))
                            }
                            if (scenes.size > 1) {
                                IconButton(onClick = { onDeleteScene(scene.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete scene", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Consent-gated collapsible banner ad (FR-MON-01 — Profiles root allowed slot)
            item {
                Spacer(Modifier.height(8.dp))
                AdBannerSlot(
                    canRequestAds = canRequestAds,
                    isProActive = isProActive,
                    suppressForError = suppressAdForError
                )
            }

            item { Spacer(Modifier.height(76.dp)) }
        }
    }

    editingScene?.let { initial ->
        SceneEditorDialog(
            initial = initial,
            onDismiss = { editingScene = null },
            onSave = { updated ->
                editingScene = null
                onSaveScene(updated)
            }
        )
    }
}

@Composable
private fun SceneEditorDialog(
    initial: ConnectionScene,
    onDismiss: () -> Unit,
    onSave: (ConnectionScene) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var endpointMode by remember { mutableStateOf(initial.endpointMode) }
    var endpointV4 by remember { mutableStateOf(initial.customEndpointV4) }
    var port by remember { mutableStateOf(initial.endpointPort.toString()) }
    var transport by remember { mutableStateOf(initial.transport) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Scene") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Scene name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndpointSelectionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = endpointMode == mode,
                            onClick = { endpointMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }
                if (endpointMode == EndpointSelectionMode.CUSTOM) {
                    OutlinedTextField(
                        value = endpointV4,
                        onValueChange = { endpointV4 = it },
                        label = { Text("Endpoint IPv4") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit) },
                        label = { Text("Port (1–65535)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransportPreference.entries.forEach { pref ->
                        FilterChip(
                            selected = transport == pref,
                            onClick = { transport = pref },
                            label = { Text(pref.label.substringBefore(" ")) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = port.toIntOrNull()?.coerceIn(1, 65535) ?: 443
                    onSave(
                        initial.copy(
                            name = name.trim().ifBlank { "Untitled Scene" },
                            endpointMode = endpointMode,
                            customEndpointV4 = endpointV4.trim().ifBlank { "162.159.198.2" },
                            endpointPort = p,
                            transport = transport
                        )
                    )
                }
            ) { Text("Save Scene") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
