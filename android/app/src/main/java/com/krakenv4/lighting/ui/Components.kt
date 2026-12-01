package com.krakenv4.lighting.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val CardShape = RoundedCornerShape(24.dp)
private val PillShape = RoundedCornerShape(percent = 50)

/** Minimum touch target: 48 dp — the Material norm, never smaller. */
val TouchTarget = 48.dp

/**
 * Screen background: a black canvas with two soft green spots and a scrollable
 * column of content.
 *
 * `Modifier.blur` works from API 31; on older systems Compose ignores it and the
 * spots stay radial gradients — they are soft even without the blur.
 * `safeDrawingPadding` accounts for the system bars and the camera cutout.
 */
@Composable
fun ScreenScaffold(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Box(
            Modifier
                .fillMaxSize()
                .blur(48.dp)
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(palette.glowTop, Color.Transparent),
                            center = Offset(size.width * 0.85f, 0f),
                            radius = size.width * 1.1f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(palette.glowBottom, Color.Transparent),
                            center = Offset(0f, size.height),
                            radius = size.width * 0.9f
                        )
                    )
                }
        )
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

/** Translucent "glass" card with a thin border. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    container: Color = LocalPalette.current.card,
    border: BorderStroke = BorderStroke(1.dp, LocalPalette.current.cardBorder),
    shape: Shape = CardShape,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    verticalSpacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .border(border, shape)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        content = content
    )
}

enum class PillStyle { PRIMARY, TONAL, OUTLINE, DANGER }

/** Pill button; the primary one carries the accent gradient. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.PRIMARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = TouchTarget
) {
    val palette = LocalPalette.current
    val (background, content, border) = when (style) {
        PillStyle.PRIMARY -> Triple(SolidColor(palette.accent), palette.onAccent, null)

        PillStyle.TONAL -> Triple(SolidColor(palette.successContainer), palette.accent, null)
        PillStyle.OUTLINE -> Triple(
            SolidColor(Color.Transparent),
            palette.text,
            BorderStroke(1.dp, palette.fieldBorder)
        )

        PillStyle.DANGER -> Triple(
            SolidColor(Color.Transparent),
            palette.danger,
            BorderStroke(1.dp, palette.fieldBorder)
        )
    }
    Row(
        modifier
            .heightIn(min = height)
            .clip(PillShape)
            .background(background)
            .then(if (border != null) Modifier.border(border, PillShape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp)
            .alphaIfDisabled(enabled),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = content, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

/** Round 48 dp icon button; a TalkBack label is mandatory. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = LocalPalette.current.card,
    tint: Color = LocalPalette.current.text
) {
    val palette = LocalPalette.current
    Box(
        modifier
            .size(TouchTarget)
            .clip(CircleShape)
            .background(container)
            .border(1.dp, palette.cardBorder, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** Nested screen header: "back", title, subtitle. */
@Composable
fun ScreenHeader(title: String, subtitle: String?, backLabel: String, onBack: () -> Unit) {
    val palette = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(AppIcons.Back, backLabel, onBack)
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                color = palette.text,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.semantics { heading() }
            )
            if (subtitle != null) {
                Text(subtitle, color = palette.textSecondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text,
        color = LocalPalette.current.textSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() }
    )
}

/** Small status badge on a card. */
@Composable
fun Badge(text: String, container: Color, content: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, color = content, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** "Label — value" row for cards with details. */
@Composable
fun ValueRow(label: String, value: String) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = palette.textSecondary, fontSize = 14.sp)
        Text(value, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Switch with a caption and an explanation. The whole row is the touch target, role
 * Switch, so TalkBack announces the state and not just the text.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    caption: String? = null,
    enabled: Boolean = true
) {
    val palette = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp)
            .alphaIfDisabled(enabled),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (caption != null) {
                Text(caption, color = palette.textSecondary, fontSize = 12.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.track,
                uncheckedBorderColor = palette.fieldBorder,
                // A disabled switch must not look "off": keep the state color,
                // the dimming comes from alpha on the whole row.
                disabledCheckedThumbColor = palette.onAccent,
                disabledCheckedTrackColor = palette.accent,
                disabledUncheckedThumbColor = palette.textSecondary,
                disabledUncheckedTrackColor = palette.track,
                disabledUncheckedBorderColor = palette.fieldBorder
            )
        )
    }
}

/** Single dimming for a disabled element: 40 % opacity. */
internal fun Modifier.alphaIfDisabled(enabled: Boolean): Modifier =
    if (enabled) this else this.alpha(0.4f)

/** One option of the segmented control. */
data class Segment(val label: String, val caption: String? = null)

/**
 * Segmented single-choice control (a radio group for TalkBack).
 * With `enabled = false` the segments take no input and are announced as unavailable.
 */
@Composable
fun SegmentedChoice(
    segments: List<Segment>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.cardBorder, shape)
            .padding(6.dp)
            .selectableGroup()
            .alphaIfDisabled(enabled),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        segments.forEachIndexed { index, segment ->
            val selected = index == selectedIndex
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = if (segment.caption != null) 56.dp else TouchTarget)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) palette.accent else Color.Transparent)
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(index) }
                    )
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                val color = if (selected) palette.onAccent else palette.text
                Text(
                    segment.label,
                    color = color,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                if (segment.caption != null) {
                    Text(
                        segment.caption,
                        color = if (selected) palette.onAccent else palette.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
