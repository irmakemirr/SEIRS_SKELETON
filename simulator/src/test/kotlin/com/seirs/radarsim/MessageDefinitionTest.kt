package com.seirs.radarsim

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MessageDefinitionTest {

    private val header = HeaderFields("R-1", "SEARCH", "Plot", "PLOT", 100, null, Direction.RECEIVED)

    private fun definition(
        mode: EncodingMode = EncodingMode.FIELDS,
        payloadHex: String = "0a ff",
        periodMs: Long = 1000,
        header: HeaderFields? = this.header,
    ) = MessageDefinition("m", Protocol.TCP, periodMs, mode, header, payloadHex)

    @Test
    fun `raw mode sends bytes as-is`() {
        assertContentEquals(byteArrayOf(0x01, 0x02, -0x01), definition(EncodingMode.RAW, "01 02\nFF").encode())
    }

    @Test
    fun `fields mode writes RD header followed by body`() {
        val bytes = definition(header = header.copy(subCode = 3, direction = Direction.SENT)).encode()
        val expectedHeaderSize = 13 + (2 + 3) + (2 + 6) + (2 + 4) + (2 + 4)
        assertEquals(expectedHeaderSize + 2, bytes.size)
        assertEquals("RD", String(bytes, 0, 2))
        assertEquals(1, bytes[2].toInt())         // version
        assertEquals(1, bytes[3].toInt())         // SENT
        assertEquals(100, java.nio.ByteBuffer.wrap(bytes, 4, 4).int)
        assertEquals(1, bytes[8].toInt())         // hasSubCode
        assertEquals(3, java.nio.ByteBuffer.wrap(bytes, 9, 4).int)
        assertContentEquals(byteArrayOf(0x0A, -0x01), bytes.copyOfRange(bytes.size - 2, bytes.size))
    }

    @Test
    fun `invalid definitions are rejected`() {
        assertFailsWith<InvalidMessageException> { definition(payloadHex = "abc").encode() }
        assertFailsWith<InvalidMessageException> { definition(payloadHex = "zz").encode() }
        assertFailsWith<InvalidMessageException> { definition(EncodingMode.RAW, payloadHex = "").encode() }
        assertFailsWith<InvalidMessageException> { definition(periodMs = 5).encode() }
        assertFailsWith<InvalidMessageException> { definition(header = null).encode() }
        assertFailsWith<InvalidMessageException> { definition(header = header.copy(radarId = " ")).encode() }
        assertFailsWith<InvalidMessageException> {
            definition(EncodingMode.RAW, payloadHex = "00".repeat(MessageDefinition.MAX_MESSAGE_BYTES + 1)).encode()
        }
    }
}
