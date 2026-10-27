package ru.asop.krs.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = OmegaColors.Primary,
    onPrimary = Color.White,
    surface = OmegaColors.Surface,
    background = OmegaColors.Background,
    onBackground = OmegaColors.Ink,
    onSurface = OmegaColors.Ink,
    error = OmegaColors.Error
)

private val DarkColors = darkColorScheme(
    primary = OmegaColors.Primary,
    onPrimary = Color.White,
    surface = Color(0xFF1F2937),
    background = Color(0xFF111827),
    onBackground = Color.White,
    onSurface = Color.White,
    error = OmegaColors.Error
)

@Composable
fun AsopKrsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content
    )
}
