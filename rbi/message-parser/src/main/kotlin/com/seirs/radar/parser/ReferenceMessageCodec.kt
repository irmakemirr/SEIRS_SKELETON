package com.seirs.radar.parser

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Reads and writes reference simulator headers and treats the body as opaque bytes.
 *
 * Big-endian layout:
 * ```
 * 'R' 'D'              2-byte magic
 * version              u8 = 1
 * direction            u8 (0 = RECEIVED, 1 = SENT)
 * messageCode          i32
 * hasSubCode           u8 (0 or 1)
 * subCode              i32 (0 when absent)
 * radarId              u16 length followed by UTF-8
 * radarType            u16 length followed by UTF-8
 * messageName          u16 length followed by UTF-8
 * messageType          u16 length followed by UTF-8
 * body                 remaining bytes
 * ```
 */
class ReferenceMessageCodec {

    fun parse(raw: ByteArray): ReferenceMessageHeader {
        val buf = ByteBuffer.wrap(raw)
        try {
            if (buf.get() != MAGIC_0 || buf.get() != MAGIC_1) throw RadarMessageParseException("missing 'RD' magic")
            val version = buf.get().toInt()
            if (version != VERSION) throw RadarMessageParseException("unsupported version $version")
            val direction = when (val d = buf.get().toInt()) {
                0 -> ReferenceMessageHeader.Direction.RECEIVED
                1 -> ReferenceMessageHeader.Direction.SENT
                else -> throw RadarMessageParseException("invalid direction $d")
            }
            val messageCode = buf.int
            val hasSubCode = buf.get().toInt() != 0
            val subCode = buf.int
            return ReferenceMessageHeader(
                radarId = buf.string(),
                radarType = buf.string(),
                messageName = buf.string(),
                messageType = buf.string(),
                direction = direction,
                messageCode = messageCode,
                subCode = if (hasSubCode) subCode else null,
            )
        } catch (e: BufferUnderflowException) {
            throw RadarMessageParseException("message shorter than header", e)
        }
    }

    fun encode(header: ReferenceMessageHeader, body: ByteArray, maxMessageBytes: Int): ByteArray {
        val strings = listOf(header.radarId, header.radarType, header.messageName, header.messageType)
            .map { it.encodeToByteArray() }
        require(strings.all { it.size <= MAX_STRING_BYTES }) { "Reference header field exceeds the wire length limit" }
        val headerSize = FIXED_HEADER_BYTES + strings.sumOf { Short.SIZE_BYTES + it.size }
        require(body.size <= maxMessageBytes - headerSize) { "Encoded reference message exceeds $maxMessageBytes bytes" }

        val buffer = ByteBuffer.allocate(headerSize + body.size)
            .put(MAGIC_0)
            .put(MAGIC_1)
            .put(VERSION.toByte())
            .put(if (header.direction == ReferenceMessageHeader.Direction.SENT) 1 else 0)
            .putInt(header.messageCode)
            .put(if (header.subCode == null) 0 else 1)
            .putInt(header.subCode ?: 0)
        strings.forEach { buffer.putShort(it.size.toShort()).put(it) }
        return buffer.put(body).array()
    }

    private fun ByteBuffer.string(): String {
        val length = short.toInt() and 0xFFFF
        if (length > remaining()) throw RadarMessageParseException("string length $length exceeds message")
        val bytes = ByteArray(length).also { get(it) }
        return try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw RadarMessageParseException("invalid UTF-8 string", e)
        }
    }

    companion object {
        private const val MAGIC_0 = 'R'.code.toByte()
        private const val MAGIC_1 = 'D'.code.toByte()
        private const val VERSION = 1
        private const val FIXED_HEADER_BYTES = 13
        private const val MAX_STRING_BYTES = 65_535
    }
}

data class ReferenceMessageHeader(
    val messageName: String,
    val messageType: String,
    val radarType: String,
    val direction: Direction,
    val messageCode: Int,
    val subCode: Int?,
    val radarId: String,
) {
    enum class Direction { RECEIVED, SENT }
}

class RadarMessageParseException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
