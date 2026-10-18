package ru.asop.terminal.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Палитра OMEGA (промпт 019) — извлечена из fill-атрибутов макетов Figma.
 * Семантические роли + светлые подложки для статусных экранов.
 */
object OmegaColors {
    // Primary / акцент
    val Primary = Color(0xFF1D72FF)
    val PrimaryDark = Color(0xFF1A65E2)
    val PrimaryDarker = Color(0xFF0E52C3)
    val PrimaryBright = Color(0xFF1C79FF)

    // Ink / текст
    val Ink = Color(0xFF22252B)
    val InkSecondary = Color(0xFF5F5F5F)
    val InkMuted = Color(0xFF677283)

    // Фоны и поверхности
    val Background = Color(0xFFF4F5F6)
    val Surface = Color(0xFFFEFEFE)
    val SurfaceWhite = Color(0xFFFFFFFF)

    // Светло-синие подложки
    val BlueSoft = Color(0xFFE8F0FF)
    val BlueSoft2 = Color(0xFFEDF4FF)
    val BlueSoft3 = Color(0xFFD0E0FE)
    val BlueSoft4 = Color(0xFFEAF2FF)
    val BlueSoft5 = Color(0xFFCDDEFE)

    // Success
    val Success = Color(0xFF009373)
    val SuccessBg = Color(0xFFD3FFEF)

    // Warning
    val Warning = Color(0xFFC45D02)
    val WarningBg = Color(0xFFFFF0E8)

    // Error
    val Error = Color(0xFFE6163E)
    val ErrorBg = Color(0xFFFFEFEF)

    // Violet / акцент
    val Violet = Color(0xFF8355F8)
    val VioletBg = Color(0xFFF3F2FF)
}
