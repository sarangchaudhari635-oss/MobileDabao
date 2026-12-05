package com.mobiledabao.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import com.mobiledabao.core.model.FeatureAvailabilityState
import com.mobiledabao.core.permissions.PermissionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BleSystemSnapshot(
    val hasBleHardware: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val permissionsGranted: Boolean = false,
    val moduleStatus: FeatureAvailabilityState = FeatureAvailabilityState.NOT_IMPLEMENTED,
    val note: String = "Uses phone BLE radio only (Dabao has no BLE hardware). Scanning & GATT auditing scheduled for Milestone 5."
)

class BleRepository(
    private val context: Context,
    private val permissionManager: PermissionManager
) {
    private val _state = MutableStateFlow(readSystemState())
    val state: StateFlow<BleSystemSnapshot> = _state.asStateFlow()

    fun refresh() {
        _state.value = readSystemState()
    }

    private fun readSystemState(): BleSystemSnapshot {
        val perms = permissionManager.refresh()
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val enabled = try {
            btManager?.adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }
        return BleSystemSnapshot(
            hasBleHardware = perms.hasBleFeature,
            isBluetoothEnabled = enabled,
            permissionsGranted = perms.bleAuditPermissionsReady,
            moduleStatus = FeatureAvailabilityState.NOT_IMPLEMENTED
        )
    }
}
