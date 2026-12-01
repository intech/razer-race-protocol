package com.krakenv4.lighting.settings

/**
 * Minimal key-value storage interface.
 *
 * Exists so [LightingSettingsStore] can be tested on the JVM without Android:
 * the production implementation on top of `SharedPreferences` lives separately.
 */
interface KeyValueStore {
    fun getInt(key: String, defaultValue: Int): Int
    fun putInt(key: String, value: Int)
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

/** Reads and writes the lighting settings, guarding reads against garbage in the storage. */
class LightingSettingsStore(private val store: KeyValueStore) {

    fun load(): LightingSettings {
        val settings = LightingSettings(
            brightnessPercent = store.getInt(KEY_BRIGHTNESS, LightingSettings.DEFAULT_BRIGHTNESS),
            autoConnect = store.getBoolean(KEY_AUTO_CONNECT, LightingSettings.DEFAULT_AUTO_CONNECT),
            lastNonZeroPercent = store.getInt(KEY_LAST_NON_ZERO, LightingSettings.DEFAULT_BRIGHTNESS),
            effect = EffectMode.fromWire(
                store.getInt(KEY_EFFECT, EffectMode.STATIC.wireMode)
            ),
            red = store.getInt(KEY_RED, 68).coerceIn(0, 255),
            green = store.getInt(KEY_GREEN, 214).coerceIn(0, 255),
            blue = store.getInt(KEY_BLUE, 44).coerceIn(0, 255),
            red2 = store.getInt(KEY_RED2, 68).coerceIn(0, 255),
            green2 = store.getInt(KEY_GREEN2, 214).coerceIn(0, 255),
            blue2 = store.getInt(KEY_BLUE2, 44).coerceIn(0, 255)
        ).normalized()
        // Before two-color breathing only pure green was stored as the default.
        // Migrate it once to the branded Razer green in both slots.
        if (store.getInt(KEY_SCHEMA, 0) < SCHEMA_COLOR_DEFAULTS) {
            store.putInt(KEY_RED, DEFAULT_RED)
            store.putInt(KEY_GREEN, DEFAULT_GREEN)
            store.putInt(KEY_BLUE, DEFAULT_BLUE)
            store.putInt(KEY_RED2, DEFAULT_RED)
            store.putInt(KEY_GREEN2, DEFAULT_GREEN)
            store.putInt(KEY_BLUE2, DEFAULT_BLUE)
            store.putInt(KEY_SCHEMA, SCHEMA_COLOR_DEFAULTS)
            return settings.copy(
                red = DEFAULT_RED,
                green = DEFAULT_GREEN,
                blue = DEFAULT_BLUE,
                red2 = DEFAULT_RED,
                green2 = DEFAULT_GREEN,
                blue2 = DEFAULT_BLUE
            )
        }
        return settings
    }

    fun save(settings: LightingSettings) {
        store.putInt(KEY_BRIGHTNESS, settings.brightnessPercent)
        store.putInt(KEY_LAST_NON_ZERO, settings.lastNonZeroPercent)
        store.putBoolean(KEY_AUTO_CONNECT, settings.autoConnect)
        store.putInt(KEY_EFFECT, settings.effect.wireMode)
        store.putInt(KEY_RED, settings.red)
        store.putInt(KEY_GREEN, settings.green)
        store.putInt(KEY_BLUE, settings.blue)
        store.putInt(KEY_RED2, settings.red2)
        store.putInt(KEY_GREEN2, settings.green2)
        store.putInt(KEY_BLUE2, settings.blue2)
    }

    private companion object {
        const val SCHEMA_COLOR_DEFAULTS = 1
        const val DEFAULT_RED = 68
        const val DEFAULT_GREEN = 214
        const val DEFAULT_BLUE = 44
        const val KEY_SCHEMA = "schema_version"
        const val KEY_BRIGHTNESS = "brightness_percent"
        const val KEY_LAST_NON_ZERO = "last_non_zero_percent"
        const val KEY_AUTO_CONNECT = "auto_connect"
        const val KEY_EFFECT = "effect_mode"
        const val KEY_RED = "color_red"
        const val KEY_GREEN = "color_green"
        const val KEY_BLUE = "color_blue"
        const val KEY_RED2 = "color2_red"
        const val KEY_GREEN2 = "color2_green"
        const val KEY_BLUE2 = "color2_blue"
    }
}
