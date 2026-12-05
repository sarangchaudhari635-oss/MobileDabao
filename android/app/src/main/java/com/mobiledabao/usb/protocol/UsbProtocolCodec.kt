package com.mobiledabao.usb.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class ProtocolMessageType(val raw: Byte) {
    REQUEST(1),
    RESPONSE(2),
    EVENT(3);

    companion object {
        fun fromByte(value: Byte): ProtocolMessageType? = entries.firstOrNull { it.raw == value }
    }
}

enum class ProtocolCommandId(val raw: Int) {
    PING(0x0001),
    IDENTIFY(0x0002),
    GET_VERSION(0x0003),
    GET_CAPABILITIES(0x0004);

    companion object {
        fun fromInt(value: Int): ProtocolCommandId? = entries.firstOrNull { it.raw == value }
    }
}

enum class ProtocolResponseStatus(val raw: Int) {
    OK(0x0000),
    UNSUPPORTED_COMMAND(0x0001),
    NOT_IMPLEMENTED(0x0002),
    INVALID_PARAM(0x0003),
    BUSY(0x0004),
    HARDWARE_ERROR(0x0005),
    DRIVER_NOT_BOUND(0x0006),
    PERMISSION_OR_SAFETY_DENIED(0x0007);

    companion object {
        fun fromInt(value: Int): ProtocolResponseStatus =
            entries.firstOrNull { it.raw == value } ?: HARDWARE_ERROR
    }
}

data class ProtocolFrameHeader(
    val version: Byte,
    val messageType: ProtocolMessageType,
    val requestId: Long,
    val commandRaw: Int,
    val statusOrErrorRaw: Int,
    val payloadLen: Int,
    val flags: Int = 0
) {
    val responseStatus: ProtocolResponseStatus
        get() = ProtocolResponseStatus.fromInt(statusOrErrorRaw)
}

data class DecodedProtocolFrame(
    val header: ProtocolFrameHeader,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedProtocolFrame) return false
        return header == other.header && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int = 31 * header.hashCode() + payload.contentHashCode()
}

sealed class ProtocolCodecException(message: String) : Exception(message) {
    class IncompleteFrame : ProtocolCodecException("Incomplete protocol frame")
    class InvalidMagic : ProtocolCodecException("Invalid frame magic")
    class UnsupportedVersion(val version: Int) : ProtocolCodecException("Unsupported protocol version: $version")
    class InvalidMessageType(val rawType: Int) : ProtocolCodecException("Invalid message type: $rawType")
    class PayloadTooLarge(val length: Int) : ProtocolCodecException("Payload length exceeds limit: $length")
    class CrcMismatch(val expected: Int, val actual: Int) :
        ProtocolCodecException("CRC mismatch: expected=0x${expected.toString(16)}, actual=0x${actual.toString(16)}")
}

/**
 * Exact Kotlin mirror of `firmware/crates/mobiledabao-proto`.
 * All multi-byte fields are little-endian; CRC is CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF).
 */
object UsbProtocolCodec {
    const val MAGIC_0: Byte = 0x4D // 'M'
    const val MAGIC_1: Byte = 0x44 // 'D'
    const val PROTOCOL_VERSION: Byte = 0x01
    const val HEADER_LEN = 16
    const val CRC_LEN = 2
    const val MAX_PAYLOAD_BYTES = 1024
    const val MAX_FRAME_BYTES = HEADER_LEN + MAX_PAYLOAD_BYTES + CRC_LEN // 1042
    const val ACCUMULATOR_CAPACITY = MAX_FRAME_BYTES * 2 // 2084

    fun crc16CcittFalse(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0xFFFF
        val end = offset + length
        for (i in offset until end) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc and 0xFFFF
    }

    fun encodeFrame(
        requestId: Long,
        commandRaw: Int,
        messageType: ProtocolMessageType = ProtocolMessageType.REQUEST,
        statusOrErrorRaw: Int = 0,
        payload: ByteArray = ByteArray(0),
        flags: Int = 0
    ): ByteArray {
        if (payload.size > MAX_PAYLOAD_BYTES) {
            throw ProtocolCodecException.PayloadTooLarge(payload.size)
        }
        val totalLen = HEADER_LEN + payload.size + CRC_LEN
        val out = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MAGIC_0)
        buf.put(MAGIC_1)
        buf.put(PROTOCOL_VERSION)
        buf.put(messageType.raw)
        buf.putInt(requestId.toInt())
        buf.putShort((commandRaw and 0xFFFF).toShort())
        buf.putShort((statusOrErrorRaw and 0xFFFF).toShort())
        buf.putShort((payload.size and 0xFFFF).toShort())
        buf.putShort((flags and 0xFFFF).toShort())
        if (payload.isNotEmpty()) {
            buf.put(payload)
        }
        val crc = crc16CcittFalse(out, 0, HEADER_LEN + payload.size)
        buf.putShort((crc and 0xFFFF).toShort())
        return out
    }

    fun decodeFrame(input: ByteArray, offset: Int = 0, length: Int = input.size - offset): DecodedProtocolFrame {
        if (length < HEADER_LEN + CRC_LEN) {
            throw ProtocolCodecException.IncompleteFrame()
        }
        if (input[offset] != MAGIC_0 || input[offset + 1] != MAGIC_1) {
            throw ProtocolCodecException.InvalidMagic()
        }
        val version = input[offset + 2]
        if (version != PROTOCOL_VERSION) {
            throw ProtocolCodecException.UnsupportedVersion(version.toInt() and 0xFF)
        }
        val rawMsgType = input[offset + 3]
        val messageType = ProtocolMessageType.fromByte(rawMsgType)
            ?: throw ProtocolCodecException.InvalidMessageType(rawMsgType.toInt() and 0xFF)

        val buf = ByteBuffer.wrap(input, offset, length).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(offset + 4)
        val requestId = buf.int.toLong() and 0xFFFFFFFFL
        val commandRaw = buf.short.toInt() and 0xFFFF
        val statusOrErrorRaw = buf.short.toInt() and 0xFFFF
        val payloadLen = buf.short.toInt() and 0xFFFF
        val flags = buf.short.toInt() and 0xFFFF

        if (payloadLen > MAX_PAYLOAD_BYTES) {
            throw ProtocolCodecException.PayloadTooLarge(payloadLen)
        }
        val expectedTotal = HEADER_LEN + payloadLen + CRC_LEN
        if (length < expectedTotal) {
            throw ProtocolCodecException.IncompleteFrame()
        }

        val crcOffset = offset + HEADER_LEN + payloadLen
        val expectedCrc = crc16CcittFalse(input, offset, HEADER_LEN + payloadLen)
        val actualCrc = ((input[crcOffset].toInt() and 0xFF)) or
            ((input[crcOffset + 1].toInt() and 0xFF) shl 8)
        if (expectedCrc != actualCrc) {
            throw ProtocolCodecException.CrcMismatch(expectedCrc, actualCrc)
        }

        val payload = input.copyOfRange(offset + HEADER_LEN, crcOffset)
        return DecodedProtocolFrame(
            header = ProtocolFrameHeader(
                version = version,
                messageType = messageType,
                requestId = requestId,
                commandRaw = commandRaw,
                statusOrErrorRaw = statusOrErrorRaw,
                payloadLen = payloadLen,
                flags = flags
            ),
            payload = payload
        )
    }
}

/**
 * Fixed-capacity streaming frame reassembler matching `mobiledabao-proto::FrameAccumulator`.
 */
class AndroidFrameAccumulator {
    private val buf = ByteArray(UsbProtocolCodec.ACCUMULATOR_CAPACITY)
    private var len = 0

    fun bufferedLength(): Int = len
    fun freeCapacity(): Int = buf.size - len

    fun clear() {
        len = 0
    }

    fun pushBytes(data: ByteArray, offset: Int = 0, count: Int = data.size - offset): Int {
        if (count <= 0) return 0
        val toCopy = minOf(count, freeCapacity())
        if (toCopy > 0) {
            System.arraycopy(data, offset, buf, len, toCopy)
            len += toCopy
        }
        return toCopy
    }

    private fun consume(count: Int) {
        val n = minOf(count, len)
        if (n <= 0) return
        if (n < len) {
            System.arraycopy(buf, n, buf, 0, len - n)
        }
        len -= n
    }

    /**
     * Extracts the next valid frame, returning `null` if more bytes are needed.
     * Throws [ProtocolCodecException] on malformed input after advancing past bad bytes
     * so subsequent calls resynchronize on the next valid magic sequence.
     */
    fun popFrame(): DecodedProtocolFrame? {
        if (len == 0) return null

        if (len == 1) {
            if (buf[0] == UsbProtocolCodec.MAGIC_0) return null
            consume(1)
            throw ProtocolCodecException.InvalidMagic()
        }

        if (buf[0] != UsbProtocolCodec.MAGIC_0 || buf[1] != UsbProtocolCodec.MAGIC_1) {
            var syncIdx = len
            var i = 1
            while (i < len) {
                if (buf[i] == UsbProtocolCodec.MAGIC_0) {
                    if (i + 1 == len || buf[i + 1] == UsbProtocolCodec.MAGIC_1) {
                        syncIdx = i
                        break
                    }
                }
                i++
            }
            consume(syncIdx)
            throw ProtocolCodecException.InvalidMagic()
        }

        if (len < UsbProtocolCodec.HEADER_LEN + UsbProtocolCodec.CRC_LEN) {
            return null
        }

        val version = buf[2]
        if (version != UsbProtocolCodec.PROTOCOL_VERSION) {
            consume(2)
            throw ProtocolCodecException.UnsupportedVersion(version.toInt() and 0xFF)
        }

        val rawType = buf[3]
        if (ProtocolMessageType.fromByte(rawType) == null) {
            consume(2)
            throw ProtocolCodecException.InvalidMessageType(rawType.toInt() and 0xFF)
        }

        val payloadLen = ((buf[12].toInt() and 0xFF)) or ((buf[13].toInt() and 0xFF) shl 8)
        if (payloadLen > UsbProtocolCodec.MAX_PAYLOAD_BYTES) {
            consume(2)
            throw ProtocolCodecException.PayloadTooLarge(payloadLen)
        }

        val totalLen = UsbProtocolCodec.HEADER_LEN + payloadLen + UsbProtocolCodec.CRC_LEN
        if (len < totalLen) {
            return null
        }

        return try {
            val decoded = UsbProtocolCodec.decodeFrame(buf, 0, totalLen)
            consume(totalLen)
            decoded
        } catch (ex: ProtocolCodecException) {
            consume(2)
            throw ex
        }
    }
}
