package com.seirs.radarsim

import io.netty.buffer.ByteBufUtil
import io.netty.channel.socket.DatagramPacket
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import reactor.netty.DisposableChannel
import reactor.netty.udp.UdpServer
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SimulatorIT {

    @LocalServerPort var port: Int = 0
    @Autowired lateinit var messages: MessageService
    @Autowired lateinit var target: TargetHolder

    private val client by lazy { WebTestClient.bindToServer().baseUrl("http://localhost:$port").build() }
    private val udpReceived = LinkedBlockingQueue<ByteArray>()
    private lateinit var udpServer: DisposableChannel

    @BeforeEach
    fun startUdpReceiver() {
        messages.list().forEach { messages.delete(it.id) }
        udpServer = UdpServer.create().host("127.0.0.1").port(0)
            .handle { inbound, _ ->
                inbound.receiveObject().ofType(DatagramPacket::class.java)
                    .doOnNext { udpReceived.add(ByteBufUtil.getBytes(it.content())) }.then()
            }
            .bindNow()
        target.set(Target("127.0.0.1", udpServer.port()))
    }

    @AfterEach
    fun cleanup() {
        messages.list().forEach { messages.delete(it.id) }
        udpServer.disposeNow()
    }

    private fun DisposableChannel.port() = (address() as InetSocketAddress).port

    private fun create(body: String): MessageView = client.post().uri("/api/messages")
        .contentType(MediaType.APPLICATION_JSON).bodyValue(body)
        .exchange().expectStatus().isCreated
        .expectBody(MessageView::class.java).returnResult().responseBody!!

    @Test
    fun `the browser always fetches the current page and listener scripts`() {
        listOf("/", "/message-schedules.js", "/simulator.js", "/tcp-listener.js").forEach { path ->
            client.get().uri(path).exchange()
                .expectStatus().isOk
                .expectHeader().valueEquals("Cache-Control", "no-store")
        }
    }

    @Test
    fun `TCP listener sends to the connected client and receives its reply`() {
        val listenPort = ServerSocket(0).use { it.localPort }
        val start = TcpListenerRequest(true, listenPort, ip = "127.0.0.1")
        setListener(start)
        try {
            Socket("127.0.0.1", listenPort).use { socket ->
                assertEquals("127.0.0.1", listenerStatus().ip)
                client.put().uri("/api/tcp-listener").bodyValue(start.copy(ip = "simulator")).exchange()
                    .expectStatus().isBadRequest
                    .expectBody().jsonPath("$.detail").isEqualTo("TCP listen IP must be an IPv4 or IPv6 address")
                assertEquals("127.0.0.1", listenerStatus().ip)
                socket.soTimeout = 3000
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (!listenerStatus().connected && System.nanoTime() < deadline) Thread.sleep(10)
                val message = create("""{"name":"test","protocol":"TCP","periodMs":1000,"mode":"RAW","payloadHex":"01 02"}""")
                client.post().uri("/api/messages/${message.id}/send").exchange().expectStatus().isOk
                val input = DataInputStream(socket.getInputStream())
                val payload = ByteArray(input.readInt()).also(input::readFully)
                assertContentEquals(byteArrayOf(1, 2), payload)

                DataOutputStream(socket.getOutputStream()).apply {
                    writeInt(payload.size)
                    write(payload)
                    flush()
                }
                val replyDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                var reply = listenerStatus().lastReplyHex
                while (reply == null && System.nanoTime() < replyDeadline) {
                    Thread.sleep(10)
                    reply = listenerStatus().lastReplyHex
                }
                assertEquals("01 02", reply)
                setListener(start.copy(listening = false))
                assertEquals(-1, input.read())
            }
        } finally {
            setListener(start.copy(listening = false))
        }
    }

    private fun setListener(request: TcpListenerRequest) {
        client.put().uri("/api/tcp-listener").bodyValue(request).exchange().expectStatus().isOk
    }

    @Test
    fun `UDP target accepts an IP and rejects hostnames`() {
        client.put().uri("/api/target").bodyValue(Target("simulator", udpServer.port())).exchange()
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.detail").isEqualTo("UDP target IP must be an IPv4 or IPv6 address")
        client.get().uri("/api/target").exchange().expectStatus().isOk
            .expectBody().jsonPath("$.ip").isEqualTo("127.0.0.1")
    }

    @Test
    fun `an occupied port returns a conflict and a later retry can accept clients`() {
        val request = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { occupied ->
            val start = TcpListenerRequest(true, occupied.localPort)
            client.put().uri("/api/tcp-listener").bodyValue(start).exchange().expectStatus().isEqualTo(409)
            assertEquals(false, listenerStatus().listening)
            start
        }

        try {
            setListener(request)
            repeat(2) {
                Socket("127.0.0.1", request.port).use {
                    awaitListenerConnection(true)
                }
                awaitListenerConnection(false)
                assertEquals(true, listenerStatus().listening)
            }
        } finally {
            setListener(request.copy(listening = false))
        }
    }

    private fun awaitListenerConnection(connected: Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (listenerStatus().connected != connected) {
            check(System.nanoTime() < deadline) { "Listener did not report connected=$connected" }
            Thread.sleep(10)
        }
    }

    private fun listenerStatus(): TcpListenerStatus =
        client.get().uri("/api/tcp-listener").exchange().expectStatus().isOk
            .expectBody(TcpListenerStatus::class.java).returnResult().responseBody!!

    private fun withTcpClient(action: (DataInputStream, TcpListenerRequest) -> Unit) {
        val request = TcpListenerRequest(true, ServerSocket(0).use { it.localPort })
        setListener(request)
        try {
            Socket("127.0.0.1", request.port).use { socket ->
                socket.soTimeout = 3000
                awaitListenerConnection(true)
                action(DataInputStream(socket.getInputStream()), request)
            }
        } finally {
            setListener(request.copy(listening = false))
        }
    }

    private fun DataInputStream.readFrame(): ByteArray = ByteArray(readInt()).also(::readFully)

    @Test
    fun `each send request publishes one message and stopping TCP leaves UDP available`() {
        val tcp = create("""{"name":"tcp","protocol":"TCP","periodMs":50,"mode":"RAW","payloadHex":"01 02 03"}""")
        val udp = create(
            """{"name":"udp","protocol":"UDP","periodMs":50,"mode":"FIELDS","payloadHex":"FF",
               "radarId":"R-1","radarType":"SEARCH","messageName":"Plot","messageType":"PLOT","messageCode":100}""",
        )
        withTcpClient { input, request ->
            repeat(3) {
                client.post().uri("/api/messages/${tcp.id}/send").exchange().expectStatus().isOk
                assertContentEquals(byteArrayOf(1, 2, 3), input.readFrame())
            }
            setListener(request.copy(listening = false))
            input.readAllBytes()

            client.post().uri("/api/messages/${tcp.id}/send").exchange()
                .expectStatus().isEqualTo(502)
                .expectBody().jsonPath("$.detail").isEqualTo("Send failed: TCP listener is stopped")
            assertEquals(3L, messages.get(tcp.id).sentCount)

            client.post().uri("/api/messages/${udp.id}/send").exchange().expectStatus().isOk
            val datagram = assertNotNull(udpReceived.poll(5, TimeUnit.SECONDS))
            assertEquals("RD", String(datagram, 0, 2))
            assertEquals(-1, datagram.last().toInt())
        }
    }

    @Test
    fun `send once, edit and validation`() {
        val m = create("""{"name":"once","protocol":"TCP","periodMs":1000,"mode":"RAW","payloadHex":"AA"}""")
        withTcpClient { input, _ ->
            client.post().uri("/api/messages/${m.id}/send").exchange().expectStatus().isOk
            assertContentEquals(byteArrayOf(-0x56), input.readFrame())

            client.put().uri("/api/messages/${m.id}").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""{"name":"once","protocol":"TCP","periodMs":1000,"mode":"RAW","payloadHex":"BB CC"}""")
                .exchange().expectStatus().isOk
            client.post().uri("/api/messages/${m.id}/send").exchange().expectStatus().isOk
            assertContentEquals(byteArrayOf(-0x45, -0x34), input.readFrame())
        }

        client.post().uri("/api/messages").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"name":"bad","protocol":"UDP","periodMs":1000,"mode":"RAW","payloadHex":"XYZ"}""")
            .exchange().expectStatus().isBadRequest
        client.post().uri("/api/messages/nope/send").exchange().expectStatus().isNotFound
    }

    @Test
    fun `a stopped listener rejects TCP sends`() {
        val m = create("""{"name":"x","protocol":"TCP","periodMs":1000,"mode":"RAW","payloadHex":"01"}""")
        client.post().uri("/api/messages/${m.id}/send").exchange()
            .expectStatus().isEqualTo(502)
            .expectBody().jsonPath("$.detail").isEqualTo("Send failed: TCP listener is stopped")
        assertEquals(0L, messages.get(m.id).sentCount)
        assertEquals(1L, messages.get(m.id).errorCount)
    }

    @Test
    fun `listening without an RBI connection reports a TCP send failure`() {
        val listen = TcpListenerRequest(true, ServerSocket(0).use { it.localPort })
        setListener(listen)
        try {
            val tcp = create("""{"name":"tcp","protocol":"TCP","periodMs":1000,"mode":"RAW","payloadHex":"01"}""")
            client.post().uri("/api/messages/${tcp.id}/send").exchange().expectStatus().isEqualTo(502)
                .expectBody().jsonPath("$.detail").isEqualTo("Send failed: RBI is not connected to the TCP listener")
            assertEquals(0L, messages.get(tcp.id).sentCount)
        } finally {
            setListener(listen.copy(listening = false))
        }
    }
}
