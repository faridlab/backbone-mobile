package id.startapp.presentation.util.printing

/**
 * iOS Bluetooth printer manager — NOT YET IMPLEMENTED.
 *
 * iOS BLE receipt printing (CoreBluetooth discovery + ESC/POS write
 * characteristic) is a separate feature project. This actual exists so the
 * iOS target compiles; it reports no printers and fails print calls loudly
 * rather than silently pretending to succeed.
 *
 * TODO(iOS): implement CoreBluetooth scan/connect + write ESC/POS bytes.
 */
actual class BluetoothPrinterManager {
    actual fun getPairedPrinters(): List<PrinterDevice> = emptyList()

    actual suspend fun print(address: String, data: ByteArray): PrintResult =
        PrintResult.Error("Bluetooth printing is not supported on iOS yet")
}

actual fun createBluetoothPrinterManager(): BluetoothPrinterManager = BluetoothPrinterManager()
