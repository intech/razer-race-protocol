package com.krakenv4.lighting.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.krakenv4.lighting.race.RaceProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.ArrayDeque
import java.util.UUID

enum class ConnectionState { Disconnected, Connecting, Connected }

data class DeviceInfo(val model: String? = null, val firmware: String? = null)

/**
 * Connects to an already bonded Kraken V4 BLE device and controls the lighting
 * through RACE (see [RaceProtocol]). GATT operations are serialized by a queue.
 */
@SuppressLint("MissingPermission")
class KrakenBleManager(private val context: Context) : LightingTransport {

    override val connectionState = MutableStateFlow(ConnectionState.Disconnected)
    override val deviceInfo = MutableStateFlow(DeviceInfo())
    override val lastError = MutableStateFlow<String?>(null)
    override val batteryPercent = MutableStateFlow<Int?>(null)
    override val deviceBrightness = MutableStateFlow<Int?>(null)
    override val deviceEffectMode = MutableStateFlow<Int?>(null)
    override val deviceColor = MutableStateFlow<Triple<Int, Int, Int>?>(null)

    // Generic Access / Device Name: the name the headset itself reports. The DIS
    // Model Number (0x2A24) is useless here, it holds "AIROHA-DIS-EXAMPLE".
    private val GAP_SERVICE: UUID = UUID.fromString("00001800-0000-1000-8000-00805f9b34fb")
    private val DEVICE_NAME: UUID = UUID.fromString("00002a00-0000-1000-8000-00805f9b34fb")

    // Standard Battery Service: many BLE headsets expose the charge here.
    private val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    private val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

    private var gatt: BluetoothGatt? = null
    // Last known charge: the broadcast is rare, and without a cache the header stays empty.
    private val batteryPrefs = context.getSharedPreferences("device_state", Context.MODE_PRIVATE)
    private var txChar: BluetoothGattCharacteristic? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var modelChar: BluetoothGattCharacteristic? = null
    private var batteryChar: BluetoothGattCharacteristic? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private sealed interface Op {
        data object EnableNotify : Op
        data object ReadModel : Op
        data object QueryFirmware : Op
        data object ReadBattery : Op
        data class Write(val data: ByteArray, val withResponse: Boolean) : Op
    }

    private val queue = ArrayDeque<Op>()
    private var busy = false
    // The user (or auto-start) wants the link kept up: after a drop we reconnect
    // ourselves with a pause. An explicit disconnect() clears that wish.
    private var wantConnected = false
    private var retryAttempt = 0

    private val retryRunnable = Runnable { connectInternal() }

    // A frame may get no response (the device went to sleep). Without a safety net
    // the queue would stay stuck in busy forever and the app would look "dead".
    private val opTimeout = Runnable {
        if (busy) {
            Log.w(TAG, "operation timed out, continuing queue")
            busy = false
            processNext()
        }
    }

    fun findBondedDevice(): BluetoothDevice? {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = mgr?.adapter ?: return null
        val krakens = adapter.bondedDevices.filter { d ->
            val n = d.name ?: ""
            n.contains("Kraken", ignoreCase = true) &&
                (d.type == BluetoothDevice.DEVICE_TYPE_LE || d.type == BluetoothDevice.DEVICE_TYPE_DUAL)
        }
        // prefer the BLE variant ("... - BLE")
        return krakens.firstOrNull { (it.name ?: "").contains("BLE", ignoreCase = true) }
            ?: krakens.firstOrNull()
    }

    override fun connect() {
        wantConnected = true
        registerBatteryReceiver()
        registerAdapterReceiver()
        if (connectionState.value != ConnectionState.Disconnected) return
        connectInternal()
    }

    /**
     * Enabling Bluetooth does not wait for the next retry: the adapter event
     * arrives immediately and the connection starts without a pause.
     */
    private val adapterStateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action != android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(
                android.bluetooth.BluetoothAdapter.EXTRA_STATE,
                -1
            )
            Log.d(TAG, "adapter state=$state wantConnected=$wantConnected")
            when (state) {
                android.bluetooth.BluetoothAdapter.STATE_ON -> if (wantConnected) {
                    retryAttempt = 0
                    handler.removeCallbacks(retryRunnable)
                    handler.post { connectInternal() }
                }

                // The adapter was turned off: the GATT callback may never arrive, and
                // without this the status stayed "Connected" forever.
                android.bluetooth.BluetoothAdapter.STATE_OFF,
                android.bluetooth.BluetoothAdapter.STATE_TURNING_OFF -> {
                    runCatching { gatt?.close() }
                    cleanup()
                    lastError.value = LightingTransport.ERROR_BLUETOOTH_OFF
                }
            }
        }
    }

    private fun registerAdapterReceiver() {
        // Only this receiver is re-registered here. Dropping the battery receiver
        // as well silently cancelled the registration made a line earlier in
        // connect(), and the charge never reached the app.
        runCatching { context.unregisterReceiver(adapterStateReceiver) }
        runCatching {
            context.registerReceiver(
                adapterStateReceiver,
                android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            )
        }
    }

    /**
     * A single connection attempt. A failure is not final: until the user
     * disconnects on their own, we retry with a growing pause.
     */
    private fun connectInternal() {
        if (!wantConnected) return
        if (connectionState.value != ConnectionState.Disconnected) return
        val device = findBondedDevice() ?: run {
            // Bluetooth is off or the headset is not bonded: wait and try again,
            // so the connection happens by itself once Bluetooth is turned on.
            // Only a disabled adapter is reported as such: right after it is
            // switched on the bonded list can still be empty for a moment.
            val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            lastError.value = if (adapter?.isEnabled == true) {
                "Headset not paired"
            } else {
                LightingTransport.ERROR_BLUETOOTH_OFF
            }
            scheduleRetry()
            return
        }
        // A new attempt is under way: the reason of the previous failure, the
        // "turn on Bluetooth" hint included, no longer describes the state.
        lastError.value = null
        connectionState.value = ConnectionState.Connecting
        seedBattery()
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            connectionState.value = ConnectionState.Disconnected
            lastError.value = "Can't connect, retrying…"
            scheduleRetry()
        }
    }

    /** Retry after a pause of 2, 4, 8, 16 and then 30 seconds. */
    private fun scheduleRetry() {
        if (!wantConnected) return
        handler.removeCallbacks(retryRunnable)
        val delay = (RETRY_BASE_MS shl retryAttempt.coerceAtMost(4)).coerceAtMost(RETRY_MAX_MS)
        retryAttempt++
        Log.d(TAG, "retry in ${delay}ms (attempt $retryAttempt)")
        handler.postDelayed(retryRunnable, delay)
    }

    override fun disconnect() {
        wantConnected = false
        retryAttempt = 0
        // No retry is pending after a manual disconnect: a leftover error would
        // keep the header in "Connecting…".
        lastError.value = null
        handler.removeCallbacks(retryRunnable)
        runCatching { context.unregisterReceiver(adapterStateReceiver) }
        runCatching { context.unregisterReceiver(batteryReceiver) }
        gatt?.disconnect()
        gatt?.close()
        cleanup()
    }

    /** Set brightness 0..255 (0 = off). No response awaited — for a smooth slider. */
    override fun setBrightness(value: Int) {
        if (connectionState.value != ConnectionState.Connected) return
        enqueue(Op.Write(RaceProtocol.brightnessFrame(value, expectResponse = false), withResponse = false))
    }

    /**
     * Effect and brightness as one operation: brightness goes out after the ACK
     * for the effect frame. A static mode restores the brightness saved in the
     * headset, so our command must arrive strictly after it.
     */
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
        if (connectionState.value != ConnectionState.Connected) return
        val effectFrame = if (twoColor) {
            RaceProtocol.effectBreathingTwoColorFrame(red, green, blue, red2, green2, blue2)
        } else {
            RaceProtocol.effectFrame(mode, red, green, blue, withColor)
        }
        // The effect frame resets brightness to the value saved in the headset, so
        // ours follows right after it. The GATT queue keeps the order, while waiting
        // for the RACE response (0x5B) between frames caused visible flicker.
        enqueue(Op.Write(effectFrame, withResponse = true))
        enqueue(
            Op.Write(
                RaceProtocol.brightnessFrame(brightness, expectResponse = false),
                withResponse = false
            )
        )
    }

    /**
     * The charge arrives as a system broadcast over the classic HFP profile
     * (`BATTERY_LEVEL_CHANGED`): that is what the phone shows. Kraken V4 has no
     * GATT Battery Service, which has nothing to do with the charge itself.
     */
    private val batteryReceiver = object : android.content.BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action != ACTION_BATTERY_LEVEL_CHANGED) return
            val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
            val device = intent.getParcelableExtra<android.bluetooth.BluetoothDevice>(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)
            Log.d(
                TAG,
                "battery broadcast: level=$level keys=${intent.extras?.keySet()} device=${device?.address}"
            )
            // The broadcast is sent for every Bluetooth device: another headset's
            // charge must not show up as the Kraken's.
            val name = runCatching { device?.name }.getOrNull() ?: return
            if (!name.contains("Kraken", ignoreCase = true)) return
            if (level in 0..100) {
                batteryPercent.value = level
                batteryPrefs.edit()
                    .putInt(KEY_BATTERY, level)
                    .putLong(KEY_BATTERY_AT, System.currentTimeMillis())
                    .apply()
            } else {
                // "Unknown" arrives when the headset drops off the phone. The
                // cached number is dropped too, or the next connection would
                // start with the charge of a headset that was switched off.
                batteryPercent.value = null
                batteryPrefs.edit().clear().apply()
            }
        }
    }

    /**
     * The broadcast only comes when the charge changes, so the starting value is
     * taken from the system. The method is hidden: without it the header stays
     * empty until the first change (sometimes tens of minutes).
     */
    private fun seedBattery() {
        // Hidden API is unusable on HyperOS (returns -1), so the only seed is the
        // last broadcast. It goes stale: older than the TTL is discarded.
        val saved = batteryPrefs.getInt(KEY_BATTERY, -1)
        val savedAt = batteryPrefs.getLong(KEY_BATTERY_AT, 0L)
        val fresh = savedAt > 0 && System.currentTimeMillis() - savedAt <= BATTERY_CACHE_TTL_MS
        Log.d(TAG, "battery cache=$saved age=${System.currentTimeMillis() - savedAt}ms")
        batteryPercent.value = saved.takeIf { fresh && it in 0..100 }
        if (!fresh) batteryPrefs.edit().clear().apply()
    }

    private fun registerBatteryReceiver() {
        runCatching { context.unregisterReceiver(batteryReceiver) }
        val filter = android.content.IntentFilter(ACTION_BATTERY_LEVEL_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(batteryReceiver, filter, android.content.Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(batteryReceiver, filter)
        }
        Log.d(TAG, "battery sticky=${sticky?.getIntExtra(EXTRA_BATTERY_LEVEL, -1)}")
        if (sticky != null) {
            val level = sticky.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
            if (level in 0..100) {
                batteryPercent.value = level
                batteryPrefs.edit()
                    .putInt(KEY_BATTERY, level)
                    .putLong(KEY_BATTERY_AT, System.currentTimeMillis())
                    .apply()
            }
        }
    }

    private fun cleanup() {
        gatt = null
        txChar = null; rxChar = null; modelChar = null; batteryChar = null
        batteryPercent.value = null
        // Model and firmware are read from the headset on every connection; a
        // name shown without a link would be a guess from the pairing record.
        deviceInfo.value = DeviceInfo()
        // The read state belongs to one connection. Left in place, an identical
        // answer after a reconnect would not be emitted again, and the listener
        // would never learn that the headset had been asked anew.
        deviceBrightness.value = null
        deviceEffectMode.value = null
        deviceColor.value = null
        queue.clear(); busy = false
        connectionState.value = ConnectionState.Disconnected
    }

    private fun enqueue(op: Op) {
        queue.add(op)
        processNext()
    }

    private fun processNext() {
        if (busy) return
        val g = gatt ?: return
        val op = queue.poll() ?: return
        busy = true
        handler.postDelayed(opTimeout, OP_TIMEOUT_MS)
        when (op) {
            Op.EnableNotify -> {
                val rx = rxChar
                if (rx == null) { opDone(); return }
                g.setCharacteristicNotification(rx, true)
                val cccd = rx.getDescriptor(RaceProtocol.CCCD_UUID)
                if (cccd == null) { opDone(); return }
                writeDescriptor(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            }
            Op.ReadModel -> {
                val c = modelChar
                if (c == null) { opDone(); return }
                g.readCharacteristic(c)
            }
            Op.QueryFirmware -> {
                val tx = txChar
                if (tx == null) { opDone(); return }
                writeCharacteristic(g, tx, RaceProtocol.buildVersionFrame(), withResponse = true)
            }
            Op.ReadBattery -> {
                val c = batteryChar
                if (c == null) { opDone(); return }
                g.readCharacteristic(c)
            }
            is Op.Write -> {
                val tx = txChar
                if (tx == null) { opDone(); return }
                if (!RaceProtocol.isAllowedWrite(op.data)) {
                    // Hard interlock: unconfirmed frames never reach the device,
                    // even if someone adds them in the calling code.
                    Log.w(TAG, "write blocked by allowlist: " + RaceProtocol.toHex(op.data))
                    opDone()
                    return
                }
                Log.d(TAG, "TX: " + RaceProtocol.toHex(op.data))
                writeCharacteristic(g, tx, op.data, op.withResponse)
            }
        }
    }

    private fun opDone() {
        handler.removeCallbacks(opTimeout)
        busy = false
        processNext()
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristic(g: BluetoothGatt, c: BluetoothGattCharacteristic, data: ByteArray, withResponse: Boolean) {
        val type = if (withResponse) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, data, type)
        } else {
            c.writeType = type
            c.value = data
            g.writeCharacteristic(c)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value)
        } else {
            d.value = value
            g.writeDescriptor(d)
        }
    }

    private val callback = object : android.bluetooth.BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                // The 69-byte brightness frame exceeds the default ATT MTU (23). Raise
                // the MTU BEFORE writing, otherwise the command is truncated.
                // discoverServices — after onMtuChanged.
                if (!g.requestMtu(247)) g.discoverServices()
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                g.close()
                cleanup()
                // Without this text the user only sees "Disconnected" and does not know
                // the headset is not responding (often because it is switched off).
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    lastError.value = when (status) {
                        // The status line holds one line of text: keep these short.
                        GATT_CONN_TIMEOUT -> "Headset not responding"
                        else -> "Connect error $status, retrying…"
                    }
                    scheduleRetry()
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(RaceProtocol.SERVICE_UUID)
            txChar = svc?.getCharacteristic(RaceProtocol.TX_UUID)
            rxChar = svc?.getCharacteristic(RaceProtocol.RX_UUID)
            modelChar = g.getService(GAP_SERVICE)?.getCharacteristic(DEVICE_NAME)
            batteryChar = g.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
            // Log the service list: without it there is no way to tell whether the
            // headset reports the charge and what other GATT capabilities it has.
            // Full GATT map in the log: without the characteristics it is
            // impossible to tell which vendor service could carry the charge.
            g.services.forEach { svc ->
                Log.d(TAG, "GATT service ${svc.uuid}: " + svc.characteristics.joinToString { c ->
                    "${c.uuid}(${c.properties.toString(16)})"
                })
            }
            if (txChar == null || rxChar == null) {
                lastError.value = "RACE service not found"
                g.close()
                cleanup()
                scheduleRetry()
                return
            }
            queue.clear(); busy = false
            enqueue(Op.EnableNotify)
            enqueue(Op.ReadModel)
            enqueue(Op.QueryFirmware)
            enqueue(Op.ReadBattery)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            // notify is on — the lighting can be controlled
            connectionState.value = ConnectionState.Connected
            retryAttempt = 0
            lastError.value = null
            // Read the actual headset state: brightness and mode with color.
            enqueue(Op.Write(RaceProtocol.brightnessQueryFrame(), withResponse = true))
            enqueue(Op.Write(RaceProtocol.effectQueryFrame(), withResponse = true))
            opDone()
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                handleRead(c.uuid, c.value)
            }
            opDone()
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            handleRead(c.uuid, value)
            opDone()
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            c: BluetoothGattCharacteristic,
            status: Int
        ) {
            opDone()
        }


        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                handleNotify(c.uuid, c.value)
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handleNotify(c.uuid, value)
        }
    }

    private fun handleRead(uuid: UUID, value: ByteArray?) {
        if (value == null || value.isEmpty()) return
        if (uuid == BATTERY_LEVEL) {
            // Battery Level — one byte, 0..100.
            batteryPercent.value = value[0].toInt() and 0xFF
            return
        }
        if (uuid == DEVICE_NAME) {
            // The BLE side of the headset advertises itself as "<model> - BLE".
            val s = value.toString(Charsets.UTF_8).trim('\u0000', ' ').removeSuffix(" - BLE")
            Log.d(TAG, "device name read: $s")
            if (s.isNotEmpty()) deviceInfo.value = deviceInfo.value.copy(model = s)
        }
    }

    private fun handleNotify(uuid: UUID, value: ByteArray?) {
        if (uuid == RaceProtocol.RX_UUID) {
        }
        if (uuid == RaceProtocol.RX_UUID && value != null) {
            // A full dump of the response is the only way to check new frames.
            Log.d(TAG, "RX ${value.size} B: " + RaceProtocol.toHex(value))
            RaceProtocol.parseFirmware(value)?.let { fw ->
                deviceInfo.value = deviceInfo.value.copy(firmware = fw)
            }
            RaceProtocol.parseBrightness(value)?.let { deviceBrightness.value = it }
            RaceProtocol.parseEffectMode(value)?.let { mode ->
                deviceEffectMode.value = mode
                deviceColor.value = RaceProtocol.parseEffectColor(value)
            }
        }
    }

    private companion object {
        /** HCI "connection timeout" (0x93): the device did not answer the connection. */
        const val GATT_CONN_TIMEOUT = 147
        const val TAG = "KrakenBle"
        const val RETRY_BASE_MS = 2_000L
        const val RETRY_MAX_MS = 30_000L
        const val OP_TIMEOUT_MS = 2_500L
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        const val KEY_BATTERY = "battery_level"
        const val KEY_BATTERY_AT = "battery_level_at"
        /** Stale charge is worse than none: older than this is not shown at all. */
        const val BATTERY_CACHE_TTL_MS = 60 * 60 * 1000L
    }
}
