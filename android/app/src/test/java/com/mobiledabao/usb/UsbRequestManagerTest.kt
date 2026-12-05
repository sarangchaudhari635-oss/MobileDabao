package com.mobiledabao.usb

import com.mobiledabao.usb.protocol.ProtocolCommandId
import com.mobiledabao.usb.protocol.ProtocolMessageType
import com.mobiledabao.usb.protocol.ProtocolResponseStatus
import com.mobiledabao.usb.protocol.UsbProtocolCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque

/**
 * Isolated test-only transport mock for unit testing `UsbRequestManager` state machine.
 */
private class MockTransportForRequestTests : UsbTransport {
    private val _state = MutableStateFlow(TransportState.CONNECTED)
    override val transportState: StateFlow<TransportState> = _state

    var connected = true
    val writtenFrames = mutableListOf<ByteArray>()
    val queuedReads = ArrayDeque<Result<ByteArray>>()
    var onWriteHook: ((ByteArray) -> Unit)? = null

    override suspend fun connect(snapshot: UsbDeviceSnapshot, descriptor: CdcDescriptorInfo) = Result.success(Unit)
    override suspend fun disconnect(): Result<Unit> {
        connected = false
        _state.value = TransportState.DISCONNECTED
        return Result.success(Unit)
    }

    override suspend fun write(data: ByteArray, timeoutMs: Int): Result<Int> {
        if (!connected) return Result.failure(UsbDisconnectedException("disconnected"))
        writtenFrames.add(data.copyOf())
        onWriteHook?.invoke(data)
        return Result.success(data.size)
    }

    override suspend fun read(buffer: ByteArray, timeoutMs: Int): Result<Int> {
        if (!connected) return Result.failure(UsbDisconnectedException("disconnected"))
        val next = queuedReads.pollFirst()
            ?: return Result.failure(UsbTransferTimeoutException("no queued read"))
        return next.map { bytes ->
            val n = minOf(bytes.size, buffer.size)
            System.arraycopy(bytes, 0, buffer, 0, n)
            n
        }
    }

    override fun isConnected(): Boolean = connected
    override suspend fun close() {
        disconnect()
    }
}

class UsbRequestManagerTest {

    @Test
    fun `ping matches requestId and returns firmware PONG payload`() = runTest {
        val mock = MockTransportForRequestTests()
        mock.onWriteHook = { reqBytes ->
            val req = UsbProtocolCodec.decodeFrame(reqBytes)
            val resp = UsbProtocolCodec.encodeFrame(
                requestId = req.header.requestId,
                commandRaw = req.header.commandRaw,
                messageType = ProtocolMessageType.RESPONSE,
                statusOrErrorRaw = ProtocolResponseStatus.OK.raw,
                payload = "PONG".toByteArray()
            )
            mock.queuedReads.addLast(Result.success(resp))
        }

        val mgr = UsbRequestManager(mock)
        val outcome = mgr.ping(timeoutMs = 1000)
        assertTrue(outcome is RequestOutcome.Success)
        assertEquals("PONG", (outcome as RequestOutcome.Success).value)
    }

    @Test
    fun `ignores unexpected event and mismatched requestId before matching response`() = runTest {
        val mock = MockTransportForRequestTests()
        mock.onWriteHook = { reqBytes ->
            val req = UsbProtocolCodec.decodeFrame(reqBytes)
            val eventFrame = UsbProtocolCodec.encodeFrame(
                requestId = req.header.requestId,
                commandRaw = req.header.commandRaw,
                messageType = ProtocolMessageType.EVENT,
                payload = "LOG".toByteArray()
            )
            val wrongId = UsbProtocolCodec.encodeFrame(
                requestId = 999L,
                commandRaw = req.header.commandRaw,
                messageType = ProtocolMessageType.RESPONSE,
                payload = "WRONG".toByteArray()
            )
            val rightResp = UsbProtocolCodec.encodeFrame(
                requestId = req.header.requestId,
                commandRaw = req.header.commandRaw,
                messageType = ProtocolMessageType.RESPONSE,
                payload = "baochip-1x-dabao".toByteArray()
            )
            mock.queuedReads.addLast(Result.success(eventFrame + wrongId))
            mock.queuedReads.addLast(Result.success(rightResp))
        }

        val mgr = UsbRequestManager(mock)
        val outcome = mgr.identify(timeoutMs = 1000)
        assertTrue(outcome is RequestOutcome.Success)
        assertEquals("baochip-1x-dabao", (outcome as RequestOutcome.Success).value)
    }

    @Test
    fun `times out when no response arrives`() = runTest {
        var fakeNow = 1000L
        val mock = MockTransportForRequestTests()
        mock.queuedReads.addLast(Result.failure(UsbTransferTimeoutException("slice")))
        mock.onWriteHook = { fakeNow += 600L }

        val mgr = UsbRequestManager(mock, clockMs = {
            fakeNow += 300L
            fakeNow
        })
        val outcome = mgr.ping(timeoutMs = 500)
        assertTrue(outcome is RequestOutcome.Failure)
        assertTrue((outcome as RequestOutcome.Failure).error is RequestFailure.Timeout)
    }

    @Test
    fun `returns FirmwareError on unsupported command`() = runTest {
        val mock = MockTransportForRequestTests()
        mock.onWriteHook = { reqBytes ->
            val req = UsbProtocolCodec.decodeFrame(reqBytes)
            val resp = UsbProtocolCodec.encodeFrame(
                requestId = req.header.requestId,
                commandRaw = req.header.commandRaw,
                messageType = ProtocolMessageType.RESPONSE,
                statusOrErrorRaw = ProtocolResponseStatus.UNSUPPORTED_COMMAND.raw
            )
            mock.queuedReads.addLast(Result.success(resp))
        }

        val mgr = UsbRequestManager(mock)
        val outcome = mgr.sendCommand(0x9999)
        assertTrue(outcome is RequestOutcome.Failure)
        val err = (outcome as RequestOutcome.Failure).error as RequestFailure.FirmwareError
        assertEquals(ProtocolResponseStatus.UNSUPPORTED_COMMAND, err.status)
    }

    @Test
    fun `reports DisconnectedDuringRequest when link drops while awaiting reply`() = runTest {
        val mock = MockTransportForRequestTests()
        mock.onWriteHook = {
            mock.connected = false
        }

        val mgr = UsbRequestManager(mock)
        val outcome = mgr.getVersion()
        assertTrue(outcome is RequestOutcome.Failure)
        assertTrue((outcome as RequestOutcome.Failure).error is RequestFailure.DisconnectedDuringRequest)
    }

    @Test
    fun `duplicate response in stream does not satisfy next request`() = runTest {
        val mock = MockTransportForRequestTests()
        var callIndex = 0
        mock.onWriteHook = { reqBytes ->
            callIndex++
            val req = UsbProtocolCodec.decodeFrame(reqBytes)
            if (callIndex == 1) {
                val r1 = UsbProtocolCodec.encodeFrame(
                    requestId = req.header.requestId,
                    commandRaw = ProtocolCommandId.GET_VERSION.raw,
                    messageType = ProtocolMessageType.RESPONSE,
                    payload = "0.1.0".toByteArray()
                )
                // Coalesced duplicate of req 1
                mock.queuedReads.addLast(Result.success(r1 + r1))
            } else {
                val r2 = UsbProtocolCodec.encodeFrame(
                    requestId = req.header.requestId,
                    commandRaw = ProtocolCommandId.GET_CAPABILITIES.raw,
                    messageType = ProtocolMessageType.RESPONSE,
                    payload = byteArrayOf(0x01)
                )
                mock.queuedReads.addLast(Result.success(r2))
            }
        }

        val mgr = UsbRequestManager(mock)
        val first = mgr.getVersion() as RequestOutcome.Success
        assertEquals("0.1.0", first.value)

        val second = mgr.getCapabilities() as RequestOutcome.Success
        assertEquals(true, second.value.usbCdcAvailable)
        assertEquals(false, second.value.usbHidSupported)
    }
}
