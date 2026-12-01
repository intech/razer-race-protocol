package com.krakenv4.lighting.ble

import kotlinx.coroutines.flow.StateFlow

/**
 * What the UI needs from the Bluetooth layer: link state, device details,
 * the last error, and the lighting commands.
 *
 * The interface exists for testability: brightness/effect logic is covered on
 * the JVM with a fake transport, no Android Bluetooth involved.
 */
interface LightingTransport {
    val connectionState: StateFlow<ConnectionState>
    val deviceInfo: StateFlow<DeviceInfo>
    val lastError: StateFlow<String?>

    /** State read back from the headset. */
    val deviceBrightness: StateFlow<Int?>
    val deviceEffectMode: StateFlow<Int?>
    val deviceColor: StateFlow<Triple<Int, Int, Int>?>

    /** Charge in percent, or null while the headset has not reported it. */
    val batteryPercent: StateFlow<Int?>

    fun connect()
    fun disconnect()

    /** Brightness 0..255; 0 means off. */
    fun setBrightness(value: Int)

    /**
     * Effect and brightness in one go. The effect frame resets brightness to the
     * value stored in the headset, so the brightness command follows it.
     */
    fun setEffectAndBrightness(
        mode: Int,
        red: Int,
        green: Int,
        blue: Int,
        withColor: Boolean,
        brightness: Int,
        twoColor: Boolean = false,
        red2: Int = 0,
        green2: Int = 0,
        blue2: Int = 0
    )

    companion object {
        /**
         * The one [lastError] value the header shows to the user: unlike a failed
         * attempt, switched-off Bluetooth does not fix itself by retrying.
         */
        const val ERROR_BLUETOOTH_OFF = "Turn on Bluetooth"
    }
}
