package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.prefs.AppThemeMode

val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val LightNewsprintColorScheme = lightColorScheme(
    primary = EditorialBurgundy,
    onPrimary = Color.White,
    primaryContainer = EditorialBurgundyLight,
    onPrimaryContainer = EditorialBurgundyDark,
    secondary = Color(0xFF5D534A),
    onSecondary = Color.White,
    tertiary = MastheadLightInk,
    onTertiary = Color.White,
    background = NewsprintCream,
    onBackground = InkBlack,
    surface = NewsprintPaper,
    onSurface = InkBlack,
    surfaceVariant = NewsprintVariant,
    onSurfaceVariant = MutedSepia,
    outline = NewsprintRule
)

private val DarkEditorialColorScheme = darkColorScheme(
    primary = EditorialBurgundyDarkMode,
    onPrimary = Color.White,
    primaryContainer = EditorialBurgundyContainerDark,
    onPrimaryContainer = EditorialBurgundyOutlineDark,
    secondary = Color(0xFF9C9386),
    onSecondary = DarkHeaderCharcoal,
    tertiary = MastheadVividDark,
    onTertiary = Color.White,
    background = DarkDeskBackground,
    onBackground = DarkInkPrimary,
    surface = DarkHeaderCharcoal,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkSurfaceElevated,
    onSurfaceVariant = DarkInkMuted,
    outline = DarkRule
)

@Composable
fun isThemeModeDark(themeMode: AppThemeMode): Boolean {
    return when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkEditorialColorScheme else LightNewsprintColorScheme
    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
