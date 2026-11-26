package com.seirs.radar.application

import com.seirs.radar.data.Direction
import com.seirs.radar.data.RadarMessage
import com.seirs.radar.data.RadarRecordDocument
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

enum class Transport { TCP, UDP }

/** Mesajın nereden geldiği; parser kaynağa göre karar vermek isterse kullanabilir. */
data class IngestContext(val transport: Transport, val remoteAddress: String?)

/** Ham mesajdan çıkarılan, filtrelenebilir alanlar. */
data class RadarMessageHeader(
    val messageName: String,
    val messageType: String,
    val radarType: String,
    val direction: Direction,
    val messageCode: Int,
    val subCode: Int?,
    val radarId: String,
)

/**
 * Ham mesaj byte'larından filtre alanlarını çıkarır. Gerçek parser projeye bean olarak eklenir;
 * çözülemeyen mesajda [RadarMessageParseException] fırlatmalıdır.
 */
fun interface RadarMessageParser {
    fun parse(raw: ByteArray, context: IngestContext): RadarMessageHeader
}

class RadarMessageParseException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Dış kaynaktan (TCP/UDP) gelen mesajı kaydeder: alınan byte'lar olduğu gibi rawMessage'a yazılır,
 * filtre alanları parser'dan gelir. Parse edilemeyen mesaj kaybolmaz, UNPARSED olarak saklanır.
 */
@Service
class RadarMessageIngestor(
    private val parser: RadarMessageParser,
    private val recordService: RadarRecordService,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val clock = Clock.systemUTC()

    suspend fun ingest(raw: ByteArray, context: IngestContext): RadarRecordDocument {
        val receivedAt = clock.instant()
        val header = try {
            parser.parse(raw, context)
        } catch (e: RadarMessageParseException) {
            log.warn("Unparsed {} message ({} bytes) from {}: {}", context.transport, raw.size, context.remoteAddress, e.message)
            unparsed()
        }
        val message = with(header) {
            RadarMessage(raw, messageName, messageType, radarType, direction, messageCode, subCode, radarId)
        }
        return recordService.record(NewRadarRecord(message, receivedAt))
    }

    private fun unparsed() = RadarMessageHeader(
        messageName = UNPARSED,
        messageType = UNPARSED,
        radarType = UNKNOWN,
        direction = Direction.RECEIVED,
        messageCode = -1,
        subCode = null,
        radarId = UNKNOWN,
    )

    companion object {
        const val UNPARSED = "UNPARSED"
        const val UNKNOWN = "UNKNOWN"
    }
}
