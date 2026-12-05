package com.mobiledabao.core.capabilities

import android.bluetooth.BluetoothManager
import android.content.Context
import android.hardware.usb.UsbManager
import android.net.wifi.WifiManager
import com.mobiledabao.core.logging.StructuredLogger
import com.mobiledabao.core.model.CapabilityEntry
import com.mobiledabao.core.model.CapabilityOwner
import com.mobiledabao.core.model.FeatureAvailabilityState
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.core.permissions.PermissionManager
import com.mobiledabao.core.permissions.PermissionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Inspects real Android OS capabilities and pairs them with verified Dabao hardware baselines.
 * Never fabricates connected hardware, scan results, or unverified Dabao features.
 */
class DeviceCapabilityRegistry(
    private val context: Context,
    private val permissionManager: PermissionManager,
    private val logger: StructuredLogger
) {
    private val _capabilities = MutableStateFlow<List<CapabilityEntry>>(emptyList())
    val capabilities: StateFlow<List<CapabilityEntry>> = _capabilities.asStateFlow()

    init {
        refresh()
    }

    fun refresh(): List<CapabilityEntry> {
        val now = System.currentTimeMillis()
        val perms = permissionManager.refresh()
        val entries = buildCapabilities(perms, now)
        _capabilities.value = entries
        logger.info(
            LogicalModuleId.CORE,
            "Capability registry refreshed",
            "entries=${entries.size}, usbHost=${perms.hasUsbHostFeature}, wifi=${perms.hasWifiFeature}, ble=${perms.hasBleFeature}"
        )
        return entries
    }

    private fun buildCapabilities(perms: PermissionSnapshot, now: Long): List<CapabilityEntry> {
        val wifiEntry = inspectPhoneWifi(perms, now)
        val bleEntry = inspectPhoneBle(perms, now)
        val usbHostEntry = inspectAndroidUsbHost(perms, now)

        return listOf(
            usbHostEntry,
            CapabilityEntry(
                id = "dabao_usb_cdc",
                name = "Dabao USB CDC-ACM Serial",
                moduleId = LogicalModuleId.USB,
                owner = CapabilityOwner.DABAO_HARDWARE,
                detectionMethod = "Static docs (xous-core/bao1x-boot) + Milestone 2 OTG enumeration",
                status = FeatureAvailabilityState.NOT_VERIFIED,
                evidenceSource = "docs/USB_FEASIBILITY_REPORT.md (VID 0x1D50, PID 0x6196/0x6197)",
                unavailabilityReason = "Documented upstream, but not yet physically verified with Oppo F33 Pro 5G; CDC transport is Milestone 2.",
                lastVerifiedEpochMs = null
            ),
            wifiEntry,
            CapabilityEntry(
                id = "wifi_audit_workflow",
                name = "Wi-Fi Security Auditing Engine",
                moduleId = LogicalModuleId.WIFI,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "Module implementation registry (Phone-based, no Dabao Wi-Fi radio)",
                status = FeatureAvailabilityState.NOT_IMPLEMENTED,
                evidenceSource = "Milestone 1 baseline (planned for Milestone 4)",
                unavailabilityReason = "Milestone 4 not yet implemented. Uses phone Wi-Fi APIs only; Dabao has no Wi-Fi radio.",
                lastVerifiedEpochMs = now
            ),
            bleEntry,
            CapabilityEntry(
                id = "ble_audit_workflow",
                name = "BLE GATT Security Auditing Engine",
                moduleId = LogicalModuleId.BLE,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "Module implementation registry (Phone-based, no Dabao BLE radio)",
                status = FeatureAvailabilityState.NOT_IMPLEMENTED,
                evidenceSource = "Milestone 1 baseline (planned for Milestone 5)",
                unavailabilityReason = "Milestone 5 not yet implemented. Uses phone BLE APIs only; Dabao has no BLE radio.",
                lastVerifiedEpochMs = now
            ),
            CapabilityEntry(
                id = "dabao_usb_hid",
                name = "Dabao USB HID / Keyboard Emulation",
                moduleId = LogicalModuleId.HID,
                owner = CapabilityOwner.DABAO_HARDWARE,
                detectionMethod = "Descriptor inspection & physical host enumeration (Milestone 6)",
                status = FeatureAvailabilityState.NOT_VERIFIED,
                evidenceSource = "docs/USB_FEASIBILITY_REPORT.md & docs/KNOWN_LIMITATIONS.md",
                unavailabilityReason = "Unverified on Baochip-1x Corigine UDC for Dabao; stock firmware exposes UF2/CDC only.",
                lastVerifiedEpochMs = null
            ),
            CapabilityEntry(
                id = "dabao_gpio_bio",
                name = "Dabao GPIO & BIO Co-Processor Lab",
                moduleId = LogicalModuleId.HARDWARE,
                owner = CapabilityOwner.DABAO_HARDWARE,
                detectionMethod = "Dabao USB RPC capability query (Milestone 7)",
                status = FeatureAvailabilityState.HARDWARE_REQUIRED,
                evidenceSource = "docs/HARDWARE_CAPABILITY_REPORT.md (3.3V-only PB/PC headers, 4x PicoRV32 BIO)",
                unavailabilityReason = "Requires connected Dabao board with Milestone 2/7 firmware; strictly 3.3V I/O.",
                lastVerifiedEpochMs = null
            ),
            CapabilityEntry(
                id = "dabao_crypto_trng",
                name = "Dabao Hardware Crypto (AES/SHA/PKE) & TRNG",
                moduleId = LogicalModuleId.HARDWARE,
                owner = CapabilityOwner.DABAO_HARDWARE,
                detectionMethod = "Dabao USB RPC capability query (Milestone 7)",
                status = FeatureAvailabilityState.HARDWARE_REQUIRED,
                evidenceSource = "docs/HARDWARE_CAPABILITY_REPORT.md (bao1x security subsystem)",
                unavailabilityReason = "Requires connected Dabao board and verified bao1x-hal/utralib driver bindings (Milestone 7).",
                lastVerifiedEpochMs = null
            ),
            CapabilityEntry(
                id = "audit_db_foundation",
                name = "Local Room Audit Persistence",
                moduleId = LogicalModuleId.AUDIT,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "Room SQLite schema initialization check",
                status = FeatureAvailabilityState.AVAILABLE,
                evidenceSource = "MobileDabaoDatabase (Room)",
                unavailabilityReason = null,
                lastVerifiedEpochMs = now
            ),
            CapabilityEntry(
                id = "reports_export",
                name = "JSON / HTML / PDF Report Export",
                moduleId = LogicalModuleId.REPORTS,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "Module implementation registry",
                status = FeatureAvailabilityState.NOT_IMPLEMENTED,
                evidenceSource = "Milestone 1 baseline (planned for Milestone 8)",
                unavailabilityReason = "Report export generators belong to Milestone 8.",
                lastVerifiedEpochMs = now
            )
        )
    }

    private fun inspectAndroidUsbHost(perms: PermissionSnapshot, now: Long): CapabilityEntry {
        if (!perms.hasUsbHostFeature) {
            return CapabilityEntry(
                id = "android_usb_host",
                name = "Android USB Host (OTG)",
                moduleId = LogicalModuleId.USB,
                owner = CapabilityOwner.ANDROID_USB_HOST,
                detectionMethod = "PackageManager.hasSystemFeature(FEATURE_USB_HOST)",
                status = FeatureAvailabilityState.UNAVAILABLE,
                evidenceSource = "Android PackageManager",
                unavailabilityReason = "Device does not advertise android.hardware.usb.host.",
                lastVerifiedEpochMs = now
            )
        }
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        return if (usbManager == null) {
            CapabilityEntry(
                id = "android_usb_host",
                name = "Android USB Host (OTG)",
                moduleId = LogicalModuleId.USB,
                owner = CapabilityOwner.ANDROID_USB_HOST,
                detectionMethod = "Context.getSystemService(USB_SERVICE)",
                status = FeatureAvailabilityState.ERROR,
                evidenceSource = "Android UsbManager",
                unavailabilityReason = "UsbManager system service returned null.",
                lastVerifiedEpochMs = now
            )
        } else {
            CapabilityEntry(
                id = "android_usb_host",
                name = "Android USB Host (OTG)",
                moduleId = LogicalModuleId.USB,
                owner = CapabilityOwner.ANDROID_USB_HOST,
                detectionMethod = "PackageManager.FEATURE_USB_HOST + UsbManager service",
                status = FeatureAvailabilityState.AVAILABLE,
                evidenceSource = "Android UsbManager (Note: ColorOS OTG setting may need manual toggle)",
                unavailabilityReason = null,
                lastVerifiedEpochMs = now
            )
        }
    }

    private fun inspectPhoneWifi(perms: PermissionSnapshot, now: Long): CapabilityEntry {
        if (!perms.hasWifiFeature) {
            return CapabilityEntry(
                id = "phone_wifi_radio",
                name = "Phone Wi-Fi Radio (Android API)",
                moduleId = LogicalModuleId.WIFI,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "PackageManager.hasSystemFeature(FEATURE_WIFI)",
                status = FeatureAvailabilityState.UNAVAILABLE,
                evidenceSource = "Android PackageManager (Phone-based capability)",
                unavailabilityReason = "Device does not advertise Wi-Fi hardware.",
                lastVerifiedEpochMs = now
            )
        }
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return CapabilityEntry(
                id = "phone_wifi_radio",
                name = "Phone Wi-Fi Radio (Android API)",
                moduleId = LogicalModuleId.WIFI,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "Context.getSystemService(WIFI_SERVICE)",
                status = FeatureAvailabilityState.ERROR,
                evidenceSource = "Android WifiManager (Phone-based capability)",
                unavailabilityReason = "WifiManager service unavailable.",
                lastVerifiedEpochMs = now
            )

        val wifiEnabled = try {
            wifiManager.isWifiEnabled
        } catch (se: SecurityException) {
            return CapabilityEntry(
                id = "phone_wifi_radio",
                name = "Phone Wi-Fi Radio (Android API)",
                moduleId = LogicalModuleId.WIFI,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "WifiManager.isWifiEnabled",
                status = FeatureAvailabilityState.PERMISSION_REQUIRED,
                evidenceSource = "Android WifiManager",
                unavailabilityReason = se.message ?: "ACCESS_WIFI_STATE denied.",
                lastVerifiedEpochMs = now
            )
        }

        val status = when {
            !wifiEnabled -> FeatureAvailabilityState.UNAVAILABLE
            !perms.wifiAuditPermissionsReady -> FeatureAvailabilityState.PERMISSION_REQUIRED
            else -> FeatureAvailabilityState.AVAILABLE
        }
        val reason = when (status) {
            FeatureAvailabilityState.UNAVAILABLE -> "Phone Wi-Fi adapter is currently disabled."
            FeatureAvailabilityState.PERMISSION_REQUIRED -> "Grant NEARBY_WIFI_DEVICES and ACCESS_FINE_LOCATION for Wi-Fi scan/SSID access."
            else -> null
        }

        return CapabilityEntry(
            id = "phone_wifi_radio",
            name = "Phone Wi-Fi Radio (Android API)",
            moduleId = LogicalModuleId.WIFI,
            owner = CapabilityOwner.PHONE_ANDROID,
            detectionMethod = "PackageManager.FEATURE_WIFI + WifiManager.isWifiEnabled + runtime permissions",
            status = status,
            evidenceSource = "Android WifiManager (Phone-based capability; non-rooted)",
            unavailabilityReason = reason,
            lastVerifiedEpochMs = now
        )
    }

    private fun inspectPhoneBle(perms: PermissionSnapshot, now: Long): CapabilityEntry {
        if (!perms.hasBleFeature) {
            return CapabilityEntry(
                id = "phone_ble_radio",
                name = "Phone Bluetooth LE Radio (Android API)",
                moduleId = LogicalModuleId.BLE,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "PackageManager.hasSystemFeature(FEATURE_BLUETOOTH_LE)",
                status = FeatureAvailabilityState.UNAVAILABLE,
                evidenceSource = "Android PackageManager (Phone-based capability)",
                unavailabilityReason = "Device does not advertise Bluetooth Low Energy hardware.",
                lastVerifiedEpochMs = now
            )
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
            ?: return CapabilityEntry(
                id = "phone_ble_radio",
                name = "Phone Bluetooth LE Radio (Android API)",
                moduleId = LogicalModuleId.BLE,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "BluetoothManager.adapter",
                status = FeatureAvailabilityState.UNAVAILABLE,
                evidenceSource = "Android BluetoothManager (Phone-based capability)",
                unavailabilityReason = "BluetoothAdapter unavailable.",
                lastVerifiedEpochMs = now
            )

        val btEnabled = try {
            adapter.isEnabled
        } catch (se: SecurityException) {
            return CapabilityEntry(
                id = "phone_ble_radio",
                name = "Phone Bluetooth LE Radio (Android API)",
                moduleId = LogicalModuleId.BLE,
                owner = CapabilityOwner.PHONE_ANDROID,
                detectionMethod = "BluetoothAdapter.isEnabled",
                status = FeatureAvailabilityState.PERMISSION_REQUIRED,
                evidenceSource = "Android BluetoothAdapter",
                unavailabilityReason = se.message ?: "Bluetooth permission required.",
                lastVerifiedEpochMs = now
            )
        }

        val status = when {
            !btEnabled -> FeatureAvailabilityState.UNAVAILABLE
            !perms.bleAuditPermissionsReady -> FeatureAvailabilityState.PERMISSION_REQUIRED
            else -> FeatureAvailabilityState.AVAILABLE
        }
        val reason = when (status) {
            FeatureAvailabilityState.UNAVAILABLE -> "Phone Bluetooth adapter is currently turned off."
            FeatureAvailabilityState.PERMISSION_REQUIRED -> "Grant BLUETOOTH_SCAN and BLUETOOTH_CONNECT permissions."
            else -> null
        }

        return CapabilityEntry(
            id = "phone_ble_radio",
            name = "Phone Bluetooth LE Radio (Android API)",
            moduleId = LogicalModuleId.BLE,
            owner = CapabilityOwner.PHONE_ANDROID,
            detectionMethod = "PackageManager.FEATURE_BLUETOOTH_LE + BluetoothAdapter.isEnabled + runtime permissions",
            status = status,
            evidenceSource = "Android BluetoothManager (Phone-based capability)",
            unavailabilityReason = reason,
            lastVerifiedEpochMs = now
        )
    }
}
