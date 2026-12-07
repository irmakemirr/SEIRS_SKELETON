package com.seirs.radar.records.ingest

import com.seirs.radar.parser.RadarMessageParseException
import com.seirs.radar.parser.SimulatorMessageCodec
import com.seirs.radar.parser.SimulatorMessageHeader
import com.seirs.radar.records.application.Direction
import com.seirs.radar.records.application.NewRadarRecord
import com.seirs.radar.records.application.RadarMessage
import com.seirs.radar.records.application.RadarRecordService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

enum class Transport { TCP, UDP }

data class IngestContext(val transport: Transport, val remoteAddress: String?)

/** Converts a received payload into the record service's input. */
@Service
class RadarMessageIngestor(private val recordService: RadarRecordService) {
    private val codec = SimulatorMessageCodec()
    private val log = LoggerFactory.getLogger(javaClass)
    private val clock = Clock.systemUTC()

    suspend fun ingest(raw: ByteArray, context: IngestContext) {
        val receivedAt = clock.instant()
        val message = try {
            val header = codec.parse(raw)
            RadarMessage(
                rawMessage = raw,
                messageName = header.messageName,
                messageType = header.messageType,
                radarType = header.radarType,
                direction = when (header.direction) {
                    SimulatorMessageHeader.Direction.RECEIVED -> Direction.RECEIVED
                    SimulatorMessageHeader.Direction.SENT -> Direction.SENT
                },
                messageCode = header.messageCode,
                subCode = header.subCode,
                radarId = header.radarId,
            )
        } catch (e: RadarMessageParseException) {
            log.warn("Unparsed {} message ({} bytes) from {}: {}", context.transport, raw.size, context.remoteAddress, e.message)
            unparsed(raw)
        }
        recordService.record(NewRadarRecord(message, receivedAt))
    }

    private fun unparsed(raw: ByteArray) = RadarMessage(
        rawMessage = raw,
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
