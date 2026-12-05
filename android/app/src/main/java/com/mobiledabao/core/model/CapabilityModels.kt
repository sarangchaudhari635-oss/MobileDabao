package com.mobiledabao.core.model

/**
 * Canonical availability states for every MobileDabao capability and module.
 */
enum class FeatureAvailabilityState {
    AVAILABLE,
    UNAVAILABLE,
    PERMISSION_REQUIRED,
    HARDWARE_REQUIRED,
    NOT_VERIFIED,
    NOT_IMPLEMENTED,
    ERROR
}

enum class CapabilityOwner {
    PHONE_ANDROID,
    DABAO_HARDWARE,
    ANDROID_USB_HOST
}

enum class LogicalModuleId(val displayName: String) {
    CORE("Core Platform"),
    USB("USB / OTG"),
    WIFI("Wi-Fi Audit"),
    BLE("BLE Audit"),
    HID("USB HID Research"),
    HARDWARE("Hardware Lab"),
    AUDIT("Audit History"),
    REPORTS("Reports"),
    SETTINGS("Settings")
}

/**
 * Honest capability descriptor backed by a real Android API check, hardware query,
 * or explicit static documentation baseline.
 */
data class CapabilityEntry(
    val id: String,
    val name: String,
    val moduleId: LogicalModuleId,
    val owner: CapabilityOwner,
    val detectionMethod: String,
    val status: FeatureAvailabilityState,
    val evidenceSource: String,
    val unavailabilityReason: String? = null,
    val lastVerifiedEpochMs: Long? = null
)

enum class DabaoConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    DISCOVERING("Discovering"),
    PERMISSION_REQUIRED("USB Permission Required"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    ERROR("Error")
}

enum class UsbSubsystemStatus(val label: String) {
    UNKNOWN("Unknown (not yet probed)"),
    UNSUPPORTED("Unsupported by Android device"),
    NO_DEVICES_DETECTED("Host supported; no USB devices attached"),
    DEVICES_PRESENT("USB device(s) detected; Dabao not bound"),
    DABAO_CONNECTED("Dabao connected"),
    ERROR("USB subsystem error")
}
