package com.mobiledabao.core.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PermissionSnapshot(
    val wifiStateGranted: Boolean = false,
    val nearbyWifiDevicesGranted: Boolean = false,
    val fineLocationGranted: Boolean = false,
    val bluetoothScanGranted: Boolean = false,
    val bluetoothConnectGranted: Boolean = false,
    val hasUsbHostFeature: Boolean = false,
    val hasWifiFeature: Boolean = false,
    val hasBleFeature: Boolean = false,
    val checkedAtEpochMs: Long = 0L
) {
    val wifiAuditPermissionsReady: Boolean
        get() = wifiStateGranted && fineLocationGranted &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || nearbyWifiDevicesGranted)

    val bleAuditPermissionsReady: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bluetoothScanGranted && bluetoothConnectGranted
        } else {
            fineLocationGranted
        }
}

class PermissionManager(private val context: Context) {
    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshot: StateFlow<PermissionSnapshot> = _snapshot.asStateFlow()

    fun refresh(): PermissionSnapshot {
        val current = readSnapshot()
        _snapshot.value = current
        return current
    }

    fun requiredWifiPermissions(): List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }

    fun requiredBlePermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun readSnapshot(): PermissionSnapshot {
        val pm = context.packageManager
        return PermissionSnapshot(
            wifiStateGranted = isGranted(Manifest.permission.ACCESS_WIFI_STATE),
            nearbyWifiDevicesGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isGranted(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                true
            },
            fineLocationGranted = isGranted(Manifest.permission.ACCESS_FINE_LOCATION),
            bluetoothScanGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                isGranted(Manifest.permission.BLUETOOTH_SCAN)
            } else {
                true
            },
            bluetoothConnectGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                isGranted(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                true
            },
            hasUsbHostFeature = pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST),
            hasWifiFeature = pm.hasSystemFeature(PackageManager.FEATURE_WIFI),
            hasBleFeature = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE),
            checkedAtEpochMs = System.currentTimeMillis()
        )
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
