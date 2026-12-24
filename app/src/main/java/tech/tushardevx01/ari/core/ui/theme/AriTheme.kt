package tech.tushardevx01.ari.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.ThemeMode

val LocalAriColors = staticCompositionLocalOf<AriColorPalette> { AriLightBluePalette }

object AriTheme {
    val colors: AriColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalAriColors.current
}

@Composable
fun AriTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    accentOption: AccentOption = AccentOption.ELECTRIC_BLUE,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val palette = when {
        useDark && accentOption == AccentOption.CYAN -> AriDarkCyanPalette
        useDark && accentOption == AccentOption.ELECTRIC_BLUE -> AriDarkBluePalette
        !useDark && accentOption == AccentOption.CYAN -> AriLightCyanPalette
        else -> AriLightBluePalette
    }

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.accentPrimary,
            onPrimary = palette.onAccent,
            secondary = palette.accentSecondary,
            onSecondary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            outlineVariant = palette.borderStrong,
            error = palette.danger,
        )
    } else {
        lightColorScheme(
            primary = palette.accentPrimary,
            onPrimary = palette.onAccent,
            secondary = palette.accentSecondary,
            onSecondary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            outlineVariant = palette.borderStrong,
            error = palette.danger,
        )
    }

    CompositionLocalProvider(LocalAriColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AriTypography,
            content = content,
        )
    }
}
