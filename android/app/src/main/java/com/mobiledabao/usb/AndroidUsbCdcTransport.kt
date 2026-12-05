package com.mobiledabao.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

class UsbTransferTimeoutException(message: String) : Exception(message)
class UsbDisconnectedException(message: String) : Exception(message)

sealed class BulkIoResult {
    data class Bytes(val count: Int) : BulkIoResult()
    data object Timeout : BulkIoResult()
    data class Error(val code: Int, val reason: String) : BulkIoResult()
}

/**
 * Hardware session abstraction around Android `UsbDeviceConnection` so unit tests
 * can test every transport path using an isolated fake without mocking framework statics.
 */
interface UsbHardwareSession {
    fun claimInterface(interfaceId: Int, force: Boolean): Boolean
    fun releaseInterface(interfaceId: Int): Boolean
    fun controlTransfer(
        requestType: Int,
        request: Int,
        value: Int,
        index: Int,
        buffer: ByteArray?,
        length: Int,
        timeoutMs: Int
    ): Int

    fun bulkTransfer(
        endpointAddress: Int,
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMs: Int
    ): BulkIoResult

    fun isDeviceAttached(): Boolean
    fun close()
}

fun interface UsbSessionOpener {
    fun open(snapshot: UsbDeviceSnapshot): UsbHardwareSession?
}

class AndroidUsbHardwareOpener(
    private val usbManager: UsbManager,
    private val deviceLookup: (String) -> UsbDevice? = { key -> usbManager.deviceList[key] }
) : UsbSessionOpener {
    override fun open(snapshot: UsbDeviceSnapshot): UsbHardwareSession? {
        val device = deviceLookup(snapshot.deviceKey) ?: return null
        val connection = usbManager.openDevice(device) ?: return null
        return AndroidUsbHardwareSession(usbManager, device, connection)
    }
}

private class AndroidUsbHardwareSession(
    private val usbManager: UsbManager,
    private val device: UsbDevice,
    private val connection: UsbDeviceConnection
) : UsbHardwareSession {

    private val interfacesById: Map<Int, UsbInterface> = buildMap {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            put(intf.id, intf)
        }
    }

    private val endpointsByAddress: Map<Int, UsbEndpoint> = buildMap {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                put(ep.address, ep)
            }
        }
    }

    override fun claimInterface(interfaceId: Int, force: Boolean): Boolean {
        val intf = interfacesById[interfaceId] ?: return false
        return connection.claimInterface(intf, force)
    }

    override fun releaseInterface(interfaceId: Int): Boolean {
        val intf = interfacesById[interfaceId] ?: return false
        return connection.releaseInterface(intf)
    }

    override fun controlTransfer(
        requestType: Int,
        request: Int,
        value: Int,
        index: Int,
        buffer: ByteArray?,
        length: Int,
        timeoutMs: Int
    ): Int = connection.controlTransfer(requestType, request, value, index, buffer, length, timeoutMs)

    override fun bulkTransfer(
        endpointAddress: Int,
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMs: Int
    ): BulkIoResult {
        val ep = endpointsByAddress[endpointAddress]
            ?: return BulkIoResult.Error(-1, "Endpoint 0x${endpointAddress.toString(16)} not found")

        val rc = connection.bulkTransfer(ep, buffer, offset, length, timeoutMs)
        return when {
            rc >= 0 -> BulkIoResult.Bytes(rc)
            !isDeviceAttached() -> BulkIoResult.Error(rc, "USB device detached during bulk transfer")
            else -> BulkIoResult.Timeout
        }
    }

    override fun isDeviceAttached(): Boolean = usbManager.deviceList.containsKey(device.deviceName)

    override fun close() {
        connection.close()
    }
}

enum class TransportState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

interface UsbTransport {
    val transportState: StateFlow<TransportState>
    suspend fun connect(snapshot: UsbDeviceSnapshot, descriptor: CdcDescriptorInfo): Result<Unit>
    suspend fun disconnect(): Result<Unit>
    suspend fun write(data: ByteArray, timeoutMs: Int): Result<Int>
    suspend fun read(buffer: ByteArray, timeoutMs: Int): Result<Int>
    fun isConnected(): Boolean
    suspend fun close()
}

/**
 * Android USB Host CDC-ACM transport using `UsbDeviceConnection` control + bulk transfers.
 * Uses explicit CDC `SET_LINE_CODING` (115200 8N1) and `SET_CONTROL_LINE_STATE` (DTR|RTS),
 * guards against stale-epoch writes after reconnect, and never accesses `/dev/ttyACM*`.
 */
class AndroidUsbCdcTransport(
    private val sessionOpener: UsbSessionOpener,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : UsbTransport {

    private data class ActiveSession(
        val epoch: Long,
        val snapshot: UsbDeviceSnapshot,
        val descriptor: CdcDescriptorInfo,
        val hardware: UsbHardwareSession
    )

    private val lifecycleMutex = Mutex()
    private val writeMutex = Mutex()
    private val readMutex = Mutex()
    private val epochCounter = AtomicLong(0L)

    @Volatile
    private var activeSession: ActiveSession? = null

    private val _transportState = MutableStateFlow(TransportState.DISCONNECTED)
    override val transportState: StateFlow<TransportState> = _transportState.asStateFlow()

    override fun isConnected(): Boolean =
        activeSession != null && _transportState.value == TransportState.CONNECTED

    override suspend fun connect(
        snapshot: UsbDeviceSnapshot,
        descriptor: CdcDescriptorInfo
    ): Result<Unit> = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            closeSessionLocked()
            _transportState.value = TransportState.CONNECTING

            val hardware = sessionOpener.open(snapshot)
            if (hardware == null) {
                _transportState.value = TransportState.ERROR
                return@withContext Result.failure(
                    IllegalStateException("UsbManager.openDevice() returned null for ${snapshot.vidPidHex}")
                )
            }

            var claimedComm = false
            var claimedData = false
            try {
                claimedComm = hardware.claimInterface(descriptor.commInterfaceId, true)
                if (!claimedComm) {
                    _transportState.value = TransportState.ERROR
                    return@withContext Result.failure(
                        IllegalStateException("Failed to claim CDC control interface ${descriptor.commInterfaceId}")
                    )
                }

                claimedData = hardware.claimInterface(descriptor.dataInterfaceId, true)
                if (!claimedData) {
                    _transportState.value = TransportState.ERROR
                    return@withContext Result.failure(
                        IllegalStateException("Failed to claim CDC data interface ${descriptor.dataInterfaceId}")
                    )
                }

                val lineCoding = buildLineCoding115200_8N1()
                val setLineCodingRc = hardware.controlTransfer(
                    requestType = DabaoUsbIds.USB_REQ_TYPE_CLASS_INTERFACE_OUT,
                    request = DabaoUsbIds.CDC_SET_LINE_CODING,
                    value = 0,
                    index = descriptor.commInterfaceId,
                    buffer = lineCoding,
                    length = lineCoding.size,
                    timeoutMs = CONTROL_TIMEOUT_MS
                )
                if (setLineCodingRc != lineCoding.size) {
                    _transportState.value = TransportState.ERROR
                    return@withContext Result.failure(
                        IllegalStateException(
                            "CDC SET_LINE_CODING failed (rc=$setLineCodingRc, expected=${lineCoding.size})"
                        )
                    )
                }

                val setCtrlRc = hardware.controlTransfer(
                    requestType = DabaoUsbIds.USB_REQ_TYPE_CLASS_INTERFACE_OUT,
                    request = DabaoUsbIds.CDC_SET_CONTROL_LINE_STATE,
                    value = DabaoUsbIds.CDC_DTR_RTS_MASK,
                    index = descriptor.commInterfaceId,
                    buffer = null,
                    length = 0,
                    timeoutMs = CONTROL_TIMEOUT_MS
                )
                if (setCtrlRc < 0) {
                    _transportState.value = TransportState.ERROR
                    return@withContext Result.failure(
                        IllegalStateException("CDC SET_CONTROL_LINE_STATE failed (rc=$setCtrlRc)")
                    )
                }

                val epoch = epochCounter.incrementAndGet()
                activeSession = ActiveSession(
                    epoch = epoch,
                    snapshot = snapshot,
                    descriptor = descriptor,
                    hardware = hardware
                )
                _transportState.value = TransportState.CONNECTED
                Result.success(Unit)
            } catch (t: Throwable) {
                _transportState.value = TransportState.ERROR
                Result.failure(t)
            } finally {
                if (_transportState.value != TransportState.CONNECTED) {
                    if (claimedData) runCatching { hardware.releaseInterface(descriptor.dataInterfaceId) }
                    if (claimedComm) runCatching { hardware.releaseInterface(descriptor.commInterfaceId) }
                    runCatching { hardware.close() }
                }
            }
        }
    }

    override suspend fun disconnect(): Result<Unit> = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            closeSessionLocked()
            _transportState.value = TransportState.DISCONNECTED
            Result.success(Unit)
        }
    }

    override suspend fun close() {
        disconnect()
    }

    override suspend fun write(data: ByteArray, timeoutMs: Int): Result<Int> = withContext(ioDispatcher) {
        if (data.isEmpty()) return@withContext Result.success(0)

        writeMutex.withLock {
            val session = activeSession
                ?: return@withContext Result.failure(UsbDisconnectedException("Not connected"))
            val capturedEpoch = session.epoch
            val maxPacket = session.descriptor.bulkOutMaxPacketSize.coerceAtLeast(1)

            var offset = 0
            var zeroByteCount = 0

            while (offset < data.size) {
                val current = activeSession
                if (current == null || current.epoch != capturedEpoch) {
                    return@withContext Result.failure(
                        UsbDisconnectedException("Connection closed or replaced during write")
                    )
                }

                val chunkLen = minOf(data.size - offset, maxPacket)
                when (
                    val io = current.hardware.bulkTransfer(
                        endpointAddress = current.descriptor.bulkOutEndpointAddress,
                        buffer = data,
                        offset = offset,
                        length = chunkLen,
                        timeoutMs = timeoutMs
                    )
                ) {
                    is BulkIoResult.Bytes -> {
                        if (io.count == 0) {
                            zeroByteCount++
                            if (zeroByteCount >= MAX_ZERO_BYTE_RETRIES) {
                                return@withContext Result.failure(
                                    UsbTransferTimeoutException("Bulk OUT returned 0 bytes repeatedly")
                                )
                            }
                        } else {
                            zeroByteCount = 0
                            offset += io.count
                        }
                    }
                    is BulkIoResult.Timeout -> {
                        return@withContext Result.failure(
                            UsbTransferTimeoutException("Bulk OUT timed out after ${timeoutMs}ms")
                        )
                    }
                    is BulkIoResult.Error -> {
                        disconnectOnIoFailure(capturedEpoch)
                        return@withContext Result.failure(UsbDisconnectedException(io.reason))
                    }
                }
            }

            Result.success(offset)
        }
    }

    override suspend fun read(buffer: ByteArray, timeoutMs: Int): Result<Int> = withContext(ioDispatcher) {
        if (buffer.isEmpty()) return@withContext Result.success(0)

        readMutex.withLock {
            val session = activeSession
                ?: return@withContext Result.failure(UsbDisconnectedException("Not connected"))
            val capturedEpoch = session.epoch

            val maxReadLen = minOf(buffer.size, session.descriptor.bulkInMaxPacketSize.coerceAtLeast(64))
            when (
                val io = session.hardware.bulkTransfer(
                    endpointAddress = session.descriptor.bulkInEndpointAddress,
                    buffer = buffer,
                    offset = 0,
                    length = maxReadLen,
                    timeoutMs = timeoutMs
                )
            ) {
                is BulkIoResult.Bytes -> Result.success(io.count)
                is BulkIoResult.Timeout -> Result.failure(
                    UsbTransferTimeoutException("Bulk IN timed out after ${timeoutMs}ms")
                )
                is BulkIoResult.Error -> {
                    disconnectOnIoFailure(capturedEpoch)
                    Result.failure(UsbDisconnectedException(io.reason))
                }
            }
        }
    }

    private suspend fun disconnectOnIoFailure(failedEpoch: Long) {
        lifecycleMutex.withLock {
            val current = activeSession
            if (current != null && current.epoch == failedEpoch) {
                closeSessionLocked()
                _transportState.value = TransportState.DISCONNECTED
            }
        }
    }

    private fun closeSessionLocked() {
        val current = activeSession
        activeSession = null
        // Advance epoch so any concurrent read/write immediately sees stale epoch.
        epochCounter.incrementAndGet()
        if (current != null) {
            runCatching { current.hardware.releaseInterface(current.descriptor.dataInterfaceId) }
            runCatching { current.hardware.releaseInterface(current.descriptor.commInterfaceId) }
            runCatching { current.hardware.close() }
        }
    }

    companion object {
        private const val CONTROL_TIMEOUT_MS = 1000
        private const val MAX_ZERO_BYTE_RETRIES = 4

        fun buildLineCoding115200_8N1(): ByteArray {
            val out = ByteArray(7)
            ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(DabaoUsbIds.DEFAULT_BAUD_RATE)
                put(0.toByte()) // 1 stop bit
                put(0.toByte()) // no parity
                put(8.toByte()) // 8 data bits
            }
            return out
        }
    }
}
