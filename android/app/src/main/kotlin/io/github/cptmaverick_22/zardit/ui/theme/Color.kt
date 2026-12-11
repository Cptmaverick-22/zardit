package io.github.cptmaverick_22.zardit.ui.theme

import androidx.compose.ui.graphics.Color
import io.github.cptmaverick_22.zardit.downloader.AccentColor

val ZarditRed = Color(0xFFE63946)
val ZarditRedDark = Color(0xFFD62839)
val ZarditRedContainerDark = Color(0xFF4A1820)
val ZarditRedContainerLight = Color(0xFFFFDADC)

val DarkBackground = Color(0xFF0E1015)
val DarkSurface = Color(0xFF161922)
val DarkSurfaceVariant = Color(0xFF1E2330)
val DarkSurfaceContainerHigh = Color(0xFF1D222E)
val DarkSurfaceContainerHighest = Color(0xFF252B3B)
val DarkOutline = Color(0xFF2E3446)
val DarkTextPrimary = Color(0xFFF3F4F6)
val DarkTextSecondary = Color(0xFF9CA3AF)

val LightBackground = Color(0xFFF6F7FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEDEFF5)
val LightSurfaceContainerHigh = Color(0xFFEDF0F7)
val LightSurfaceContainerHighest = Color(0xFFE4E8F1)
val LightOutline = Color(0xFFD5DAE6)
val LightTextPrimary = Color(0xFF111827)
val LightTextSecondary = Color(0xFF4B5563)

internal data class AccentPalette(
    val swatch: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
)

internal fun accentPaletteFor(accent: AccentColor): AccentPalette = when (accent) {
    AccentColor.RED -> AccentPalette(
        swatch = ZarditRed,
        darkPrimary = ZarditRed,
        darkOnPrimary = Color.White,
        darkPrimaryContainer = ZarditRedContainerDark,
        darkOnPrimaryContainer = Color(0xFFFFDADC),
        lightPrimary = ZarditRedDark,
        lightOnPrimary = Color.White,
        lightPrimaryContainer = ZarditRedContainerLight,
        lightOnPrimaryContainer = Color(0xFF410008),
    )
    AccentColor.BLUE -> AccentPalette(
        swatch = Color(0xFF3B82F6),
        darkPrimary = Color(0xFF2F6FED),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF172B56),
        darkOnPrimaryContainer = Color(0xFFDBEAFE),
        lightPrimary = Color(0xFF1D4ED8),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFDBEAFE),
        lightOnPrimaryContainer = Color(0xFF1E3A8A),
    )
    AccentColor.GREEN -> AccentPalette(
        swatch = Color(0xFF22C55E),
        darkPrimary = Color(0xFF22C55E),
        darkOnPrimary = Color(0xFF052E16),
        darkPrimaryContainer = Color(0xFF123822),
        darkOnPrimaryContainer = Color(0xFFBBF7D0),
        lightPrimary = Color(0xFF15803D),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFDCFCE7),
        lightOnPrimaryContainer = Color(0xFF14532D),
    )
    AccentColor.PURPLE -> AccentPalette(
        swatch = Color(0xFF8B5CF6),
        darkPrimary = Color(0xFF7E47F5),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF2D185C),
        darkOnPrimaryContainer = Color(0xFFEDE9FE),
        lightPrimary = Color(0xFF6D28D9),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFEDE9FE),
        lightOnPrimaryContainer = Color(0xFF4C1D95),
    )
    AccentColor.TEAL -> AccentPalette(
        swatch = Color(0xFF14B8A6),
        darkPrimary = Color(0xFF14B8A6),
        darkOnPrimary = Color(0xFF042F2E),
        darkPrimaryContainer = Color(0xFF113836),
        darkOnPrimaryContainer = Color(0xFFCCFBF1),
        lightPrimary = Color(0xFF0F766E),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFCCFBF1),
        lightOnPrimaryContainer = Color(0xFF134E4A),
    )
    AccentColor.ORANGE -> AccentPalette(
        swatch = Color(0xFFF97316),
        darkPrimary = Color(0xFFF97316),
        darkOnPrimary = Color(0xFF2B1103),
        darkPrimaryContainer = Color(0xFF471E0B),
        darkOnPrimaryContainer = Color(0xFFFFEDD5),
        lightPrimary = Color(0xFFC2410C),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFFFEDD5),
        lightOnPrimaryContainer = Color(0xFF7C2D12),
    )
    AccentColor.PINK -> AccentPalette(
        swatch = Color(0xFFEC4899),
        darkPrimary = Color(0xFFE12D87),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF4B1330),
        darkOnPrimaryContainer = Color(0xFFFCE7F3),
        lightPrimary = Color(0xFFBE185D),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFFCE7F3),
        lightOnPrimaryContainer = Color(0xFF831843),
    )
}
