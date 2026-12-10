package com.seirs.radar.records.ingest

import com.seirs.radar.network.toIpAddressOrNull

import io.netty.buffer.ByteBufUtil
import io.netty.channel.ChannelOption
import io.netty.channel.FixedRecvByteBufAllocator
import io.netty.channel.socket.DatagramPacket
import io.netty.handler.codec.LengthFieldBasedFrameDecoder
import kotlinx.coroutines.reactor.mono
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.SmartLifecycle
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import reactor.netty.DisposableChannel
import reactor.netty.Connection
import reactor.netty.tcp.TcpServer
import reactor.netty.udp.UdpServer
import java.net.InetSocketAddress
import java.net.SocketAddress

/**
 * TCP: her mesaj 4 byte big-endian uzunluk önekli bir çerçevedir (önek kaydedilmez).
 * UDP: her datagram bir mesajdır.
 * Port 0 verilirse rastgele boş port seçilir (testler için).
 */
@ConfigurationProperties("radar.ingest")
data class IngestProperties(
    val ip: String = "0.0.0.0",
    val maxMessageBytes: Int = 65_507,
    val tcp: Endpoint = Endpoint(port = 9000),
    val udp: Endpoint = Endpoint(port = 9001),
) {
    private val bindIp = requireNotNull(ip.toIpAddressOrNull()) { "Ingest IP must be an IPv4 or IPv6 address" }

    fun bindAddress(port: Int): InetSocketAddress = InetSocketAddress(bindIp, port)

    data class Endpoint(val enabled: Boolean = true, val port: Int)
}

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IngestProperties::class)
class IngestConfig

/** Gelen her mesajı sırayla kaydeder; tek bir mesajdaki hata akışı durdurmaz. */
private fun RadarMessageIngestor.handle(raw: ByteArray, context: IngestContext, log: Logger): Mono<Unit> =
    mono { ingest(raw, context) }
        .onErrorResume { e ->
            log.error("Could not record {} message from {}: {}", context.transport, context.remoteAddress, e.message)
            Mono.empty()
        }

private fun SocketAddress?.describe(): String? =
    (this as? InetSocketAddress)?.let { "${it.hostString}:${it.port}" } ?: this?.toString()

/** Ortak yaşam döngüsü: uygulama başlarken bind, kapanırken dispose. */
abstract class IngestListener(private val transport: Transport) : SmartLifecycle {
    protected val log = LoggerFactory.getLogger(javaClass)
    @Volatile private var server: DisposableChannel? = null

    /** Gerçekte dinlenen port (port 0 ile başlatıldığında da doğru değer). */
    val boundPort: Int get() = checkNotNull(server) { "$transport listener is not running" }.address().let { (it as InetSocketAddress).port }

    protected abstract val enabled: Boolean
    protected abstract fun bind(): DisposableChannel

    override fun start() {
        if (!enabled) {
            log.info("{} ingest disabled", transport)
            return
        }
        server = bind().also { log.info("{} ingest listening on {}", transport, it.address().describe()) }
    }

    override fun stop() {
        server?.disposeNow()
        server = null
    }

    override fun isRunning() = server != null
}

@Component
class TcpRadarListener(
    private val properties: IngestProperties,
    private val ingestor: RadarMessageIngestor,
) : IngestListener(Transport.TCP) {

    override val enabled get() = properties.tcp.enabled

    override fun bind(): DisposableChannel = TcpServer.create()
        .bindAddress { properties.bindAddress(properties.tcp.port) }
        .doOnConnection { connection: Connection ->
            // 4 byte uzunluk önekine göre çerçevele, öneki at
            connection.addHandlerLast(LengthFieldBasedFrameDecoder(properties.maxMessageBytes + 4, 0, 4, 0, 4))
            log.info("TCP client connected: {}", connection.channel().remoteAddress().describe())
            connection.onDispose { log.info("TCP client disconnected: {}", connection.channel().remoteAddress().describe()) }
        }
        .handle { inbound, _ ->
            var remote: String? = null
            inbound.withConnection { remote = it.channel().remoteAddress().describe() }
            inbound.receive().asByteArray()
                .concatMap { bytes -> ingestor.handle(bytes, IngestContext(Transport.TCP, remote), log) }
                .doOnError { log.warn("TCP connection {} closed with error: {}", remote, it.message) }
                .onErrorComplete()
                .then()
        }
        .bindNow()
}

@Component
class UdpRadarListener(
    private val properties: IngestProperties,
    private val ingestor: RadarMessageIngestor,
) : IngestListener(Transport.UDP) {

    override val enabled get() = properties.udp.enabled

    override fun bind(): DisposableChannel = UdpServer.create()
        .bindAddress { properties.bindAddress(properties.udp.port) }
        // Netty varsayılanı 2048 byte; daha büyük datagramlar kesilmesin
        .option(ChannelOption.RCVBUF_ALLOCATOR, FixedRecvByteBufAllocator(properties.maxMessageBytes))
        .handle { inbound, _ ->
            inbound.receiveObject()
                .ofType(DatagramPacket::class.java)
                // Byte'lar senkron kopyalanır: paket buffer'ı onNext sonrası serbest bırakılır
                .map { packet -> ByteBufUtil.getBytes(packet.content()) to packet.sender().describe() }
                .concatMap { (bytes, sender) -> ingestor.handle(bytes, IngestContext(Transport.UDP, sender), log) }
                .then()
        }
        .bindNow()
}
