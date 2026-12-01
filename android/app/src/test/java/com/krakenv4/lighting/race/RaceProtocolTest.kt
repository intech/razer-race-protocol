package com.krakenv4.lighting.race

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RaceProtocolTest {

    @Test
    fun brightnessOff_matchesValidatedFrame() {
        val f = RaceProtocol.brightnessFrame(0, expectResponse = true)
        // head/type/length/id
        assertEquals(69, f.size)
        assertEquals(0x05.toByte(), f[0])
        assertEquals(0x5A.toByte(), f[1])          // expectResponse
        assertEquals(0x41.toByte(), f[2]); assertEquals(0x00.toByte(), f[3]) // len=0x0041=65
        assertEquals(0x32.toByte(), f[4]); assertEquals(0x15.toByte(), f[5]) // id=0x1532
        // razer payload prefix + class C1 + count 1 + value 0
        val head = f.copyOfRange(6, 6 + 13)
        assertArrayEquals(
            byteArrayOf(0x00,0x60,0x00,0x00,0x00,0x05,0x00,0x00,0x00, 0xC1.toByte(),0x00,0x01,0x00),
            head
        )
    }

    @Test
    fun brightnessValue_isSetAtRightOffset() {
        val f = RaceProtocol.brightnessFrame(255, expectResponse = false)
        assertEquals(0x5C.toByte(), f[1])          // no response
        assertEquals(0xFF.toByte(), f[6 + 12])     // value byte
    }

    @Test
    fun buildVersionFrame_isExact() {
        assertArrayEquals(
            byteArrayOf(0x05, 0x5A, 0x02, 0x00, 0x08, 0x1E),
            RaceProtocol.buildVersionFrame()
        )
    }

    @Test
    fun percentScaling() {
        assertEquals(0, RaceProtocol.percentToValue(0))
        assertEquals(255, RaceProtocol.percentToValue(100))
        assertEquals(127, RaceProtocol.percentToValue(50))
    }

    @Test
    fun parseResponses_checkClassAndArguments() {
        // Response: RACE 0x1532, class, argCount, arguments.
        fun response(cls: Int, vararg args: Int): ByteArray {
            val out = ByteArray(6 + 63)
            out[0] = 0x05; out[1] = 0x5B
            out[4] = 0x32; out[5] = 0x15
            out[6 + 9] = cls.toByte()
            out[6 + 11] = args.size.toByte()
            args.forEachIndexed { i, v -> out[6 + 12 + i] = v.toByte() }
            return out
        }

        assertEquals(0x14, RaceProtocol.parseBrightness(response(0x41, 0x14)))
        // A response of another class must not be taken as brightness.
        assertNull(RaceProtocol.parseBrightness(response(0x40, 0x01)))

        assertEquals(0x01, RaceProtocol.parseEffectMode(response(0x40, 0x01, 0x44, 0xD6, 0x2C)))
        assertEquals(
            Triple(0x44, 0xD6, 0x2C),
            RaceProtocol.parseEffectColor(response(0x40, 0x01, 0x44, 0xD6, 0x2C))
        )
        assertNull(RaceProtocol.parseEffectColor(response(0x40, 0x03)))
    }

    @Test
    fun twoColorBreathing_usesSizeSevenAndSixArguments() {
        val frame = RaceProtocol.effectBreathingTwoColorFrame(68, 214, 44, 255, 0, 0)
        // RACE: 05 5A, length, id 0x1532, payload: prefix, C0, 0x80, size, mode, RGB*2.
        assertEquals(0xC0, frame[15].toInt() and 0xFF)
        assertEquals(0x80, frame[16].toInt() and 0xFF)
        assertEquals(7, frame[17].toInt() and 0xFF)
        assertEquals(0x02, frame[18].toInt() and 0xFF)
        assertEquals(listOf(68, 214, 44, 255, 0, 0), (19..24).map { frame[it].toInt() and 0xFF })
        assertTrue(RaceProtocol.isAllowedWrite(frame))
    }

    @Test
    fun allowlist_allowsOnlyConfirmedFrames() {
        assertTrue(RaceProtocol.isAllowedWrite(RaceProtocol.brightnessFrame(0)))
        assertTrue(RaceProtocol.isAllowedWrite(RaceProtocol.brightnessFrame(255, expectResponse = true)))
        assertTrue(RaceProtocol.isAllowedWrite(RaceProtocol.buildVersionFrame()))
        assertTrue(RaceProtocol.isAllowedWrite(RaceProtocol.effectStaticFrame(0, 255, 0)))

        // Color through class 0x0F does not work on this device — forbidden.
        val color = ByteArray(63)
        byteArrayOf(0x00, 0x60, 0x00, 0x00, 0x00, 0x21).copyInto(color, 0)
        color[6] = 0x0F
        color[7] = 0x03
        assertFalse(RaceProtocol.isAllowedWrite(RaceProtocol.frame(RaceProtocol.ID_RELAY, color, true)))
    }
}
