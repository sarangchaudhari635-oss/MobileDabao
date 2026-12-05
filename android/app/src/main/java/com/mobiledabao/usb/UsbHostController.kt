package com.mobiledabao.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Handles Android USB Host device discovery, explicit package-scoped PendingIntent
 * permission requests, and attach/detach BroadcastReceiver lifecycle on Android 16.
 */
class UsbHostController(
    private val context: Context,
    private val onDevicesChanged: () -> Unit,
    private val onPermissionResolved: (deviceKey: String?, granted: Boolean) -> Unit,
    private val onDeviceDetached: (deviceKey: String?) -> Unit
) {
    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private var registered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device = extractUsbDevice(intent)
            when (action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    onPermissionResolved(device?.deviceName, granted)
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    onDevicesChanged()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    onDeviceDetached(device?.deviceName)
                }
            }
        }
    }

    fun register() {
        if (registered) return
        val systemFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            systemFilter,
            ContextCompat.RECEIVER_EXPORTED
        )

        val permissionFilter = IntentFilter(ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            permissionFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        registered = true
    }

    fun unregister() {
        if (!registered) return
        runCatching { context.unregisterReceiver(usbReceiver) }
        registered = false
    }

    fun listAttachedDevices(): List<UsbDeviceSnapshot> {
        val mgr = usbManager ?: return emptyList()
        return mgr.deviceList.values
            .map { CdcDescriptorInspector.snapshotFromAndroidDevice(it) }
            .sortedBy { it.deviceName }
    }

    fun hasPermission(deviceKey: String): Boolean {
        val mgr = usbManager ?: return false
        val device = mgr.deviceList[deviceKey] ?: return false
        return mgr.hasPermission(device)
    }

    fun requestPermission(deviceKey: String): Boolean {
        val mgr = usbManager ?: return false
        val device = mgr.deviceList[deviceKey] ?: return false
        if (mgr.hasPermission(device)) {
            onPermissionResolved(deviceKey, true)
            return true
        }

        val permissionIntent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, 0, permissionIntent, flags)
        mgr.requestPermission(device, pendingIntent)
        return true
    }

    fun createSessionOpener(): UsbSessionOpener? {
        val mgr = usbManager ?: return null
        return AndroidUsbHardwareOpener(mgr)
    }

    @Suppress("DEPRECATION")
    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    companion object {
        const val ACTION_USB_PERMISSION = "com.mobiledabao.USB_PERMISSION"
    }
}
