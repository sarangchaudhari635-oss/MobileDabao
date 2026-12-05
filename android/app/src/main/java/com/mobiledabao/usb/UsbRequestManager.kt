package com.mobiledabao.usb

import com.mobiledabao.usb.protocol.AndroidFrameAccumulator
import com.mobiledabao.usb.protocol.DecodedProtocolFrame
import com.mobiledabao.usb.protocol.ProtocolCodecException
import com.mobiledabao.usb.protocol.ProtocolCommandId
import com.mobiledabao.usb.protocol.ProtocolMessageType
import com.mobiledabao.usb.protocol.ProtocolResponseStatus
import com.mobiledabao.usb.protocol.UsbProtocolCodec
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

sealed class RequestFailure(val message: String, val detail: String? = null) {
    class NotConnected : RequestFailure("USB transport is not connected.")
    class Timeout(timeoutMs: Int) : RequestFailure("Request timed out after ${timeoutMs}ms.")
    class DisconnectedDuringRequest(cause: String? = null) :
        RequestFailure("USB disconnected during pending request.", cause)
    class TransportError(reason: String) : RequestFailure("USB transport I/O error: $reason")
    class FirmwareError(val status: ProtocolResponseStatus, commandId: Int) :
        RequestFailure("Firmware returned ${status.name} for command 0x${commandId.toString(16)}.")
    class InvalidResponse(reason: String) : RequestFailure("Invalid protocol response: $reason")
}

sealed class RequestOutcome<out T> {
    data class Success<T>(val value: T, val requestId: Long, val roundTripMs: Long) : RequestOutcome<T>()
    data class Failure(val error: RequestFailure, val requestId: Long) : RequestOutcome<Nothing>()
}

/**
 * Serializes half-duplex MobileDabao requests (MAX_IN_FLIGHT = 1), generates unique
 * request IDs, matches responses strictly by requestId, and never synthesizes replies.
 */
class UsbRequestManager(
    private val transport: UsbTransport,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()
    private val nextRequestId = AtomicLong(1L)
    private val accumulator = AndroidFrameAccumulator()

    fun resetSessionState() {
        accumulator.clear()
    }

    suspend fun ping(timeoutMs: Int = DEFAULT_TIMEOUT_MS): RequestOutcome<String> {
        val result = sendCommand(ProtocolCommandId.PING.raw, "PING".toByteArray(Charsets.UTF_8), timeoutMs)
        return mapOutcome(result) { frame ->
            String(frame.payload, Charsets.UTF_8)
        }
    }

    suspend fun identify(timeoutMs: Int = DEFAULT_TIMEOUT_MS): RequestOutcome<String> {
        val result = sendCommand(ProtocolCommandId.IDENTIFY.raw, ByteArray(0), timeoutMs)
        return mapOutcome(result) { frame ->
            String(frame.payload, Charsets.UTF_8)
        }
    }

    suspend fun getVersion(timeoutMs: Int = DEFAULT_TIMEOUT_MS): RequestOutcome<String> {
        val result = sendCommand(ProtocolCommandId.GET_VERSION.raw, ByteArray(0), timeoutMs)
        return mapOutcome(result) { frame ->
            String(frame.payload, Charsets.UTF_8)
        }
    }

    suspend fun getCapabilities(timeoutMs: Int = DEFAULT_TIMEOUT_MS): RequestOutcome<DabaoCapabilitiesBitmap> {
        val result = sendCommand(ProtocolCommandId.GET_CAPABILITIES.raw, ByteArray(0), timeoutMs)
        return when (result) {
            is RequestOutcome.Failure -> result
            is RequestOutcome.Success -> {
                if (result.value.payload.isEmpty()) {
                    RequestOutcome.Failure(
                        RequestFailure.InvalidResponse("GET_CAPABILITIES payload was empty."),
                        result.requestId
                    )
                } else {
                    RequestOutcome.Success(
                        DabaoCapabilitiesBitmap.fromByte(result.value.payload[0].toInt()),
                        result.requestId,
                        result.roundTripMs
                    )
                }
            }
        }
    }

    suspend fun sendCommand(
        commandRaw: Int,
        payload: ByteArray = ByteArray(0),
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): RequestOutcome<DecodedProtocolFrame> {
        val clampedTimeout = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
        val requestId = nextRequestId.getAndIncrement() and 0xFFFFFFFFL

        return mutex.withLock {
            if (!transport.isConnected()) {
                return@withLock RequestOutcome.Failure(RequestFailure.NotConnected(), requestId)
            }

            val encodedFrame = try {
                UsbProtocolCodec.encodeFrame(
                    requestId = requestId,
                    commandRaw = commandRaw,
                    messageType = ProtocolMessageType.REQUEST,
                    payload = payload
                )
            } catch (ex: ProtocolCodecException) {
                return@withLock RequestOutcome.Failure(
                    RequestFailure.InvalidResponse(ex.message ?: "Frame encode failed"),
                    requestId
                )
            }

            val startedMs = clockMs()
            val writeResult = transport.write(encodedFrame, clampedTimeout)
            if (writeResult.isFailure) {
                val err = writeResult.exceptionOrNull()
                val failure = if (!transport.isConnected()) {
                    RequestFailure.DisconnectedDuringRequest(err?.message)
                } else {
                    RequestFailure.TransportError(err?.message ?: "Write failed")
                }
                return@withLock RequestOutcome.Failure(failure, requestId)
            }

            val deadlineMs = startedMs + clampedTimeout
            val readBuf = ByteArray(UsbProtocolCodec.MAX_FRAME_BYTES)

            while (true) {
                // Drain any already-buffered frames first (handles coalesced multi-frame packets).
                while (true) {
                    val frame = try {
                        accumulator.popFrame()
                    } catch (_: ProtocolCodecException) {
                        continue
                    } ?: break

                    if (frame.header.messageType != ProtocolMessageType.RESPONSE) {
                        // Ignore unexpected Event / Request frames; do not treat as response.
                        continue
                    }
                    if (frame.header.requestId != requestId) {
                        // Reject mismatched or duplicate stale response IDs.
                        continue
                    }
                    val status = frame.header.responseStatus
                    if (status != ProtocolResponseStatus.OK) {
                        return@withLock RequestOutcome.Failure(
                            RequestFailure.FirmwareError(status, commandRaw),
                            requestId
                        )
                    }
                    return@withLock RequestOutcome.Success(
                        value = frame,
                        requestId = requestId,
                        roundTripMs = (clockMs() - startedMs).coerceAtLeast(0L)
                    )
                }

                if (!transport.isConnected()) {
                    accumulator.clear()
                    return@withLock RequestOutcome.Failure(
                        RequestFailure.DisconnectedDuringRequest("Connection dropped while awaiting response"),
                        requestId
                    )
                }

                val remainingMs = (deadlineMs - clockMs()).toInt()
                if (remainingMs <= 0) {
                    return@withLock RequestOutcome.Failure(RequestFailure.Timeout(clampedTimeout), requestId)
                }

                val sliceTimeout = minOf(remainingMs, READ_SLICE_TIMEOUT_MS)
                val readResult = transport.read(readBuf, sliceTimeout)
                if (readResult.isFailure) {
                    val err = readResult.exceptionOrNull()
                    if (!transport.isConnected()) {
                        accumulator.clear()
                        return@withLock RequestOutcome.Failure(
                            RequestFailure.DisconnectedDuringRequest(err?.message),
                            requestId
                        )
                    }
                    if (err is UsbTransferTimeoutException) {
                        continue
                    }
                    return@withLock RequestOutcome.Failure(
                        RequestFailure.TransportError(err?.message ?: "Read failed"),
                        requestId
                    )
                }

                val bytesRead = readResult.getOrDefault(0)
                if (bytesRead > 0) {
                    var offset = 0
                    while (offset < bytesRead) {
                        val pushed = accumulator.pushBytes(readBuf, offset, bytesRead - offset)
                        if (pushed == 0) {
                            // Clear stale garbage if accumulator filled with invalid bytes before next push.
                            accumulator.clear()
                        } else {
                            offset += pushed
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            RequestOutcome.Failure(RequestFailure.Timeout(clampedTimeout), requestId)
        }
    }

    private inline fun <T> mapOutcome(
        outcome: RequestOutcome<DecodedProtocolFrame>,
        transform: (DecodedProtocolFrame) -> T
    ): RequestOutcome<T> = when (outcome) {
        is RequestOutcome.Failure -> outcome
        is RequestOutcome.Success -> RequestOutcome.Success(
            value = transform(outcome.value),
            requestId = outcome.requestId,
            roundTripMs = outcome.roundTripMs
        )
    }

    companion object {
        const val MIN_TIMEOUT_MS = 500
        const val MAX_TIMEOUT_MS = 10_000
        const val DEFAULT_TIMEOUT_MS = 2_000
        private const val READ_SLICE_TIMEOUT_MS = 250
    }
}
