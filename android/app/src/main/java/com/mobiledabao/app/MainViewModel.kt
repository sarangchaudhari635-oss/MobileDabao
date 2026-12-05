package com.mobiledabao.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mobiledabao.audit.AuditRecordEntity
import com.mobiledabao.audit.LogEventEntity
import com.mobiledabao.ble.BleSystemSnapshot
import com.mobiledabao.core.config.AppConfig
import com.mobiledabao.core.error.AppError
import com.mobiledabao.core.logging.StructuredLogEntry
import com.mobiledabao.core.model.CapabilityEntry
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.hardware.HardwareLabState
import com.mobiledabao.hid.HidModuleState
import com.mobiledabao.reports.ReportsModuleState
import com.mobiledabao.settings.AppSettings
import com.mobiledabao.settings.ThemePreference
import com.mobiledabao.usb.UsbModuleState
import com.mobiledabao.wifi.WifiSystemSnapshot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(private val container: AppContainer) : ViewModel() {

    val appConfig: AppConfig = container.appConfig

    val capabilities: StateFlow<List<CapabilityEntry>> =
        container.capabilityRegistry.capabilities

    val usbState: StateFlow<UsbModuleState> =
        container.usbRepository.state

    val wifiState: StateFlow<WifiSystemSnapshot> =
        container.wifiRepository.state

    val bleState: StateFlow<BleSystemSnapshot> =
        container.bleRepository.state

    val hidState: StateFlow<HidModuleState> =
        container.hidRepository.state

    val hardwareLabState: StateFlow<HardwareLabState> =
        container.hardwareLabRepository.state

    val reportsState: ReportsModuleState =
        container.reportsRepository.state

    val settings: StateFlow<AppSettings> =
        container.settingsRepository.settings

    val recentErrors: StateFlow<List<AppError>> =
        container.errorHandler.recentErrors

    val inMemoryLogs: StateFlow<List<StructuredLogEntry>> =
        container.logger.entries

    val auditRecords: StateFlow<List<AuditRecordEntity>> =
        container.auditRepository.auditRecords.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val persistedLogs: StateFlow<List<LogEventEntity>> =
        container.auditRepository.persistedLogs.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun onUiStarted() {
        container.usbRepository.registerLifecycle()
    }

    fun onUiDestroyed() {
        container.usbRepository.unregisterAndClose()
    }

    fun scanUsbDevices() = container.usbRepository.scanDevices()
    fun requestUsbPermission() = container.usbRepository.requestDabaoPermission()
    fun connectUsb() = container.usbRepository.connect()
    fun disconnectUsb() = container.usbRepository.disconnect()
    fun pingDabao() = container.usbRepository.ping()
    fun identifyDabao() = container.usbRepository.identify()
    fun readDabaoVersion() = container.usbRepository.readVersion()
    fun readDabaoCapabilities() = container.usbRepository.readCapabilities()

    fun requiredWifiPermissions(): Array<String> =
        container.permissionManager.requiredWifiPermissions().toTypedArray()

    fun requiredBlePermissions(): Array<String> =
        container.permissionManager.requiredBlePermissions().toTypedArray()

    fun refreshAllCapabilities() {
        container.capabilityRegistry.refresh()
        container.wifiRepository.refresh()
        container.bleRepository.refresh()
        container.usbRepository.scanDevices()
    }

    fun onPermissionResult(module: LogicalModuleId, results: Map<String, Boolean>) {
        val denied = results.filterValues { !it }.keys.toList()
        if (denied.isNotEmpty()) {
            container.logger.warn(module, "Runtime permission denied", denied.joinToString(", "))
            container.errorHandler.report(
                AppError.PermissionDenied(
                    missingPermissions = denied,
                    userMessage = "${module.displayName} permission(s) denied by user."
                )
            )
        } else {
            container.logger.info(module, "Runtime permissions granted", results.keys.joinToString(", "))
        }
        refreshAllCapabilities()
    }

    fun setThemePreference(theme: ThemePreference) {
        container.settingsRepository.setTheme(theme)
        container.logger.info(LogicalModuleId.SETTINGS, "Theme preference updated", theme.name)
    }

    fun setUsbTimeoutMs(timeoutMs: Int) {
        container.settingsRepository.setUsbTimeoutMs(timeoutMs)
        container.logger.info(LogicalModuleId.SETTINGS, "USB timeout updated", "${timeoutMs}ms")
    }

    fun setVerboseLogging(enabled: Boolean) {
        container.settingsRepository.setVerboseLogging(enabled)
        container.logger.info(LogicalModuleId.SETTINGS, "Verbose logging toggled", "enabled=$enabled")
    }

    fun clearLogs() {
        viewModelScope.launch {
            container.logger.clearInMemory()
            container.auditRepository.clearLogs()
        }
    }

    fun clearErrors() {
        container.errorHandler.clear()
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
