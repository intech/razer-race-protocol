package com.krakenv4.lighting.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.krakenv4.lighting.R
import com.krakenv4.lighting.settings.EffectMode
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

// The drawing is laid out on a fixed 790×844 design grid and scaled to the canvas.
private const val DESIGN_W = 790f
private const val DESIGN_H = 844f
private const val TAU = (2.0 * PI).toFloat()

private const val LEFT_CUP_X = 218f
private const val RIGHT_CUP_X = 578f
private const val CUP_Y = 633f
private const val CUP_TILT_DEG = 6.875f
private const val CUP_HIT_RADIUS = 185f

private const val GRILLE_INNER = 76f
private const val GRILLE_OUTER = 127f
private const val DIFFUSER_RING = 101f
private const val DIFFUSER_RADIUS = 24f
private const val DIFFUSER_COUNT = 9
private const val DISC_RADIUS = 72f
private const val DOT_DIAMETER = 3.8f
private const val DIFFUSER_DOT_DIAMETER = 4.6f

/** Angular slices of the grille: Wheel paints each slice with its own hue. */
private const val WAVE_SLICES = 48

/** Grille dots of one slice, split by whether they sit inside a diffuser. */
private class GrilleSlice(val outside: List<Offset>, val inside: List<Offset>)

private class Grille(val slices: List<GrilleSlice>, val diffusers: List<Offset>) {
    val outside: List<Offset> = slices.flatMap { it.outside }
    val inside: List<Offset> = slices.flatMap { it.inside }
}

/** Hexagonal dot packing inside the lighting ring, in cup-local design units. */
private fun buildGrille(): Grille {
    val diffusers = List(DIFFUSER_COUNT) { i ->
        val angle = -PI.toFloat() / 2f + i * TAU / DIFFUSER_COUNT
        Offset(cos(angle) * DIFFUSER_RING, sin(angle) * DIFFUSER_RING)
    }
    val outside = List(WAVE_SLICES) { mutableListOf<Offset>() }
    val inside = List(WAVE_SLICES) { mutableListOf<Offset>() }
    val step = 8.6f
    val rowHeight = step * sqrt(3f) / 2f
    // Dots under a diffuser rim are dropped so the rim reads as a clean ring.
    val rimGap = 3.5f
    var row = 0
    var y = -GRILLE_OUTER
    while (y <= GRILLE_OUTER) {
        var x = -GRILLE_OUTER + if (row % 2 == 0) 0f else step / 2f
        while (x <= GRILLE_OUTER) {
            val distance = hypot(x, y)
            if (distance in GRILLE_INNER..GRILLE_OUTER) {
                val nearest = diffusers.minOf { hypot(x - it.x, y - it.y) }
                if (nearest <= DIFFUSER_RADIUS - rimGap || nearest >= DIFFUSER_RADIUS + rimGap) {
                    val turn = (atan2(y, x) / TAU + 1f) % 1f
                    val slice = (turn * WAVE_SLICES).toInt().coerceIn(0, WAVE_SLICES - 1)
                    val target = if (nearest <= DIFFUSER_RADIUS - rimGap) inside else outside
                    target[slice].add(Offset(x, y))
                }
            }
            x += step
        }
        y += rowHeight
        row++
    }
    return Grille(List(WAVE_SLICES) { GrilleSlice(outside[it], inside[it]) }, diffusers)
}

private fun bandPath(): Path = Path().apply {
    arcTo(Rect(86f, 18f, 710f, 802f), 180f, 180f, forceMoveTo = true)
    arcTo(Rect(144f, 103f, 652f, 717f), 0f, -180f, forceMoveTo = false)
    close()
}

private fun yokePath(): Path = Path().apply {
    moveTo(99f, 404f)
    lineTo(141f, 404f)
    lineTo(149f, 434f)
    cubicTo(163f, 440.67f, 178.67f, 444.67f, 196f, 446f)
    lineTo(150f, 472f)
    cubicTo(123.33f, 481.33f, 104f, 490.67f, 92f, 500f)
    lineTo(96f, 440f)
    close()
}

/** Shell colors of the drawing; lights are passed separately. */
private class ShellColors(val fill: Color, val line: Color, val soft: Color, val mark: Color)

/**
 * Headset illustration: headband with sliders, yokes, two tilted cups with a
 * perforated lighting ring, nine diffusers and the Razer mark in the middle.
 *
 * Drawn by our own code rather than from a Razer asset: third-party device
 * illustrations cannot go into the APK. The grille dots take the color of the
 * current effect; with no light or no connection they stay gray, so the user
 * never sees a glow the headset does not have.
 *
 * Frames are requested only while an animated effect is actually lit. Static
 * light and the off state repaint on a value change, so no battery is wasted.
 *
 * The mark is a PNG outline (`ic_razer_outline`, rendered from
 * `razer-outline.svg`): Compose `PathParser` misreads the arcs of this path.
 *
 * The lamps cannot be addressed one by one over BLE, so all of them show the
 * same effect; only Wheel differs around the ring.
 *
 * @param onToggle called when a cup is tapped; `null` makes the drawing inert.
 */
@Composable
fun HeadsetCanvas(
    brightnessPercent: Int,
    connected: Boolean,
    color: Color,
    color2: Color = color,
    effect: EffectMode,
    description: String,
    modifier: Modifier = Modifier,
    toggleLabel: String? = null,
    onToggle: (() -> Unit)? = null
) {
    val palette = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val grille = remember { buildGrille() }
    val band = remember { bandPath() }
    val yoke = remember { yokePath() }
    val logo = ImageBitmap.imageResource(R.drawable.ic_razer_outline)
    val currentToggle = rememberUpdatedState(onToggle)

    val level = brightnessPercent.coerceIn(0, 100) / 100f
    val lit = connected && level > 0f
    val animated = lit && effect != EffectMode.STATIC

    // Milliseconds since the animated effect started. Read only in the draw
    // phase, so a new frame redraws the canvas without recomposing the screen.
    val elapsedMs = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animated) {
        if (!animated) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { elapsedMs.floatValue = (it - start) / 1_000_000f }
        }
    }

    val shell = ShellColors(
        fill = palette.shell,
        line = palette.shellBorder,
        soft = palette.shellBorder.copy(alpha = 0.12f),
        mark = palette.shellBorder.copy(alpha = 0.34f)
    )
    val idleColor = palette.textSecondary.copy(alpha = if (connected) 0.32f else 0.18f)
    val rimColor = palette.shellBorder.copy(alpha = 0.40f)

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(DESIGN_W / DESIGN_H)
            .semantics {
                contentDescription = description
                if (onToggle != null) {
                    role = Role.Button
                    onClick(label = toggleLabel) {
                        onToggle()
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val k = size.width / DESIGN_W
                    val onCup = listOf(LEFT_CUP_X, RIGHT_CUP_X).any { cx ->
                        hypot(tap.x / k - cx, tap.y / k - CUP_Y) < CUP_HIT_RADIUS
                    }
                    if (onCup) currentToggle.value?.invoke()
                }
            }
    ) {
        val k = size.width / DESIGN_W
        val t = if (animated) elapsedMs.floatValue else 0f
        // Breathing: 2.4 s each way. Wheel: one turn in 4 s. Hue: full cycle in 40 s.
        val pulse = 0.5f - 0.5f * cos(TAU * t / 4800f)
        val wavePhase = (t / 4000f) % 1f
        val fadeHue = 0.5f - 0.5f * cos(TAU * t / 40_000f)

        var lightAlpha = 0.22f + 0.78f * level
        val baseColor = when (effect) {
            EffectMode.BREATHING -> {
                lightAlpha *= 0.30f + 0.70f * pulse
                lerp(color, color2, pulse)
            }

            EffectMode.HUE -> hsvToColor(fadeHue, 1f, 1f)
            else -> color
        }

        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            drawBand(band, shell)
            drawShellHalf(yoke, shell)
            withTransform({
                translate(LEFT_CUP_X + RIGHT_CUP_X, 0f)
                scale(-1f, 1f, pivot = Offset.Zero)
            }) {
                drawShellHalf(yoke, shell)
            }

            listOf(LEFT_CUP_X to -CUP_TILT_DEG, RIGHT_CUP_X to CUP_TILT_DEG).forEach { (cx, tilt) ->
                withTransform({
                    translate(cx, CUP_Y)
                    rotate(tilt, pivot = Offset.Zero)
                }) {
                    if (lit) {
                        drawBacklight(effect, baseColor, wavePhase, lightAlpha)
                    }
                    drawGrille(grille, lit, effect, baseColor, idleColor, wavePhase, lightAlpha)
                    grille.diffusers.forEach { center ->
                        drawCircle(rimColor, DIFFUSER_RADIUS, center, style = Stroke(3.5f))
                    }
                    drawCircle(shell.fill, DISC_RADIUS, Offset.Zero)
                    drawCircle(shell.line, DISC_RADIUS, Offset.Zero, style = Stroke(2f))

                    val markColor = when {
                        !lit -> idleColor.copy(alpha = idleColor.alpha + 0.10f)
                        effect == EffectMode.WHEEL ->
                            hsvToColor(wavePhase, 1f, 1f).copy(alpha = (lightAlpha + 0.10f).coerceAtMost(1f))

                        else -> baseColor.copy(alpha = (lightAlpha + 0.10f).coerceAtMost(1f))
                    }
                    // The offset puts the optical center of the mark, not the
                    // center of its bounding box, in the middle of the disc.
                    drawImage(
                        image = logo,
                        dstOffset = IntOffset(-43, -33),
                        dstSize = IntSize(75, 75),
                        colorFilter = ColorFilter.tint(markColor)
                    )
                }
            }
        }

        // Channel letters are drawn outside the scale transform: text is
        // measured in real pixels.
        val labelStyle = TextStyle(
            color = shell.mark,
            fontSize = (42f * k).toSp(),
            fontWeight = FontWeight.Bold
        )
        listOf("L" to 215f, "R" to 578f).forEach { (label, cx) ->
            val layout = measurer.measure(label, labelStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(cx * k - layout.size.width / 2f, 388f * k - layout.size.height / 2f)
            )
        }
    }
}

private fun DrawScope.drawBand(band: Path, shell: ShellColors) {
    drawPath(band, shell.fill)
    clipPath(band) {
        drawArc(
            color = shell.soft,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(114f, 58f),
            size = Size(568f, 704f),
            style = Stroke(1.5f)
        )
        drawLine(shell.soft, Offset(398f, 10f), Offset(398f, 110f), strokeWidth = 1.5f)
        // Boundary of the extendable sliders.
        drawRect(shell.mark, topLeft = Offset(0f, 323f), size = Size(DESIGN_W, 6f))
    }
    drawPath(band, shell.line, style = Stroke(2f))
}

/** Left cup shell with its yoke; the right side is the same drawing mirrored. */
private fun DrawScope.drawShellHalf(yoke: Path, shell: ShellColors) {
    withTransform({
        translate(LEFT_CUP_X, CUP_Y)
        rotate(-CUP_TILT_DEG, pivot = Offset.Zero)
    }) {
        drawOval(shell.fill, topLeft = Offset(-176f, -190f), size = Size(352f, 380f))
        drawOval(shell.line, topLeft = Offset(-176f, -190f), size = Size(352f, 380f), style = Stroke(2f))
        drawOval(shell.soft, topLeft = Offset(-163f, -177f), size = Size(326f, 354f), style = Stroke(1.5f))
        drawCircle(shell.soft, 140f, Offset.Zero, style = Stroke(1.5f))
        drawCircle(shell.soft, 133f, Offset.Zero, style = Stroke(1.5f))
        // Buttons and ports along the bottom edge: start and sweep in degrees.
        listOf(25.8f to 11.5f, 43f to 9.2f, 58.4f to 9.2f, 74.5f to 11.5f, 92.8f to 14.9f)
            .forEach { (start, sweep) ->
                listOf(shell.line to 9f, shell.fill to 6f).forEach { (c, width) ->
                    drawArc(
                        color = c,
                        startAngle = start,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(-152f, -152f),
                        size = Size(304f, 304f),
                        style = Stroke(width, cap = StrokeCap.Round)
                    )
                }
            }
    }

    // Hinge: three fingers sticking out of the yoke.
    listOf(
        Offset(98f, 462f) to Offset(50f, 470f),
        Offset(98f, 474f) to Offset(52f, 483f),
        Offset(98f, 486f) to Offset(57f, 496f)
    ).forEach { (from, to) ->
        drawLine(shell.line, from, to, strokeWidth = 10f, cap = StrokeCap.Round)
        drawLine(shell.fill, from, to, strokeWidth = 7f, cap = StrokeCap.Round)
    }
    drawPath(yoke, shell.fill)
    drawPath(yoke, shell.line, style = Stroke(2f, join = StrokeJoin.Round))
    drawArc(
        color = shell.soft,
        startAngle = 11.5f,
        sweepAngle = 157f,
        useCenter = false,
        topLeft = Offset(115f, 396f),
        size = Size(24f, 24f),
        style = Stroke(1.5f)
    )
}

/** Lit plate under the perforation plus a wider, fainter halo. */
private fun DrawScope.drawBacklight(effect: EffectMode, base: Color, wavePhase: Float, alpha: Float) {
    val brush = if (effect == EffectMode.WHEEL) {
        Brush.sweepGradient(
            colors = (0..12).map { hsvToColor((it / 12f + wavePhase) % 1f, 1f, 1f) },
            center = Offset.Zero
        )
    } else {
        Brush.sweepGradient(listOf(base.copy(alpha = 1f), base.copy(alpha = 1f)), Offset.Zero)
    }
    val radius = (GRILLE_INNER + GRILLE_OUTER) / 2f
    val width = GRILLE_OUTER - GRILLE_INNER
    drawCircle(brush, radius, Offset.Zero, alpha = 0.16f * alpha, style = Stroke(width + 6f))
    drawCircle(brush, radius, Offset.Zero, alpha = 0.10f * alpha, style = Stroke(width + 34f))
}

private fun DrawScope.drawGrille(
    grille: Grille,
    lit: Boolean,
    effect: EffectMode,
    base: Color,
    idle: Color,
    wavePhase: Float,
    alpha: Float
) {
    fun dots(points: List<Offset>, color: Color, diameter: Float) {
        if (points.isNotEmpty()) {
            drawPoints(points, PointMode.Points, color, strokeWidth = diameter, cap = StrokeCap.Round)
        }
    }
    when {
        !lit -> {
            dots(grille.outside, idle, DOT_DIAMETER)
            dots(grille.inside, idle, DIFFUSER_DOT_DIAMETER)
        }

        effect == EffectMode.WHEEL -> grille.slices.forEachIndexed { i, slice ->
            val hue = ((i + 0.5f) / WAVE_SLICES + wavePhase) % 1f
            val c = hsvToColor(hue, 1f, 1f)
            dots(slice.outside, c.copy(alpha = alpha * 0.82f), DOT_DIAMETER)
            dots(slice.inside, c.copy(alpha = alpha), DIFFUSER_DOT_DIAMETER)
        }

        else -> {
            dots(grille.outside, base.copy(alpha = alpha * 0.82f), DOT_DIAMETER)
            dots(grille.inside, base.copy(alpha = alpha), DIFFUSER_DOT_DIAMETER)
        }
    }
}
