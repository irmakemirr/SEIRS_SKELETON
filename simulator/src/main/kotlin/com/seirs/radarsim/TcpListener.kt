package com.seirs.radarsim

import io.netty.handler.codec.LengthFieldBasedFrameDecoder
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import reactor.netty.Connection
import reactor.netty.DisposableServer
import reactor.netty.tcp.TcpServer
import java.net.InetSocketAddress
import java.nio.ByteBuffer

data class TcpListenerRequest(val listening: Boolean, val port: Int = 9100, val ip: String? = null)

@ConfigurationProperties("sim.listener")
data class TcpListenerProperties(val ip: String = "127.0.0.1", val port: Int = 9100) {
    init {
        require(ip.toIpAddressOrNull() != null) { "TCP listen IP must be an IPv4 or IPv6 address" }
        require(port in 1..65535) { "TCP listen port must be between 1 and 65535" }
    }
}

data class TcpListenerStatus(
    val listening: Boolean,
    val ip: String,
    val port: Int,
    val connected: Boolean,
    val lastReplyHex: String?,
    val handshakeComplete: Boolean? = false,
)

@Component
class TcpListener(settings: TcpListenerProperties) {
    private val lifecycle = Mutex()
    private val writes = Mutex()

    @Volatile private var active: Listener? = null
    @Volatile private var selected = Endpoint(settings.ip, settings.port)

    fun status(): TcpListenerStatus {
        val listener = active
        val endpoint = selected
        return listener?.status() ?: TcpListenerStatus(false, endpoint.ip, endpoint.port, false, null)
    }

    suspend fun configure(request: TcpListenerRequest): TcpListenerStatus = lifecycle.withLock {
        if (request.port !in 1..65535) throw InvalidMessageException("TCP listen port must be between 1 and 65535")
        val endpoint = Endpoint(request.ip?.trim() ?: selected.ip, request.port)
        val bindIp = endpoint.ip.toIpAddressOrNull()
            ?: throw InvalidMessageException("TCP listen IP must be an IPv4 or IPv6 address")
        if (request.listening && active?.endpoint == endpoint) return@withLock status()
        stopListening()
        if (request.listening) {
            val next = Listener(endpoint)
            next.server = TcpServer.create().bindAddress { InetSocketAddress(bindIp, endpoint.port) }
                .doOnConnection(next::accept)
                .handle { inbound, _ -> inbound.receive().asByteArray().doOnNext(next::reply).then() }
                .bind()
                .awaitSingle()
            active = next
        }
        selected = endpoint
        status()
    }

    private fun requireConnection(): Connection {
        val listener = active ?: throw SendFailedException("TCP listener is stopped")
        return listener.connection() ?: throw SendFailedException("RBI is not connected to the TCP listener")
    }

    suspend fun send(payload: ByteArray) {
        writes.withLock {
            val connection = requireConnection()
            val frame = ByteBuffer.allocate(4 + payload.size).putInt(payload.size).put(payload).array()
            connection.outbound().sendByteArray(Mono.just(frame)).then().awaitSingleOrNull()
        }
    }

    private suspend fun stopListening() {
        val listener = active ?: return
        active = null
        listener.close()
        listener.server.onDispose().awaitSingleOrNull()
    }

    @PreDestroy
    fun shutdown() {
        active?.close()
    }

    private data class Endpoint(val ip: String, val port: Int)

    private class Listener(val endpoint: Endpoint) {
        lateinit var server: DisposableServer
        private var open = true
        private var client: Connection? = null
        @Volatile private var lastReplyHex: String? = null

        @Synchronized
        fun accept(connection: Connection) {
            if (!open || client?.isDisposed == false) {
                connection.dispose()
                return
            }
            connection.addHandlerLast(LengthFieldBasedFrameDecoder(MessageDefinition.MAX_MESSAGE_BYTES + 4, 0, 4, 0, 4))
            client = connection
            lastReplyHex = null
            connection.onDispose { forget(connection) }
        }

        @Synchronized
        fun connection(): Connection? = client?.takeIf { open && !it.isDisposed }

        @Synchronized
        private fun forget(connection: Connection) {
            if (client === connection) client = null
        }

        fun reply(payload: ByteArray) {
            lastReplyHex = Hex.encode(payload, limit = 48)
        }

        fun status() = TcpListenerStatus(true, endpoint.ip, endpoint.port, connection() != null, lastReplyHex)

        fun close() {
            val connection = synchronized(this) {
                open = false
                client.also { client = null }
            }
            server.dispose()
            connection?.dispose()
        }
    }
}
