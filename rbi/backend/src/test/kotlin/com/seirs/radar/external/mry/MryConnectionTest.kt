package com.seirs.radar.external.mry

import com.seirs.radar.external.mry.handshake.SsmMessageCatalog
import com.seirs.radar.external.mry.handshake.compileHandshake
import com.seirs.radar.external.mry.http.MryConnectionStatusController
import com.seirs.radar.parser.ReferenceMessageCodec
import com.seirs.radar.parser.rdMessage
import com.seirs.radar.records.application.Direction
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource
import org.springframework.test.web.reactive.server.WebTestClient
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MryConnectionTest {
    @Test
    fun `a new socket repeats the handshake and a completed socket stops replying`() {
        server().use { server ->
            val client = client { Mono.just(endpoint(server)) }
            val statusApi = WebTestClient.bindToController(MryConnectionStatusController(client)).build()
            client.start()
            try {
                server.accept().use { socket ->
                    awaitStatus(client, MryConnectionStatus.CONNECTED)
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
                    awaitStatus(client, MryConnectionStatus.HANDSHAKE)
                    statusApi.get().uri("/api/v1/mry-connection").exchange()
                        .expectStatus().isOk
                        .expectBody().jsonPath("$.status").isEqualTo("HANDSHAKE")

                    send(socket, code = 101)
                    socket.soTimeout = 200
                    assertFailsWith<SocketTimeoutException> { read(socket) }
                }
                awaitStatus(client, MryConnectionStatus.DISCONNECTED)
                server.accept().use { socket ->
                    awaitStatus(client, MryConnectionStatus.CONNECTED)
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
                    awaitStatus(client, MryConnectionStatus.HANDSHAKE)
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
                val activeEndpoint = AtomicReference(endpoint(original))
                val client = client { Mono.fromSupplier(activeEndpoint::get) }
                client.start()
                try {
                    original.accept().use { firstSocket ->
                        firstSocket.soTimeout = 3000
                        send(firstSocket, code = 104)
                        send(firstSocket, code = 106)
                        awaitStatus(client, MryConnectionStatus.HANDSHAKE)

                        activeEndpoint.set(endpoint(replacement))
                        replacement.accept().use { secondSocket ->
                            awaitStatus(client, MryConnectionStatus.CONNECTED)
                            assertEquals(-1, firstSocket.getInputStream().read())
                            send(secondSocket, code = 104)
                            send(secondSocket, code = 106)
                            awaitStatus(client, MryConnectionStatus.HANDSHAKE)
                        }
                    }
                } finally {
                    client.stop()
                }
            }
        }
    }

    private fun client(loadEndpoint: () -> Mono<MryEndpoint>): MryConnection {
        val resources = YamlPropertySourceLoader().load("mry-test", ClassPathResource("application.yml"))
        val environment = StandardEnvironment()
        resources.forEach(environment.propertySources::addFirst)
        val settings = Binder.get(environment)
            .bind("radar.mry", Bindable.of(MryConnectionProperties::class.java))
            .get()
            .copy(endpointRefreshInterval = Duration.ofMillis(50))
        val codec = ReferenceMessageCodec()
        val maxBytes = IngestProperties().maxMessageBytes
        val mapper = JsonMapper.builder().findAndAddModules().build()
        val catalog = SsmMessageCatalog(ClassPathResource("SSM.json"), mapper, codec, maxBytes)
        return MryConnection(
            settings, loadEndpoint, maxBytes, mock(RadarMessageIngestor::class.java), codec, catalog,
            compileHandshake(settings.handshake, catalog),
        )
    }

    private fun server() = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5000 }

    private fun endpoint(server: ServerSocket) = MryEndpoint("127.0.0.1", server.localPort)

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

    private fun awaitStatus(client: MryConnection, status: MryConnectionStatus): Unit = runBlocking {
        withTimeout(4000) {
            while (client.status != status) delay(10)
        }
    }
}
