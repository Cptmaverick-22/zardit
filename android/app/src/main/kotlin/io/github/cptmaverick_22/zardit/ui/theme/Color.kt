package io.github.cptmaverick_22.zardit.ui.theme

import androidx.compose.ui.graphics.Color
import io.github.cptmaverick_22.zardit.downloader.AccentColor

// Core accent default (Red)
val ZarditRed = Color(0xFFE11D48)

// Semantic status colors
val ZarditSuccess = Color(0xFF10B981)
val ZarditWarning = Color(0xFFF59E0B)
val ZarditError = Color(0xFFF43F5E)

// Dark palette (zp* tokens)
val DarkBackground = Color(0xFF0B0C10)
val DarkSurface = Color(0xFF13151B)
val DarkSurfaceVariant = Color(0xFF1A1D26)
val DarkSurfaceContainerHigh = Color(0xFF171A22)
val DarkSurfaceContainerHighest = Color(0xFF222632)
val DarkOutline = Color.White.copy(alpha = 0.07f)
val DarkBorderStrong = Color.White.copy(alpha = 0.13f)
val DarkTextPrimary = Color(0xFFF4F5F8)
val DarkTextSecondary = Color(0xFFA2A9B8)
val DarkTextTertiary = Color(0xFF6E7687)
val DarkScrim = Color.Black.copy(alpha = 0.65f)
val DarkActivePill = Color.White.copy(alpha = 0.11f)
val DarkShimmerA = Color(0xFF171A22)
val DarkShimmerB = Color(0xFF232734)

// Light palette (zp* tokens)
val LightBackground = Color(0xFFF6F7F9)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEEF0F4)
val LightSurfaceContainerHigh = Color(0xFFFFFFFF)
val LightSurfaceContainerHighest = Color(0xFFE3E6EC)
val LightOutline = Color(0xFF0F172A).copy(alpha = 0.075f)
val LightBorderStrong = Color(0xFF0F172A).copy(alpha = 0.14f)
val LightTextPrimary = Color(0xFF0F131B)
val LightTextSecondary = Color(0xFF4E5666)
val LightTextTertiary = Color(0xFF778091)
val LightScrim = Color(0xFF0A0C12).copy(alpha = 0.42f)
val LightActivePill = Color(0xFF0F172A).copy(alpha = 0.075f)
val LightShimmerA = Color(0xFFE8EBF0)
val LightShimmerB = Color(0xFFF3F5F8)

internal data class AccentPalette(
    val swatch: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
    val darkSoft: Color,
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val lightSoft: Color,
    val border: Color,
)

internal fun accentPaletteFor(accent: AccentColor): AccentPalette = when (accent) {
    AccentColor.RED -> AccentPalette(
        swatch = Color(0xFFE11D48),
        darkPrimary = Color(0xFFE11D48),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF341622),
        darkOnPrimaryContainer = Color(0xFFFDA4AF),
        darkSoft = Color(0xFFE11D48).copy(alpha = 0.16f),
        lightPrimary = Color(0xFFE11D48),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFFCE8ED),
        lightOnPrimaryContainer = Color(0xFF881337),
        lightSoft = Color(0xFFE11D48).copy(alpha = 0.10f),
        border = Color(0xFFE11D48).copy(alpha = 0.36f),
    )
    AccentColor.BLUE -> AccentPalette(
        swatch = Color(0xFF2563EB),
        darkPrimary = Color(0xFF2563EB),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF162441),
        darkOnPrimaryContainer = Color(0xFFBFDBFE),
        darkSoft = Color(0xFF2563EB).copy(alpha = 0.18f),
        lightPrimary = Color(0xFF2563EB),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFE9EFFD),
        lightOnPrimaryContainer = Color(0xFF1E3A8A),
        lightSoft = Color(0xFF2563EB).copy(alpha = 0.10f),
        border = Color(0xFF2563EB).copy(alpha = 0.36f),
    )
    AccentColor.GREEN -> AccentPalette(
        swatch = Color(0xFF16A34A),
        darkPrimary = Color(0xFF16A34A),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF132E23),
        darkOnPrimaryContainer = Color(0xFFBBF7D0),
        darkSoft = Color(0xFF16A34A).copy(alpha = 0.18f),
        lightPrimary = Color(0xFF16A34A),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFE8F6ED),
        lightOnPrimaryContainer = Color(0xFF14532D),
        lightSoft = Color(0xFF16A34A).copy(alpha = 0.10f),
        border = Color(0xFF16A34A).copy(alpha = 0.36f),
    )
    AccentColor.PURPLE -> AccentPalette(
        swatch = Color(0xFF7C3AED),
        darkPrimary = Color(0xFF7C3AED),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF261C41),
        darkOnPrimaryContainer = Color(0xFFDDD6FE),
        darkSoft = Color(0xFF7C3AED).copy(alpha = 0.18f),
        lightPrimary = Color(0xFF7C3AED),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFF2EBFD),
        lightOnPrimaryContainer = Color(0xFF4C1D95),
        lightSoft = Color(0xFF7C3AED).copy(alpha = 0.10f),
        border = Color(0xFF7C3AED).copy(alpha = 0.36f),
    )
    AccentColor.TEAL -> AccentPalette(
        swatch = Color(0xFF0D9488),
        darkPrimary = Color(0xFF0D9488),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF122C2F),
        darkOnPrimaryContainer = Color(0xFF99F6E4),
        darkSoft = Color(0xFF0D9488).copy(alpha = 0.18f),
        lightPrimary = Color(0xFF0D9488),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFE7F4F3),
        lightOnPrimaryContainer = Color(0xFF134E4A),
        lightSoft = Color(0xFF0D9488).copy(alpha = 0.10f),
        border = Color(0xFF0D9488).copy(alpha = 0.36f),
    )
    AccentColor.ORANGE -> AccentPalette(
        swatch = Color(0xFFEA580C),
        darkPrimary = Color(0xFFEA580C),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF392118),
        darkOnPrimaryContainer = Color(0xFFFED7AA),
        darkSoft = Color(0xFFEA580C).copy(alpha = 0.18f),
        lightPrimary = Color(0xFFEA580C),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFFDEEE7),
        lightOnPrimaryContainer = Color(0xFF7C2D12),
        lightSoft = Color(0xFFEA580C).copy(alpha = 0.10f),
        border = Color(0xFFEA580C).copy(alpha = 0.36f),
    )
    AccentColor.PINK -> AccentPalette(
        swatch = Color(0xFFDB2777),
        darkPrimary = Color(0xFFDB2777),
        darkOnPrimary = Color.White,
        darkPrimaryContainer = Color(0xFF37182B),
        darkOnPrimaryContainer = Color(0xFFFBCFE8),
        darkSoft = Color(0xFFDB2777).copy(alpha = 0.18f),
        lightPrimary = Color(0xFFDB2777),
        lightOnPrimary = Color.White,
        lightPrimaryContainer = Color(0xFFFCE9F1),
        lightOnPrimaryContainer = Color(0xFF831843),
        lightSoft = Color(0xFFDB2777).copy(alpha = 0.10f),
        border = Color(0xFFDB2777).copy(alpha = 0.36f),
    )
}
