package com.mobiledabao.usb

import android.content.Context
import android.content.pm.PackageManager
import com.mobiledabao.core.error.AppError
import com.mobiledabao.core.error.ErrorHandler
import com.mobiledabao.core.logging.StructuredLogger
import com.mobiledabao.core.model.DabaoConnectionState
import com.mobiledabao.core.model.FeatureAvailabilityState
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.core.model.UsbSubsystemStatus
import com.mobiledabao.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Compatibility protocol constants shared with docs/USB_PROTOCOL.md and `mobiledabao-proto`.
 */
object UsbProtocolSpec {
    const val MAGIC_0: Byte = 0x4D // 'M'
    const val MAGIC_1: Byte = 0x44 // 'D'
    const val PROTOCOL_VERSION: Byte = 0x01
    const val HEADER_SIZE_BYTES = 16
    const val MAX_PAYLOAD_BYTES = 1024
    const val DEFAULT_TIMEOUT_MS = 2000
    const val MAX_IN_FLIGHT_REQUESTS = 1
}

data class UsbModuleState(
    val dabaoConnectionState: DabaoConnectionState = DabaoConnectionState.DISCONNECTED,
    val usbSubsystemStatus: UsbSubsystemStatus = UsbSubsystemStatus.UNKNOWN,
    val lifecycleStage: UsbLifecycleStage = UsbLifecycleStage.DEVICE_NOT_CONNECTED,
    val androidUsbHostSupported: Boolean = false,
    val transportStatus: FeatureAvailabilityState = FeatureAvailabilityState.NOT_VERIFIED,
    val transportState: TransportState = TransportState.DISCONNECTED,
    val attachedDevices: List<UsbDeviceSnapshot> = emptyList(),
    val selectedDabaoDevice: UsbDeviceSnapshot? = null,
    val permissionState: UsbPermissionState = UsbPermissionState.NOT_REQUESTED,
    val cdcDescriptor: CdcDescriptorInfo? = null,
    val cdcDescriptorNote: String? = null,
    val isBusy: Boolean = false,
    val activeOperationLabel: String? = null,
    val firmwareIdentity: String? = null,
    val firmwareVersion: String? = null,
    val firmwareCapabilities: DabaoCapabilitiesBitmap? = null,
    val lastResponseSummary: String? = null,
    val lastCommunicationError: String? = null,
    val lastSuccessfulCommEpochMs: Long? = null,
    val statusNote: String = "Android USB CDC-ACM host implemented; physical Dabao verification pending."
)

class UsbRepository(
    context: Context,
    private val logger: StructuredLogger,
    private val errorHandler: ErrorHandler,
    private val settingsRepository: SettingsRepository
) {
    private val appContext = context.applicationContext
    private val hostSupported = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var pendingPermissionDeviceKey: String? = null
    private var activeOperationJob: Job? = null

    private val hostController: UsbHostController = UsbHostController(
        context = appContext,
        onDevicesChanged = { scanDevices() },
        onPermissionResolved = { deviceKey, granted ->
            handlePermissionResult(deviceKey, granted)
        },
        onDeviceDetached = { deviceKey ->
            handleDeviceDetached(deviceKey)
        }
    )

    private val transport = AndroidUsbCdcTransport(
        sessionOpener = hostController.createSessionOpener() ?: UsbSessionOpener { null }
    )
    private val requestManager = UsbRequestManager(transport)

    private val _state = MutableStateFlow(
        UsbModuleState(
            dabaoConnectionState = DabaoConnectionState.DISCONNECTED,
            usbSubsystemStatus = if (hostSupported) UsbSubsystemStatus.UNKNOWN else UsbSubsystemStatus.UNSUPPORTED,
            lifecycleStage = UsbLifecycleStage.DEVICE_NOT_CONNECTED,
            androidUsbHostSupported = hostSupported,
            transportStatus = FeatureAvailabilityState.NOT_VERIFIED
        )
    )
    val state: StateFlow<UsbModuleState> = _state.asStateFlow()

    fun registerLifecycle() {
        if (hostSupported) {
            hostController.register()
        }
        scanDevices()
    }

    fun unregisterAndClose() {
        activeOperationJob?.cancel()
        activeOperationJob = null
        pendingPermissionDeviceKey = null
        hostController.unregister()
        scope.launch {
            transport.close()
            requestManager.resetSessionState()
            clearConnectedState(UsbLifecycleStage.DEVICE_NOT_CONNECTED, error = null)
        }
    }

    fun scanDevices() {
        if (!hostSupported) {
            _state.update {
                it.copy(
                    usbSubsystemStatus = UsbSubsystemStatus.UNSUPPORTED,
                    lifecycleStage = UsbLifecycleStage.DEVICE_NOT_CONNECTED,
                    attachedDevices = emptyList(),
                    selectedDabaoDevice = null,
                    cdcDescriptor = null,
                    cdcDescriptorNote = "Android USB Host feature is not supported on this device."
                )
            }
            return
        }

        val devices = hostController.listAttachedDevices()
        val runtimeDabao = devices.firstOrNull { it.role == UsbDeviceRole.DABAO_RUNTIME }
        val bootloaderDabao = devices.firstOrNull { it.role == UsbDeviceRole.DABAO_BOOTLOADER }

        if (runtimeDabao == null) {
            val subStatus = if (devices.isEmpty()) {
                UsbSubsystemStatus.NO_DEVICES_DETECTED
            } else {
                UsbSubsystemStatus.DEVICES_PRESENT
            }
            val note = when {
                bootloaderDabao != null ->
                    "Baochip-1x Bootloader (0x1D50:0x6196) detected. Bootloader UF2 mode is not a CDC RPC target; boot into mobiledabao-agent (0x1D50:0x6197)."
                devices.isNotEmpty() ->
                    "${devices.size} USB device(s) detected, but no Dabao runtime device (0x1D50:0x6197)."
                else ->
                    "No USB devices detected. Verify USB-C OTG cable and ColorOS OTG setting."
            }
            val stage = if (bootloaderDabao != null) {
                UsbLifecycleStage.UNSUPPORTED_USB_CONFIGURATION
            } else {
                UsbLifecycleStage.DEVICE_NOT_CONNECTED
            }

            _state.update { current ->
                current.copy(
                    attachedDevices = devices,
                    selectedDabaoDevice = null,
                    usbSubsystemStatus = subStatus,
                    lifecycleStage = if (current.transportState == TransportState.CONNECTED) {
                        UsbLifecycleStage.TRANSPORT_INITIALIZED
                    } else {
                        stage
                    },
                    cdcDescriptor = null,
                    cdcDescriptorNote = note,
                    permissionState = UsbPermissionState.NOT_REQUESTED
                )
            }
            logger.info(LogicalModuleId.USB, "USB scan completed", "devices=${devices.size}, dabaoRuntime=false")
            return
        }

        val cdcInspection = CdcDescriptorInspector.inspectCdcDescriptors(runtimeDabao)
        val hasPerm = hostController.hasPermission(runtimeDabao.deviceKey)

        _state.update { current ->
            val nextPermState = when {
                hasPerm -> UsbPermissionState.GRANTED
                pendingPermissionDeviceKey == runtimeDabao.deviceKey -> UsbPermissionState.PENDING
                current.permissionState == UsbPermissionState.DENIED &&
                    current.selectedDabaoDevice?.deviceKey == runtimeDabao.deviceKey -> UsbPermissionState.DENIED
                else -> UsbPermissionState.NOT_REQUESTED
            }

            when (cdcInspection) {
                is CdcDiscoveryResult.Unsupported -> current.copy(
                    attachedDevices = devices,
                    selectedDabaoDevice = runtimeDabao,
                    usbSubsystemStatus = UsbSubsystemStatus.DEVICES_PRESENT,
                    lifecycleStage = UsbLifecycleStage.UNSUPPORTED_USB_CONFIGURATION,
                    permissionState = nextPermState,
                    cdcDescriptor = null,
                    cdcDescriptorNote = cdcInspection.reason
                )
                is CdcDiscoveryResult.Valid -> {
                    val stage = when {
                        transport.isConnected() -> UsbLifecycleStage.TRANSPORT_INITIALIZED
                        nextPermState == UsbPermissionState.GRANTED -> UsbLifecycleStage.DEVICE_DETECTED
                        nextPermState == UsbPermissionState.DENIED -> UsbLifecycleStage.PERMISSION_DENIED
                        else -> UsbLifecycleStage.PERMISSION_REQUIRED
                    }
                    current.copy(
                        attachedDevices = devices,
                        selectedDabaoDevice = runtimeDabao,
                        usbSubsystemStatus = if (transport.isConnected()) {
                            UsbSubsystemStatus.DABAO_CONNECTED
                        } else {
                            UsbSubsystemStatus.DEVICES_PRESENT
                        },
                        lifecycleStage = stage,
                        permissionState = nextPermState,
                        cdcDescriptor = cdcInspection.descriptor,
                        cdcDescriptorNote = "CDC Control IF=${cdcInspection.descriptor.commInterfaceId}, " +
                            "Data IF=${cdcInspection.descriptor.dataInterfaceId}, " +
                            "EP IN=0x${cdcInspection.descriptor.bulkInEndpointAddress.toString(16)} (${cdcInspection.descriptor.bulkInMaxPacketSize}B), " +
                            "EP OUT=0x${cdcInspection.descriptor.bulkOutEndpointAddress.toString(16)} (${cdcInspection.descriptor.bulkOutMaxPacketSize}B)"
                    )
                }
            }
        }
        logger.info(
            LogicalModuleId.USB,
            "USB scan detected Dabao runtime",
            "vidPid=${runtimeDabao.vidPidHex}, hasPermission=$hasPerm"
        )
    }

    fun requestDabaoPermission() {
        val target = _state.value.selectedDabaoDevice ?: return
        if (pendingPermissionDeviceKey == target.deviceKey) return

        if (hostController.hasPermission(target.deviceKey)) {
            handlePermissionResult(target.deviceKey, true)
            return
        }

        pendingPermissionDeviceKey = target.deviceKey
        _state.update {
            it.copy(
                permissionState = UsbPermissionState.PENDING,
                dabaoConnectionState = DabaoConnectionState.PERMISSION_REQUIRED,
                lastCommunicationError = null
            )
        }
        logger.info(LogicalModuleId.USB, "Requesting Android USB permission", target.deviceKey)
        hostController.requestPermission(target.deviceKey)
    }

    fun connect() {
        val snapshot = _state.value.selectedDabaoDevice ?: return
        val descriptor = _state.value.cdcDescriptor ?: run {
            reportUsbError("Cannot connect: CDC descriptors are missing or unsupported.")
            return
        }
        if (!hostController.hasPermission(snapshot.deviceKey)) {
            _state.update {
                it.copy(
                    permissionState = UsbPermissionState.NOT_REQUESTED,
                    lifecycleStage = UsbLifecycleStage.PERMISSION_REQUIRED,
                    dabaoConnectionState = DabaoConnectionState.PERMISSION_REQUIRED
                )
            }
            return
        }
        if (_state.value.isBusy) return

        activeOperationJob = scope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    activeOperationLabel = "Initializing CDC-ACM...",
                    dabaoConnectionState = DabaoConnectionState.CONNECTING,
                    transportState = TransportState.CONNECTING,
                    lastCommunicationError = null
                )
            }
            requestManager.resetSessionState()

            val result = transport.connect(snapshot, descriptor)
            if (result.isSuccess) {
                logger.info(
                    LogicalModuleId.USB,
                    "CDC-ACM transport initialized",
                    "commIF=${descriptor.commInterfaceId}, dataIF=${descriptor.dataInterfaceId}"
                )
                _state.update {
                    it.copy(
                        isBusy = false,
                        activeOperationLabel = null,
                        dabaoConnectionState = DabaoConnectionState.CONNECTED,
                        usbSubsystemStatus = UsbSubsystemStatus.DABAO_CONNECTED,
                        lifecycleStage = UsbLifecycleStage.TRANSPORT_INITIALIZED,
                        transportState = TransportState.CONNECTED,
                        lastCommunicationError = null
                    )
                }
            } else {
                val msg = result.exceptionOrNull()?.message ?: "CDC-ACM initialization failed"
                reportUsbError(msg, stage = UsbLifecycleStage.TRANSPORT_ERROR)
            }
        }
    }

    fun disconnect() {
        activeOperationJob?.cancel()
        activeOperationJob = null
        scope.launch {
            transport.disconnect()
            requestManager.resetSessionState()
            logger.info(LogicalModuleId.USB, "USB transport disconnected by user")
            clearConnectedState(UsbLifecycleStage.DEVICE_DETECTED, error = null)
            scanDevices()
        }
    }

    fun ping() = runRpc("Sending PING...") { timeout ->
        when (val outcome = requestManager.ping(timeout)) {
            is RequestOutcome.Success -> {
                onRpcSuccess("PING -> \"${outcome.value}\" (${outcome.roundTripMs} ms)")
            }
            is RequestOutcome.Failure -> onRpcFailure(outcome.error)
        }
    }

    fun identify() = runRpc("Querying IDENTIFY...") { timeout ->
        when (val outcome = requestManager.identify(timeout)) {
            is RequestOutcome.Success -> {
                _state.update { it.copy(firmwareIdentity = outcome.value) }
                onRpcSuccess("IDENTIFY -> \"${outcome.value}\" (${outcome.roundTripMs} ms)")
            }
            is RequestOutcome.Failure -> onRpcFailure(outcome.error)
        }
    }

    fun readVersion() = runRpc("Querying GET_VERSION...") { timeout ->
        when (val outcome = requestManager.getVersion(timeout)) {
            is RequestOutcome.Success -> {
                _state.update { it.copy(firmwareVersion = outcome.value) }
                onRpcSuccess("GET_VERSION -> \"${outcome.value}\" (${outcome.roundTripMs} ms)")
            }
            is RequestOutcome.Failure -> onRpcFailure(outcome.error)
        }
    }

    fun readCapabilities() = runRpc("Querying GET_CAPABILITIES...") { timeout ->
        when (val outcome = requestManager.getCapabilities(timeout)) {
            is RequestOutcome.Success -> {
                val caps = outcome.value
                _state.update { it.copy(firmwareCapabilities = caps) }
                onRpcSuccess(
                    "GET_CAPABILITIES -> 0x%02X (CDC=${caps.usbCdcAvailable}, HID=${caps.usbHidSupported}, GPIO=${caps.gpioAvailable}, BIO=${caps.bioAvailable}, Crypto=${caps.cryptoHwAvailable}, TRNG=${caps.trngHwAvailable}) (${outcome.roundTripMs} ms)"
                        .format(caps.rawByte)
                )
            }
            is RequestOutcome.Failure -> onRpcFailure(outcome.error)
        }
    }

    private fun runRpc(label: String, block: suspend (Int) -> Unit) {
        if (!transport.isConnected() || _state.value.isBusy) return
        val timeout = settingsRepository.settings.value.usbTimeoutMs
        activeOperationJob = scope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    activeOperationLabel = label,
                    lastCommunicationError = null
                )
            }
            try {
                block(timeout)
            } finally {
                _state.update { it.copy(isBusy = false, activeOperationLabel = null) }
            }
        }
    }

    private fun onRpcSuccess(summary: String) {
        val now = System.currentTimeMillis()
        logger.info(LogicalModuleId.USB, "Firmware RPC succeeded", summary)
        _state.update {
            it.copy(
                transportStatus = FeatureAvailabilityState.AVAILABLE,
                lastResponseSummary = summary,
                lastCommunicationError = null,
                lastSuccessfulCommEpochMs = now
            )
        }
    }

    private fun onRpcFailure(failure: RequestFailure) {
        logger.warn(LogicalModuleId.USB, "Firmware RPC failed", failure.message)
        if (!transport.isConnected()) {
            clearConnectedState(UsbLifecycleStage.DEVICE_NOT_CONNECTED, error = failure.message)
            scanDevices()
        } else {
            _state.update { it.copy(lastCommunicationError = failure.message) }
        }
        errorHandler.report(
            AppError.UsbTransport(
                userMessage = failure.message,
                technicalDetail = failure.detail
            )
        )
    }

    private fun handlePermissionResult(deviceKey: String?, granted: Boolean) {
        if (pendingPermissionDeviceKey != null && deviceKey != null && pendingPermissionDeviceKey != deviceKey) {
            return
        }
        pendingPermissionDeviceKey = null
        if (granted) {
            logger.info(LogicalModuleId.USB, "USB permission granted", deviceKey)
            _state.update {
                it.copy(
                    permissionState = UsbPermissionState.GRANTED,
                    dabaoConnectionState = DabaoConnectionState.DISCONNECTED,
                    lastCommunicationError = null
                )
            }
            scanDevices()
        } else {
            logger.warn(LogicalModuleId.USB, "USB permission denied by user", deviceKey)
            _state.update {
                it.copy(
                    permissionState = UsbPermissionState.DENIED,
                    lifecycleStage = UsbLifecycleStage.PERMISSION_DENIED,
                    dabaoConnectionState = DabaoConnectionState.PERMISSION_REQUIRED,
                    lastCommunicationError = "USB permission was denied by the user."
                )
            }
        }
    }

    private fun handleDeviceDetached(deviceKey: String?) {
        val activeKey = _state.value.selectedDabaoDevice?.deviceKey
        val wasPending = pendingPermissionDeviceKey != null &&
            (deviceKey == null || pendingPermissionDeviceKey == deviceKey)
        if (wasPending) {
            pendingPermissionDeviceKey = null
        }

        val affectsSelected = deviceKey == null || deviceKey == activeKey
        if (affectsSelected) {
            activeOperationJob?.cancel()
            activeOperationJob = null
            scope.launch {
                transport.disconnect()
                requestManager.resetSessionState()
                logger.warn(LogicalModuleId.USB, "Dabao USB device detached", deviceKey)
                clearConnectedState(
                    stage = UsbLifecycleStage.DEVICE_NOT_CONNECTED,
                    error = if (wasPending) "USB device detached while permission was pending." else null,
                    cancelledPermission = wasPending
                )
                scanDevices()
            }
        } else {
            scanDevices()
        }
    }

    private fun clearConnectedState(
        stage: UsbLifecycleStage,
        error: String?,
        cancelledPermission: Boolean = false
    ) {
        _state.update { current ->
            current.copy(
                isBusy = false,
                activeOperationLabel = null,
                dabaoConnectionState = DabaoConnectionState.DISCONNECTED,
                transportState = TransportState.DISCONNECTED,
                lifecycleStage = stage,
                permissionState = if (cancelledPermission) UsbPermissionState.CANCELLED else current.permissionState,
                firmwareIdentity = null,
                firmwareVersion = null,
                firmwareCapabilities = null,
                lastCommunicationError = error
            )
        }
    }

    private fun reportUsbError(
        message: String,
        stage: UsbLifecycleStage = UsbLifecycleStage.TRANSPORT_ERROR
    ) {
        logger.error(LogicalModuleId.USB, "USB error", message)
        errorHandler.report(AppError.UsbTransport(userMessage = message))
        _state.update {
            it.copy(
                isBusy = false,
                activeOperationLabel = null,
                dabaoConnectionState = DabaoConnectionState.ERROR,
                transportState = TransportState.ERROR,
                lifecycleStage = stage,
                lastCommunicationError = message
            )
        }
    }
}
