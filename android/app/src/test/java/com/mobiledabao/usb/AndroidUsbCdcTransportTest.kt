package com.mobiledabao.usb

import android.hardware.usb.UsbConstants
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque

/**
 * Isolated fake USB hardware session used ONLY for JVM unit tests.
 * Never used in production builds and never simulates real hardware verification.
 */
private class FakeUsbHardwareSession(
    var failClaimInterfaceId: Int? = null,
    var failControlRequest: Int? = null,
    var attached: Boolean = true
) : UsbHardwareSession {
    val claimedInterfaces = mutableSetOf<Int>()
    val releasedInterfaces = mutableListOf<Int>()
    var closed = false
    val controlCalls = mutableListOf<ControlCall>()
    val writtenChunks = mutableListOf<ByteArray>()
    var maxWriteChunk = 64
    var zeroByteWriteCount = 0
    val queuedBulkIn = ArrayDeque<BulkIoResult>()
    var nextBulkOutError: BulkIoResult? = null

    data class ControlCall(
        val requestType: Int,
        val request: Int,
        val value: Int,
        val index: Int,
        val data: ByteArray?
    )

    override fun claimInterface(interfaceId: Int, force: Boolean): Boolean {
        if (failClaimInterfaceId == interfaceId) return false
        claimedInterfaces.add(interfaceId)
        return true
    }

    override fun releaseInterface(interfaceId: Int): Boolean {
        claimedInterfaces.remove(interfaceId)
        releasedInterfaces.add(interfaceId)
        return true
    }

    override fun controlTransfer(
        requestType: Int,
        request: Int,
        value: Int,
        index: Int,
        buffer: ByteArray?,
        length: Int,
        timeoutMs: Int
    ): Int {
        controlCalls.add(ControlCall(requestType, request, value, index, buffer?.copyOf(length)))
        if (failControlRequest == request) return -1
        return length
    }

    override fun bulkTransfer(
        endpointAddress: Int,
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMs: Int
    ): BulkIoResult {
        if ((endpointAddress and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN) {
            return queuedBulkIn.pollFirst() ?: BulkIoResult.Timeout
        }
        nextBulkOutError?.let { err ->
            nextBulkOutError = null
            return err
        }
        if (zeroByteWriteCount > 0) {
            zeroByteWriteCount--
            return BulkIoResult.Bytes(0)
        }
        val n = minOf(length, maxWriteChunk)
        writtenChunks.add(buffer.copyOfRange(offset, offset + n))
        return BulkIoResult.Bytes(n)
    }

    override fun isDeviceAttached(): Boolean = attached

    override fun close() {
        closed = true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidUsbCdcTransportTest {

    private fun sampleDabaoCompositeSnapshot(): UsbDeviceSnapshot = UsbDeviceSnapshot(
        deviceKey = "/dev/bus/usb/001/002",
        deviceId = 1002,
        deviceName = "/dev/bus/usb/001/002",
        vendorId = DabaoUsbIds.VENDOR_ID,
        productId = DabaoUsbIds.RUNTIME_PRODUCT_ID,
        manufacturerName = "Baochip",
        productName = "Dabao",
        interfaceCount = 4,
        role = UsbDeviceRole.DABAO_RUNTIME,
        interfaces = listOf(
            UsbInterfaceSummary(
                id = 0,
                interfaceClass = 0x03, // HID Keyboard
                interfaceSubclass = 1,
                interfaceProtocol = 1,
                endpoints = listOf(UsbEndpointSummary(0x81, true, UsbConstants.USB_ENDPOINT_XFER_INT, 8))
            ),
            UsbInterfaceSummary(
                id = 2, // Non-zero CDC comm index!
                interfaceClass = DabaoUsbIds.CDC_COMM_CLASS,
                interfaceSubclass = DabaoUsbIds.CDC_COMM_SUBCLASS_ACM,
                interfaceProtocol = 1,
                endpoints = listOf(UsbEndpointSummary(0x82, true, UsbConstants.USB_ENDPOINT_XFER_INT, 16))
            ),
            UsbInterfaceSummary(
                id = 3, // Non-zero CDC data index!
                interfaceClass = DabaoUsbIds.CDC_DATA_CLASS,
                interfaceSubclass = 0,
                interfaceProtocol = 0,
                endpoints = listOf(
                    UsbEndpointSummary(0x83, true, UsbConstants.USB_ENDPOINT_XFER_BULK, 512),
                    UsbEndpointSummary(0x03, false, UsbConstants.USB_ENDPOINT_XFER_BULK, 512)
                )
            )
        )
    )

    @Test
    fun `dynamic CDC discovery finds non-zero interfaces and rejects incomplete VID-PID device`() {
        val valid = CdcDescriptorInspector.inspectCdcDescriptors(sampleDabaoCompositeSnapshot())
        assertTrue(valid is CdcDiscoveryResult.Valid)
        val desc = (valid as CdcDiscoveryResult.Valid).descriptor
        assertEquals(2, desc.commInterfaceId)
        assertEquals(3, desc.dataInterfaceId)
        assertEquals(0x83, desc.bulkInEndpointAddress)
        assertEquals(0x03, desc.bulkOutEndpointAddress)

        // Device with matching VID/PID but no CDC data interface must be rejected
        val incomplete = sampleDabaoCompositeSnapshot().copy(
            interfaces = sampleDabaoCompositeSnapshot().interfaces.take(2)
        )
        val invalid = CdcDescriptorInspector.inspectCdcDescriptors(incomplete)
        assertTrue(invalid is CdcDiscoveryResult.Unsupported)
    }

    @Test
    fun `connect issues CDC SET_LINE_CODING and SET_CONTROL_LINE_STATE and cleans up on disconnect`() = runTest {
        val fake = FakeUsbHardwareSession()
        val transport = AndroidUsbCdcTransport(
            sessionOpener = UsbSessionOpener { fake },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        val snapshot = sampleDabaoCompositeSnapshot()
        val desc = (CdcDescriptorInspector.inspectCdcDescriptors(snapshot) as CdcDiscoveryResult.Valid).descriptor

        val res = transport.connect(snapshot, desc)
        assertTrue(res.isSuccess)
        assertTrue(transport.isConnected())
        assertEquals(setOf(2, 3), fake.claimedInterfaces)
        assertEquals(2, fake.controlCalls.size)

        // Verify SET_LINE_CODING (115200 8N1) on commInterfaceId = 2
        assertEquals(DabaoUsbIds.CDC_SET_LINE_CODING, fake.controlCalls[0].request)
        assertEquals(2, fake.controlCalls[0].index)
        assertArrayEquals(byteArrayOf(0x00, 0xC2.toByte(), 0x01, 0x00, 0x00, 0x00, 0x08), fake.controlCalls[0].data)

        // Verify SET_CONTROL_LINE_STATE (DTR | RTS) on commInterfaceId = 2
        assertEquals(DabaoUsbIds.CDC_SET_CONTROL_LINE_STATE, fake.controlCalls[1].request)
        assertEquals(DabaoUsbIds.CDC_DTR_RTS_MASK, fake.controlCalls[1].value)

        transport.disconnect()
        assertFalse(transport.isConnected())
        assertTrue(fake.closed)
        assertEquals(listOf(3, 2), fake.releasedInterfaces)
    }

    @Test
    fun `interface claim failure and control transfer failure release resources cleanly`() = runTest {
        val claimFailFake = FakeUsbHardwareSession(failClaimInterfaceId = 3)
        val t1 = AndroidUsbCdcTransport({ claimFailFake }, UnconfinedTestDispatcher(testScheduler))
        val snap = sampleDabaoCompositeSnapshot()
        val desc = (CdcDescriptorInspector.inspectCdcDescriptors(snap) as CdcDiscoveryResult.Valid).descriptor

        assertTrue(t1.connect(snap, desc).isFailure)
        assertFalse(t1.isConnected())
        assertTrue(claimFailFake.closed)
        assertEquals(listOf(2), claimFailFake.releasedInterfaces)

        val ctrlFailFake = FakeUsbHardwareSession(failControlRequest = DabaoUsbIds.CDC_SET_LINE_CODING)
        val t2 = AndroidUsbCdcTransport({ ctrlFailFake }, UnconfinedTestDispatcher(testScheduler))
        assertTrue(t2.connect(snap, desc).isFailure)
        assertFalse(t2.isConnected())
        assertTrue(ctrlFailFake.closed)
        assertEquals(listOf(3, 2), ctrlFailFake.releasedInterfaces)
    }

    @Test
    fun `handles partial writes, zero-byte writes, partial reads, timeout, and reconnect`() = runTest {
        val fake1 = FakeUsbHardwareSession().apply {
            maxWriteChunk = 5
            zeroByteWriteCount = 1
        }
        val fake2 = FakeUsbHardwareSession()
        var sessionCount = 0
        val transport = AndroidUsbCdcTransport(
            sessionOpener = {
                sessionCount++
                if (sessionCount == 1) fake1 else fake2
            },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        val snap = sampleDabaoCompositeSnapshot()
        val desc = (CdcDescriptorInspector.inspectCdcDescriptors(snap) as CdcDiscoveryResult.Valid).descriptor

        assertTrue(transport.connect(snap, desc).isSuccess)

        // Partial write + 1 zero-byte retry
        val payload = "HELLO_DABAO".toByteArray()
        val writeRes = transport.write(payload, 1000)
        assertEquals(payload.size, writeRes.getOrThrow())
        assertEquals(3, fake1.writtenChunks.size)

        // Timeout read
        val timeoutRes = transport.read(ByteArray(64), 100)
        assertTrue(timeoutRes.exceptionOrNull() is UsbTransferTimeoutException)

        // Disconnect during I/O
        fake1.nextBulkOutError = BulkIoResult.Error(-1, "detached")
        val dropRes = transport.write(byteArrayOf(1, 2, 3), 1000)
        assertTrue(dropRes.exceptionOrNull() is UsbDisconnectedException)
        assertFalse(transport.isConnected())
        assertTrue(fake1.closed)

        // Clean reconnect with new session
        assertTrue(transport.connect(snap, desc).isSuccess)
        assertTrue(transport.isConnected())
        transport.close()
        assertTrue(fake2.closed)
    }
}
