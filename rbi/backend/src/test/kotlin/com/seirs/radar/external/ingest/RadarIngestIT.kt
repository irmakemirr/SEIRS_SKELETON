package com.seirs.radar.external.ingest

import com.seirs.radar.TestSupportConfig
import com.seirs.radar.records.application.AnchorPageRequest
import com.seirs.radar.records.application.RadarRecordService
import com.seirs.radar.records.application.Direction
import com.seirs.radar.records.ingest.RadarMessageIngestor
import com.seirs.radar.records.ingest.TcpRadarListener
import com.seirs.radar.records.ingest.UdpRadarListener
import com.seirs.radar.records.persistence.RADAR_RECORDS_COLLECTION
import com.seirs.radar.records.persistence.RadarRecordCriteria
import com.seirs.radar.records.persistence.RadarRecordDocument
import kotlinx.coroutines.delay
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bson.types.ObjectId
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@Import(TestSupportConfig::class)
class RadarIngestIT {

    @Autowired lateinit var tcpListener: TcpRadarListener
    @Autowired lateinit var udpListener: UdpRadarListener
    @Autowired lateinit var records: RadarRecordService
    @Autowired lateinit var template: ReactiveMongoTemplate

    @BeforeEach
    fun clean(): Unit = runBlocking {
        template.remove(Query(), RADAR_RECORDS_COLLECTION).awaitSingle()
    }

    private suspend fun all() = records.search(RadarRecordCriteria(), AnchorPageRequest(null, 200)).items

    private suspend fun awaitCount(n: Int) = withTimeout(10_000) {
        while (all().size < n) delay(50)
        all()
    }

    private suspend fun raw(id: ObjectId): ByteArray =
        template.findById(id, RadarRecordDocument::class.java).awaitSingle().message.rawMessage

    private fun frame(vararg messages: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(messages.sumOf { 4 + it.size })
        messages.forEach { buf.putInt(it.size).put(it) }
        return buf.array()
    }

    @Test
    fun `TCP frames are split by length prefix and stored with raw bytes and parsed fields`(): Unit = runBlocking {
        val first = rdMessage(radarId = "T-1", messageCode = 1, body = ByteArray(300) { it.toByte() })
        val second = rdMessage(radarId = "T-2", messageCode = 2, direction = Direction.SENT)
        val bytes = frame(first, second)

        Socket(InetAddress.getLoopbackAddress(), tcpListener.boundPort).use { socket ->
            // Çerçeveyi iki parçada gönder: ilk mesajın ortasından böl
            socket.getOutputStream().apply {
                write(bytes, 0, 100); flush()
                delay(100)
                write(bytes, 100, bytes.size - 100); flush()
            }
            val records = awaitCount(2)
            val byRadar = records.associateBy { it.message.radarId }
            assertEquals(1, byRadar.getValue("T-1").message.messageCode)
            assertEquals(Direction.SENT, byRadar.getValue("T-2").message.direction)
            assertContentEquals(first, raw(byRadar.getValue("T-1").id))
            assertContentEquals(second, raw(byRadar.getValue("T-2").id))
        }
    }

    @Test
    fun `UDP datagram is one message, unparseable bytes are kept as UNPARSED`(): Unit = runBlocking {
        val good = rdMessage(radarId = "U-1", body = ByteArray(5000) { 7 }) // Netty varsayılan 2048 sınırından büyük
        val garbage = byteArrayOf(0x01, 0x02, 0x03)
        DatagramSocket().use { socket ->
            val address = InetAddress.getLoopbackAddress()
            socket.send(DatagramPacket(good, good.size, address, udpListener.boundPort))
            socket.send(DatagramPacket(garbage, garbage.size, address, udpListener.boundPort))
        }

        val records = awaitCount(2)
        val parsed = records.single { it.message.radarId == "U-1" }
        assertContentEquals(good, raw(parsed.id))

        val unparsed = records.single { it.message.messageType == RadarMessageIngestor.UNPARSED }
        assertEquals(RadarMessageIngestor.UNKNOWN, unparsed.message.radarId)
        assertContentEquals(garbage, raw(unparsed.id))
        assertTrue(records.all { it.message.direction == Direction.RECEIVED })
    }
}
