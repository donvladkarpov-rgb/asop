package ru.asop.terminal.ui.siyanie

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Экран пассажирского tap'а в стиле «Сияние Pro».
 *
 * Разметка повторяет кадры B2-01…B2-08:
 *  - ожидание: стрелка вверх + крупный заголовок + (опционально) карточка QR;
 *  - результат: эмблема статуса, заголовок, крупное число, чип-плашка.
 */
@Composable
fun PassengerTapView(
    ui: PassengerTapUi,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlowBackdrop(palette = ui.tone, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
        ) {
            Spacer(Modifier.height(18.dp))

            if (ui.showExit) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SiyanieArrowUp(onClick = onExit)
                }
                Spacer(Modifier.height(18.dp))
            }

            if (ui.emblem != null) {
                Spacer(Modifier.height(6.dp))
                StatusEmblem(
                    status = ui.emblem.status,
                    size = ui.emblem.size,
                    modifier = Modifier.padding(start = 2.dp)
                )
                Spacer(Modifier.height(22.dp))
            }

            Text(
                text = ui.headline,
                style = MaterialTheme.typography.displayMedium,
                color = SiyanieColors.TextPrimary
            )

            ui.bigValue?.let { value ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 64.sp,
                        lineHeight = 66.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = ui.bigValueColor
                )
            }

            ui.chip?.let { chip ->
                Spacer(Modifier.height(16.dp))
                Text(
                    text = chip,
                    style = MaterialTheme.typography.headlineMedium,
                    color = ui.chipColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(ui.chipColor.copy(alpha = 0.14f))
                        .border(
                            BorderStroke(1.dp, ui.chipColor.copy(alpha = 0.55f)),
                            RoundedCornerShape(22.dp)
                        )
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }

            ui.note?.let { note ->
                Spacer(Modifier.height(14.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.titleLarge,
                    color = SiyanieColors.TextMuted
                )
            }

            if (ui.qrUrl != null) {
                Spacer(Modifier.weight(1f))
                SiyanieQrCard(url = ui.qrUrl, modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(18.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Производная модель экрана пассажира — считается из состояния SessionFlowViewModel. */
data class PassengerTapUi(
    val tone: GlowPalette,
    val headline: String,
    val emblem: EmblemSpec? = null,
    val bigValue: String? = null,
    val bigValueColor: Color = SiyanieColors.TextPrimary,
    val chip: String? = null,
    val chipColor: Color = SiyanieColors.SuccessBright,
    val note: String? = null,
    val qrUrl: String? = null,
    val showExit: Boolean = true
)

data class EmblemSpec(val status: SiyanieStatus, val size: androidx.compose.ui.unit.Dp = 176.dp)

/**
 * Стрелка «вверх» из `arrow_up.svg`: толстая обводка (stroke 20 при viewBox 160),
 * скруглённые концы, лёгкое подпрыгивание — 10 раз по 0.8 с за 8-секундный цикл,
 * амплитуда 7 единиц viewBox.
 *
 * Геометрия взята из SVG как есть: ствол (36.667, 90) → (36.667, 0) и голова
 * (73.333, 36.667) → (36.667, 0) → (0, 36.667), всё со сдвигом (43.334, 36.667).
 */
@Composable
fun SiyanieArrowUp(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 64.dp
) {
    val transition = rememberInfiniteTransition(label = "arrow-up")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                8000,
                easing = androidx.compose.animation.core.LinearEasing
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "bounce"
    )
    val phase = (t * 10f) % 1f
    // 7 единиц viewBox (из 160) → в dp от размера стрелки.
    val amplitude = size.value * 7f / 160f
    val dy = (-amplitude * kotlin.math.sin(phase * Math.PI.toFloat())).dp

    Box(
        modifier = modifier
            .size(size + 20.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .graphicsLayer { translationY = dy.toPx() }
    ) {
        androidx.compose.foundation.Canvas(
            Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            val u = this.size.minDimension / 160f
            val strokeWidth = 20f * u
            val ox = 43.334f * u
            val oy = 36.667f * u
            val tip = Offset(ox + 36.667f * u, oy)
            // ствол
            drawLine(
                color = Color.White,
                start = Offset(ox + 36.667f * u, oy + 90f * u),
                end = tip,
                strokeWidth = strokeWidth,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
            // голова
            drawLine(
                color = Color.White,
                start = Offset(ox + 73.333f * u, oy + 36.667f * u),
                end = tip,
                strokeWidth = strokeWidth,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(ox, oy + 36.667f * u),
                end = tip,
                strokeWidth = strokeWidth,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
    }
}

/** Карточка «Оплата по QR» — белый QR в тёмной рамке со скобками. */
@Composable
fun SiyanieQrCard(url: String, modifier: Modifier = Modifier) {
    val bitmap = remember(url) {
        runCatching {
            val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
                url,
                com.google.zxing.BarcodeFormat.QR_CODE,
                640,
                640
            )
            val bmp = android.graphics.Bitmap.createBitmap(
                matrix.width,
                matrix.height,
                android.graphics.Bitmap.Config.ARGB_8888
            )
            val black = android.graphics.Color.BLACK
            val white = android.graphics.Color.WHITE
            for (x in 0 until matrix.width) {
                for (y in 0 until matrix.height) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) black else white)
                }
            }
            bmp
        }.getOrNull()
    }

    Column(
        modifier = modifier
            .width(300.dp)
            .clip(RoundedCornerShape(SiyanieDimens.RadiusCard))
            .background(SiyanieColors.Surface)
            .border(BorderStroke(1.dp, SiyanieColors.Stroke), RoundedCornerShape(SiyanieDimens.RadiusCard))
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Фискальный чек",
            style = MaterialTheme.typography.headlineSmall,
            color = SiyanieColors.TextSecondary
        )
        Spacer(Modifier.height(14.dp))
        Box(contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "QR",
                    modifier = Modifier
                        .size(216.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(8.dp)
                )
            } else {
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = SiyanieColors.ErrorBright,
                    textAlign = TextAlign.Center
                )
            }
            Box(
                modifier = Modifier
                    .size(232.dp)
                    .background(Color.Transparent)
            ) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val strokeWidth = 2.dp.toPx()
                    val color = SiyanieColors.Cyan.copy(alpha = 0.75f)
                    val len = 26.dp.toPx()
                    // Четыре уголка-скобки.
                    drawLine(color, Offset(0f, 0f), Offset(len, 0f), strokeWidth)
                    drawLine(color, Offset(0f, 0f), Offset(0f, len), strokeWidth)
                    drawLine(color, Offset(size.width, 0f), Offset(size.width - len, 0f), strokeWidth)
                    drawLine(color, Offset(size.width, 0f), Offset(size.width, len), strokeWidth)
                    drawLine(color, Offset(0f, size.height), Offset(len, size.height), strokeWidth)
                    drawLine(color, Offset(0f, size.height), Offset(0f, size.height - len), strokeWidth)
                    drawLine(color, Offset(size.width, size.height), Offset(size.width - len, size.height), strokeWidth)
                    drawLine(color, Offset(size.width, size.height), Offset(size.width, size.height - len), strokeWidth)
                }
            }
        }
    }
}
