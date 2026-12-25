package app.fieldwatch.domain

/**
 * One read from the Bluetooth SIG Device Information Service (0x180A).
 * Only the well-known characteristics in that service are read; nothing
 * proprietary and nothing that is not plain read-only text or a serial number.
 */
data class DeviceInfoField(val label: String, val value: String)

/** One GATT characteristic found while reading a device's lab connection. */
data class GattCharacteristicInfo(
    val uuid: String,
    val properties: List<String>,
    /** Only set for a characteristic this reader is allowed to read (see [GattLab.READABLE]). */
    val value: String? = null,
)

/** One GATT service found while reading a device's lab connection. */
data class GattServiceInfo(
    val uuid: String,
    val name: String?,
    val characteristics: List<GattCharacteristicInfo>,
)

/** Why a lab connection attempt did not produce a result. */
enum class GattFailure {
    NO_PERMISSION,
    NOT_FOUND,
    CONNECT_FAILED,
    SERVICES_FAILED,
    TIMEOUT,
    CANCELLED,
}

/** Outcome of one lab connection attempt. Exactly one of [services] or [failure] is meaningful. */
data class GattResult(
    val deviceKey: String,
    val connecting: Boolean,
    val services: List<GattServiceInfo> = emptyList(),
    val deviceInfo: List<DeviceInfoField> = emptyList(),
    val failure: GattFailure? = null,
) {
    val done: Boolean get() = !connecting && (services.isNotEmpty() || failure != null)
}

/**
 * Bluetooth SIG 16-bit UUIDs this reader knows by name, and the subset it will
 * read the value of. Everything else is listed (UUID and properties only) but
 * not read, so the lab connection cannot pull proprietary or sensitive data.
 */
object GattLab {
    const val SERVICE_DEVICE_INFO = "0000180a-0000-1000-8000-00805f9b34fb"
    const val SERVICE_BATTERY = "0000180f-0000-1000-8000-00805f9b34fb"

    private val serviceNames = mapOf(
        "00001800-0000-1000-8000-00805f9b34fb" to "Generic Access",
        "00001801-0000-1000-8000-00805f9b34fb" to "Generic Attribute",
        SERVICE_DEVICE_INFO to "Device Information",
        SERVICE_BATTERY to "Battery",
        "0000180d-0000-1000-8000-00805f9b34fb" to "Heart Rate",
        "0000181c-0000-1000-8000-00805f9b34fb" to "User Data",
        "0000fe9f-0000-1000-8000-00805f9b34fb" to "Google Fast Pair",
    )

    private val deviceInfoChars = mapOf(
        "00002a29-0000-1000-8000-00805f9b34fb" to "Manufacturer",
        "00002a24-0000-1000-8000-00805f9b34fb" to "Model number",
        "00002a25-0000-1000-8000-00805f9b34fb" to "Serial number",
        "00002a26-0000-1000-8000-00805f9b34fb" to "Firmware revision",
        "00002a27-0000-1000-8000-00805f9b34fb" to "Hardware revision",
        "00002a28-0000-1000-8000-00805f9b34fb" to "Software revision",
    )

    /** Characteristics this reader will read the value of. Device Information text, and battery level. */
    val READABLE: Set<String> = deviceInfoChars.keys + setOf(
        "00002a19-0000-1000-8000-00805f9b34fb", // Battery Level
    )

    fun serviceName(uuid: String): String? = serviceNames[normalize(uuid)]

    fun deviceInfoLabel(uuid: String): String? = deviceInfoChars[normalize(uuid)]

    fun isDeviceInfoChar(uuid: String): Boolean = normalize(uuid) in deviceInfoChars

    fun normalize(uuid: String): String = uuid.trim().lowercase()

    /** Printable text for a Device Information characteristic. Battery level is read separately. */
    fun decodeDeviceInfoText(bytes: ByteArray): String {
        val text = bytes.toString(Charsets.UTF_8).trim { it.isISOControl() || it == '\u0000' }
        return text.ifBlank { "(empty)" }
    }

    fun decodeBatteryLevel(bytes: ByteArray): String? {
        val pct = bytes.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        if (pct !in 0..100) return null
        return "$pct%"
    }
}
