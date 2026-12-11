package ru.asop.terminal.ui.siyanie

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SiyanieScheme = darkColorScheme(
    primary = SiyanieColors.Primary,
    onPrimary = SiyanieColors.TextPrimary,
    primaryContainer = SiyanieColors.PrimaryDeep,
    onPrimaryContainer = SiyanieColors.LightBlue,
    secondary = SiyanieColors.Cyan,
    onSecondary = SiyanieColors.Bg,
    secondaryContainer = SiyanieColors.BgDeep2,
    onSecondaryContainer = SiyanieColors.TextSecondary,
    tertiary = SiyanieColors.Success,
    onTertiary = SiyanieColors.Bg,
    background = SiyanieColors.Bg,
    onBackground = SiyanieColors.TextPrimary,
    surface = SiyanieColors.Surface,
    onSurface = SiyanieColors.TextPrimary,
    surfaceVariant = SiyanieColors.SurfaceSunken,
    onSurfaceVariant = SiyanieColors.TextMuted,
    outline = SiyanieColors.StrokeStrong,
    outlineVariant = SiyanieColors.Stroke,
    error = SiyanieColors.Error,
    onError = SiyanieColors.TextPrimary,
    errorContainer = SiyanieColors.ErrorDeep,
    onErrorContainer = SiyanieColors.ErrorBright
)

/**
 * Типографика из макета: крупный жирный заголовок, разреженные подписи полей.
 * Гарнитура — системная (Roboto): в SVG текст в путях, отдельный ttf не приложен.
 */
private val SiyanieTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-1).sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.8).sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    )
)

private val SiyanieShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(SiyanieDimens.RadiusCard),
    extraLarge = RoundedCornerShape(SiyanieDimens.RadiusSheet)
)

/** Локальная тёмная тема для сценариев «Сияние Pro». Глобальную тему не трогаем. */
@Composable
fun SiyanieTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SiyanieScheme,
        typography = SiyanieTypography,
        shapes = SiyanieShapes,
        content = content
    )
}
