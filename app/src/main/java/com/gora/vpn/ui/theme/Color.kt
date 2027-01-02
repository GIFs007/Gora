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
val GoraAshText = Color(0xFF9BA2B0)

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
// The palette is muted, taken from the reference app's outer chrome:
// muted teal, slate blue-gray, warm stone gray, muted sage, dark
// graphite gray, and soft porcelain white. Graphite and porcelain flip
// per theme so the accent stays legible: a light primary on dark
// surfaces, a dark primary on light surfaces.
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

val GoraAccentSlate = GoraAccentColors(
    primaryDark = Color(0xFF8CA3B8),
    primaryLight = Color(0xFF475569),
    containerDark = Color(0xFF1A2531),
    containerLight = Color(0xFFE2E8F0),
    onContainerDark = Color(0xFF8CA3B8),
    onContainerLight = Color(0xFF334155)
)

val GoraAccentStone = GoraAccentColors(
    primaryDark = Color(0xFFA8A29E),
    primaryLight = Color(0xFF57534E),
    containerDark = Color(0xFF26221F),
    containerLight = Color(0xFFE7E5E4),
    onContainerDark = Color(0xFFA8A29E),
    onContainerLight = Color(0xFF44403C)
)

val GoraAccentSage = GoraAccentColors(
    primaryDark = Color(0xFF8FAE94),
    primaryLight = Color(0xFF4C7A57),
    containerDark = Color(0xFF1B2A20),
    containerLight = Color(0xFFDCEBE0),
    onContainerDark = Color(0xFF8FAE94),
    onContainerLight = Color(0xFF2F5238)
)

val GoraAccentGraphite = GoraAccentColors(
    primaryDark = Color(0xFFC3CAD4),
    primaryLight = Color(0xFF334155),
    containerDark = Color(0xFF23272E),
    containerLight = Color(0xFFE2E8F0),
    onContainerDark = Color(0xFFC3CAD4),
    onContainerLight = Color(0xFF1E293B)
)

val GoraAccentPorcelain = GoraAccentColors(
    primaryDark = Color(0xFFE9E7E2),
    primaryLight = Color(0xFF57534E),
    containerDark = Color(0xFF26262A),
    containerLight = Color(0xFFF1EFEA),
    onContainerDark = Color(0xFFE9E7E2),
    onContainerLight = Color(0xFF44403C)
)
