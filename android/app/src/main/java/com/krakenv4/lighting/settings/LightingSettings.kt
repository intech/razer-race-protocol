package com.krakenv4.lighting.settings

/**
 * User lighting settings.
 *
 * The single source of truth is [brightnessPercent]: 0 means "off".
 * [lastNonZeroPercent] remembers the brightness the light comes back on with,
 * so the switch does not "forget" the previous value.
 */
/** Effect modes confirmed on the device. */
enum class EffectMode(val wireMode: Int, val usesColor: Boolean) {
    STATIC(0x01, true),
    BREATHING(0x02, true),
    HUE(0x03, false),
    WHEEL(0x04, false);

    companion object {
        fun fromWire(value: Int): EffectMode =
            entries.firstOrNull { it.wireMode == value } ?: STATIC
    }
}

data class LightingSettings(
    val brightnessPercent: Int = DEFAULT_BRIGHTNESS,
    val autoConnect: Boolean = true,
    val lastNonZeroPercent: Int = DEFAULT_BRIGHTNESS,
    val effect: EffectMode = EffectMode.STATIC,
    val red: Int = 68,
    val green: Int = 214,
    val blue: Int = 44,
    val red2: Int = 68,
    val green2: Int = 214,
    val blue2: Int = 44
) {
    val lightsOn: Boolean get() = brightnessPercent > 0

    /** Sets the brightness; a zero value remembers the previous non-zero one. */
    fun withBrightness(percent: Int): LightingSettings {
        val clamped = percent.coerceIn(0, 100)
        val last = if (clamped > 0) clamped else lastNonZeroPercent
        return copy(brightnessPercent = clamped, lastNonZeroPercent = last)
    }

    /** Turns the light on at the last non-zero brightness, or turns it off. */
    fun withLightsOn(on: Boolean): LightingSettings {
        if (on == lightsOn) return this
        return if (on) {
            val last = if (lastNonZeroPercent in 1..100) lastNonZeroPercent else DEFAULT_BRIGHTNESS
            copy(brightnessPercent = last)
        } else {
            copy(brightnessPercent = 0)
        }
    }

    /**
     * Brings the values into the allowed range. A broken value (outside 0–100)
     * is replaced with the default rather than clamped: 300 is not "100 as the
     * user asked", but a read error.
     */
    fun normalized(): LightingSettings {
        val brightness = if (brightnessPercent in 0..100) brightnessPercent else DEFAULT_BRIGHTNESS
        val last = if (lastNonZeroPercent in 1..100) lastNonZeroPercent else DEFAULT_BRIGHTNESS
        return copy(brightnessPercent = brightness, lastNonZeroPercent = last)
    }

    companion object {
        const val DEFAULT_BRIGHTNESS = 100
        const val DEFAULT_AUTO_CONNECT = true
    }
}
