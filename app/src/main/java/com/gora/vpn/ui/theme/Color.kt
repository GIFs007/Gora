package com.gora.vpn.ui.theme

import androidx.compose.ui.graphics.Color

// Dark Palette — Quiet Slate (Minimalist matte charcoal + single refined teal accent)
val GoraObsidianBg = Color(0xFF0C0D10)
val GoraGraphiteSurface = Color(0xFF14161B)
val GoraSlateElevated = Color(0xFF1B1E25)
val GoraSlateHigh = Color(0xFF22262F)
val GoraHairlineDark = Color(0xFF232732)

val GoraTealDark = Color(0xFF2DD4BF)
val GoraTealDarkContainer = Color(0xFF112B28)
val GoraSolarAmber = Color(0xFFF59E0B)
val GoraSolarAmberContainer = Color(0xFF2D220F)
val GoraCrimson = Color(0xFFF87171)
val GoraCrimsonContainer = Color(0xFF31191A)
val GoraUplinkBlue = Color(0xFF60A5FA)

val GoraBoneText = Color(0xFFF4F5F7)
val GoraAshText = Color(0xFF8E95A5)

// Light Palette — Clean Snow (Soft neutral background + refined teal accent)
val GoraAlabasterBg = Color(0xFFF6F7F9)
val GoraPaperSurface = Color(0xFFFFFFFF)
val GoraStoneElevated = Color(0xFFECEEF2)
val GoraHairlineLight = Color(0xFFE3E6EC)

val GoraTealLight = Color(0xFF0D9488)
val GoraTealLightContainer = Color(0xFFCCFBF1)
val GoraBurntAmber = Color(0xFFD97706)
val GoraBurntAmberContainer = Color(0xFFFEF3C7)
val GoraInkText = Color(0xFF0F172A)
val GoraMutedInk = Color(0xFF64748B)
val GoraRedLight = Color(0xFFDC2626)
val GoraRedLightContainer = Color(0xFFFEE2E2)
val GoraUplinkBlueLight = Color(0xFF2563EB)

// ---------------------------------------------------------------------------
// Accent colors (Design update) — one accent drives the whole app theme.
// Teal is the original default. Each accent defines its primary, its
// container, and its deep on-container shade for both dark and light.
// ---------------------------------------------------------------------------

/** One accent choice: primary + container + deep on-container, per theme. */
data class GoraAccentColors(
    val primaryDark: Color,
    val primaryLight: Color,
    val containerDark: Color,
    val containerLight: Color,
    val onContainerDark: Color,
    val onContainerLight: Color
)

val GoraAccentTeal = GoraAccentColors(
    primaryDark = Color(0xFF2DD4BF),
    primaryLight = Color(0xFF0D9488),
    containerDark = Color(0xFF112B28),
    containerLight = Color(0xFFCCFBF1),
    onContainerDark = Color(0xFF2DD4BF),
    onContainerLight = Color(0xFF115E59)
)

val GoraAccentBlue = GoraAccentColors(
    primaryDark = Color(0xFF60A5FA),
    primaryLight = Color(0xFF2563EB),
    containerDark = Color(0xFF0F2038),
    containerLight = Color(0xFFDBEAFE),
    onContainerDark = Color(0xFF60A5FA),
    onContainerLight = Color(0xFF1E40AF)
)

val GoraAccentViolet = GoraAccentColors(
    primaryDark = Color(0xFFA78BFA),
    primaryLight = Color(0xFF7C3AED),
    containerDark = Color(0xFF221740),
    containerLight = Color(0xFFEDE9FE),
    onContainerDark = Color(0xFFA78BFA),
    onContainerLight = Color(0xFF5B21B6)
)

val GoraAccentOrange = GoraAccentColors(
    primaryDark = Color(0xFFFB923C),
    primaryLight = Color(0xFFEA580C),
    containerDark = Color(0xFF2E1A0C),
    containerLight = Color(0xFFFFEDD5),
    onContainerDark = Color(0xFFFB923C),
    onContainerLight = Color(0xFF9A3412)
)

val GoraAccentGreen = GoraAccentColors(
    primaryDark = Color(0xFF4ADE80),
    primaryLight = Color(0xFF16A34A),
    containerDark = Color(0xFF0F2A1A),
    containerLight = Color(0xFFDCFCE7),
    onContainerDark = Color(0xFF4ADE80),
    onContainerLight = Color(0xFF166534)
)

val GoraAccentPink = GoraAccentColors(
    primaryDark = Color(0xFFF472B6),
    primaryLight = Color(0xFFDB2777),
    containerDark = Color(0xFF331427),
    containerLight = Color(0xFFFCE7F3),
    onContainerDark = Color(0xFFF472B6),
    onContainerLight = Color(0xFF9D174D)
)
