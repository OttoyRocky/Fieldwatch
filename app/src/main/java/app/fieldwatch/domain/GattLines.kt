package app.fieldwatch.domain

/** Strings for the lab GATT connection (Device Detail, BLE devices only). Added in 1.2.8. */
internal object GattLines {
    private const val V = "1.2.8"
    private fun line(key: String, text: String, slot: LanguageSlot) = EnglishLine(key, text, slot, V)

    val all: List<EnglishLine> = listOf(
        line("gatt.connect.button", "Connect (lab only)", LanguageSlot.CONTROL),
        line("gatt.disconnect.button", "Disconnect", LanguageSlot.CONTROL),
        line(
            "gatt.confirm.title",
            "Connect to this device?",
            LanguageSlot.CONTROL,
        ),
        line(
            "gatt.confirm.body",
            "This opens a real Bluetooth connection and transmits. Only use it on equipment you own or are authorized to test. The device may notice the connection.",
            LanguageSlot.BODY,
        ),
        line("gatt.confirm.go", "Connect", LanguageSlot.CONTROL),
        line("gatt.confirm.cancel", "Cancel", LanguageSlot.CONTROL),
        line("gatt.connecting", "Connecting…", LanguageSlot.BODY),
        line(
            "gatt.failed.no.permission",
            "Fieldwatch does not have the Bluetooth connect permission.",
            LanguageSlot.BODY,
        ),
        line("gatt.failed.not.found", "Could not find this device. Bluetooth may be off.", LanguageSlot.BODY),
        line("gatt.failed.connect", "The device did not accept the connection.", LanguageSlot.BODY),
        line("gatt.failed.services", "Connected, but reading its services failed.", LanguageSlot.BODY),
        line("gatt.failed.timeout", "No answer after 15 seconds. Giving up.", LanguageSlot.BODY),
        line("gatt.device.info.title", "Device information", LanguageSlot.CONTROL),
        line("gatt.services.title", "Services", LanguageSlot.CONTROL),
        line("gatt.no.device.info", "No Device Information service, or no field a reader can read.", LanguageSlot.BODY),
        line("gatt.service.count", "{count} characteristics", LanguageSlot.BODY),
    )
}
