package com.krakenv4.lighting.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LightingSettingsTest {

    @Test
    fun `defaults are full brightness and auto-connect`() {
        val settings = LightingSettings()
        assertEquals(100, settings.brightnessPercent)
        assertTrue(settings.lightsOn)
        assertTrue(settings.autoConnect)
    }

    @Test
    fun `switching off and on restores the previous brightness`() {
        val settings = LightingSettings().withBrightness(40)
        val off = settings.withLightsOn(false)
        assertEquals(0, off.brightnessPercent)
        assertFalse(off.lightsOn)

        val on = off.withLightsOn(true)
        assertEquals(40, on.brightnessPercent)
        assertTrue(on.lightsOn)
    }

    @Test
    fun `switching on after zero gives full brightness`() {
        val settings = LightingSettings(lastNonZeroPercent = 100).withBrightness(0)
        assertEquals(100, settings.withLightsOn(true).brightnessPercent)
    }

    @Test
    fun `out-of-range brightness is clamped on input`() {
        assertEquals(100, LightingSettings().withBrightness(300).brightnessPercent)
        assertEquals(0, LightingSettings().withBrightness(-5).brightnessPercent)
    }

    @Test
    fun `a corrupted stored value falls back to the default`() {
        val normalized = LightingSettings(brightnessPercent = 300, lastNonZeroPercent = 0).normalized()
        assertEquals(100, normalized.brightnessPercent)
        assertEquals(100, normalized.lastNonZeroPercent)
    }

    @Test
    fun `zero brightness does not overwrite the last non-zero value`() {
        val settings = LightingSettings().withBrightness(65).withBrightness(0)
        assertEquals(65, settings.lastNonZeroPercent)
    }

    @Test
    fun `a wire mode that is not a selectable effect falls back to static`() {
        assertEquals(EffectMode.STATIC, EffectMode.fromWire(0x00))
        assertEquals(EffectMode.STATIC, EffectMode.fromWire(0x01))
        assertEquals(EffectMode.STATIC, EffectMode.fromWire(0x7F))
    }
}
