package com.myhealth.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.myhealth.domain.model.AppColorScheme
import com.myhealth.domain.model.ThemeMode
import com.myhealth.ui.common.dynamicColorScheme

/**
 * App theme: Material 3 with 8 curated palettes ([AppColorScheme]), Inter typography, and
 * light/dark-aware semantic colours ([LocalMyHealthColors]).
 *
 * Dynamic (wallpaper) colour is opt-in on Android: [dynamicColor] defaults to **false** and is fed
 * from `AppSettings.useDynamicColor` by `MainActivity`.
 */
@Composable
fun MyHealthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    colorScheme: AppColorScheme = AppColorScheme.FOREST_SAGE,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val resolvedScheme = (if (dynamicColor) dynamicColorScheme(darkTheme) else null)
        ?: colorSchemeFor(colorScheme, darkTheme)
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val typography = myHealthTypography()
    CompositionLocalProvider(LocalMyHealthColors provides extendedColors) {
        MaterialTheme(
            colorScheme = resolvedScheme,
            typography = typography,
            content = content,
        )
    }
}

/** `AppSettings.themeMode` → the `darkTheme` flag; `SYSTEM` follows the device setting. */
@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}
