package ru.asop.terminal.ui.siyanie

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Семантика эмблемы статуса из макета (5 состояний + ожидание). */
enum class SiyanieStatus {
    /** Ждём карту/телефон — синяя эмблема с орбитами и пульсирующими волнами. */
    NFC,
    /** Идёт операция — вращающееся кольцо. */
    PROCESSING,
    /** Успех — зелёная галка. */
    SUCCESS,
    /** Льгота — зелёная звезда. */
    BENEFIT,
    /** Отказ — красный крестик. */
    ERROR,
    /** Повторите — красная стрелка. */
    RETRY
}

private data class EmblemSkin(val palette: GlowPalette)

private fun skinFor(status: SiyanieStatus): EmblemSkin = when (status) {
    SiyanieStatus.NFC, SiyanieStatus.PROCESSING -> EmblemSkin(SiyanieGlow.Blue)
    SiyanieStatus.SUCCESS, SiyanieStatus.BENEFIT -> EmblemSkin(SiyanieGlow.Green)
    else -> EmblemSkin(SiyanieGlow.Red)
}

/**
 * Эмблема статуса — воспроизведение `Dark_B2_Эмблема_0X.svg`.
 *
 * Тайминги из CSS-экспорта:
 *  - `motion`: scale 0.84 → 1 за 35% цикла, cubic-bezier(0.45, 1.45, 0.8, 1)
 *    (с перелётом), opacity 0 → 1 к 15%;
 *  - `bloom`: opacity 1 → 0.6 — дыхание;
 *  - `ring`: поворот 720° за 2 с;
 *  - `orbit_dotted` / `orbit_satellite`: вращение ∓90° за 2 с;
 *  - `Vector` / `Vector_2` / `Vector_3`: пульсация волн NFC со сдвигом фазы.
 *
 * Важное отличие: в CSS `motion` крутится в цикле вместе со всем остальным, из-за чего
 * эмблема «выпрыгивала» бы каждые 2 секунды. Здесь pop-in проигрывается один раз
 * при смене статуса, а вращения/дыхание/пульс — бесконечно.
 */
@Composable
fun StatusEmblem(
    status: SiyanieStatus,
    modifier: Modifier = Modifier,
    size: Dp = 132.dp,
    animate: Boolean = true
) {
    val skin = remember(status) { skinFor(status) }
    val palette = skin.palette

    val cycle: Float = if (animate) {
        val transition = rememberInfiniteTransition(label = "emblem")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2000, easing = LinearEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Restart
            ),
            label = "cycle"
        ).value
    } else {
        0.4f
    }
    val breathe = 1f - abs(2f * cycle - 1f)

    val motion = remember(status) { Animatable(0.84f) }
    val appear = remember(status) { Animatable(0f) }
    LaunchedEffect(status) {
        motion.snapTo(0.84f)
        appear.snapTo(0f)
        appear.animateTo(1f, tween(300, easing = LinearEasing))
        motion.animateTo(
            targetValue = 1f,
            animationSpec = tween(700, easing = CubicBezierEasing(0.45f, 1.45f, 0.8f, 1f))
        )
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size)
                .drawBehind {
                    val r = this.size.minDimension / 2f
                    scale(motion.value * 0.96f, pivot = center) {
                        drawEmblem(
                            palette = palette,
                            status = status,
                            r = r,
                            cycle = cycle,
                            breathe = breathe,
                            alpha = appear.value
                        )
                    }
                }
        )
        if (status != SiyanieStatus.PROCESSING) {
            Icon(
                imageVector = when (status) {
                    SiyanieStatus.NFC -> Icons.Default.Contactless
                    SiyanieStatus.SUCCESS -> Icons.Default.Check
                    SiyanieStatus.BENEFIT -> Icons.Default.Star
                    SiyanieStatus.ERROR -> Icons.Default.Close
                    else -> Icons.Default.Refresh
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.34f)
            )
        }
    }
}

private fun DrawScope.drawEmblem(
    palette: GlowPalette,
    status: SiyanieStatus,
    r: Float,
    cycle: Float,
    breathe: Float,
    alpha: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    if (alpha <= 0.01f) return

    // bloom: opacity 1 → 0.6
    val bloomAlpha = (1f - 0.4f * breathe) * alpha
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                palette.accent.copy(alpha = 0.34f * bloomAlpha),
                palette.bright.copy(alpha = 0.12f * bloomAlpha),
                Color.Transparent
            ),
            center = center,
            radius = r * 1.02f
        ),
        radius = r * 1.02f,
        center = center
    )

    // ring: поворот 720° за цикл.
    rotate(degrees = cycle * 720f, pivot = center) {
        drawCircle(
            color = Color.White.copy(alpha = 0.28f * alpha),
            radius = r * 0.94f,
            center = center,
            style = Stroke(
                width = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(20.dp.toPx(), 6.dp.toPx()),
                    0f
                )
            )
        )
    }

    // orbit_dotted: −90° за цикл; тонкий пунктир.
    rotate(degrees = -cycle * 90f, pivot = center) {
        drawCircle(
            color = Color.White.copy(alpha = 0.22f * alpha),
            radius = r * 0.80f,
            center = center,
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(2.dp.toPx(), 4.dp.toPx()),
                    0f
                )
            )
        )
    }

    // orbit_satellite: +90° за цикл; спутник-точка на орбите.
    rotate(degrees = cycle * 90f, pivot = center) {
        val satRadius = r * 0.80f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, palette.bright),
                center = Offset(center.x + satRadius, center.y),
                radius = 5.dp.toPx()
            ),
            radius = 3.2.dp.toPx(),
            center = Offset(center.x + satRadius, center.y),
            alpha = 0.9f * alpha
        )
    }

    // Стеклянный шар.
    val orbRadius = r * 0.66f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                palette.bright.copy(alpha = 0.98f),
                palette.accent,
                palette.deep
            ),
            center = Offset(center.x - orbRadius * 0.25f, center.y - orbRadius * 0.45f),
            radius = orbRadius * 1.75f
        ),
        radius = orbRadius,
        center = center,
        alpha = alpha
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.16f * alpha),
        radius = orbRadius * 0.96f,
        center = center,
        style = Stroke(width = 1.dp.toPx())
    )
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.26f * alpha), Color.Transparent)
        ),
        topLeft = Offset(center.x - orbRadius * 0.62f, center.y - orbRadius * 0.86f),
        size = Size(orbRadius * 1.24f, orbRadius * 0.55f),
        cornerRadius = CornerRadius(orbRadius * 0.62f, orbRadius * 0.62f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, palette.deep.copy(alpha = 0.55f * alpha)),
            center = Offset(center.x, center.y + orbRadius * 0.2f),
            radius = orbRadius * 1.05f
        ),
        radius = orbRadius,
        center = center
    )

    when (status) {
        SiyanieStatus.PROCESSING -> {
            drawArc(
                color = Color.White.copy(alpha = 0.92f * alpha),
                startAngle = cycle * 360f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(center.x - orbRadius * 0.46f, center.y - orbRadius * 0.46f),
                size = Size(orbRadius * 0.92f, orbRadius * 0.92f),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        // Vector / Vector_2 / Vector_3 — пульсирующие дуги NFC вокруг иконки.
        SiyanieStatus.NFC -> {
            drawNfcWaves(center, orbRadius, cycle, alpha)
        }
        else -> Unit
    }
}

private fun DrawScope.drawNfcWaves(
    center: Offset,
    orbRadius: Float,
    cycle: Float,
    alpha: Float
) {
    // kf_Vector: 0.35 → 1 (10%) → 0.35 (32.5%) → 1 (90%);
    // kf_Vector_2: пик на 22.5%; kf_Vector_3: пик на 35%.
    val waveAlpha = { peak: Float ->
        val d = abs(((cycle - peak + 1f) % 1f + 0.5f) % 1f - 0.5f)
        val k = (1f - d / 0.34f).coerceIn(0f, 1f)
        0.35f + 0.65f * k
    }
    val specs = listOf(0.0f to 0.36f, 0.225f to 0.44f, 0.35f to 0.52f)
    specs.forEach { (peak, radiusFactor) ->
        val a = waveAlpha(peak) * alpha * 0.55f
        drawCircle(
            color = Color.White.copy(alpha = a),
            radius = orbRadius * radiusFactor * 2f,
            center = center,
            style = Stroke(width = 1.2.dp.toPx())
        )
    }
}
