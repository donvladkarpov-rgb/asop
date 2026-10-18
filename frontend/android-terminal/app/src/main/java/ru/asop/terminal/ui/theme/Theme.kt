package ru.asop.terminal.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = OmegaColors.Primary,
    onPrimary = OmegaColors.SurfaceWhite,
    primaryContainer = OmegaColors.BlueSoft,
    onPrimaryContainer = OmegaColors.PrimaryDarker,
    secondary = OmegaColors.Violet,
    onSecondary = OmegaColors.SurfaceWhite,
    secondaryContainer = OmegaColors.VioletBg,
    onSecondaryContainer = OmegaColors.Violet,
    tertiary = OmegaColors.Success,
    onTertiary = OmegaColors.SurfaceWhite,
    tertiaryContainer = OmegaColors.SuccessBg,
    onTertiaryContainer = OmegaColors.Success,
    background = OmegaColors.Background,
    onBackground = OmegaColors.Ink,
    surface = OmegaColors.Surface,
    onSurface = OmegaColors.Ink,
    surfaceVariant = OmegaColors.Background,
    onSurfaceVariant = OmegaColors.InkSecondary,
    error = OmegaColors.Error,
    onError = OmegaColors.SurfaceWhite,
    errorContainer = OmegaColors.ErrorBg,
    onErrorContainer = OmegaColors.Error,
    outline = OmegaColors.InkMuted,
    outlineVariant = OmegaColors.InkSecondary,
)


private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun AsopTerminalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = OmegaTypography,
        shapes = AppShapes,
        content = content
    )
}
