package ru.asop.terminal.ui.siyanie

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min

/**
 * Фон «Сияние Pro» — воспроизведение анимации из `Dark_B2_Фон_01/02/03.svg`.
 *
 * Тайминги взяты из CSS-экспорта Figma: все слои живут в 2-секундном цикле,
 * linear. Значения свойств (смещения/масштабы/прозрачности) перенесены как есть,
 * см. kf_* в исходных SVG.
 *
 * Отличие от CSS: там цикл односторонний (`0% → 100%`, без `alternate`), из-за чего
 * каждые 2 с был бы рывок в начало. Здесь та же кривая проигрывается «туда-обратно»
 * (triangle wave) — так движение читается как дыхание, а не как сброс.
 * Риплы, наоборот, идут односторонним циклом со сдвигом фаз, как в SVG
 * (у `ripple_2` там даже есть явный reset на 50%).
 *
 * БЕЗ Modifier.blur — F20 работает на Android 10 (API 29), RenderEffect недоступен.
 */
@Composable
fun GlowBackdrop(
    palette: GlowPalette = SiyanieGlow.Blue,
    animate: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val cycle: Float = if (animate) {
        val transition = rememberInfiniteTransition(label = "siyanie-bg")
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
        0.3f
    }
    // Пинг-понг по той же 2-секундной кривой.
    val breathe = 1f - abs(2f * cycle - 1f)

    val grain = remember { GrainTexture.bitmap() }
    val grainPaint = remember(grain) {
        android.graphics.Paint().apply {
            isAntiAlias = false
            alpha = 90
            shader = android.graphics.BitmapShader(
                grain,
                android.graphics.Shader.TileMode.REPEAT,
                android.graphics.Shader.TileMode.REPEAT
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(SiyanieColors.Bg)
                drawReaderLayers(palette, breathe)
                drawAuroraBands(palette, breathe)
                drawRipples(palette, cycle)
                drawEdgeFade(palette)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, grainPaint)
                }
                drawRect(
                    Brush.verticalGradient(
                        0.45f to Color.Transparent,
                        1f to SiyanieColors.Bg.copy(alpha = 0.92f)
                    )
                )
            }
    ) {
        content()
    }
}

/** kf_reader_glow: scale 1 → 1.12, opacity 1 → 0.75. kf_reader_beam: 1 → 1.18 / 1 → 0.55. */
private fun DrawScope.drawReaderLayers(palette: GlowPalette, p: Float) {
    val glowScale = 1f + 0.12f * p
    val glowAlpha = 1f - 0.25f * p
    val beamScale = 1f + 0.18f * p
    val beamAlpha = 1f - 0.45f * p

    val glowCenter = Offset(size.width * 0.57f, size.height * 0.115f)
    val glowRadius = size.width * 0.62f
    scale(glowScale, glowScale, pivot = glowCenter) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.accent.copy(alpha = 0.45f * glowAlpha),
                    palette.secondary.copy(alpha = 0.22f * glowAlpha),
                    Color.Transparent
                ),
                center = glowCenter,
                radius = glowRadius
            ),
            radius = glowRadius,
            center = glowCenter
        )
    }

    val beamCenter = Offset(size.width * 0.21f, size.height * 0.30f)
    val beamRadius = size.width * 0.5f
    scale(beamScale, beamScale, pivot = beamCenter) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.bright.copy(alpha = 0.28f * beamAlpha),
                    Color.Transparent
                ),
                center = beamCenter,
                radius = beamRadius
            ),
            radius = beamRadius,
            center = beamCenter
        )
    }
}

/**
 * Авроры. Значения из kf_aurora_*: смещение по X/Y, поворот, scaleX и opacity.
 * Пивоты — из translate(...) в исходных keyframes (система координат 720×1280).
 */
private fun DrawScope.drawAuroraBands(palette: GlowPalette, p: Float) {
    val sx = size.width / 720f
    val sy = size.height / 1280f

    fun band(
        pivot: Offset,
        topLeft: Offset,
        width: Float,
        height: Float,
        dxFrom: Float, dxTo: Float,
        dyFrom: Float, dyTo: Float,
        rotFrom: Float, rotTo: Float,
        scaleFrom: Float, scaleTo: Float,
        alphaFrom: Float, alphaTo: Float,
        colors: List<Color>
    ) {
        val dx = (dxFrom + (dxTo - dxFrom) * p) * sx
        val dy = (dyFrom + (dyTo - dyFrom) * p) * sy
        val rot = rotFrom + (rotTo - rotFrom) * p
        val sc = scaleFrom + (scaleTo - scaleFrom) * p
        val alpha = alphaFrom + (alphaTo - alphaFrom) * p
        withTransform({
            translate(dx, dy)
            translate(pivot.x, pivot.y)
            rotate(rot, pivot = Offset.Zero)
            scale(sc, 1f, pivot = Offset.Zero)
            translate(-pivot.x, -pivot.y)
        }) {
            drawRoundRect(
                brush = Brush.linearGradient(colors),
                topLeft = topLeft,
                size = Size(width * sx, height * sy),
                cornerRadius = CornerRadius(height * sy / 2f),
                alpha = alpha.coerceIn(0f, 1f)
            )
        }
    }

    // aurora_low: dx 0→-90, rotate 0→-0.052rad (-3°), scaleX 1→1.1, opacity 0.7→1
    band(
        pivot = Offset(564f * sx, 32f * sy),
        topLeft = Offset(150f * sx, 20f * sy),
        width = 900f, height = 70f,
        dxFrom = 0f, dxTo = -90f,
        dyFrom = 0f, dyTo = 0f,
        rotFrom = 0f, rotTo = -3.0f,
        scaleFrom = 1f, scaleTo = 1.1f,
        alphaFrom = 0.55f, alphaTo = 0.75f,
        colors = listOf(Color.Transparent, palette.bright.copy(alpha = 0.35f), Color.Transparent)
    )

    // aurora_3: dx 160→0, dy 0→30, rotate 0.07→0rad, scaleX 1.2→1, opacity 1→0.8
    band(
        pivot = Offset(626f * sx, 45f * sy),
        topLeft = Offset(120f * sx, 60f * sy),
        width = 980f, height = 110f,
        dxFrom = 160f, dxTo = 0f,
        dyFrom = 0f, dyTo = 30f,
        rotFrom = 4.0f, rotTo = 0f,
        scaleFrom = 1.2f, scaleTo = 1f,
        alphaFrom = 0.75f, alphaTo = 0.55f,
        colors = listOf(Color.Transparent, palette.bright.copy(alpha = 0.30f), palette.accent.copy(alpha = 0.20f), Color.Transparent)
    )

    // aurora_2: dx 0→130, dy -36→0, rotate 0→0.087rad, scaleX 1→0.88, opacity 0.875→1
    band(
        pivot = Offset(571f * sx, 217f * sy),
        topLeft = Offset(60f * sx, 150f * sy),
        width = 1000f, height = 150f,
        dxFrom = 0f, dxTo = 130f,
        dyFrom = -36f, dyTo = 0f,
        rotFrom = 0f, rotTo = 5f,
        scaleFrom = 1f, scaleTo = 0.88f,
        alphaFrom = 0.55f, alphaTo = 0.70f,
        colors = listOf(Color.Transparent, palette.accent.copy(alpha = 0.26f), palette.secondary.copy(alpha = 0.22f), Color.Transparent)
    )

    // aurora_1: dx -120→0, dy 0→26, rotate 0→-0.07rad, scaleX 0.85→1, opacity 1→0.6
    band(
        pivot = Offset(565f * sx, 160f * sy),
        topLeft = Offset(120f * sx, 95f * sy),
        width = 940f, height = 100f,
        dxFrom = -120f, dxTo = 0f,
        dyFrom = 0f, dyTo = 26f,
        rotFrom = 0f, rotTo = -4f,
        scaleFrom = 0.85f, scaleTo = 1f,
        alphaFrom = 0.70f, alphaTo = 0.45f,
        colors = listOf(Color.Transparent, palette.accent.copy(alpha = 0.30f), palette.bright.copy(alpha = 0.22f), Color.Transparent)
    )

    // aurora_streak: dx 0→-180, dy 20→0, rotate 0→-0.052rad, scaleX 1→1.25, opacity 0.4→1
    band(
        pivot = Offset(460f * sx, 139f * sy),
        topLeft = Offset(-40f * sx, 250f * sy),
        width = 760f, height = 42f,
        dxFrom = 0f, dxTo = -180f,
        dyFrom = 20f, dyTo = 0f,
        rotFrom = 0f, rotTo = -3f,
        scaleFrom = 1f, scaleTo = 1.25f,
        alphaFrom = 0.22f, alphaTo = 0.55f,
        colors = listOf(Color.Transparent, palette.bright.copy(alpha = 0.30f), Color.Transparent)
    )
}

/**
 * Риплы из kf_ripple_1..4: расходящиеся кольца со сдвигом фазы и reset'ом у ripple_2.
 * Центры — (135,135), (225,225), (315,315), (405,405) в системе 720×1280.
 */
private fun DrawScope.drawRipples(palette: GlowPalette, t: Float) {
    val base = min(size.width, size.height)
    val cx = size.width * 0.5f
    val cy = size.height * 0.055f

    fun ring(radiusFactor: Float, scale: Float, alpha: Float) {
        if (alpha <= 0.01f) return
        drawCircle(
            color = palette.bright.copy(alpha = alpha * 0.5f),
            radius = base * radiusFactor * scale,
            center = Offset(cx, cy),
            style = Stroke(width = 1.2.dp.toPx())
        )
    }

    // ripple_1: scale 0.667→2.097, opacity 0→1 (30%)→0.586
    run {
        val p = t
        val s = 0.667f + (2.097f - 0.667f) * p
        val a = if (p < 0.3f) p / 0.3f else 1f - (p - 0.3f) / 0.7f * 0.414f
        ring(0.19f, s, a * 0.5f)
    }
    // ripple_2: reset на 50% (0.294→0 к 49%, 0 до 50%, затем 1 к 80%)
    run {
        val p = t
        val s = when {
            p < 0.49f -> 1.627f + (2f - 1.627f) * (p / 0.49f)
            p < 0.5f -> 2f
            p < 0.8f -> 0.4f + (0.733f - 0.4f) * ((p - 0.5f) / 0.3f)
            else -> 0.733f + (0.883f - 0.733f) * ((p - 0.8f) / 0.2f)
        }
        val a = when {
            p < 0.49f -> 0.294f * (1f - p / 0.49f)
            p < 0.8f -> (p - 0.5f) / 0.3f
            else -> 1f - (p - 0.8f) / 0.2f * 0.118f
        }
        ring(0.30f, s, a * 0.45f)
    }
    // ripple_3: scale 0.896→1.429, opacity 0.588→0
    run {
        val p = t
        val s = 0.896f + (1.429f - 0.896f) * p
        val a = 0.588f * (1f - p)
        ring(0.42f, s, a * 0.45f)
    }
    // ripple_4: scale 0.49→0.907, opacity 0.882→0.29
    run {
        val p = t
        val s = 0.49f + (0.907f - 0.49f) * p
        val a = 0.882f + (0.29f - 0.882f) * p
        ring(0.55f, s, a * 0.35f)
    }
}

/** kf_reader_edge: opacity 1 → 0.7 — тонкая световая кромка сверху. */
private fun DrawScope.drawEdgeFade(palette: GlowPalette) {
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.05f),
            0.25f to Color.Transparent
        )
    )
}

/** Зерно: 96×96 шумовая текстура, тайлится. Генерируется один раз. */
private object GrainTexture {
    const val SIZE = 96

    @Volatile
    private var cached: android.graphics.Bitmap? = null

    fun bitmap(): android.graphics.Bitmap {
        cached?.let { return it }
        val bmp = android.graphics.Bitmap.createBitmap(
            SIZE, SIZE, android.graphics.Bitmap.Config.ARGB_8888
        )
        val pixels = IntArray(SIZE * SIZE)
        val random = java.util.Random(0x51A4)
        for (i in pixels.indices) {
            val v = random.nextInt(256)
            val alpha = when {
                v > 220 -> 46
                v > 150 -> 26
                else -> 10
            }
            pixels[i] = android.graphics.Color.argb(alpha, v, v, v)
        }
        bmp.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        cached = bmp
        return bmp
    }
}
