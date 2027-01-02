package com.gora.vpn.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gora.vpn.data.model.AccentColor
import com.gora.vpn.ui.theme.GoraAccentGraphite
import com.gora.vpn.ui.theme.GoraAccentPorcelain
import com.gora.vpn.ui.theme.GoraAccentSage
import com.gora.vpn.ui.theme.GoraAccentSlate
import com.gora.vpn.ui.theme.GoraAccentStone
import com.gora.vpn.ui.theme.GoraAccentTeal
import com.gora.vpn.ui.theme.GoraSpacing
import com.gora.vpn.ui.theme.LocalGoraColors

/**
 * Design-update shared components — every screen is built from these.
 *
 * The new visual language: dark tonal surfaces instead of hairline
 * borders, big soft 28dp cards, large tinted icon tiles, bold section
 * headers with an accent dot, pill-shaped selection, and roomy 20dp
 * gutters. No screen invents its own card, header, row, or top bar
 * anymore; the local helpers in the screens (SettingsCard, RulesCard,
 * SectionLabel, …) delegate to these.
 *
 * Nothing here names the new look after anything else — the new
 * look is presented in Settings only as "Design update".
 */

/** The one card every screen uses: tonal surface, 28dp corners, soft lift, no hairline border. */
@Composable
fun GoraCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.large,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        shadowElevation = if (selected) 0.dp else 2.dp
    ) {
        Column { content() }
    }
}

/** Bold section header with an accent dot — replaces the old uppercase eyebrow. */
@Composable
fun GoraSectionHeader(
    text: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(start = 4.dp, bottom = 12.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

/** Large screen title, with an optional muted subtitle line. */
@Composable
fun GoraScreenTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** The one top bar every subpage uses: tonal back button + bold title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoraTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String,
    modifier: Modifier = Modifier
) {
    TopAppBar(
        modifier = modifier,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag(backTestTag)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background
        )
    )
}

/** Large tinted tile behind a row icon — the list-row mark. */
@Composable
fun GoraIconTile(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(MaterialTheme.shapes.large)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/** Hairline divider inside cards, inset 16dp from the card edge. */
@Composable
fun GoraDivider(
    modifier: Modifier = Modifier
) {
    HorizontalDivider(
        color = LocalGoraColors.current.cardBorder.copy(alpha = 0.7f),
        modifier = modifier.padding(horizontal = GoraSpacing.dividerInset)
    )
}

/**
 * One list row: icon tile, title + subtitle, and a trailing slot
 * (chevron, switch, badge, …). Used by every settings-style list.
 */
@Composable
fun GoraListRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(
                horizontal = GoraSpacing.cardPadding,
                vertical = GoraSpacing.rowPaddingVertical
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GoraIconTile(icon = icon, tint = iconTint)
        Spacer(modifier = Modifier.width(GoraSpacing.iconGap))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        trailing()
    }
}

/** A [GoraListRow] with a trailing switch; the whole row toggles. */
@Composable
fun GoraSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    GoraListRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        iconTint = iconTint,
        modifier = modifier,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    )
}

/** A [GoraListRow] with a trailing chevron; the whole row navigates. */
@Composable
fun GoraActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    GoraListRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        iconTint = iconTint,
        modifier = modifier,
        onClick = onClick,
        trailing = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant
            )
        }
    )
}

/**
 * Entrance animation for a whole screen: fades in and rises 16dp on
 * first composition. Wrap each screen's root content with it so every
 * navigation feels alive.
 */
@Composable
fun GoraScreenEnter(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(animationSpec = tween(280)) +
            slideInVertically(
                animationSpec = tween(280),
                initialOffsetY = { it / 12 }
            ),
        modifier = modifier
    ) {
        content()
    }
}

/** Swatch color for an accent option (the vivid dark-theme primary). */
fun accentSwatchColor(accent: AccentColor): Color = when (accent) {
    AccentColor.TEAL -> GoraAccentTeal.primaryDark
    AccentColor.SLATE -> GoraAccentSlate.primaryDark
    AccentColor.STONE -> GoraAccentStone.primaryDark
    AccentColor.SAGE -> GoraAccentSage.primaryDark
    AccentColor.GRAPHITE -> GoraAccentGraphite.primaryDark
    AccentColor.PORCELAIN -> GoraAccentPorcelain.primaryDark
}

/**
 * Accent color picker for the "Design update" section in Settings:
 * a row of six color swatches; the selected one grows a ring and a
 * check mark. Tapping a swatch re-themes the whole app instantly.
 */
@Composable
fun AccentPicker(
    selected: AccentColor,
    onSelect: (AccentColor) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = GoraSpacing.cardPadding, vertical = 14.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
    ) {
        AccentColor.entries.forEach { accent ->
            val isSelected = accent == selected
            val swatch = accentSwatchColor(accent)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(
                        width = if (isSelected) 3.dp else 0.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onBackground else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable { onSelect(accent) }
                    .testTag("accent_${accent.id}"),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(accent.labelRes),
                        // Light swatches (porcelain, graphite) need a dark check.
                        tint = if (swatch.luminance() > 0.6f) Color(0xFF0C0D10) else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
