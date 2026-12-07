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
import java.nio.ByteBuffer

data class TcpListenerRequest(val listening: Boolean, val port: Int = 9100)

@ConfigurationProperties("sim.listener")
data class TcpListenerProperties(val host: String = "127.0.0.1", val port: Int = 9100) {
    init {
        require(host.isNotBlank()) { "TCP listen host must be nonblank" }
        require(port in 1..65535) { "TCP listen port must be between 1 and 65535" }
    }
}

data class TcpListenerStatus(
    val listening: Boolean,
    val port: Int,
    val connected: Boolean,
    val lastReplyHex: String?,
    val handshakeComplete: Boolean? = false,
)

@Component
class TcpListener(private val settings: TcpListenerProperties) {
    private val lifecycle = Mutex()
    private val writes = Mutex()

    @Volatile private var active: Listener? = null
    @Volatile private var port = settings.port

    fun status(): TcpListenerStatus {
        val listener = active
        return listener?.status() ?: TcpListenerStatus(false, port, false, null)
    }

    suspend fun configure(request: TcpListenerRequest): TcpListenerStatus = lifecycle.withLock {
        if (request.port !in 1..65535) throw InvalidMessageException("TCP listen port must be between 1 and 65535")
        if (request.listening && active?.port == request.port) return@withLock status()
        stopListening()
        port = request.port
        if (request.listening) {
            val next = Listener(port)
            next.server = TcpServer.create().host(settings.host).port(port)
                .doOnConnection(next::accept)
                .handle { inbound, _ -> inbound.receive().asByteArray().doOnNext(next::reply).then() }
                .bind()
                .awaitSingle()
            active = next
        }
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

    private class Listener(val port: Int) {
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

        fun status() = TcpListenerStatus(true, port, connection() != null, lastReplyHex)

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
