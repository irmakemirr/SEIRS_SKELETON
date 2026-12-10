package com.seirs.radar.connections.local.application

import com.seirs.common.ssm.ReferenceMessageCodec
import com.seirs.common.ssm.SsmMessageCatalog
import com.seirs.common.ssm.compileSsmHandshake
import com.seirs.radar.connections.local.http.LocalConnectionController
import com.seirs.radar.connections.local.http.MryConnectionStatusController
import com.seirs.radar.connections.persistence.ConnectionDocument
import com.seirs.radar.parser.rdMessage
import com.seirs.radar.records.application.Direction
import com.seirs.radar.records.ingest.IngestContext
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import com.seirs.radar.records.ingest.Transport
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import reactor.test.StepVerifier
import tools.jackson.databind.json.JsonMapper
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.time.Duration
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MryConnectionTest {
    private val referenceId = "mry"
    @Test
    fun `a new socket repeats the handshake and a completed socket stops replying`() {
        server().use { server ->
            val client = client(Flux.just(listOf(endpoint(server))))
            val statusApi = WebTestClient.bindToController(MryConnectionStatusController(client)).build()
            client.start()
            try {
                server.accept().use { socket ->
                    awaitStatus(client, LocalConnectionStatus.HANDSHAKE_PENDING)
                    socket.soTimeout = 3000
                    send(socket, code = 101, label = "different-display-type")
                    assertContentEquals(rdMessage(messageCode = 101, messageType = "different-display-type"), read(socket))
                    send(socket, code = 100, label = "SIM_READY")
                    send(socket, code = 102)
                    assertContentEquals(
                        rdMessage(
                            messageName = "Simulator Identify Acknowledgement",
                            messageType = "SIM_IDENTIFY_ACK",
                            messageCode = 201,
                            direction = Direction.SENT,
                            body = byteArrayOf(),
                        ),
                        read(socket),
                    )
                    send(socket, code = 103)
                    awaitStatus(client, LocalConnectionStatus.CONNECTED)
                    statusApi.get().uri("/api/v1/mry-connection").exchange()
                        .expectStatus().isOk
                        .expectBody().jsonPath("$.status").isEqualTo("HANDSHAKE")

                    send(socket, code = 101)
                    socket.soTimeout = 200
                    assertFailsWith<SocketTimeoutException> { read(socket) }
                }
                awaitStatus(client, LocalConnectionStatus.NOT_CONNECTED)
                server.accept().use { socket ->
                    awaitStatus(client, LocalConnectionStatus.HANDSHAKE_PENDING)
                    socket.soTimeout = 3000
                    send(socket, code = 104)
                    send(socket, code = 105)
                    assertContentEquals(
                        rdMessage(
                            messageName = "Simulator Status Acknowledgement",
                            messageType = "SIM_STATUS_ACK",
                            messageCode = 202,
                            direction = Direction.SENT,
                            body = byteArrayOf(),
                        ),
                        read(socket),
                    )
                    awaitStatus(client, LocalConnectionStatus.CONNECTED)
                }
            } finally {
                client.stop()
            }
        }
    }

    @Test
    fun `changing the endpoint closes the active socket and starts a fresh handshake`() {
        server().use { original ->
            server().use { replacement ->
                val snapshots = Sinks.many().replay().latest<List<ConnectionDocument>>()
                snapshots.tryEmitNext(listOf(endpoint(original)))
                val client = client(snapshots.asFlux())
                client.start()
                try {
                    original.accept().use { firstSocket ->
                        firstSocket.soTimeout = 3000
                        send(firstSocket, code = 104)
                        send(firstSocket, code = 106)
                        awaitStatus(client, LocalConnectionStatus.CONNECTED)

                        snapshots.tryEmitNext(listOf(endpoint(replacement)))
                        replacement.accept().use { secondSocket ->
                            awaitStatus(client, LocalConnectionStatus.HANDSHAKE_PENDING)
                            assertEquals(-1, firstSocket.getInputStream().read())
                            send(secondSocket, code = 104)
                            send(secondSocket, code = 106)
                            awaitStatus(client, LocalConnectionStatus.CONNECTED)
                        }
                    }
                } finally {
                    client.stop()
                }
            }
        }
    }

    @Test
    fun `local connection events replay current statuses and then send only changed IDs`() {
        server().use { mryServer ->
            server().use { otherServer ->
                val mry = endpoint(mryServer).copy(type = "Radar 3")
                val second = ConnectionDocument("local-2", "Another unit", "127.0.0.1", otherServer.localPort, "RKB", "reference")
                val ingestor = mock(RadarMessageIngestor::class.java)
                val client = client(Flux.just(listOf(mry, second)), ingestor)
                val api = WebTestClient.bindToController(LocalConnectionController(client)).build()
                client.start()
                try {
                    mryServer.accept().use { socket ->
                        otherServer.accept().use { otherSocket ->
                            val waiting = client.events().filter { snapshot ->
                                snapshot.size == 2 && snapshot.all { it.status == LocalConnectionStatus.HANDSHAKE_PENDING }
                            }.blockFirst(Duration.ofSeconds(4))
                            checkNotNull(waiting)
                            send(otherSocket, 104)
                            send(otherSocket, 106)
                            runBlocking {
                                verify(ingestor, timeout(3000)).ingest(
                                    rdMessage(messageCode = 106), IngestContext(Transport.TCP, "127.0.0.1:${otherServer.localPort}"),
                                )
                            }
                            val events = api.get().uri("/api/v1/local-connections/events").accept(MediaType.TEXT_EVENT_STREAM)
                                .exchange().expectStatus().isOk
                                .expectHeader().valueEquals("X-Accel-Buffering", "no")
                                .returnResult(String::class.java).responseBody
                            val mapper = JsonMapper.builder().build()
                            fun expectStatus(event: String, id: String, status: String) {
                                val data = mapper.readTree(event)
                                assertEquals(2, data.size())
                                assertEquals(id, data["id"].asString())
                                assertEquals(status, data["status"].asString())
                            }

                            StepVerifier.create(events)
                                .assertNext { expectStatus(it, referenceId, "HANDSHAKE_PENDING") }
                                .assertNext { expectStatus(it, second.id, "HANDSHAKE_PENDING") }
                                .then {
                                    send(socket, 104)
                                    send(socket, 106)
                                }
                                .assertNext { expectStatus(it, referenceId, "CONNECTED") }
                                .then(socket::close)
                                .assertNext { expectStatus(it, referenceId, "NOT_CONNECTED") }
                                .thenCancel()
                                .verify(Duration.ofSeconds(5))
                        }
                    }
                } finally {
                    client.stop()
                }
            }
        }
    }

    private fun client(
        definitions: Flux<List<ConnectionDocument>>,
        ingestor: RadarMessageIngestor = mock(RadarMessageIngestor::class.java),
    ): LocalConnections {
        val resources = YamlPropertySourceLoader().load("mry-test", ClassPathResource("application.yml"))
        val environment = StandardEnvironment()
        resources.forEach(environment.propertySources::addFirst)
        val settings = Binder.get(environment)
            .bind("radar.mry", Bindable.of(MryConnectionProperties::class.java))
            .get()
        val codec = ReferenceMessageCodec()
        val maxBytes = IngestProperties().maxMessageBytes
        val mapper = JsonMapper.builder().findAndAddModules().build()
        val catalog = SsmMessageCatalog(ClassPathResource("SSM.json"), mapper, codec, maxBytes)
        val tcp = LocalTcpConnection(settings, maxBytes, ingestor, codec, catalog)
        val rules = compileSsmHandshake(settings.handshake, catalog)
        return LocalConnections(definitions, tcp) { definition -> rules.takeIf { definition.id == referenceId } }
    }

    private fun server() = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5000 }

    private fun endpoint(server: ServerSocket) =
        ConnectionDocument(referenceId, "MRY", "127.0.0.1", server.localPort, MRY_TYPE)

    private fun send(socket: Socket, code: Int, label: String = "PLOT") {
        val payload = rdMessage(messageCode = code, messageType = label)
        DataOutputStream(socket.getOutputStream()).apply {
            writeInt(payload.size)
            write(payload)
            flush()
        }
    }

    private fun read(socket: Socket): ByteArray {
        val input = DataInputStream(socket.getInputStream())
        return ByteArray(input.readInt()).also(input::readFully)
    }

    private fun awaitStatus(client: LocalConnections, status: LocalConnectionStatus): Unit = runBlocking {
        withTimeout(4000) {
            while (client.referenceMryStatus() != status) delay(10)
        }
    }
}
