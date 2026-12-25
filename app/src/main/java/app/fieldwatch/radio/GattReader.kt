package app.fieldwatch.radio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.fieldwatch.domain.DeviceInfoField
import app.fieldwatch.domain.GattCharacteristicInfo
import app.fieldwatch.domain.GattFailure
import app.fieldwatch.domain.GattLab
import app.fieldwatch.domain.GattResult
import app.fieldwatch.domain.GattServiceInfo

/**
 * One-shot lab GATT connection: connect, discover services, read the well-known
 * Device Information / Battery characteristics ([GattLab.READABLE]), then disconnect.
 * This is explicit, operator-initiated, and transmits (it is a real BLE connection,
 * not passive listening) — the caller must only use it on equipment it owns or is
 * authorized to test, and must hold BLUETOOTH_CONNECT before calling [connect].
 *
 * At most one connection runs at a time; starting a new one cancels any prior one.
 */
class GattReader(private val context: Context) {
    private var gatt: BluetoothGatt? = null
    private val handler = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null
    @Volatile private var onResult: ((GattResult) -> Unit)? = null
    @Volatile private var deviceKey: String = ""
    @Volatile private var finished = false

    @SuppressLint("MissingPermission")
    fun connect(mac: String, deviceKey: String, onResult: (GattResult) -> Unit) {
        cancel()
        finished = false
        this.deviceKey = deviceKey
        this.onResult = onResult
        onResult(GattResult(deviceKey = deviceKey, connecting = true))
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.NOT_FOUND))
            return
        }
        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(mac)
        } catch (e: IllegalArgumentException) {
            finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.NOT_FOUND))
            return
        }
        try {
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, callback)
            }
        } catch (e: SecurityException) {
            finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.NO_PERMISSION))
            return
        }
        timeoutRunnable = Runnable {
            finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.TIMEOUT))
        }
        handler.postDelayed(timeoutRunnable!!, TIMEOUT_MS)
    }

    @SuppressLint("MissingPermission")
    fun cancel() {
        val current = gatt
        gatt = null
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        timeoutRunnable = null
        if (current != null && !finished) {
            try {
                current.disconnect()
                current.close()
            } catch (_: SecurityException) {
            }
        }
        finished = true
        onResult = null
    }

    private fun finish(result: GattResult) {
        if (finished) return
        finished = true
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        timeoutRunnable = null
        val current = gatt
        gatt = null
        if (current != null) {
            try {
                current.disconnect()
                current.close()
            } catch (_: SecurityException) {
            }
        }
        handler.post { onResult?.invoke(result) }
        onResult = null
    }

    @SuppressLint("MissingPermission")
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                try {
                    g.discoverServices()
                } catch (_: SecurityException) {
                    finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.NO_PERMISSION))
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (status != BluetoothGatt.GATT_SUCCESS && !finished) {
                    finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.CONNECT_FAILED))
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.SERVICES_FAILED))
                return
            }
            val services = g.services.orEmpty()
            toRead.clear()
            for (svc in services) {
                for (ch in svc.characteristics.orEmpty()) {
                    val uuid = GattLab.normalize(ch.uuid.toString())
                    if (uuid in GattLab.READABLE && (ch.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        toRead += ch
                    }
                }
            }
            pendingServices = services
            readNext(g)
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                readValues[GattLab.normalize(characteristic.uuid.toString())] = value
            }
            readNext(g)
        }
    }

    private val toRead = ArrayDeque<BluetoothGattCharacteristic>()
    private val readValues = HashMap<String, ByteArray>()
    private var pendingServices: List<BluetoothGattService> = emptyList()

    @SuppressLint("MissingPermission")
    private fun readNext(g: BluetoothGatt) {
        val next = toRead.removeFirstOrNull()
        if (next == null) {
            buildResult(g)
            return
        }
        try {
            if (!g.readCharacteristic(next)) readNext(g)
        } catch (_: SecurityException) {
            finish(GattResult(deviceKey = deviceKey, connecting = false, failure = GattFailure.NO_PERMISSION))
        }
    }

    private fun buildResult(g: BluetoothGatt) {
        val services = pendingServices.map { svc ->
            val uuid = svc.uuid.toString()
            GattServiceInfo(
                uuid = uuid,
                name = GattLab.serviceName(uuid),
                characteristics = svc.characteristics.orEmpty().map { ch ->
                    val chUuid = GattLab.normalize(ch.uuid.toString())
                    GattCharacteristicInfo(
                        uuid = ch.uuid.toString(),
                        properties = propertyNames(ch.properties),
                        value = readValues[chUuid]?.let { decode(chUuid, it) },
                    )
                },
            )
        }
        val info = ArrayList<DeviceInfoField>()
        for ((uuid, bytes) in readValues) {
            val label = GattLab.deviceInfoLabel(uuid) ?: continue
            info += DeviceInfoField(label, GattLab.decodeDeviceInfoText(bytes))
        }
        readValues["00002a19-0000-1000-8000-00805f9b34fb"]?.let { bytes ->
            GattLab.decodeBatteryLevel(bytes)?.let { info += DeviceInfoField("Battery level", it) }
        }
        finish(GattResult(deviceKey = deviceKey, connecting = false, services = services, deviceInfo = info))
    }

    private fun decode(uuid: String, bytes: ByteArray): String =
        if (GattLab.isDeviceInfoChar(uuid)) {
            GattLab.decodeDeviceInfoText(bytes)
        } else {
            GattLab.decodeBatteryLevel(bytes) ?: bytes.joinToString(" ") { "%02x".format(it) }
        }

    private fun propertyNames(props: Int): List<String> {
        val out = ArrayList<String>(4)
        if (props and BluetoothGattCharacteristic.PROPERTY_READ != 0) out += "read"
        if (props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) out += "write"
        if (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) out += "notify"
        if (props and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) out += "indicate"
        return out
    }

    companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
