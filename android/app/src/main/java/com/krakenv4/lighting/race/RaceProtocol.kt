package com.krakenv4.lighting.race

import java.util.UUID

/**
 * Airoha RACE over BLE GATT for Razer Kraken V4. Pure Kotlin, no Android API —
 * covered by unit tests. Protocol confirmed by reverse engineering + capture (see README).
 *
 * RACE frame: head(0x05), type, len(u16 LE, includes 2 bytes of id), id(u16 LE), payload.
 */
object RaceProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("5052494d-2dab-0341-6972-6f6861424c45")
    val TX_UUID: UUID = UUID.fromString("43484152-2dab-3241-6972-6f6861424c45") // write
    val RX_UUID: UUID = UUID.fromString("43484152-2dab-3141-6972-6f6861424c45") // notify
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private const val HEAD: Byte = 0x05
    private const val TYPE_EXPECT_RESPONSE: Byte = 0x5A
    private const val TYPE_NO_RESPONSE: Byte = 0x5C
    const val TYPE_RESPONSE: Byte = 0x5B

    const val ID_BUILD_VERSION = 0x1E08
    const val ID_RELAY = 0x1532

    // Razer relay payload: prefix from the USB capture (RACE[6..] = USB report data[1..]).
    private val RAZER_PREFIX = byteArrayOf(0x00, 0x60, 0x00, 0x00, 0x00, 0x05, 0x00, 0x00, 0x00)
    private const val RAZER_CLASS_BRIGHTNESS: Byte = 0xC1.toByte()

    /** Build a RACE frame. */
    fun frame(id: Int, payload: ByteArray, expectResponse: Boolean): ByteArray {
        val len = 2 + payload.size // includes 2 bytes of id
        val out = ByteArray(6 + payload.size)
        out[0] = HEAD
        out[1] = if (expectResponse) TYPE_EXPECT_RESPONSE else TYPE_NO_RESPONSE
        out[2] = (len and 0xFF).toByte()
        out[3] = ((len ushr 8) and 0xFF).toByte()
        out[4] = (id and 0xFF).toByte()
        out[5] = ((id ushr 8) and 0xFF).toByte()
        payload.copyInto(out, 6)
        return out
    }

    /** Firmware version query (read-only). */
    fun buildVersionFrame(): ByteArray = frame(ID_BUILD_VERSION, ByteArray(0), expectResponse = true)

    /**
     * Brightness command (RACE relay). value 0..255: 0 = off, 255 = max.
     * CRC is not verified by the firmware on input → 0.
     */
    fun brightnessFrame(value: Int, expectResponse: Boolean = false): ByteArray {
        val v = value.coerceIn(0, 255)
        val payload = ByteArray(63) // same as USB report data[1..63]
        RAZER_PREFIX.copyInto(payload, 0)
        payload[9] = RAZER_CLASS_BRIGHTNESS
        payload[10] = 0x00 // command_id
        payload[11] = 0x01 // param count
        payload[12] = v.toByte()
        // the rest stays zero; crc (payload[61]) is left at 0 (not verified)
        return frame(ID_RELAY, payload, expectResponse)
    }

    /**
     * What is allowed to be sent to the headset: brightness (C1), effect frames C0
     * (confirmed on the device) and the version query. Everything else is blocked.
     */
    fun isAllowedWrite(frame: ByteArray): Boolean {
        if (frame.size < 6) return false
        val id = (frame[4].toInt() and 0xFF) or ((frame[5].toInt() and 0xFF) shl 8)
        if (id == ID_BUILD_VERSION) return true
        if (id != ID_RELAY || frame.size < 16) return false
        val cls = frame[6 + 9].toInt() and 0xFF
        val mode = frame[6 + 10].toInt() and 0xFF
        return cls == (RAZER_CLASS_BRIGHTNESS.toInt() and 0xFF) ||
            cls == 0x41 || cls == 0x40 ||
            (cls == 0xC0 && mode == 0x80)
    }

    /**
     * Effect frames (class C0). Layout confirmed on the device:
     * `[10]=0x80`, `[11]` — size, `[12]` — mode, then the arguments.
     * Mode 0x00 — off, 0x01 — static color (R, G, B).
     */
    private fun effectPayload(size: Int, vararg args: Byte): ByteArray {
        val payload = ByteArray(63)
        RAZER_PREFIX.copyInto(payload, 0)
        payload[9] = 0xC0.toByte()
        payload[10] = 0x80.toByte()
        payload[11] = size.toByte()
        args.forEachIndexed { index, value -> payload[12 + index] = value }
        return payload
    }

    /** Any mode: static carries the color, animations only the mode number. */
    fun effectFrame(
        mode: Int,
        red: Int = 0,
        green: Int = 0,
        blue: Int = 0,
        withColor: Boolean = false
    ): ByteArray = if (withColor) {
        frame(
            ID_RELAY,
            effectPayload(
                4,
                mode.toByte(),
                red.coerceIn(0, 255).toByte(),
                green.coerceIn(0, 255).toByte(),
                blue.coerceIn(0, 255).toByte()
            ),
            expectResponse = true
        )
    } else {
        frame(ID_RELAY, effectPayload(1, mode.toByte()), expectResponse = true)
    }

    /** Static color: mode 0x01 and RGB. */
    fun effectStaticFrame(red: Int, green: Int, blue: Int): ByteArray =
        effectFrame(0x01, red, green, blue, withColor = true)

    /** Breathing between two colors: mode 0x02, size 7. */
    fun effectBreathingTwoColorFrame(
        red: Int,
        green: Int,
        blue: Int,
        red2: Int,
        green2: Int,
        blue2: Int
    ): ByteArray = frame(
        ID_RELAY,
        effectPayload(
            7,
            0x02,
            red.coerceIn(0, 255).toByte(),
            green.coerceIn(0, 255).toByte(),
            blue.coerceIn(0, 255).toByte(),
            red2.coerceIn(0, 255).toByte(),
            green2.coerceIn(0, 255).toByte(),
            blue2.coerceIn(0, 255).toByte()
        ),
        expectResponse = true
    )

    /**
     * GET frames: SET class without the high bit (`0xC0`→`0x40`, `0xC1`→`0x41`).
     * The response comes back with the same class; mode/value sit in the first argument.
     */
    fun brightnessQueryFrame(): ByteArray = getFrame(0x41)

    fun effectQueryFrame(): ByteArray = getFrame(0x40)



    private fun getFrame(razerClass: Int): ByteArray {
        val payload = ByteArray(63)
        RAZER_PREFIX.copyInto(payload, 0)
        payload[9] = razerClass.toByte()
        payload[10] = 0x00
        payload[11] = 0x01
        payload[12] = 0x00
        return frame(ID_RELAY, payload, expectResponse = true)
    }

    /** Brightness value from the 0x41 response (first argument). */
    fun parseBrightness(resp: ByteArray): Int? {
        if (responseClass(resp) != 0x41) return null
        return responseArgument(resp, 0)
    }


    /** Effect mode from the 0x40 response. */
    fun parseEffectMode(resp: ByteArray): Int? {
        if (responseClass(resp) != 0x40) return null
        return responseArgument(resp, 0)
    }

    /** Color from the 0x40 response, if the mode is static. */
    fun parseEffectColor(resp: ByteArray): Triple<Int, Int, Int>? {
        if (responseClass(resp) != 0x40) return null
        if (responseArgument(resp, 0) != 0x01) return null
        val r = responseArgument(resp, 1) ?: return null
        val g = responseArgument(resp, 2) ?: return null
        val b = responseArgument(resp, 3) ?: return null
        return Triple(r, g, b)
    }

    /** Class in the response: payload starts at index 6, the class sits in [9]. */
    private fun responseClass(resp: ByteArray): Int? {
        if (resp.size < 16) return null
        val id = (resp[4].toInt() and 0xFF) or ((resp[5].toInt() and 0xFF) shl 8)
        if (id != ID_RELAY) return null
        return resp[6 + 9].toInt() and 0xFF
    }

    /** Response argument: payload starts at index 6, class in [9], arguments from [12]. */
    private fun responseArgument(resp: ByteArray, index: Int): Int? {
        if (resp.size < 6) return null
        val id = (resp[4].toInt() and 0xFF) or ((resp[5].toInt() and 0xFF) shl 8)
        if (id != ID_RELAY) return null
        val argCount = resp.getOrNull(6 + 11)?.toInt()?.and(0xFF) ?: return null
        if (index >= argCount) return null
        return resp.getOrNull(6 + 12 + index)?.toInt()?.and(0xFF)
    }

    /**
     * Brightness the firmware sets on every power-on: its lighting init writes
     * this constant and never applies the level it has stored. Reading it back
     * therefore means "the headset has been restarted", not "the user chose 25 %".
     * No percent maps to this value (25 % is 63, 26 % is 66), so the app itself
     * never writes it.
     */
    const val BOOT_BRIGHTNESS = 0x41

    /** UI 0..100 → wire 0..255 (linear; 0 = off). */
    fun percentToValue(percent: Int): Int = (percent.coerceIn(0, 100) * 255) / 100

    /** wire 0..255 → UI 0..100. */
    fun valueToPercent(value: Int): Int = (value.coerceIn(0, 255) * 100 + 127) / 255

    /**
     * Parse the BUILD_VERSION response (id 0x1E08): the payload holds ASCII segments,
     * e.g. "ab156x_evb", "IoT_SDK_for_BT_Audio_V3.5.1.c96sp_1", and a date.
     * Returns a compact firmware string or null.
     */
    fun parseFirmware(resp: ByteArray): String? {
        if (resp.size < 7) return null
        if ((resp.getOrNull(4)?.toInt()?.and(0xFF) ?: 0) or
            ((resp.getOrNull(5)?.toInt()?.and(0xFF) ?: 0) shl 8) != ID_BUILD_VERSION
        ) return null
        val body = resp.copyOfRange(6, resp.size)
        val segments = asciiSegments(body, minLen = 4)
        // platform (ab156x...) and SDK version (...V3.5.1...)
        val platform = segments.firstOrNull { it.contains("ab15", ignoreCase = true) }
        val sdk = segments.firstOrNull { it.contains("SDK", ignoreCase = true) }
        val ver = sdk?.let { Regex("V\\d+(\\.\\d+)+").find(it)?.value } ?: sdk
        return when {
            ver != null && platform != null -> "$ver ($platform)"
            ver != null -> ver
            sdk != null -> sdk
            segments.isNotEmpty() -> segments.first()
            else -> null
        }
    }

    private fun asciiSegments(data: ByteArray, minLen: Int): List<String> {
        val res = mutableListOf<String>()
        val sb = StringBuilder()
        for (b in data) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) {
                sb.append(c.toChar())
            } else {
                if (sb.length >= minLen) res.add(sb.toString())
                sb.setLength(0)
            }
        }
        if (sb.length >= minLen) res.add(sb.toString())
        return res
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02x".format(it) }
}
