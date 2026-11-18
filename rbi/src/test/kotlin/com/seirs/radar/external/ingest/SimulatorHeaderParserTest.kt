package com.seirs.radar.external.ingest

import com.seirs.radar.application.IngestContext
import com.seirs.radar.application.RadarMessageHeader
import com.seirs.radar.application.RadarMessageParseException
import com.seirs.radar.application.Transport
import com.seirs.radar.data.Direction
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Geçici "RD" başlık formatında mesaj üretir (yerel simülatörün ürettiği formatla aynı). */
fun rdMessage(
    radarId: String = "R-1",
    radarType: String = "SEARCH",
    messageName: String = "Plot",
    messageType: String = "PLOT",
    messageCode: Int = 100,
    subCode: Int? = null,
    direction: Direction = Direction.RECEIVED,
    body: ByteArray = byteArrayOf(0x0A, 0x0B),
): ByteArray {
    val strings = listOf(radarId, radarType, messageName, messageType).map { it.toByteArray() }
    val buf = ByteBuffer.allocate(13 + strings.sumOf { 2 + it.size } + body.size)
        .put('R'.code.toByte()).put('D'.code.toByte()).put(1)
        .put(if (direction == Direction.SENT) 1 else 0)
        .putInt(messageCode)
        .put(if (subCode != null) 1 else 0)
        .putInt(subCode ?: 0)
    strings.forEach { buf.putShort(it.size.toShort()).put(it) }
    return buf.put(body).array()
}

class SimulatorHeaderParserTest {

    private val parser = SimulatorHeaderParser()
    private val ctx = IngestContext(Transport.UDP, "127.0.0.1:1234")

    @Test
    fun `parses header fields`() {
        val header = parser.parse(rdMessage(radarId = "R-9", messageCode = 7, subCode = 3, direction = Direction.SENT), ctx)
        assertEquals(RadarMessageHeader("Plot", "PLOT", "SEARCH", Direction.SENT, 7, 3, "R-9"), header)
    }

    @Test
    fun `missing subCode is null`() {
        assertEquals(null, parser.parse(rdMessage(subCode = null), ctx).subCode)
    }

    @Test
    fun `rejects foreign or truncated messages`() {
        assertFailsWith<RadarMessageParseException> { parser.parse(byteArrayOf(0x01, 0x02, 0x03), ctx) }
        assertFailsWith<RadarMessageParseException> { parser.parse(rdMessage().copyOf(15), ctx) }
        assertFailsWith<RadarMessageParseException> { parser.parse(byteArrayOf(), ctx) }
    }
}
