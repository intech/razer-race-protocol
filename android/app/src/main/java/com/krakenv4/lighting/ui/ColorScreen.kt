package com.krakenv4.lighting.ui

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.krakenv4.lighting.R
import kotlin.math.abs
import kotlin.math.min

/**
 * Color picking screen in the spirit of Chroma Studio: a saturation/value field,
 * a hue strip and ready-made swatches. Opens on a tap on the color on the main screen.
 */
@Composable
fun ColorScreen(
    red: Int,
    green: Int,
    blue: Int,
    red2: Int,
    green2: Int,
    blue2: Int,
    twoColor: Boolean,
    onColorChange: (Int, Int, Int) -> Unit,
    onColorChange2: (Int, Int, Int) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalPalette.current
    // Breathing uses two colors: the editor switches between the slots.
    var slot by remember { mutableIntStateOf(0) }
    val activeRed = if (slot == 1) red2 else red
    val activeGreen = if (slot == 1) green2 else green
    val activeBlue = if (slot == 1) blue2 else blue
    var hue by remember { mutableFloatStateOf(rgbToHue(activeRed, activeGreen, activeBlue)) }
    var saturation by remember { mutableFloatStateOf(rgbToSaturation(activeRed, activeGreen, activeBlue)) }
    var value by remember { mutableFloatStateOf(rgbToValue(activeRed, activeGreen, activeBlue)) }

    // Outside changes (settings reset) and slot switches are picked up, but not
    // while dragging: the screen is the source of truth while a finger moves.
    LaunchedEffect(slot, activeRed, activeGreen, activeBlue) {
        val newHue = rgbToHue(activeRed, activeGreen, activeBlue)
        val newSat = rgbToSaturation(activeRed, activeGreen, activeBlue)
        val newValue = rgbToValue(activeRed, activeGreen, activeBlue)
        if (abs(newHue - hue) > 0.01f && abs(newSat - saturation) > 0.01f) {
            hue = newHue
            saturation = newSat
            value = newValue
        }
    }

    val current = hsvToColor(hue, saturation, value)

    fun emit() {
        val c = hsvToColor(hue, saturation, value)
        val argb = c.toArgb()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        if (slot == 1) onColorChange2(r, g, b) else onColorChange(r, g, b)
    }

    ScreenScaffold {
        ScreenHeader(
            title = stringResource(R.string.color_subtitle),
            subtitle = null,
            backLabel = stringResource(R.string.cd_back),
            onBack = onBack
        )

        if (twoColor) {
            SegmentedChoice(
                segments = listOf(
                    Segment(stringResource(R.string.color_slot_primary)),
                    Segment(stringResource(R.string.color_slot_secondary))
                ),
                selectedIndex = slot,
                onSelect = { slot = it }
            )
        }

        GlassCard(verticalSpacing = 16.dp) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(current)
                        .border(2.dp, palette.cardBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    // The logo on the dome: on a color-filled circle it reads only
                    // as a darkened silhouette.
                    Image(
                        painter = painterResource(R.drawable.ic_razer_logo),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(palette.background.copy(alpha = 0.78f)),
                        // Same optical-center compensation as on the dome in the
                        // illustration: the mass of the logo is shifted up and right.
                        modifier = Modifier
                            .offset(x = (52.dp * -0.0803f), y = (52.dp * 0.0692f))
                            .size(52.dp)
                    )
                }
            }
        }

        GlassCard(verticalSpacing = 14.dp) {
            SectionLabel(stringResource(R.string.color_saturation))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.9f)
                    .clip(RoundedCornerShape(16.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            saturation = (offset.x / size.width).coerceIn(0f, 1f)
                            value = (1f - offset.y / size.height).coerceIn(0f, 1f)
                            emit()
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            saturation = (change.position.x / size.width).coerceIn(0f, 1f)
                            value = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                            emit()
                        }
                    }
            ) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, hsvToColor(hue, 1f, 1f))))
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black)
                    )
                )
                // Clamp the handle to the edges: at saturation/value 100 %
                // it lands exactly in the corner and is clipped by the rounding.
                val r = 10.dp.toPx()
                val x = (saturation * size.width).coerceIn(r, size.width - r)
                val y = ((1f - value) * size.height).coerceIn(r, size.height - r)
                drawCircle(Color.White, radius = r, center = Offset(x, y))
                drawCircle(
                    Color.Black.copy(alpha = 0.55f),
                    radius = r,
                    center = Offset(x, y),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
                )
            }
            SectionLabel(stringResource(R.string.color_hue))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .clip(CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            hue = (offset.x / size.width).coerceIn(0f, 1f)
                            emit()
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            hue = (change.position.x / size.width).coerceIn(0f, 1f)
                            emit()
                        }
                    }
            ) {
                drawRect(
                    Brush.horizontalGradient(
                        (0..12).map { hsvToColor(it / 12f, 1f, 1f) }
                    )
                )
                val x = (hue * size.width).coerceIn(size.height / 2f, size.width - size.height / 2f)
                drawCircle(Color.White, radius = size.height / 2.4f, center = Offset(x, size.height / 2f))
                drawCircle(
                    Color.Black.copy(alpha = 0.45f),
                    radius = size.height / 2.4f,
                    center = Offset(x, size.height / 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
                )
            }
        }

        GlassCard(verticalSpacing = 10.dp) {
            SectionLabel(stringResource(R.string.color_presets))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PRESETS.forEach { preset ->
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(preset)
                            .border(1.dp, palette.fieldBorder, CircleShape)
                            .pointerInput(preset) {
                                detectTapGestures {
                                    hue = rgbToHue((preset.red * 255).toInt(), (preset.green * 255).toInt(), (preset.blue * 255).toInt())
                                    saturation = rgbToSaturation((preset.red * 255).toInt(), (preset.green * 255).toInt(), (preset.blue * 255).toInt())
                                    value = rgbToValue((preset.red * 255).toInt(), (preset.green * 255).toInt(), (preset.blue * 255).toInt())
                                    emit()
                                }
                            }
                    )
                }
            }
            Text(
                stringResource(
                    R.string.color_hex,
                    ((current.toArgb() shr 16) and 0xFF),
                    ((current.toArgb() shr 8) and 0xFF),
                    (current.toArgb() and 0xFF)
                ),
                color = palette.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private val PRESETS = listOf(
    Color(0xFF44D62C),
    Color(0xFF00E5FF),
    Color(0xFF7A4DFF),
    Color(0xFFFF4D6D),
    Color(0xFFFFC45C),
    Color(0xFFFFFFFF)
)

/** HSV → Compose Color. */
fun hsvToColor(hue: Float, saturation: Float, value: Float): Color {
    val h = (hue.coerceIn(0f, 1f) * 6f)
    val sector = h.toInt() % 6
    val f = h - h.toInt()
    val p = value * (1f - saturation)
    val q = value * (1f - saturation * f)
    val t = value * (1f - saturation * (1f - f))
    return when (sector) {
        0 -> Color(value, t, p)
        1 -> Color(q, value, p)
        2 -> Color(p, value, t)
        3 -> Color(p, q, value)
        4 -> Color(t, p, value)
        else -> Color(value, p, q)
    }
}

fun rgbToHue(r: Int, g: Int, b: Int): Float {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val maxV = maxOf(rf, gf, bf)
    val minV = minOf(rf, gf, bf)
    val delta = maxV - minV
    if (delta < 0.0001f) return 0f
    val h = when (maxV) {
        rf -> ((gf - bf) / delta) % 6f
        gf -> (bf - rf) / delta + 2f
        else -> (rf - gf) / delta + 4f
    }
    return ((h / 6f) + 1f) % 1f
}

fun rgbToSaturation(r: Int, g: Int, b: Int): Float {
    val maxV = maxOf(r, g, b) / 255f
    val minV = minOf(r, g, b) / 255f
    return if (maxV <= 0f) 0f else (maxV - minV) / maxV
}

fun rgbToValue(r: Int, g: Int, b: Int): Float = maxOf(r, g, b) / 255f
