package com.mobiledabao.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobiledabao.audit.AuditRecordEntity
import com.mobiledabao.audit.LogEventEntity
import com.mobiledabao.ble.BleSystemSnapshot
import com.mobiledabao.core.config.AppConfig
import com.mobiledabao.core.error.AppError
import com.mobiledabao.core.model.CapabilityEntry
import com.mobiledabao.core.model.FeatureAvailabilityState
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.hardware.HardwareLabState
import com.mobiledabao.hid.HidModuleState
import com.mobiledabao.reports.ReportsModuleState
import com.mobiledabao.settings.AppSettings
import com.mobiledabao.settings.ThemePreference
import com.mobiledabao.ui.components.CapabilityCard
import com.mobiledabao.ui.components.InfoBannerCard
import com.mobiledabao.ui.components.StatusBadge
import com.mobiledabao.ui.components.formatEpoch
import com.mobiledabao.usb.TransportState
import com.mobiledabao.usb.UsbModuleState
import com.mobiledabao.usb.UsbPermissionState
import com.mobiledabao.wifi.WifiSystemSnapshot

@Composable
fun DashboardScreen(
    appConfig: AppConfig,
    usbState: UsbModuleState,
    wifiState: WifiSystemSnapshot,
    bleState: BleSystemSnapshot,
    hidState: HidModuleState,
    hardwareLabState: HardwareLabState,
    reportsState: ReportsModuleState,
    capabilities: List<CapabilityEntry>,
    recentErrors: List<AppError>,
    onRefreshCapabilities: () -> Unit,
    onClearErrors: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "${appConfig.appName} v${appConfig.versionName}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = appConfig.targetMilestone,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onRefreshCapabilities) {
                    Text("Refresh System Capabilities")
                }
                if (recentErrors.isNotEmpty()) {
                    OutlinedButton(onClick = onClearErrors) {
                        Text("Clear Errors (${recentErrors.size})")
                    }
                }
            }
        }

        item {
            InfoBannerCard(
                title = "Dabao Hardware & USB Status",
                body = "Dabao Connection: ${usbState.dabaoConnectionState.label}\n" +
                    "USB Subsystem: ${usbState.usbSubsystemStatus.label}\n" +
                    "Android USB Host Feature: ${if (usbState.androidUsbHostSupported) "Supported" else "Not Supported"}\n" +
                    "Firmware Version: ${usbState.firmwareVersion ?: "Unavailable (disconnected)"}",
                status = usbState.transportStatus
            )
        }

        item {
            InfoBannerCard(
                title = "Phone Wireless System Availability",
                body = "Wi-Fi Radio (Phone): hardware=${wifiState.hasWifiHardware}, enabled=${wifiState.isWifiEnabled}, permissions=${wifiState.permissionsGranted}\n" +
                    "BLE Radio (Phone): hardware=${bleState.hasBleHardware}, enabled=${bleState.isBluetoothEnabled}, permissions=${bleState.permissionsGranted}\n" +
                    "Note: Dabao has zero Wi-Fi/BLE hardware; wireless auditing uses phone APIs only.",
                status = if (wifiState.hasWifiHardware || bleState.hasBleHardware) {
                    FeatureAvailabilityState.AVAILABLE
                } else {
                    FeatureAvailabilityState.UNAVAILABLE
                }
            )
        }

        item {
            InfoBannerCard(
                title = "Module Implementation Overview",
                body = "Wi-Fi Audit: ${wifiState.moduleStatus.name} (Milestone 4)\n" +
                    "BLE Audit: ${bleState.moduleStatus.name} (Milestone 5)\n" +
                    "USB CDC Transport: ${usbState.transportStatus.name} (Milestone 2)\n" +
                    "USB HID Research: ${hidState.verificationStatus.name} / ${hidState.implementationStatus.name} (Milestone 6)\n" +
                    "Hardware Lab: ${hardwareLabState.moduleStatus.name} (Milestone 7)\n" +
                    "Report Export: ${reportsState.status.name} (Milestone 8)",
                status = FeatureAvailabilityState.NOT_IMPLEMENTED
            )
        }

        if (recentErrors.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Errors",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(recentErrors) { err ->
                InfoBannerCard(
                    title = "${err.code} (${formatEpoch(err.timestampEpochMs)})",
                    body = "${err.userMessage}${err.technicalDetail?.let { "\nDetail: $it" } ?: ""}",
                    status = FeatureAvailabilityState.ERROR
                )
            }
        }

        item {
            Text(
                text = "Device Capability Registry (${capabilities.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(capabilities, key = { it.id }) { cap ->
            CapabilityCard(cap)
        }
    }
}

@Composable
fun WifiAuditScreen(
    wifiState: WifiSystemSnapshot,
    capabilities: List<CapabilityEntry>,
    onRequestWifiPermissions: () -> Unit,
    onRefresh: () -> Unit
) {
    val wifiCaps = capabilities.filter { it.moduleId == LogicalModuleId.WIFI }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            InfoBannerCard(
                title = "Wi-Fi Security Auditing (Phone-Based)",
                body = "${wifiState.note}\n\n" +
                    "System Wi-Fi Hardware: ${wifiState.hasWifiHardware}\n" +
                    "Wi-Fi Enabled: ${wifiState.isWifiEnabled}\n" +
                    "Audit Permissions Granted: ${wifiState.permissionsGranted}",
                status = wifiState.moduleStatus
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!wifiState.permissionsGranted) {
                    Button(onClick = onRequestWifiPermissions) {
                        Text("Request Wi-Fi Permissions")
                    }
                }
                OutlinedButton(onClick = onRefresh) {
                    Text("Refresh System State")
                }
            }
        }
        items(wifiCaps, key = { it.id }) { CapabilityCard(it) }
    }
}

@Composable
fun BleAuditScreen(
    bleState: BleSystemSnapshot,
    capabilities: List<CapabilityEntry>,
    onRequestBlePermissions: () -> Unit,
    onRefresh: () -> Unit
) {
    val bleCaps = capabilities.filter { it.moduleId == LogicalModuleId.BLE }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            InfoBannerCard(
                title = "Bluetooth Low Energy Auditing (Phone-Based)",
                body = "${bleState.note}\n\n" +
                    "System BLE Hardware: ${bleState.hasBleHardware}\n" +
                    "Bluetooth Enabled: ${bleState.isBluetoothEnabled}\n" +
                    "BLE Permissions Granted: ${bleState.permissionsGranted}",
                status = bleState.moduleStatus
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!bleState.permissionsGranted) {
                    Button(onClick = onRequestBlePermissions) {
                        Text("Request BLE Permissions")
                    }
                }
                OutlinedButton(onClick = onRefresh) {
                    Text("Refresh System State")
                }
            }
        }
        items(bleCaps, key = { it.id }) { CapabilityCard(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsbHidResearchScreen(
    usbState: UsbModuleState,
    hidState: HidModuleState,
    capabilities: List<CapabilityEntry>,
    onScanUsb: () -> Unit,
    onRequestPermission: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onPing: () -> Unit,
    onIdentify: () -> Unit,
    onReadVersion: () -> Unit,
    onReadCapabilities: () -> Unit
) {
    val usbHidCaps = capabilities.filter {
        it.moduleId == LogicalModuleId.USB || it.moduleId == LogicalModuleId.HID
    }
    val hasRuntimeDevice = usbState.selectedDabaoDevice != null
    val hasCdc = usbState.cdcDescriptor != null
    val hasPermission = usbState.permissionState == UsbPermissionState.GRANTED
    val isConnected = usbState.transportState == TransportState.CONNECTED
    val notBusy = !usbState.isBusy

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            InfoBannerCard(
                title = "USB Host & CDC-ACM Transport Status",
                body = "Lifecycle Stage: ${usbState.lifecycleStage.label}\n" +
                    "Dabao Connection: ${usbState.dabaoConnectionState.label}\n" +
                    "USB Subsystem: ${usbState.usbSubsystemStatus.label}\n" +
                    "Permission State: ${usbState.permissionState.label}\n" +
                    "Transport State: ${usbState.transportState.name}\n" +
                    "CDC Interfaces: ${usbState.cdcDescriptorNote ?: "Not inspected"}",
                status = usbState.transportStatus
            )
        }

        if (usbState.isBusy && !usbState.activeOperationLabel.isNullOrBlank()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(usbState.activeOperationLabel, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "USB Connection & Firmware Actions",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onScanUsb, enabled = notBusy) {
                            Text("Scan USB Devices")
                        }
                        Button(
                            onClick = onRequestPermission,
                            enabled = notBusy && hasRuntimeDevice && !hasPermission &&
                                usbState.permissionState != UsbPermissionState.PENDING
                        ) {
                            Text("Request Permission")
                        }
                        Button(
                            onClick = onConnect,
                            enabled = notBusy && hasRuntimeDevice && hasCdc && hasPermission && !isConnected
                        ) {
                            Text("Connect")
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            enabled = isConnected || usbState.transportState == TransportState.CONNECTING
                        ) {
                            Text("Disconnect")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = onPing, enabled = notBusy && isConnected) {
                            Text("Ping")
                        }
                        OutlinedButton(onClick = onIdentify, enabled = notBusy && isConnected) {
                            Text("Identify")
                        }
                        OutlinedButton(onClick = onReadVersion, enabled = notBusy && isConnected) {
                            Text("Get Version")
                        }
                        OutlinedButton(onClick = onReadCapabilities, enabled = notBusy && isConnected) {
                            Text("Get Capabilities")
                        }
                    }
                }
            }
        }

        item {
            val capsText = usbState.firmwareCapabilities?.let { c ->
                "0x%02X (CDC=${c.usbCdcAvailable}, HID=${c.usbHidSupported}, GPIO=${c.gpioAvailable}, BIO=${c.bioAvailable}, CryptoHW=${c.cryptoHwAvailable}, TRNG=${c.trngHwAvailable})"
                    .format(c.rawByte)
            } ?: "Not queried"

            InfoBannerCard(
                title = "Dabao Firmware Telemetry (Real Responses Only)",
                body = "Firmware Identity: ${usbState.firmwareIdentity ?: "Unavailable"}\n" +
                    "Firmware Version: ${usbState.firmwareVersion ?: "Unavailable"}\n" +
                    "Firmware Capabilities: $capsText\n" +
                    "Last Response: ${usbState.lastResponseSummary ?: "None"}\n" +
                    "Last Successful Comm: ${formatEpoch(usbState.lastSuccessfulCommEpochMs)}\n" +
                    "Last Error: ${usbState.lastCommunicationError ?: "None"}",
                status = if (usbState.lastCommunicationError != null) {
                    FeatureAvailabilityState.ERROR
                } else if (isConnected) {
                    FeatureAvailabilityState.AVAILABLE
                } else {
                    FeatureAvailabilityState.NOT_VERIFIED
                }
            )
        }

        item {
            Text(
                text = "Attached USB Devices (${usbState.attachedDevices.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (usbState.attachedDevices.isEmpty()) {
            item {
                InfoBannerCard(
                    title = "No USB Devices Attached",
                    body = "Attach the Baochip-1x Dabao board via USB-C OTG and tap 'Scan USB Devices'."
                )
            }
        } else {
            items(usbState.attachedDevices, key = { it.deviceKey }) { dev ->
                InfoBannerCard(
                    title = "${dev.productName ?: dev.deviceName} (${dev.vidPidHex})",
                    body = "Role: ${dev.role.label}\n" +
                        "Device Path: ${dev.deviceName} | Device ID: ${dev.deviceId}\n" +
                        "Manufacturer: ${dev.manufacturerName ?: "Unknown"} | Interfaces: ${dev.interfaceCount}"
                )
            }
        }

        item {
            InfoBannerCard(
                title = "USB HID / Keyboard Feasibility Status",
                body = hidState.summary,
                status = hidState.verificationStatus
            )
        }
        items(usbHidCaps, key = { it.id }) { CapabilityCard(it) }
    }
}

@Composable
fun HardwareLabScreen(
    hardwareLabState: HardwareLabState,
    capabilities: List<CapabilityEntry>
) {
    val hwCaps = capabilities.filter { it.moduleId == LogicalModuleId.HARDWARE }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            InfoBannerCard(
                title = "Baochip-1x Dabao Physical Hardware Lab",
                body = hardwareLabState.safetyNotice,
                status = hardwareLabState.moduleStatus
            )
        }
        items(hardwareLabState.submodules) { sub ->
            InfoBannerCard(
                title = sub.name,
                body = sub.hardwareNote,
                status = sub.availability
            )
        }
        items(hwCaps, key = { it.id }) { CapabilityCard(it) }
    }
}

@Composable
fun AuditHistoryScreen(
    auditRecords: List<AuditRecordEntity>,
    persistedLogs: List<LogEventEntity>,
    reportsState: ReportsModuleState,
    onClearLogs: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            InfoBannerCard(
                title = "Audit Records & Evidence Database (Room)",
                body = if (auditRecords.isEmpty()) {
                    "No audit records recorded yet. Records appear only after real scans or Dabao hardware experiments execute."
                } else {
                    "Recorded audit entries: ${auditRecords.size}"
                },
                status = FeatureAvailabilityState.AVAILABLE
            )
        }
        item {
            InfoBannerCard(
                title = "Report Export Engine",
                body = reportsState.note,
                status = reportsState.status
            )
        }
        items(auditRecords, key = { it.auditId }) { record ->
            InfoBannerCard(
                title = "${record.module}: ${record.testName}",
                body = "Status: ${record.testStatus} | Confidence: ${record.confidence}\n" +
                    "Evidence: ${record.observedEvidence}\n" +
                    "Time: ${formatEpoch(record.timestampEpochMs)}"
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Persisted Structured Logs (${persistedLogs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (persistedLogs.isNotEmpty()) {
                    OutlinedButton(onClick = onClearLogs) {
                        Text("Clear Logs")
                    }
                }
            }
        }
        items(persistedLogs, key = { it.id }) { log ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "[${log.level}] ${log.module} — ${log.event}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!log.detail.isNullOrBlank()) {
                        Text(text = log.detail, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = formatEpoch(log.timestampEpochMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    appConfig: AppConfig,
    settings: AppSettings,
    onSelectTheme: (ThemePreference) -> Unit,
    onSelectTimeoutMs: (Int) -> Unit,
    onToggleVerboseLogging: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            InfoBannerCard(
                title = "Application & Protocol Configuration",
                body = "App Version: ${appConfig.versionName} (code ${appConfig.versionCode})\n" +
                    "Protocol Version: v${appConfig.protocolVersion}\n" +
                    "Target Dabao VID: 0x${appConfig.dabaoUsbVendorId.toString(16).uppercase()} " +
                    "(Boot PID 0x${appConfig.dabaoUsbBootloaderPid.toString(16).uppercase()}, " +
                    "Board PID 0x${appConfig.dabaoUsbRuntimePid.toString(16).uppercase()})",
                status = FeatureAvailabilityState.AVAILABLE
            )
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Theme", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { option ->
                            if (settings.themePreference == option) {
                                Button(onClick = { onSelectTheme(option) }) { Text(option.label) }
                            } else {
                                OutlinedButton(onClick = { onSelectTheme(option) }) { Text(option.label) }
                            }
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "USB Protocol Timeout: ${settings.usbTimeoutMs} ms",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1000, 2000, 5000).forEach { ms ->
                            if (settings.usbTimeoutMs == ms) {
                                Button(onClick = { onSelectTimeoutMs(ms) }) { Text("${ms}ms") }
                            } else {
                                OutlinedButton(onClick = { onSelectTimeoutMs(ms) }) { Text("${ms}ms") }
                            }
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Verbose Diagnostic Logging", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Persists detailed subsystem diagnostics in Room.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = settings.verboseLogging,
                        onCheckedChange = onToggleVerboseLogging
                    )
                }
            }
        }
    }
}
