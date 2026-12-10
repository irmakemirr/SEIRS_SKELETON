package com.seirs.radar.connections.local.application

import com.seirs.messagecodec.ReferenceMessageCatalog
import com.seirs.messagecodec.ReferenceMessageCodec
import com.seirs.radar.connections.HandshakeSequenceProperties
import com.seirs.radar.connections.local.http.LocalConnectionController
import com.seirs.radar.connections.local.http.MryConnectionStatusController
import com.seirs.radar.connections.persistence.ConnectionDocument
import com.seirs.radar.parser.rdMessage
import com.seirs.radar.records.application.Direction
import com.seirs.radar.records.ingest.IngestContext
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import com.seirs.radar.records.ingest.Transport
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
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
    fun `a named subtype uses its profile and an unconfigured subtype starts a socket without rules`() {
        val yaml = ByteArrayResource(
            """
            handshake_sequence:
              local:
                "[Radar 3]":
                  "[Variant.A]":
                    rules:
                      - kind: sequence
                        within: 5s
                        expect:
                          - ssm-message-id: mry.hello
                            echo: true
                  default:
                    rules:
                      - kind: sequence
                        within: 5s
                        expect:
                          - ssm-message-id: mry.open
                            echo: true
            """.trimIndent().toByteArray(),
        )
        server().use { server ->
            val configured = endpoint(server).copy(type = "Radar 3", subType = "Variant.A")
            val definitions = Sinks.many().replay().latestOrDefault(listOf(configured))
            val client = client(definitions.asFlux(), profileConfig = yaml)
            client.start()
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 3000
                    send(socket, 104)
                    assertContentEquals(rdMessage(messageCode = 104), read(socket))
                    awaitStatus(client, LocalConnectionStatus.CONNECTED)

                    definitions.tryEmitNext(listOf(configured.copy(subType = "Unknown")))
                    server.accept().use { replacement ->
                        awaitStatus(client, LocalConnectionStatus.HANDSHAKE_PENDING)
                        assertEquals(-1, socket.getInputStream().read())
                        send(replacement, 104)
                        send(replacement, 101)
                        replacement.soTimeout = 200
                        assertFailsWith<SocketTimeoutException> { read(replacement) }
                        awaitStatus(client, LocalConnectionStatus.HANDSHAKE_PENDING)
                    }
                }
            } finally {
                client.stop()
            }
        }
    }

    @Test
    fun `local connection events replay current statuses and then send only changed IDs`() {
        server().use { mryServer ->
            server().use { otherServer ->
                val mry = endpoint(mryServer)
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
        profileConfig: Resource? = null,
    ): LocalConnections {
        val loader = YamlPropertySourceLoader()
        val environment = StandardEnvironment()
        loader.load("reference-config", ClassPathResource("application.yml")).forEach(environment.propertySources::addFirst)
        if (profileConfig != null) {
            loader.load("profile-config", profileConfig).forEach(environment.propertySources::addFirst)
        }
        val binder = Binder.get(environment)
        val settings = binder
            .bind("radar.mry", Bindable.of(MryConnectionProperties::class.java))
            .get()
        val profiles = binder
            .bind("handshake-sequence", Bindable.of(HandshakeSequenceProperties::class.java))
            .get()
        val codec = ReferenceMessageCodec()
        val maxBytes = IngestProperties().maxMessageBytes
        val catalog = ReferenceMessageCatalog.loadBundled(codec, maxBytes)
        val tcp = LocalTcpConnection(settings, maxBytes, ingestor, codec, catalog)
        return LocalConnections(definitions, tcp, profiles.compileLocal(catalog))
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

    private fun awaitStatus(client: LocalConnections, status: LocalConnectionStatus) {
        val snapshot = client.events()
            .filter { states -> states.any { it.definition.id == referenceId && it.status == status } }
            .blockFirst(Duration.ofSeconds(4))
        checkNotNull(snapshot)
    }
}
