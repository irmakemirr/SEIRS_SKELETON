package com.seirs.messagecodec

import org.junit.jupiter.api.Test
import java.util.HexFormat
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReferenceMessageCodecTest {
    private val codec = ReferenceMessageCodec()
    private val hex = HexFormat.of()
    private val fields = "0003522d39" + "0006534541524348" + "0004506c6f74" + "0004504c4f54" + "0a0b"
    private val frame = hex.parseHex("52440101000000070100000003" + fields)

    @Test
    fun `parses header fields`() {
        assertEquals(
            ReferenceMessageHeader("Plot", "PLOT", "SEARCH", ReferenceMessageHeader.Direction.SENT, 7, 3, "R-9"),
            codec.parse(frame),
        )
    }

    @Test
    fun `missing subCode is null`() {
        val withoutSubCode = hex.parseHex("52440100000000070000000000" + fields)
        assertEquals(null, codec.parse(withoutSubCode).subCode)
    }

    @Test
    fun `rejects foreign or truncated messages`() {
        assertFailsWith<RadarMessageParseException> { codec.parse(byteArrayOf(0x01, 0x02, 0x03)) }
        assertFailsWith<RadarMessageParseException> { codec.parse(frame.copyOf(15)) }
        assertFailsWith<RadarMessageParseException> { codec.parse(byteArrayOf()) }
    }
}
