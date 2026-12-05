package com.mobiledabao.usb.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class UsbProtocolCodecTest {

    @Test
    fun `encodeFrame matches Rust mobiledabao-proto byte-for-byte for PING`() {
        val encoded = UsbProtocolCodec.encodeFrame(
            requestId = 1L,
            commandRaw = ProtocolCommandId.PING.raw,
            messageType = ProtocolMessageType.REQUEST,
            payload = "PING".toByteArray(Charsets.UTF_8)
        )
        val expected = byteArrayOf(
            0x4D, 0x44, // Magic "MD"
            0x01,       // Version 1
            0x01,       // Request
            0x01, 0x00, 0x00, 0x00, // requestId = 1 LE
            0x01, 0x00,             // command = PING (0x0001) LE
            0x00, 0x00,             // status = 0 LE
            0x04, 0x00,             // payloadLen = 4 LE
            0x00, 0x00,             // flags = 0 LE
            0x50, 0x49, 0x4E, 0x47, // "PING"
            0x70, 0x38              // CRC-16/CCITT-FALSE LE (0x3870)
        )
        assertArrayEquals(expected, encoded)
    }

    @Test
    fun `little-endian fields and roundtrip decode succeed`() {
        val payload = byteArrayOf(0x01)
        val frame = UsbProtocolCodec.encodeFrame(
            requestId = 0x12345678L,
            commandRaw = ProtocolCommandId.GET_CAPABILITIES.raw,
            messageType = ProtocolMessageType.RESPONSE,
            statusOrErrorRaw = ProtocolResponseStatus.OK.raw,
            payload = payload,
            flags = 0x00AB
        )
        val decoded = UsbProtocolCodec.decodeFrame(frame)
        assertEquals(0x12345678L, decoded.header.requestId)
        assertEquals(ProtocolCommandId.GET_CAPABILITIES.raw, decoded.header.commandRaw)
        assertEquals(ProtocolResponseStatus.OK, decoded.header.responseStatus)
        assertEquals(0x00AB, decoded.header.flags)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun `accumulator assembles partial frames including split magic`() {
        val frame = UsbProtocolCodec.encodeFrame(
            requestId = 99L,
            commandRaw = ProtocolCommandId.PING.raw,
            payload = "PING".toByteArray()
        )
        val accum = AndroidFrameAccumulator()

        assertEquals(1, accum.pushBytes(frame, 0, 1))
        assertNull(accum.popFrame())

        assertEquals(8, accum.pushBytes(frame, 1, 8))
        assertNull(accum.popFrame())

        assertEquals(frame.size - 9, accum.pushBytes(frame, 9, frame.size - 9))
        val decoded = accum.popFrame()
        assertNotNull(decoded)
        assertEquals(99L, decoded!!.header.requestId)
        assertEquals("PING", String(decoded.payload))
        assertEquals(0, accum.bufferedLength())
    }

    @Test
    fun `accumulator extracts multiple frames from one buffer`() {
        val f1 = UsbProtocolCodec.encodeFrame(1L, ProtocolCommandId.PING.raw)
        val f2 = UsbProtocolCodec.encodeFrame(2L, ProtocolCommandId.IDENTIFY.raw)
        val combined = f1 + f2

        val accum = AndroidFrameAccumulator()
        accum.pushBytes(combined)

        val d1 = accum.popFrame()!!
        val d2 = accum.popFrame()!!
        assertEquals(1L, d1.header.requestId)
        assertEquals(2L, d2.header.requestId)
        assertNull(accum.popFrame())
    }

    @Test
    fun `accumulator recovers from garbage prefix and invalid crc`() {
        val bad = UsbProtocolCodec.encodeFrame(10L, ProtocolCommandId.PING.raw).apply {
            this[6] = (this[6].toInt() xor 0xFF).toByte()
        }
        val good = UsbProtocolCodec.encodeFrame(
            requestId = 11L,
            commandRaw = ProtocolCommandId.PING.raw,
            messageType = ProtocolMessageType.RESPONSE,
            payload = "PONG".toByteArray()
        )

        val accum = AndroidFrameAccumulator()
        accum.pushBytes(byteArrayOf(0xAA.toByte(), 0xBB.toByte()))
        accum.pushBytes(bad)
        accum.pushBytes(good)

        assertThrows(ProtocolCodecException.InvalidMagic::class.java) { accum.popFrame() }
        assertThrows(ProtocolCodecException.CrcMismatch::class.java) { accum.popFrame() }
        assertThrows(ProtocolCodecException.InvalidMagic::class.java) { accum.popFrame() }

        val valid = accum.popFrame()!!
        assertEquals(11L, valid.header.requestId)
        assertEquals("PONG", String(valid.payload))
    }

    @Test
    fun `rejects invalid version and invalid payload length`() {
        val badVer = UsbProtocolCodec.encodeFrame(1L, ProtocolCommandId.PING.raw).apply {
            this[2] = 0x09
        }
        val badLen = UsbProtocolCodec.encodeFrame(2L, ProtocolCommandId.PING.raw).apply {
            this[12] = 0x01
            this[13] = 0x04 // 1025 > 1024
        }

        val accum = AndroidFrameAccumulator()
        accum.pushBytes(badVer)
        assertThrows(ProtocolCodecException.UnsupportedVersion::class.java) { accum.popFrame() }

        accum.clear()
        accum.pushBytes(badLen)
        assertThrows(ProtocolCodecException.PayloadTooLarge::class.java) { accum.popFrame() }
    }

    @Test
    fun `maximum 1024-byte payload boundary encodes to 1042 bytes and 1025 fails`() {
        val maxPayload = ByteArray(UsbProtocolCodec.MAX_PAYLOAD_BYTES) { (it and 0xFF).toByte() }
        val maxFrame = UsbProtocolCodec.encodeFrame(55L, ProtocolCommandId.IDENTIFY.raw, payload = maxPayload)
        assertEquals(UsbProtocolCodec.MAX_FRAME_BYTES, maxFrame.size)
        val decoded = UsbProtocolCodec.decodeFrame(maxFrame)
        assertArrayEquals(maxPayload, decoded.payload)

        assertThrows(ProtocolCodecException.PayloadTooLarge::class.java) {
            UsbProtocolCodec.encodeFrame(56L, ProtocolCommandId.IDENTIFY.raw, payload = ByteArray(1025))
        }
    }
}
