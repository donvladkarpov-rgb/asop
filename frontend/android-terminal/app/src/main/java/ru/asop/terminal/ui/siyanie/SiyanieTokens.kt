package ru.asop.terminal.ui.siyanie

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Палитра темы «Сияние Pro» (дизайн terminal/Сияние Pro).
 *
 * Все значения вытащены из fill/stop-color исходного SVG — не подбирались на глаз.
 * Тема тёмная, применяется только к трём сценариям (пассажир / открытие маршрута /
 * закрытие маршрута) через [SiyanieTheme]; остальное приложение остаётся в светлой OMEGA.
 */
object SiyanieColors {

    // --- Подложка ---
    val Bg = Color(0xFF010208)
    val BgDeep = Color(0xFF050A1E)
    val BgDeep2 = Color(0xFF071334)

    // --- Стеклянные поверхности ---
    val Surface = Color(0xE60B0D18)
    val SurfaceElevated = Color(0xF211131F)
    val SurfaceSunken = Color(0xCC07091A)
    val Stroke = Color(0x1AFFFFFF)
    val StrokeStrong = Color(0x33FFFFFF)
    val Gloss = Color(0x14FFFFFF)

    // --- Текст ---
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF9CD8FF)
    val TextMuted = Color(0x99FFFFFF)
    val TextDisabled = Color(0x59FFFFFF)

    // --- Акценты ---
    val Primary = Color(0xFF2F6BFF)
    val PrimaryBright = Color(0xFF4C8DFF)
    val PrimaryDeep = Color(0xFF1C43D6)
    val Cyan = Color(0xFF22D3FF)
    val LightBlue = Color(0xFFCFE2FF)
    val Violet = Color(0xFF6B4BFF)

    // --- Статусы ---
    val Success = Color(0xFF10C98A)
    val SuccessBright = Color(0xFF8DFFD2)
    val SuccessGlow = Color(0xFF7CFFCB)
    val SuccessDeep = Color(0xFF045B40)

    val Error = Color(0xFFFF2D55)
    val ErrorBright = Color(0xFFFFA3B3)
    val ErrorGlow = Color(0xFFFF4D6A)
    val ErrorDeep = Color(0xFF300C1A)

    val Warning = Color(0xFFFFB020)
}

/** Набор из трёх цветов для «сияния» подложки и эмблемы. */
data class GlowPalette(
    val bright: Color,
    val accent: Color,
    val deep: Color,
    /** Второй акцент — даёт диагональный перелив как в макете. */
    val secondary: Color = accent
)

object SiyanieGlow {
    val Blue = GlowPalette(
        bright = SiyanieColors.Cyan,
        accent = SiyanieColors.Primary,
        deep = SiyanieColors.BgDeep,
        secondary = SiyanieColors.Violet
    )
    val Green = GlowPalette(
        bright = SiyanieColors.SuccessBright,
        accent = SiyanieColors.Success,
        deep = Color(0xFF02120C),
        secondary = Color(0xFF10C98A)
    )
    val Red = GlowPalette(
        bright = SiyanieColors.ErrorBright,
        accent = SiyanieColors.Error,
        deep = Color(0xFF160309),
        secondary = Color(0xFFA21CAF)
    )
    val Neutral = GlowPalette(
        bright = SiyanieColors.Cyan,
        accent = SiyanieColors.Primary,
        deep = SiyanieColors.BgDeep,
        secondary = SiyanieColors.Violet
    )
}

/** Радиусы: в макете 720px-кадр, значит 1dp = 2px (xhdpi). */
object SiyanieDimens {
    val ScreenPadding = 20.dp
    val FieldHeight = 56.dp
    val ButtonHeight = 56.dp
    val RadiusField = 28.dp
    val RadiusCard = 28.dp
    val RadiusSheet = 32.dp
    val Gap = 12.dp
}
