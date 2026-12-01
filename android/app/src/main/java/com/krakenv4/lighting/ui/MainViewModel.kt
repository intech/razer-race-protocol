package com.krakenv4.lighting.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.krakenv4.lighting.ble.ConnectionState
import com.krakenv4.lighting.ble.LightingTransport
import com.krakenv4.lighting.race.RaceProtocol
import com.krakenv4.lighting.settings.EffectMode
import com.krakenv4.lighting.settings.LightingSettings
import com.krakenv4.lighting.settings.LightingSettingsStore
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val connection: ConnectionState = ConnectionState.Disconnected,
    val model: String? = null,
    val firmware: String? = null,
    val brightnessPercent: Int = LightingSettings.DEFAULT_BRIGHTNESS,
    /** Level the slider shows while the light is off, and returns to when it is turned on. */
    val lastNonZeroPercent: Int = LightingSettings.DEFAULT_BRIGHTNESS,
    val autoConnect: Boolean = LightingSettings.DEFAULT_AUTO_CONNECT,
    val effect: EffectMode = EffectMode.STATIC,
    val red: Int = 68,
    val green: Int = 214,
    val blue: Int = 44,
    val red2: Int = 68,
    val green2: Int = 214,
    val blue2: Int = 44,
    val batteryPercent: Int? = null,
    val error: String? = null
) {
    val lightsOn: Boolean get() = brightnessPercent > 0
}

/**
 * Screen state and the link to the headset.
 *
 * Brightness is sent over two different paths, and that matters:
 * 1. a user action — after the slider stops moving;
 * 2. a connection being established — one immediate frame with the saved value.
 *
 * Sending "from state" without that split would produce a frame at app start,
 * when the headset is not connected yet.
 *
 * `store` and `ble` come from outside, so the sending logic can be tested on the
 * JVM with a fake transport (see `MainViewModelTest`).
 */
@OptIn(FlowPreview::class)
class MainViewModel(
    private val store: LightingSettingsStore,
    private val ble: LightingTransport
) : ViewModel() {

    private val initialSettings = store.load()
    private val settings = MutableStateFlow(initialSettings)
    // null — the device state is unknown (after a drop or at start).
    private var appliedOn: Boolean? = null
    private var appliedEffect: EffectMode? = null
    // While the read state is being moved into the settings, writes are suppressed.
    private var suppressWritesUntil = 0L

    /** The saved level has already been sent back after a headset restart on this connection. */
    private var brightnessRestored = false

    init {
        // Every change is saved; the debounce suppresses a write per slider pixel.
        // The initial value is written too — harmless, and it protects against a
        // lost first change if the collector started after it.
        viewModelScope.launch {
            settings
                .debounce(SAVE_DEBOUNCE_MS)
                .distinctUntilChanged()
                .collect { store.save(it) }
        }

        // User action: applied after a pause, and only while connected.
        viewModelScope.launch {
            settings.drop(1)
                .map { it.brightnessPercent }
                .distinctUntilChanged()
                .debounce(BRIGHTNESS_DEBOUNCE_MS)
                .collect { percent -> applyLighting(percent) }
        }

        // Effect change — immediately, no debounce: it is a rare action, and a delay
        // here reads as "it did not switch".
        viewModelScope.launch {
            settings
                .map { it.effect }
                .distinctUntilChanged()
                .drop(1)
                .collect { applyEffect(it) }
        }

        viewModelScope.launch {
            settings
                .map {
                    listOf(it.red, it.green, it.blue, it.red2, it.green2, it.blue2)
                }
                .distinctUntilChanged()
                .drop(1)
                .collect { applyEffect(settings.value.effect) }
        }

        // Connection: we write nothing. The manager reads the state itself
        // (0x41 brightness, 0x40 mode and color), and we accept it below.
        // After a drop the device state is unknown.
        viewModelScope.launch {
            ble.connectionState
                .filter { it == ConnectionState.Disconnected }
                .collect {
                    appliedOn = null
                    appliedEffect = null
                    brightnessRestored = false
                }
        }

        // The headset is the source of truth: the read state is moved into the settings.
        // Writes are suppressed during the transfer, otherwise we would read and
        // immediately overwrite.
        viewModelScope.launch {
            combine(
                ble.deviceBrightness,
                ble.deviceEffectMode,
                ble.deviceColor
            ) { brightness, effect, color -> Triple(brightness, effect, color) }
                .filter { it.first != null && it.second != null }
                .collect { (brightness, effect, color) ->
                    // The headset forgets brightness when it is switched off and
                    // comes back at a fixed level. That answer is not a choice to
                    // adopt: the saved level is kept and sent back instead.
                    val saved = settings.value.brightnessPercent
                    val restarted = brightness == RaceProtocol.BOOT_BRIGHTNESS &&
                        RaceProtocol.percentToValue(saved) != brightness
                    val percent = if (restarted) saved else RaceProtocol.valueToPercent(brightness!!)
                    suppressWritesUntil = System.nanoTime() / 1_000_000 + 800
                    settings.update { current ->
                        current.copy(
                            brightnessPercent = percent,
                            lastNonZeroPercent = if (percent > 0) percent else current.lastNonZeroPercent,
                            effect = EffectMode.fromWire(effect!!),
                            red = color?.first ?: current.red,
                            green = color?.second ?: current.green,
                            blue = color?.third ?: current.blue
                        )
                    }
                    suppressWritesUntil = System.nanoTime() / 1_000_000 + 800
                    appliedOn = percent > 0
                    appliedEffect = settings.value.effect
                    // Effect and color arrive as separate updates of the same
                    // answer, so the level is sent once per connection.
                    if (restarted && !brightnessRestored) {
                        brightnessRestored = true
                        ble.setBrightness(RaceProtocol.percentToValue(saved))
                    }
                }
        }
    }

    /** Effect change: sent right away, without waiting for the slider pause. */
    private fun applyEffect(effect: EffectMode) {
        if (System.nanoTime() / 1_000_000 < suppressWritesUntil) return
        if (ble.connectionState.value != ConnectionState.Connected) return
        val percent = settings.value.brightnessPercent
        // With the light off nothing is sent: the effect frame would restart
        // the glow. The chosen effect goes out when the light is turned on.
        if (percent == 0) return
        appliedOn = true
        appliedEffect = effect
        ble.setEffectAndBrightness(
            effect.wireMode,
            settings.value.red,
            settings.value.green,
            settings.value.blue,
            effect.usesColor,
            RaceProtocol.percentToValue(percent),
            twoColor = effect == EffectMode.BREATHING,
            red2 = settings.value.red2,
            green2 = settings.value.green2,
            blue2 = settings.value.blue2
        )
    }

    /**
     * Bring the headset in line with the app state.
     *
     * The effect frame is sent only when the on/off state changes: it restarts the
     * glow, so repeating it on every slider move is not allowed — the light would
     * flicker and go dark. Brightness with the light already on goes as a single
     * command, as before.
     */
    private fun applyLighting(percent: Int) {
        if (System.nanoTime() / 1_000_000 < suppressWritesUntil) return
        if (ble.connectionState.value != ConnectionState.Connected) return
        val effect = settings.value.effect
        val on = percent > 0
        val brightness = RaceProtocol.percentToValue(percent)
        when {
            on && appliedOn != true -> {
                // Turning on: mode and brightness as one operation.
                ble.setEffectAndBrightness(
                    effect.wireMode,
                    settings.value.red,
                    settings.value.green,
                    settings.value.blue,
                    effect.usesColor,
                    brightness,
                    twoColor = effect == EffectMode.BREATHING,
                    red2 = settings.value.red2,
                    green2 = settings.value.green2,
                    blue2 = settings.value.blue2
                )
            }

            // Lighting off is brightness zero, the same frame Synapse sends for
            // its switch. The effect-off frame is not used: the headset goes
            // dark but keeps reporting the old mode and level, so a reconnect
            // would show the light as on.
            else -> ble.setBrightness(brightness)
        }
        appliedOn = on
        appliedEffect = effect
    }

    val uiState: StateFlow<UiState> = combine(
        ble.connectionState,
        ble.deviceInfo,
        ble.lastError,
        ble.batteryPercent,
        settings
    ) { connection, info, error, battery, current ->
        UiState(
            connection = connection,
            model = info.model,
            firmware = info.firmware,
            brightnessPercent = current.brightnessPercent,
            lastNonZeroPercent = current.lastNonZeroPercent,
            autoConnect = current.autoConnect,
            effect = current.effect,
            red = current.red,
            green = current.green,
            blue = current.blue,
            red2 = current.red2,
            green2 = current.green2,
            blue2 = current.blue2,
            batteryPercent = battery,
            error = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UiState(
            brightnessPercent = initialSettings.brightnessPercent,
            lastNonZeroPercent = initialSettings.lastNonZeroPercent,
            autoConnect = initialSettings.autoConnect,
            effect = initialSettings.effect
        )
    )

    fun connect() = ble.connect()

    fun disconnect() = ble.disconnect()

    fun onBrightness(percent: Int) {
        settings.update { it.withBrightness(percent) }
    }

    fun onLightsToggle(on: Boolean) {
        settings.update { it.withLightsOn(on) }
    }

    fun setAutoConnect(enabled: Boolean) {
        settings.update { it.copy(autoConnect = enabled) }
    }

    /** Effect choice; the shared settings pipeline persists and applies it. */
    fun setEffect(effect: EffectMode) {
        settings.update { it.copy(effect = effect) }
    }

    /** Color for the static effect. */
    fun setColor(red: Int, green: Int, blue: Int) {
        settings.update {
            it.copy(
                red = red.coerceIn(0, 255),
                green = green.coerceIn(0, 255),
                blue = blue.coerceIn(0, 255)
            )
        }
    }

    /** Second color — only for two-color breathing. */
    fun setColor2(red: Int, green: Int, blue: Int) {
        settings.update {
            it.copy(
                red2 = red.coerceIn(0, 255),
                green2 = green.coerceIn(0, 255),
                blue2 = blue.coerceIn(0, 255)
            )
        }
    }


    override fun onCleared() {
        ble.disconnect()
        super.onCleared()
    }

    private companion object {
        const val SAVE_DEBOUNCE_MS = 300L
        const val BRIGHTNESS_DEBOUNCE_MS = 400L
        // Default color, from before the UI had color picking.
    }
}
