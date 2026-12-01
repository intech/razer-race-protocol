package com.krakenv4.lighting.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightingSettingsStoreTest {

    @Test
    fun `first launch yields the defaults`() {
        val loaded = LightingSettingsStore(InMemoryKeyValueStore()).load()
        assertEquals(100, loaded.brightnessPercent)
        assertEquals(100, loaded.lastNonZeroPercent)
        assertTrue(loaded.autoConnect)
    }

    @Test
    fun `saved settings are read back`() {
        val store = LightingSettingsStore(InMemoryKeyValueStore())
        store.save(LightingSettings(brightnessPercent = 40, autoConnect = false, lastNonZeroPercent = 40))

        val loaded = store.load()
        assertEquals(40, loaded.brightnessPercent)
        assertEquals(40, loaded.lastNonZeroPercent)
        assertEquals(false, loaded.autoConnect)
    }

    @Test
    fun `corrupted brightness does not reach the state`() {
        val values = mutableMapOf<String, Any>(
            "brightness_percent" to 300,
            "last_non_zero_percent" to -1,
            "auto_connect" to true
        )
        val loaded = LightingSettingsStore(InMemoryKeyValueStore(values)).load()
        assertEquals(100, loaded.brightnessPercent)
        assertEquals(100, loaded.lastNonZeroPercent)
    }

    @Test
    fun `switching the light off is stored as zero`() {
        val store = LightingSettingsStore(InMemoryKeyValueStore())
        store.save(LightingSettings().withBrightness(55).withLightsOn(false))

        val loaded = store.load()
        assertEquals(0, loaded.brightnessPercent)
        assertEquals(55, loaded.lastNonZeroPercent)
    }
}
