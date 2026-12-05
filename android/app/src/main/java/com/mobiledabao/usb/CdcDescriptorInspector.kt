package com.mobiledabao.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice

sealed class CdcDiscoveryResult {
    data class Valid(val descriptor: CdcDescriptorInfo) : CdcDiscoveryResult()
    data class Unsupported(val reason: String) : CdcDiscoveryResult()
}

/**
 * Dynamically inspects USB interfaces and endpoints to discover CDC-ACM descriptors.
 * Never hardcodes interface indices or endpoint addresses.
 */
object CdcDescriptorInspector {

    fun snapshotFromAndroidDevice(device: UsbDevice): UsbDeviceSnapshot {
        val interfaces = buildList {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                val endpoints = buildList {
                    for (e in 0 until intf.endpointCount) {
                        val ep = intf.getEndpoint(e)
                        add(
                            UsbEndpointSummary(
                                address = ep.address,
                                directionIn = ep.direction == UsbConstants.USB_DIR_IN,
                                type = ep.type,
                                maxPacketSize = ep.maxPacketSize
                            )
                        )
                    }
                }
                add(
                    UsbInterfaceSummary(
                        id = intf.id,
                        interfaceClass = intf.interfaceClass,
                        interfaceSubclass = intf.interfaceSubclass,
                        interfaceProtocol = intf.interfaceProtocol,
                        endpoints = endpoints
                    )
                )
            }
        }

        val role = when {
            device.vendorId == DabaoUsbIds.VENDOR_ID &&
                device.productId == DabaoUsbIds.RUNTIME_PRODUCT_ID -> UsbDeviceRole.DABAO_RUNTIME
            device.vendorId == DabaoUsbIds.VENDOR_ID &&
                device.productId == DabaoUsbIds.BOOTLOADER_PRODUCT_ID -> UsbDeviceRole.DABAO_BOOTLOADER
            else -> UsbDeviceRole.OTHER
        }

        return UsbDeviceSnapshot(
            deviceKey = device.deviceName,
            deviceId = device.deviceId,
            deviceName = device.deviceName,
            vendorId = device.vendorId,
            productId = device.productId,
            manufacturerName = device.manufacturerName,
            productName = device.productName,
            interfaceCount = device.interfaceCount,
            role = role,
            interfaces = interfaces
        )
    }

    fun inspectCdcDescriptors(snapshot: UsbDeviceSnapshot): CdcDiscoveryResult {
        val commIntf = snapshot.interfaces.firstOrNull {
            it.interfaceClass == DabaoUsbIds.CDC_COMM_CLASS &&
                it.interfaceSubclass == DabaoUsbIds.CDC_COMM_SUBCLASS_ACM
        } ?: return CdcDiscoveryResult.Unsupported(
            "Missing CDC ACM control interface (class 0x02, subclass 0x02)."
        )

        val dataIntf = snapshot.interfaces.firstOrNull {
            it.interfaceClass == DabaoUsbIds.CDC_DATA_CLASS
        } ?: return CdcDiscoveryResult.Unsupported(
            "Missing CDC Data interface (class 0x0A)."
        )

        val bulkIn = dataIntf.endpoints.firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.directionIn
        } ?: return CdcDiscoveryResult.Unsupported(
            "CDC Data interface ${dataIntf.id} is missing a Bulk IN endpoint."
        )

        val bulkOut = dataIntf.endpoints.firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && !it.directionIn
        } ?: return CdcDiscoveryResult.Unsupported(
            "CDC Data interface ${dataIntf.id} is missing a Bulk OUT endpoint."
        )

        return CdcDiscoveryResult.Valid(
            CdcDescriptorInfo(
                commInterfaceId = commIntf.id,
                dataInterfaceId = dataIntf.id,
                bulkInEndpointAddress = bulkIn.address,
                bulkOutEndpointAddress = bulkOut.address,
                bulkInMaxPacketSize = bulkIn.maxPacketSize,
                bulkOutMaxPacketSize = bulkOut.maxPacketSize
            )
        )
    }
}
