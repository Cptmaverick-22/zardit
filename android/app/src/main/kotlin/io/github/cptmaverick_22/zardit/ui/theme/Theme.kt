package io.github.cptmaverick_22.zardit.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.cptmaverick_22.zardit.downloader.AccentColor
import io.github.cptmaverick_22.zardit.downloader.ThemeMode

val ZarditMotionEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

object ZarditMotion {
    const val TAB_FADE_MS = 220
    const val TAB_FADE_OUT_MS = 160
    const val CARD_REVEAL_MS = 260
    const val SHEET_SLIDE_MS = 300
    const val DIALOG_SCALE_MS = 240
    const val DOCK_MORPH_MS = 280
    const val SHIMMER_MS = 1450

    val DockSpringFloat = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val DockSpringOffset = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val DockSpringSize = spring<IntSize>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val DockIndicatorSpring = spring<Dp>(
        dampingRatio = 0.86f,
        stiffness = 420f,
    )
    val SurfaceSpringSize = spring<IntSize>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 380f,
    )
}

@Immutable
data class ZarditExtendedColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val border: Color,
    val borderStrong: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val scrim: Color,
    val activePill: Color,
    val shimmerA: Color,
    val shimmerB: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
)

private fun buildExtendedColors(
    darkTheme: Boolean,
    accentColor: AccentColor,
): ZarditExtendedColors {
    val palette = accentPaletteFor(accentColor)
    return if (darkTheme) {
        ZarditExtendedColors(
            isDark = true,
            bg = DarkBackground,
            surface = DarkSurface,
            surface2 = DarkSurfaceVariant,
            surface3 = DarkSurfaceContainerHighest,
            border = DarkOutline,
            borderStrong = DarkBorderStrong,
            text = DarkTextPrimary,
            textSecondary = DarkTextSecondary,
            textTertiary = DarkTextTertiary,
            scrim = DarkScrim,
            activePill = DarkActivePill,
            shimmerA = DarkShimmerA,
            shimmerB = DarkShimmerB,
            accent = palette.darkPrimary,
            accentSoft = palette.darkSoft,
            accentBorder = palette.border,
            onAccent = palette.darkOnPrimary,
            success = ZarditSuccess,
            warning = ZarditWarning,
            error = ZarditError,
        )
    } else {
        ZarditExtendedColors(
            isDark = false,
            bg = LightBackground,
            surface = LightSurface,
            surface2 = LightSurfaceVariant,
            surface3 = LightSurfaceContainerHighest,
            border = LightOutline,
            borderStrong = LightBorderStrong,
            text = LightTextPrimary,
            textSecondary = LightTextSecondary,
            textTertiary = LightTextTertiary,
            scrim = LightScrim,
            activePill = LightActivePill,
            shimmerA = LightShimmerA,
            shimmerB = LightShimmerB,
            accent = palette.lightPrimary,
            accentSoft = palette.lightSoft,
            accentBorder = palette.border,
            onAccent = palette.lightOnPrimary,
            success = ZarditSuccess,
            warning = ZarditWarning,
            error = ZarditError,
        )
    }
}

val LocalZarditColors = staticCompositionLocalOf {
    buildExtendedColors(darkTheme = true, accentColor = AccentColor.RED)
}

object ZarditThemeTokens {
    val colors: ZarditExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalZarditColors.current
}

internal fun buildZarditColorScheme(
    darkTheme: Boolean,
    accentColor: AccentColor = AccentColor.RED,
): ColorScheme {
    val palette = accentPaletteFor(accentColor)
    return if (darkTheme) {
        darkColorScheme(
            primary = palette.darkPrimary,
            onPrimary = palette.darkOnPrimary,
            primaryContainer = palette.darkPrimaryContainer,
            onPrimaryContainer = palette.darkOnPrimaryContainer,
            secondary = DarkTextSecondary,
            secondaryContainer = palette.darkPrimaryContainer,
            onSecondaryContainer = palette.darkOnPrimaryContainer,
            tertiary = palette.darkPrimary,
            background = DarkBackground,
            onBackground = DarkTextPrimary,
            surface = DarkSurface,
            onSurface = DarkTextPrimary,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkTextSecondary,
            surfaceContainerLowest = DarkBackground,
            surfaceContainerLow = DarkSurface,
            surfaceContainer = DarkSurface,
            surfaceContainerHigh = DarkSurfaceContainerHigh,
            surfaceContainerHighest = DarkSurfaceContainerHighest,
            surfaceTint = Color.Transparent,
            outline = DarkOutline,
            outlineVariant = DarkBorderStrong,
            error = ZarditError,
            onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = palette.lightPrimary,
            onPrimary = palette.lightOnPrimary,
            primaryContainer = palette.lightPrimaryContainer,
            onPrimaryContainer = palette.lightOnPrimaryContainer,
            secondary = LightTextSecondary,
            secondaryContainer = palette.lightPrimaryContainer,
            onSecondaryContainer = palette.lightOnPrimaryContainer,
            tertiary = palette.lightPrimary,
            background = LightBackground,
            onBackground = LightTextPrimary,
            surface = LightSurface,
            onSurface = LightTextPrimary,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightTextSecondary,
            surfaceContainerLowest = LightSurface,
            surfaceContainerLow = LightBackground,
            surfaceContainer = LightSurfaceVariant,
            surfaceContainerHigh = LightSurfaceContainerHigh,
            surfaceContainerHighest = LightSurfaceContainerHighest,
            surfaceTint = Color.Transparent,
            outline = LightOutline,
            outlineVariant = LightBorderStrong,
            error = ZarditError,
            onError = Color.White,
        )
    }
}

@Composable
fun resolveDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.AUTO -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun ZarditTheme(
    themeMode: ThemeMode = ThemeMode.AUTO,
    accentColor: AccentColor = AccentColor.RED,
    content: @Composable () -> Unit,
) {
    val darkTheme = resolveDarkTheme(themeMode)
    val colorScheme = buildZarditColorScheme(darkTheme = darkTheme, accentColor = accentColor)
    val extendedColors = buildExtendedColors(darkTheme = darkTheme, accentColor = accentColor)

    CompositionLocalProvider(LocalZarditColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
