package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightNewsprintColorScheme = lightColorScheme(
    primary = EditorialBurgundy,
    onPrimary = Color.White,
    primaryContainer = EditorialBurgundyLight,
    onPrimaryContainer = EditorialBurgundyDark,
    secondary = Color(0xFF5D534A),
    onSecondary = Color.White,
    background = NewsprintCream,
    onBackground = InkBlack,
    surface = NewsprintPaper,
    onSurface = InkBlack,
    surfaceVariant = NewsprintVariant,
    onSurfaceVariant = MutedSepia,
    outline = NewsprintRule
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = LightNewsprintColorScheme,
        typography = Typography,
        content = content
    )
}
