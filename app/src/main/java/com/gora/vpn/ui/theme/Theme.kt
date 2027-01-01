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

private val GoraDarkColorScheme = darkColorScheme(
    primary = GoraTealDark,
    onPrimary = GoraObsidianBg,
    primaryContainer = GoraTealDarkContainer,
    onPrimaryContainer = GoraTealDark,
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
    outline = GoraHairlineDark,
    outlineVariant = GoraHairlineDark.copy(alpha = 0.7f),
    error = GoraCrimson,
    onError = GoraObsidianBg,
    errorContainer = GoraCrimsonContainer,
    onErrorContainer = GoraCrimson
)

private val GoraLightColorScheme = lightColorScheme(
    primary = GoraTealLight,
    onPrimary = Color.White,
    primaryContainer = GoraTealLightContainer,
    onPrimaryContainer = Color(0xFF115E59),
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
    outline = GoraHairlineLight,
    outlineVariant = GoraHairlineLight.copy(alpha = 0.75f),
    error = GoraRedLight,
    onError = Color.White,
    errorContainer = GoraRedLightContainer,
    onErrorContainer = GoraRedLight
)

private val GoraShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun GoraTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val colorScheme = if (isDark) GoraDarkColorScheme else GoraLightColorScheme
    val extended = if (isDark) {
        GoraExtendedColors(
            connected = GoraTealDark,
            connectedContainer = GoraTealDarkContainer,
            warning = GoraSolarAmber,
            warningContainer = GoraSolarAmberContainer,
            accentGlow = GoraTealDark,
            cardBorder = GoraHairlineDark,
            uplinkSeries = GoraUplinkBlue
        )
    } else {
        GoraExtendedColors(
            connected = GoraTealLight,
            connectedContainer = GoraTealLightContainer,
            warning = GoraBurntAmber,
            warningContainer = GoraBurntAmberContainer,
            accentGlow = GoraTealLight,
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
