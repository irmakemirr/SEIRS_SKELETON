package com.seirs.radar.external.mry

import com.seirs.radar.external.mry.handshake.MryHandshakeConfiguration
import com.seirs.radar.external.mry.http.MryConnectionStatusController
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
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MryConnectionTest {
    @Test
    fun `a new socket repeats the handshake and a completed socket stops replying`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val resources = YamlPropertySourceLoader().load("mry-test", ClassPathResource("application.yml"))
            val environment = StandardEnvironment()
            resources.forEach(environment.propertySources::addFirst)
            val settings = Binder.get(environment)
                .bind("radar.mry", Bindable.of(MryConnectionProperties::class.java))
                .get()
            val client = MryHandshakeConfiguration().mryConnection(
                settings.copy(port = server.localPort),
                IngestProperties(),
                mock(RadarMessageIngestor::class.java),
            )
            val statusApi = WebTestClient.bindToController(MryConnectionStatusController(client)).build()
            client.start()
            try {
                server.accept().use { socket ->
                    awaitStatus(client, MryConnectionStatus.CONNECTED)
                    socket.soTimeout = 3000
                    send(socket, "SIM_OPEN")
                    assertContentEquals(rdMessage(messageType = "SIM_OPEN"), read(socket))
                    send(socket, "OTHER")
                    send(socket, "SIM_IDENTIFY")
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
                    send(socket, "SIM_READY")
                    awaitStatus(client, MryConnectionStatus.HANDSHAKE)
                    statusApi.get().uri("/api/v1/mry-connection").exchange()
                        .expectStatus().isOk
                        .expectBody().jsonPath("$.status").isEqualTo("HANDSHAKE")

                    send(socket, "SIM_OPEN")
                    socket.soTimeout = 200
                    assertFailsWith<SocketTimeoutException> { read(socket) }
                }
                awaitStatus(client, MryConnectionStatus.DISCONNECTED)
                server.accept().use { socket ->
                    awaitStatus(client, MryConnectionStatus.CONNECTED)
                    socket.soTimeout = 3000
                    send(socket, "SIM_HELLO")
                    send(socket, "SIM_STATUS")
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

    private fun send(socket: Socket, type: String) {
        val payload = rdMessage(messageType = type)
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
