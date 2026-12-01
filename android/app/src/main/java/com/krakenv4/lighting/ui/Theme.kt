package com.krakenv4.lighting.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Palette in the Razer Chroma style: an almost black canvas, a green accent, gray text.
 *
 * The colors are fixed and not taken from the wallpaper (Material You): the screen
 * must look the same on any device, and the green accent is part of the identity.
 * Shades Material 3 has no slot for (glass, glow, states) live here.
 */
@Immutable
data class KrakenPalette(
    val background: Color,
    val glowTop: Color,
    val glowBottom: Color,
    val text: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val card: Color,
    val cardBorder: Color,
    val fieldBorder: Color,
    val track: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    /** Opaque shell fill: covers the band ends poking out under the cups. */
    val shell: Color,
    val shellBorder: Color
)

private val Palette = KrakenPalette(
    background = Color(0xFF0E0E10),
    glowTop = Color(0x3344D62C),
    glowBottom = Color(0x1A44D62C),
    text = Color(0xFFF2F5F2),
    textSecondary = Color(0xFF9AA69A),
    accent = Color(0xFF44D62C),
    onAccent = Color(0xFF08120A),
    card = Color(0x0DFFFFFF),
    cardBorder = Color(0x1AFFFFFF),
    fieldBorder = Color(0x24FFFFFF),
    track = Color(0x26FFFFFF),
    success = Color(0xFF44D62C),
    successContainer = Color(0x2644D62C),
    warning = Color(0xFFFFC45C),
    warningContainer = Color(0x1FFFC45C),
    danger = Color(0xFFF2545B),
    dangerContainer = Color(0x33F2545B),
    shell = Color(0xFF18191D),
    shellBorder = Color(0x33FFFFFF)
)

// The scheme is needed by the standard components: Switch, Slider, dialogs, text buttons.
private val ColorScheme = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Palette.onAccent,
    background = Palette.background,
    onBackground = Palette.text,
    surface = Color(0xFF17181A),
    onSurface = Palette.text,
    surfaceVariant = Color(0xFF1F2122),
    onSurfaceVariant = Palette.textSecondary,
    outline = Palette.fieldBorder,
    error = Palette.danger,
    onError = Palette.background
)

val LocalPalette = staticCompositionLocalOf { Palette }

@Composable
fun KrakenTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides Palette) {
        MaterialTheme(colorScheme = ColorScheme, content = content)
    }
}
