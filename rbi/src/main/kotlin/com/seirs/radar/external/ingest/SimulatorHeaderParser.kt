package com.seirs.radar.external.ingest

import com.seirs.radar.application.IngestContext
import com.seirs.radar.application.RadarMessageHeader
import com.seirs.radar.application.RadarMessageParseException
import com.seirs.radar.application.RadarMessageParser
import com.seirs.radar.data.Direction
import org.springframework.stereotype.Component
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * GEÇİCİ parser: simülatörün "alanlar + gövde" modunda ürettiği başlığı okur.
 * Gerçek parser eklendiğinde bu sınıf silinir (ya da gerçek parser @Primary işaretlenir).
 *
 * Format (big-endian), gövde başlıktan sonra gelir ve parser tarafından yorumlanmaz:
 * ```
 * 'R' 'D'              2 byte  magic
 * version              u8      = 1
 * direction            u8      0 = RECEIVED, 1 = SENT
 * messageCode          i32
 * hasSubCode           u8      0/1
 * subCode              i32     (hasSubCode = 0 ise 0)
 * radarId              u16 uzunluk + UTF-8
 * radarType            u16 uzunluk + UTF-8
 * messageName          u16 uzunluk + UTF-8
 * messageType          u16 uzunluk + UTF-8
 * body                 kalan byte'lar
 * ```
 */
@Component
class SimulatorHeaderParser : RadarMessageParser {

    override fun parse(raw: ByteArray, context: IngestContext): RadarMessageHeader {
        val buf = ByteBuffer.wrap(raw)
        try {
            if (buf.get() != MAGIC_0 || buf.get() != MAGIC_1) throw RadarMessageParseException("missing 'RD' magic")
            val version = buf.get().toInt()
            if (version != VERSION) throw RadarMessageParseException("unsupported version $version")
            val direction = when (val d = buf.get().toInt()) {
                0 -> Direction.RECEIVED
                1 -> Direction.SENT
                else -> throw RadarMessageParseException("invalid direction $d")
            }
            val messageCode = buf.int
            val hasSubCode = buf.get().toInt() != 0
            val subCode = buf.int
            return RadarMessageHeader(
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
    }
}
