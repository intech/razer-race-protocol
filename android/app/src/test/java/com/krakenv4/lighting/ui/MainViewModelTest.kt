package com.krakenv4.lighting.ui

import com.krakenv4.lighting.ble.ConnectionState
import com.krakenv4.lighting.ble.DeviceInfo
import com.krakenv4.lighting.ble.LightingTransport
import com.krakenv4.lighting.race.RaceProtocol
import com.krakenv4.lighting.settings.EffectMode
import com.krakenv4.lighting.settings.InMemoryKeyValueStore
import com.krakenv4.lighting.settings.LightingSettings
import com.krakenv4.lighting.settings.LightingSettingsStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    @Test
    fun `no command is sent before the headset connects`() = runTest(mainRule.dispatcher) {
        val transport = FakeTransport()
        MainViewModel(LightingSettingsStore(InMemoryKeyValueStore()), transport)

        advanceTimeBy(2_000)

        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun `connecting only reads state and writes nothing`() =
        runTest(mainRule.dispatcher) {
            val transport = FakeTransport()
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            store.save(LightingSettings(brightnessPercent = 40, lastNonZeroPercent = 40))
            MainViewModel(store, transport)

            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(500)

            assertTrue(transport.sent.isEmpty())
            assertTrue(transport.staticColors.isEmpty())
        }

    @Test
    fun `brightness changes are only persisted while disconnected`() =
        runTest(mainRule.dispatcher) {
            val transport = FakeTransport()
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            val vm = MainViewModel(store, transport)

            vm.onBrightness(70)
            advanceTimeBy(1_000)

            assertTrue(transport.sent.isEmpty())
            assertEquals(70, store.load().brightnessPercent)
        }

    @Test
    fun `state read from the headset is adopted into settings`() =
        runTest(mainRule.dispatcher) {
            val transport = FakeTransport()
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            MainViewModel(store, transport)

            transport.deviceBrightness.value = 128
            transport.deviceEffectMode.value = 1
            transport.deviceColor.value = Triple(10, 20, 30)
            advanceTimeBy(500)

            val loaded = store.load()
            assertEquals(50, loaded.brightnessPercent)
            assertEquals(EffectMode.STATIC, loaded.effect)
            assertEquals(Triple(10, 20, 30), Triple(loaded.red, loaded.green, loaded.blue))
            assertTrue(transport.sent.isEmpty())
        }

    // The headset comes back from power-off at a fixed level. Without this the
    // app adopted it and the user's 75 % silently turned into 25 %.
    @Test
    fun `saved brightness is sent back when the headset reports its power-on level`() =
        runTest(mainRule.dispatcher) {
            val transport = FakeTransport()
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            val vm = MainViewModel(store, transport)
            vm.onBrightness(75)
            advanceTimeBy(1_000)
            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(1_000)
            transport.sent.clear()

            transport.deviceBrightness.value = RaceProtocol.BOOT_BRIGHTNESS
            transport.deviceEffectMode.value = 4
            advanceTimeBy(100)
            // The color arrives as a separate update of the same answer.
            transport.deviceColor.value = Triple(1, 2, 3)
            advanceTimeBy(1_500)

            assertEquals(75, store.load().brightnessPercent)
            assertEquals(EffectMode.WHEEL, store.load().effect)
            assertEquals(listOf(RaceProtocol.percentToValue(75)), transport.sent)
        }

    // The restart marker only works while the app can never write it itself.
    @Test
    fun `no percent maps to the power-on brightness`() {
        assertTrue((0..100).none { RaceProtocol.percentToValue(it) == RaceProtocol.BOOT_BRIGHTNESS })
    }

    @Test
    fun `brightness changes are sent after the debounce`() =
        runTest(mainRule.dispatcher) {
            val transport = FakeTransport()
            val vm = MainViewModel(LightingSettingsStore(InMemoryKeyValueStore()), transport)
            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(500)
            val baseline = transport.sent.size

            vm.onBrightness(10)
            advanceTimeBy(200)
            assertEquals(baseline, transport.sent.size)

            advanceTimeBy(300)
            assertEquals(baseline + 1, transport.sent.size)
            assertEquals(RaceProtocol.percentToValue(10), transport.sent.last())
        }

    @Test
    fun `settings changes survive a restart`() = runTest(mainRule.dispatcher) {
        val store = LightingSettingsStore(InMemoryKeyValueStore())
        val vm = MainViewModel(store, FakeTransport())

        vm.onBrightness(55)
        advanceTimeBy(500)

        assertEquals(55, store.load().brightnessPercent)
    }

    @Test
    fun `toggling through the model restores the previous brightness`() =
        runTest(mainRule.dispatcher) {
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            val transport = FakeTransport()
            val vm = MainViewModel(store, transport)
            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(500)

            vm.onBrightness(60)
            advanceTimeBy(500)
            vm.onLightsToggle(false)
            advanceTimeBy(500)
            assertEquals(0, store.load().brightnessPercent)

            vm.onLightsToggle(true)
            advanceTimeBy(500)
            assertEquals(60, store.load().brightnessPercent)
        }

    @Test
    fun `toggling the switch off sends brightness zero and no effect frame`() =
        runTest(mainRule.dispatcher) {
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            val transport = FakeTransport()
            val vm = MainViewModel(store, transport)
            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(300)

            vm.onBrightness(40)
            advanceTimeBy(600)
            vm.onLightsToggle(false)
            advanceTimeBy(600)

            // Zero brightness is what the headset reports back on reconnect; an
            // effect frame here would leave it dark but still reading as on.
            assertEquals(0, transport.sent.last())
            assertEquals(1, transport.effectModes.size)
        }

    @Test
    fun `changing the effect while the light is off sends nothing`() =
        runTest(mainRule.dispatcher) {
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            val transport = FakeTransport()
            val vm = MainViewModel(store, transport)
            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(300)

            vm.onBrightness(45)
            advanceTimeBy(600)
            vm.onLightsToggle(false)
            advanceTimeBy(600)
            val sentBefore = transport.sent.size
            val effectsBefore = transport.effectModes.size
            vm.setEffect(EffectMode.WHEEL)
            advanceTimeBy(600)

            // An effect frame would light the headset up behind a switch that says off.
            assertEquals(sentBefore, transport.sent.size)
            assertEquals(effectsBefore, transport.effectModes.size)

            // Turning the light back on applies the effect chosen meanwhile.
            vm.onLightsToggle(true)
            advanceTimeBy(600)
            assertEquals(EffectMode.WHEEL.wireMode, transport.effectModes.last())
            assertEquals(RaceProtocol.percentToValue(45), transport.sent.last())
        }

    @Test
    fun `turning on applies the static color and brightness`() =
        runTest(mainRule.dispatcher) {
            val store = LightingSettingsStore(InMemoryKeyValueStore())
            val transport = FakeTransport()
            val vm = MainViewModel(store, transport)
            transport.connectionState.value = ConnectionState.Connected
            advanceTimeBy(300)

            vm.onBrightness(40)
            advanceTimeBy(600)

            assertEquals(1, transport.staticColors.size)
            assertEquals(listOf(RaceProtocol.percentToValue(40)), transport.sent)
        }

    private class FakeTransport : LightingTransport {
        override val connectionState = MutableStateFlow(ConnectionState.Disconnected)
        override val deviceInfo = MutableStateFlow(DeviceInfo())
        override val lastError = MutableStateFlow<String?>(null)
        override val batteryPercent = MutableStateFlow<Int?>(null)
        override val deviceBrightness = MutableStateFlow<Int?>(null)
        override val deviceEffectMode = MutableStateFlow<Int?>(null)
        override val deviceColor = MutableStateFlow<Triple<Int, Int, Int>?>(null)
        val sent = mutableListOf<Int>()
        val effectModes = mutableListOf<Int>()
        val staticColors = mutableListOf<Triple<Int, Int, Int>>()

        override fun connect() {
            connectionState.value = ConnectionState.Connected
        }

        override fun disconnect() {
            connectionState.value = ConnectionState.Disconnected
        }

        override fun setBrightness(value: Int) {
            sent += value
        }

        override fun setEffectAndBrightness(
            mode: Int,
            red: Int,
            green: Int,
            blue: Int,
            withColor: Boolean,
            brightness: Int,
            twoColor: Boolean,
            red2: Int,
            green2: Int,
            blue2: Int
        ) {
            effectModes += mode
            if (withColor) staticColors += Triple(red, green, blue)
            sent += brightness
        }
    }
}
