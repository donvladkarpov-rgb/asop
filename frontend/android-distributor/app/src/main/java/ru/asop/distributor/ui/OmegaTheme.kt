package ru.asop.distributor.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Палитра OMEGA (промпт 019) — единый стиль терминала и дистрибьютора.
object OmegaColors {
    val Primary = Color(0xFF1D72FF)
    val PrimaryDark = Color(0xFF1A65E2)
    val PrimaryDarker = Color(0xFF0E52C3)
    val Ink = Color(0xFF22252B)
    val InkSecondary = Color(0xFF5F5F5F)
    val InkMuted = Color(0xFF677283)
    val Background = Color(0xFFF4F5F6)
    val Surface = Color(0xFFFEFEFE)
    val BlueSoft = Color(0xFFE8F0FF)
    val Success = Color(0xFF009373)
    val SuccessBg = Color(0xFFD3FFEF)
    val Warning = Color(0xFFC45D02)
    val WarningBg = Color(0xFFFFF0E8)
    val Error = Color(0xFFE6163E)
    val ErrorBg = Color(0xFFFFEFEF)
    val Violet = Color(0xFF8355F8)
}

private val OmegaColorsScheme = lightColorScheme(
    primary = OmegaColors.Primary,
    onPrimary = Color.White,
    primaryContainer = OmegaColors.BlueSoft,
    onPrimaryContainer = OmegaColors.PrimaryDarker,
    secondary = OmegaColors.Violet,
    onSecondary = Color.White,
    tertiary = OmegaColors.Success,
    onTertiary = Color.White,
    tertiaryContainer = OmegaColors.SuccessBg,
    onTertiaryContainer = OmegaColors.Success,
    background = OmegaColors.Background,
    onBackground = OmegaColors.Ink,
    surface = OmegaColors.Surface,
    onSurface = OmegaColors.Ink,
    surfaceVariant = OmegaColors.Background,
    onSurfaceVariant = OmegaColors.InkSecondary,
    error = OmegaColors.Error,
    onError = Color.White,
    errorContainer = OmegaColors.ErrorBg,
    onErrorContainer = OmegaColors.Error,
)

private val OmegaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun DistributorOmegaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OmegaColorsScheme,
        typography = DistributorTypography,
        shapes = OmegaShapes,
        content = content
    )
}
