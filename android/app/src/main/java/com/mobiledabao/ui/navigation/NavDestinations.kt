package com.mobiledabao.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

enum class NavDestination(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Default.Dashboard),
    WIFI_AUDIT("wifi_audit", "Wi-Fi Audit", Icons.Default.Wifi),
    BLE_AUDIT("ble_audit", "BLE Audit", Icons.Default.Bluetooth),
    USB_HID("usb_hid", "USB / HID", Icons.Default.Usb),
    HARDWARE_LAB("hardware_lab", "Hardware Lab", Icons.Default.Memory),
    AUDIT_HISTORY("audit_history", "Audit History", Icons.Default.History),
    SETTINGS("settings", "Settings", Icons.Default.Settings)
}
