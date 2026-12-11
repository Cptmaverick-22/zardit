package io.github.cptmaverick_22.zardit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.cptmaverick_22.zardit.downloader.AccentColor
import io.github.cptmaverick_22.zardit.downloader.ThemeMode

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
            secondary = Color(0xFF8B95A8),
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
        )
    } else {
        lightColorScheme(
            primary = palette.lightPrimary,
            onPrimary = palette.lightOnPrimary,
            primaryContainer = palette.lightPrimaryContainer,
            onPrimaryContainer = palette.lightOnPrimaryContainer,
            secondary = Color(0xFF4B5563),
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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
