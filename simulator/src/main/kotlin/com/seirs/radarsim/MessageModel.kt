package com.seirs.radarsim

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

enum class Protocol { TCP, UDP }

/** FIELDS: başlık alanları + gövde hex (geçici "RD" başlık formatı). RAW: tüm mesaj hex olarak, olduğu gibi gönderilir. */
enum class EncodingMode { FIELDS, RAW }

enum class Direction { RECEIVED, SENT }

data class HeaderFields(
    val radarId: String,
    val radarType: String,
    val messageName: String,
    val messageType: String,
    val messageCode: Int,
    val subCode: Int?,
    val direction: Direction,
)

/** Kullanıcının tanımladığı mesaj. */
data class MessageDefinition(
    val name: String,
    val protocol: Protocol,
    val periodMs: Long,
    val mode: EncodingMode,
    val header: HeaderFields?,
    /** FIELDS modunda gövde, RAW modunda tüm mesaj. Boşluklar yok sayılır. */
    val payloadHex: String = "",
) {
    /** Doğrular ve gönderilecek byte'ları üretir. */
    fun encode(): ByteArray {
        fun check(ok: Boolean, msg: String) { if (!ok) throw InvalidMessageException(msg) }
        check(name.isNotBlank() && name.length <= 64, "name must be 1..64 characters")
        check(periodMs in MIN_PERIOD_MS..MAX_PERIOD_MS, "periodMs must be between $MIN_PERIOD_MS and $MAX_PERIOD_MS")
        val payload = Hex.decode(payloadHex)
        val bytes = when (mode) {
            EncodingMode.RAW -> {
                check(payload.isNotEmpty(), "raw message must not be empty")
                payload
            }
            EncodingMode.FIELDS -> {
                val h = header ?: throw InvalidMessageException("header fields are required in FIELDS mode")
                listOf("radarId" to h.radarId, "radarType" to h.radarType, "messageName" to h.messageName, "messageType" to h.messageType)
                    .forEach { (field, value) -> check(value.isNotBlank() && value.length <= 64, "$field must be 1..64 characters") }
                HeaderEncoder.encode(h, payload)
            }
        }
        check(bytes.size <= MAX_MESSAGE_BYTES, "message is ${bytes.size} bytes, max $MAX_MESSAGE_BYTES")
        return bytes
    }

    companion object {
        const val MIN_PERIOD_MS = 10L
        const val MAX_PERIOD_MS = 3_600_000L
        /** UDP datagram sınırı; ana uygulamanın radar.ingest.max-message-bytes değeriyle aynı. */
        const val MAX_MESSAGE_BYTES = 65_507
    }
}

class InvalidMessageException(message: String) : RuntimeException(message)

/**
 * Reference message format used by RBI's ReferenceMessageCodec (big-endian).
 * 'R''D' | version u8=1 | direction u8 (0 RECEIVED, 1 SENT) | messageCode i32 | hasSubCode u8 | subCode i32 |
 * radarId, radarType, messageName, messageType (her biri u16 uzunluk + UTF-8) | gövde
 */
object HeaderEncoder {
    fun encode(h: HeaderFields, body: ByteArray): ByteArray {
        val strings = listOf(h.radarId, h.radarType, h.messageName, h.messageType).map { it.toByteArray(StandardCharsets.UTF_8) }
        val size = 2 + 1 + 1 + 4 + 1 + 4 + strings.sumOf { 2 + it.size } + body.size
        val buf = ByteBuffer.allocate(size)
            .put('R'.code.toByte()).put('D'.code.toByte())
            .put(1)
            .put(if (h.direction == Direction.SENT) 1 else 0)
            .putInt(h.messageCode)
            .put(if (h.subCode != null) 1 else 0)
            .putInt(h.subCode ?: 0)
        strings.forEach { buf.putShort(it.size.toShort()).put(it) }
        return buf.put(body).array()
    }
}

object Hex {
    fun decode(hex: String): ByteArray {
        val clean = hex.filterNot { it.isWhitespace() }.removePrefix("0x")
        if (clean.length % 2 != 0) throw InvalidMessageException("hex must have an even number of digits")
        if (!clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) throw InvalidMessageException("hex contains invalid characters")
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    fun encode(bytes: ByteArray, limit: Int = bytes.size): String =
        bytes.take(limit).joinToString(" ") { "%02X".format(it) } + if (bytes.size > limit) " …" else ""
}
