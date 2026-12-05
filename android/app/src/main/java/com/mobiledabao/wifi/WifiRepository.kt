package com.mobiledabao.wifi

import android.content.Context
import android.net.wifi.WifiManager
import com.mobiledabao.core.model.FeatureAvailabilityState
import com.mobiledabao.core.permissions.PermissionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiSystemSnapshot(
    val hasWifiHardware: Boolean = false,
    val isWifiEnabled: Boolean = false,
    val permissionsGranted: Boolean = false,
    val moduleStatus: FeatureAvailabilityState = FeatureAvailabilityState.NOT_IMPLEMENTED,
    val note: String = "Uses phone Wi-Fi radio only (Dabao has no Wi-Fi hardware). Scanning & auditing scheduled for Milestone 4."
)

class WifiRepository(
    private val context: Context,
    private val permissionManager: PermissionManager
) {
    private val _state = MutableStateFlow(readSystemState())
    val state: StateFlow<WifiSystemSnapshot> = _state.asStateFlow()

    fun refresh() {
        _state.value = readSystemState()
    }

    private fun readSystemState(): WifiSystemSnapshot {
        val perms = permissionManager.refresh()
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val enabled = try {
            wifiManager?.isWifiEnabled == true
        } catch (_: SecurityException) {
            false
        }
        return WifiSystemSnapshot(
            hasWifiHardware = perms.hasWifiFeature,
            isWifiEnabled = enabled,
            permissionsGranted = perms.wifiAuditPermissionsReady,
            moduleStatus = FeatureAvailabilityState.NOT_IMPLEMENTED
        )
    }
}
