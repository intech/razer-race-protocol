package com.krakenv4.lighting.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import com.krakenv4.lighting.settings.EffectMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.krakenv4.lighting.R
import com.krakenv4.lighting.ble.ConnectionState
import com.krakenv4.lighting.ble.LightingTransport
import kotlin.math.roundToInt

/** Main screen: connection state, illustration, brightness and the light switch. */
@Composable
fun HomeScreen(
    state: UiState,
    onBrightness: (Int) -> Unit,
    onLightsToggle: (Boolean) -> Unit,
    onEffectChange: (EffectMode) -> Unit,
    onOpenColor: () -> Unit,
    onConnect: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalPalette.current
    val connected = state.connection == ConnectionState.Connected
    // With the light off the level and the effect cannot be seen applied, so
    // both controls wait for the switch, as they do in Synapse.
    val adjustable = connected && state.lightsOn
    val shownPercent = if (state.lightsOn) state.brightnessPercent else state.lastNonZeroPercent

    ScreenScaffold {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                StatusLine(state.connection, state.error, state.batteryPercent)
                Text(
                    // Until the headset reports its model the line stays empty:
                    // any name here reads as a device that is not connected.
                    // The empty text keeps the height, so nothing jumps.
                    state.model.orEmpty(),
                    color = palette.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = if (state.model != null) Modifier.semantics { heading() } else Modifier
                )
            }
            RoundIconButton(
                AppIcons.Settings,
                stringResource(R.string.cd_settings),
                onOpenSettings
            )
        }

        HeadsetCanvas(
            brightnessPercent = state.brightnessPercent,
            connected = connected,
            color = Color(state.red, state.green, state.blue),
            color2 = Color(state.red2, state.green2, state.blue2),
            effect = state.effect,
            description = when {
                !connected -> stringResource(R.string.cd_headset_disconnected)
                state.brightnessPercent == 0 -> stringResource(R.string.cd_headset_off)
                else -> stringResource(R.string.cd_headset, state.brightnessPercent)
            },
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                // The drawing is taller than it is wide; a wider one pushes the
                // effect list below the fold.
                .fillMaxWidth(0.60f),
            toggleLabel = stringResource(R.string.cd_headset_toggle),
            // Without a connection the tap would change a setting the user
            // cannot see applied, same as the disabled switch below.
            onToggle = if (connected) {
                { onLightsToggle(!state.lightsOn) }
            } else {
                null
            }
        )

        GlassCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    stringResource(R.string.brightness_title),
                    color = palette.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.brightness_percent, shownPercent),
                    color = if (adjustable) palette.accent else palette.textSecondary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Slider(
                value = shownPercent.toFloat(),
                onValueChange = { onBrightness(it.roundToInt()) },
                // Zero belongs to the switch: a slider that reaches it would
                // disable itself in the middle of a drag.
                valueRange = 1f..100f,
                enabled = adjustable,
                colors = SliderDefaults.colors(
                    thumbColor = palette.accent,
                    activeTrackColor = palette.accent,
                    inactiveTrackColor = palette.track,
                    disabledThumbColor = palette.textSecondary,
                    disabledActiveTrackColor = palette.textSecondary,
                    disabledInactiveTrackColor = palette.track
                ),
                modifier = Modifier.semantics {
                    stateDescription = "$shownPercent %"
                }
            )
            SwitchRow(
                title = stringResource(R.string.lights_toggle),
                checked = state.lightsOn,
                onCheckedChange = onLightsToggle,
                enabled = connected
            )
        }

        EffectCard(
            effect = state.effect,
            red = state.red,
            green = state.green,
            blue = state.blue,
            red2 = state.red2,
            green2 = state.green2,
            blue2 = state.blue2,
            enabled = adjustable,
            onEffectChange = onEffectChange,
            onOpenColor = onOpenColor
        )
        if (!connected) {
            PillButton(
                text = stringResource(R.string.btn_connect),
                onClick = onConnect,
                icon = AppIcons.Power,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun EffectCard(
    effect: EffectMode,
    red: Int,
    green: Int,
    blue: Int,
    red2: Int,
    green2: Int,
    blue2: Int,
    enabled: Boolean,
    onEffectChange: (EffectMode) -> Unit,
    onOpenColor: () -> Unit
) {
    val palette = LocalPalette.current
    val modes = listOf(
        EffectMode.STATIC,
        EffectMode.BREATHING,
        EffectMode.HUE,
        EffectMode.WHEEL
    )
    val labels = listOf(
        R.string.effect_static,
        R.string.effect_breathing,
        R.string.effect_hue,
        R.string.effect_wave
    )
    GlassCard(modifier = Modifier.alphaIfDisabled(enabled)) {
        SectionLabel(stringResource(R.string.section_effect))
        modes.forEachIndexed { index, mode ->
            val selected = mode == effect
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) palette.accent else Color.Transparent)
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onEffectChange(mode) }
                    )
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(labels[index]),
                    color = if (selected) palette.onAccent else palette.text,
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }
        if (effect.usesColor) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled, role = Role.Button, onClick = onOpenColor)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Swatch(red, green, blue)
                    if (effect == EffectMode.BREATHING) {
                        Swatch(red2, green2, blue2)
                    }
                }
                Text(
                    stringResource(R.string.color_title),
                    color = palette.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "›",
                    color = palette.textSecondary,
                    fontSize = 20.sp
                )
            }
        }
    }
}

@Composable
private fun Swatch(red: Int, green: Int, blue: Int) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(red, green, blue))
            .border(1.dp, LocalPalette.current.fieldBorder, CircleShape)
    )
}

@Composable
private fun StatusLine(connection: ConnectionState, error: String?, batteryPercent: Int?) {
    val palette = LocalPalette.current
    val batteryCd = batteryPercent?.let { stringResource(R.string.cd_battery, it) }
    // A failed attempt is followed by a retry, so the header keeps saying
    // "Connecting…" instead of flashing the reason of every failure. The error
    // text only tells that a retry is pending.
    val shown = if (connection == ConnectionState.Disconnected && error != null) {
        ConnectionState.Connecting
    } else {
        connection
    }
    // Switched-off Bluetooth is the one cause the user has to fix by hand, so
    // it replaces "Connecting…". Only the dot carries the color.
    val bluetoothOff = shown == ConnectionState.Connecting &&
        error == LightingTransport.ERROR_BLUETOOTH_OFF
    val (color, label) = when (shown) {
        ConnectionState.Connected -> palette.success to R.string.status_connected
        ConnectionState.Connecting -> palette.warning to
            if (bluetoothOff) R.string.status_bluetooth_off else R.string.status_connecting

        ConnectionState.Disconnected -> palette.danger to R.string.status_disconnected
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            stringResource(label),
            color = palette.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            // A second line pushes the whole screen down; a longer text is cut.
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f, fill = false)
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
        // Charge is meaningful only while the headset is connected: during a
        // connection attempt the number comes from the cache and the headset
        // may well be switched off, so it is hidden until the link is up.
        if (connection == ConnectionState.Connected) {
            Text(
                batteryPercent?.let { stringResource(R.string.battery_percent, it) }
                    ?: stringResource(R.string.value_none),
                color = if (batteryPercent != null) palette.accent else palette.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics {
                    if (batteryCd != null) contentDescription = batteryCd
                }
            )
        }
    }
}
