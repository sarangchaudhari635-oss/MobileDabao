package com.mobiledabao.usb

/**
 * Dabao USB identity & CDC-ACM descriptor metadata.
 */
object DabaoUsbIds {
    const val VENDOR_ID = 0x1D50
    const val BOOTLOADER_PRODUCT_ID = 0x6196
    const val RUNTIME_PRODUCT_ID = 0x6197

    const val CDC_COMM_CLASS = 0x02
    const val CDC_COMM_SUBCLASS_ACM = 0x02
    const val CDC_DATA_CLASS = 0x0A

    const val USB_REQ_TYPE_CLASS_INTERFACE_OUT = 0x21
    const val CDC_SET_LINE_CODING = 0x20
    const val CDC_SET_CONTROL_LINE_STATE = 0x22
    const val CDC_DTR_RTS_MASK = 0x0003
    const val DEFAULT_BAUD_RATE = 115200
}

enum class UsbDeviceRole(val label: String) {
    DABAO_RUNTIME("Baochip-1x Dabao (Runtime Xous)"),
    DABAO_BOOTLOADER("Baochip-1x Bootloader (UF2 MSC — not RPC target)"),
    OTHER("Other USB Device")
}

data class UsbInterfaceSummary(
    val id: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val endpoints: List<UsbEndpointSummary>
)

data class UsbEndpointSummary(
    val address: Int,
    val directionIn: Boolean,
    val type: Int,
    val maxPacketSize: Int
)

data class UsbDeviceSnapshot(
    val deviceKey: String,
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturerName: String?,
    val productName: String?,
    val interfaceCount: Int,
    val role: UsbDeviceRole,
    val interfaces: List<UsbInterfaceSummary>
) {
    val vidPidHex: String
        get() = "0x%04X:0x%04X".format(vendorId, productId)
}

data class CdcDescriptorInfo(
    val commInterfaceId: Int,
    val dataInterfaceId: Int,
    val bulkInEndpointAddress: Int,
    val bulkOutEndpointAddress: Int,
    val bulkInMaxPacketSize: Int,
    val bulkOutMaxPacketSize: Int
)

enum class UsbPermissionState(val label: String) {
    NOT_REQUESTED("Not requested"),
    PENDING("Permission request pending"),
    GRANTED("Granted"),
    DENIED("Denied by user"),
    CANCELLED("Cancelled / detached")
}

enum class UsbLifecycleStage(val label: String) {
    DEVICE_NOT_CONNECTED("Device not connected"),
    DEVICE_DETECTED("Device detected"),
    PERMISSION_REQUIRED("Permission required"),
    PERMISSION_DENIED("Permission denied"),
    UNSUPPORTED_USB_CONFIGURATION("Unsupported USB configuration"),
    TRANSPORT_INITIALIZED("Transport initialized"),
    TRANSPORT_ERROR("Transport error")
}

data class DabaoCapabilitiesBitmap(
    val rawByte: Int,
    val usbCdcAvailable: Boolean,
    val usbHidSupported: Boolean,
    val gpioAvailable: Boolean,
    val bioAvailable: Boolean,
    val cryptoHwAvailable: Boolean,
    val trngHwAvailable: Boolean
) {
    companion object {
        fun fromByte(raw: Int): DabaoCapabilitiesBitmap {
            val v = raw and 0xFF
            return DabaoCapabilitiesBitmap(
                rawByte = v,
                usbCdcAvailable = (v and (1 shl 0)) != 0,
                usbHidSupported = (v and (1 shl 1)) != 0,
                gpioAvailable = (v and (1 shl 2)) != 0,
                bioAvailable = (v and (1 shl 3)) != 0,
                cryptoHwAvailable = (v and (1 shl 4)) != 0,
                trngHwAvailable = (v and (1 shl 5)) != 0
            )
        }
    }
}
