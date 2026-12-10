package com.seirs.radarsim

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import reactor.netty.Connection
import reactor.netty.udp.UdpClient
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

/** Initial UDP destination, editable from the simulator UI. */
@ConfigurationProperties("sim.target")
data class TargetProperties(
    val ip: String = "127.0.0.1",
    val udpPort: Int = 9001,
)

data class Target(val ip: String, val udpPort: Int) {
    fun validate(): Target {
        if (ip.toIpAddressOrNull() == null) throw InvalidMessageException("UDP target IP must be an IPv4 or IPv6 address")
        if (udpPort !in 1..65535) throw InvalidMessageException("UDP port must be between 1 and 65535")
        return this
    }
}

@Component
class TargetHolder(properties: TargetProperties) {
    private val ref = AtomicReference(Target(properties.ip, properties.udpPort).validate())
    val current: Target get() = ref.get()
    fun set(target: Target) = ref.set(target.validate())
}

@Component
class UdpSender(private val target: TargetHolder) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val mutex = Mutex()
    private var connection: Connection? = null
    private var connectedTo: Target? = null

    suspend fun send(message: ByteArray) {
        val conn = connection()
        try {
            conn.outbound().sendByteArray(Mono.just(message)).then().awaitSingleOrNull()
        } catch (e: Exception) {
            invalidate(conn)
            throw e
        }
    }

    private suspend fun connection(): Connection = mutex.withLock {
        val destination = target.current
        connection?.takeIf { !it.isDisposed && connectedTo == destination }?.let { return it }
        connection?.dispose()
        val address = InetSocketAddress(checkNotNull(destination.ip.toIpAddressOrNull()), destination.udpPort)
        log.info("UDP connecting to {}:{}", destination.ip, destination.udpPort)
        UdpClient.create().remoteAddress { address }.connect().awaitSingle().also {
            connection = it
            connectedTo = destination
        }
    }

    private suspend fun invalidate(conn: Connection) = mutex.withLock {
        conn.dispose()
        if (connection === conn) connection = null
    }

    fun close() {
        connection?.dispose()
    }
}
