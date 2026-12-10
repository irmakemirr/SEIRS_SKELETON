package com.seirs.radar.connections.local.application

import com.seirs.common.handshake.Handshake
import com.seirs.common.handshake.HandshakeAction
import com.seirs.common.handshake.HandshakeRule
import com.seirs.messagecodec.RadarMessageParseException
import com.seirs.messagecodec.ReferenceMessageCatalog
import com.seirs.messagecodec.ReferenceMessageCodec
import com.seirs.radar.connections.persistence.ConnectionDocument
import com.seirs.radar.network.toIpAddressOrNull
import com.seirs.radar.records.ingest.IngestContext
import com.seirs.radar.records.ingest.RadarMessageIngestor
import com.seirs.radar.records.ingest.Transport
import io.netty.channel.ChannelOption
import io.netty.handler.codec.LengthFieldBasedFrameDecoder
import kotlinx.coroutines.reactor.mono
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import reactor.netty.NettyInbound
import reactor.netty.NettyOutbound
import reactor.netty.tcp.TcpClient
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue

internal class LocalTcpConnection(
    private val settings: MryConnectionProperties,
    private val maxMessageBytes: Int,
    private val ingestor: RadarMessageIngestor,
    private val codec: ReferenceMessageCodec,
    private val catalog: ReferenceMessageCatalog,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun connect(
        endpoint: ConnectionDocument,
        rules: List<HandshakeRule>?,
        updateStatus: (LocalConnectionStatus) -> Unit,
    ): Flux<Void> {
        val address = endpoint.ip.toIpAddressOrNull()
        if (address == null) {
            log.warn("Local connection {} requires a numeric IP address", endpoint.id)
            return Flux.empty()
        }
        return Mono.defer {
            val client = TcpClient.create().remoteAddress { InetSocketAddress(address, endpoint.port) }
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, settings.connectTimeout.toMillis().toInt())
                .doOnConnected {
                    it.addHandlerLast(
                        LengthFieldBasedFrameDecoder(maxMessageBytes + Int.SIZE_BYTES, 0, Int.SIZE_BYTES, 0, Int.SIZE_BYTES),
                    )
                }
                .handle { inbound, outbound -> exchange(endpoint, rules, inbound, outbound, updateStatus) }
            client.connect().flatMap { connection -> connection.onDispose().doOnCancel { connection.dispose() } }
                .doOnTerminate { updateStatus(LocalConnectionStatus.NOT_CONNECTED) }
                .doOnCancel { updateStatus(LocalConnectionStatus.NOT_CONNECTED) }
        }.onErrorResume { error ->
            log.debug("Local TCP connection {} failed: {}", endpoint.id, error.message)
            Mono.empty()
        }.repeatWhen { it.delayElements(settings.reconnectDelay) }
    }

    private fun exchange(
        endpoint: ConnectionDocument,
        rules: List<HandshakeRule>?,
        inbound: NettyInbound,
        outbound: NettyOutbound,
        updateStatus: (LocalConnectionStatus) -> Unit,
    ): Mono<Void> {
        val handshake = rules?.let(::Handshake)
        val replies = Sinks.many().unicast().onBackpressureBuffer(ArrayBlockingQueue<ByteArray>(REPLY_QUEUE_CAPACITY))
        val context = IngestContext(Transport.TCP, "${endpoint.ip}:${endpoint.port}")
        val received = inbound.receive().asByteArray()
            .doOnNext { raw ->
                if (handshake != null && !handshake.complete) {
                    replyFrame(handshake, raw)?.let { replies.emitNext(it, Sinks.EmitFailureHandler.FAIL_FAST) }
                    if (handshake.complete) updateStatus(LocalConnectionStatus.CONNECTED)
                }
            }
            .concatMap({ raw ->
                mono { ingestor.ingest(raw, context) }.onErrorResume { error ->
                    log.error("Could not record local message: {}", error.message)
                    Mono.empty()
                }
            }, 32)
            .doOnComplete { replies.tryEmitComplete() }
            .then()
        return Mono.firstWithSignal(received, outbound.sendByteArray(replies.asFlux()).then())
            .doOnSubscribe { updateStatus(LocalConnectionStatus.HANDSHAKE_PENDING) }
    }

    private fun replyFrame(handshake: Handshake, raw: ByteArray): ByteArray? {
        val header = try {
            codec.parse(raw)
        } catch (_: RadarMessageParseException) {
            return null
        }
        val messageId = catalog.identify(header) ?: return null
        val reply = when (val action = handshake.receive(messageId)) {
            null -> return null
            HandshakeAction.Echo -> raw
            is HandshakeAction.Respond -> catalog.encode(action.messageId, header)
        }
        return ByteBuffer.allocate(Int.SIZE_BYTES + reply.size).putInt(reply.size).put(reply).array()
    }

    private companion object {
        const val REPLY_QUEUE_CAPACITY = 64
    }
}
