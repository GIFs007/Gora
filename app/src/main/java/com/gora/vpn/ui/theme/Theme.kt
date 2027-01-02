package com.gora.vpn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.gora.vpn.data.model.AccentColor
import com.gora.vpn.data.model.AppThemeMode

@Immutable
data class GoraExtendedColors(
    val connected: Color,
    val connectedContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val accentGlow: Color,
    val cardBorder: Color,
    val uplinkSeries: Color
)

val LocalGoraColors = staticCompositionLocalOf {
    GoraExtendedColors(
        connected = GoraTealDark,
        connectedContainer = GoraTealDarkContainer,
        warning = GoraSolarAmber,
        warningContainer = GoraSolarAmberContainer,
        accentGlow = GoraTealDark,
        cardBorder = GoraHairlineDark,
        uplinkSeries = GoraUplinkBlue
    )
}

/**
 * Design-update color system: one user-chosen accent drives the whole
 * app. Teal is the original default; every other accent re-themes
 * primary / primaryContainer / onPrimaryContainer and the connected
 * state at once — no other palette changes.
 */
private fun darkColorSchemeFor(accent: GoraAccentColors) = darkColorScheme(
    primary = accent.primaryDark,
    onPrimary = GoraObsidianBg,
    primaryContainer = accent.containerDark,
    onPrimaryContainer = accent.onContainerDark,
    secondary = GoraSolarAmber,
    onSecondary = GoraObsidianBg,
    secondaryContainer = GoraSolarAmberContainer,
    onSecondaryContainer = GoraSolarAmber,
    tertiary = GoraUplinkBlue,
    onTertiary = GoraObsidianBg,
    background = GoraObsidianBg,
    onBackground = GoraBoneText,
    surface = GoraGraphiteSurface,
    onSurface = GoraBoneText,
    surfaceVariant = GoraSlateElevated,
    onSurfaceVariant = GoraAshText,
    surfaceContainerLowest = GoraObsidianBg,
    surfaceContainerLow = GoraGraphiteSurface,
    surfaceContainer = GoraSlateElevated,
    surfaceContainerHigh = GoraSlateHigh,
    surfaceContainerHighest = Color(0xFF2A2F3A),
    outline = GoraHairlineDark,
    outlineVariant = GoraHairlineDark.copy(alpha = 0.7f),
    error = GoraCrimson,
    onError = GoraObsidianBg,
    errorContainer = GoraCrimsonContainer,
    onErrorContainer = GoraCrimson
)

private fun lightColorSchemeFor(accent: GoraAccentColors) = lightColorScheme(
    primary = accent.primaryLight,
    onPrimary = Color.White,
    primaryContainer = accent.containerLight,
    onPrimaryContainer = accent.onContainerLight,
    secondary = GoraBurntAmber,
    onSecondary = Color.White,
    secondaryContainer = GoraBurntAmberContainer,
    onSecondaryContainer = Color(0xFF92400E),
    tertiary = GoraUplinkBlueLight,
    onTertiary = Color.White,
    background = GoraAlabasterBg,
    onBackground = GoraInkText,
    surface = GoraPaperSurface,
    onSurface = GoraInkText,
    surfaceVariant = GoraStoneElevated,
    onSurfaceVariant = GoraMutedInk,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = GoraStoneElevated,
    surfaceContainerHigh = Color(0xFFE2E6EC),
    surfaceContainerHighest = Color(0xFFD3D9E1),
    outline = GoraHairlineLight,
    outlineVariant = GoraHairlineLight.copy(alpha = 0.75f),
    error = GoraRedLight,
    onError = Color.White,
    errorContainer = GoraRedLightContainer,
    onErrorContainer = GoraRedLight
)

/**
 * Design tokens — one scale for every screen.
 *
 * Spacing: roomy, consistent gutters (20dp screen edge, 20dp between
 * sections, 20dp inside cards). Radii: bold and soft (16dp small
 * controls, 20dp buttons/rows, 28dp cards, 40dp hero cards and
 * sheets, full pill where the reference uses pill shapes). All screens
 * and shared components read these tokens instead of inventing values.
 */
object GoraSpacing {
    val screenHorizontal = 20.dp
    val screenVertical = 16.dp
    val sectionGap = 20.dp
    val cardPadding = 20.dp
    val rowPaddingVertical = 16.dp
    val iconGap = 12.dp
    val chipGap = 8.dp
    val dividerInset = 16.dp
}

object GoraRadii {
    val small = 16.dp
    val medium = 20.dp
    val large = 28.dp
    val extraLarge = 40.dp
    val pill = 100.dp
}

private val GoraShapes = Shapes(
    small = RoundedCornerShape(GoraRadii.small),
    medium = RoundedCornerShape(GoraRadii.medium),
    large = RoundedCornerShape(GoraRadii.large),
    extraLarge = RoundedCornerShape(GoraRadii.extraLarge)
)

@Composable
fun GoraTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    accent: AccentColor = AccentColor.TEAL,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val accentColors = when (accent) {
        AccentColor.TEAL -> GoraAccentTeal
        AccentColor.SLATE -> GoraAccentSlate
        AccentColor.STONE -> GoraAccentStone
        AccentColor.SAGE -> GoraAccentSage
        AccentColor.GRAPHITE -> GoraAccentGraphite
        AccentColor.PORCELAIN -> GoraAccentPorcelain
    }
    val colorScheme = if (isDark) darkColorSchemeFor(accentColors) else lightColorSchemeFor(accentColors)
    val extended = if (isDark) {
        GoraExtendedColors(
            connected = accentColors.primaryDark,
            connectedContainer = accentColors.containerDark,
            warning = GoraSolarAmber,
            warningContainer = GoraSolarAmberContainer,
            accentGlow = accentColors.primaryDark,
            cardBorder = GoraHairlineDark,
            uplinkSeries = GoraUplinkBlue
        )
    } else {
        GoraExtendedColors(
            connected = accentColors.primaryLight,
            connectedContainer = accentColors.containerLight,
            warning = GoraBurntAmber,
            warningContainer = GoraBurntAmberContainer,
            accentGlow = accentColors.primaryLight,
            cardBorder = GoraHairlineLight,
            uplinkSeries = GoraUplinkBlueLight
        )
    }

    CompositionLocalProvider(LocalGoraColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GoraTypography,
            shapes = GoraShapes,
            content = content
        )
    }
}
