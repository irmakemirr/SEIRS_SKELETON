package com.seirs.radar.external.mry

import com.seirs.radar.external.mry.handshake.Handshake
import com.seirs.radar.external.mry.handshake.HandshakeAction
import com.seirs.radar.external.mry.handshake.HandshakeRule
import com.seirs.radar.external.mry.handshake.MryReply
import com.seirs.radar.parser.RadarMessageParseException
import com.seirs.radar.parser.ReferenceMessageCodec
import com.seirs.radar.records.ingest.IngestContext
import com.seirs.radar.records.ingest.RadarMessageIngestor
import com.seirs.radar.records.ingest.Transport
import io.netty.channel.ChannelOption
import io.netty.handler.codec.LengthFieldBasedFrameDecoder
import kotlinx.coroutines.reactor.mono
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import reactor.core.Disposable
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import reactor.netty.NettyInbound
import reactor.netty.NettyOutbound
import reactor.netty.tcp.TcpClient
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue

internal enum class MryConnectionStatus { DISCONNECTED, CONNECTED, HANDSHAKE }

internal class MryConnection(
    private val settings: MryConnectionProperties,
    private val maxMessageBytes: Int,
    private val ingestor: RadarMessageIngestor,
    private val codec: ReferenceMessageCodec,
    private val rules: List<HandshakeRule<MryReply>>,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    var status = MryConnectionStatus.DISCONNECTED
        private set

    private var subscription: Disposable? = null

    override fun start() {
        if (isRunning) return
        val client = TcpClient.create().host(settings.host).port(settings.port)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, settings.connectTimeout.toMillis().toInt())
            .doOnConnected {
                it.addHandlerLast(
                    LengthFieldBasedFrameDecoder(maxMessageBytes + Int.SIZE_BYTES, 0, Int.SIZE_BYTES, 0, Int.SIZE_BYTES),
                )
            }
            .handle(::exchange)
        subscription = Mono.defer {
            client.connect().flatMap { connection -> connection.onDispose().doOnCancel { connection.dispose() } }
        }.onErrorResume { error ->
            log.debug("MRY connection failed: {}", error.message)
            Mono.empty()
        }.repeatWhen { it.delayElements(settings.reconnectDelay) }.subscribe()
    }

    private fun exchange(inbound: NettyInbound, outbound: NettyOutbound): Mono<Void> {
        val handshake = Handshake(rules)
        val replies = Sinks.many().unicast().onBackpressureBuffer(ArrayBlockingQueue<ByteArray>(REPLY_QUEUE_CAPACITY))
        val context = IngestContext(Transport.TCP, "${settings.host}:${settings.port}")
        val received = inbound.receive().asByteArray()
            .doOnNext { raw ->
                if (!handshake.complete) {
                    replyFrame(handshake, raw)?.let { replies.emitNext(it, Sinks.EmitFailureHandler.FAIL_FAST) }
                    if (handshake.complete) updateStatus(MryConnectionStatus.HANDSHAKE)
                }
            }
            .concatMap({ raw ->
                mono { ingestor.ingest(raw, context) }.onErrorResume { error ->
                    log.error("Could not record MRY message: {}", error.message)
                    Mono.empty()
                }
            }, 32)
            .doOnComplete { replies.tryEmitComplete() }
            .then()
        return Mono.firstWithSignal(received, outbound.sendByteArray(replies.asFlux()).then())
            .doOnSubscribe { updateStatus(MryConnectionStatus.CONNECTED) }
            .doFinally { updateStatus(MryConnectionStatus.DISCONNECTED) }
    }

    private fun replyFrame(handshake: Handshake<MryReply>, raw: ByteArray): ByteArray? {
        val header = try {
            codec.parse(raw)
        } catch (_: RadarMessageParseException) {
            return null
        }
        val reply = when (val action = handshake.receive(header.messageType)) {
            null -> return null
            HandshakeAction.Echo -> raw
            is HandshakeAction.Respond -> {
                val message = action.reply
                codec.encode(message.header(header.radarId, header.radarType), message.body.toByteArray(), maxMessageBytes)
            }
        }
        return ByteBuffer.allocate(Int.SIZE_BYTES + reply.size).putInt(reply.size).put(reply).array()
    }

    private fun updateStatus(value: MryConnectionStatus) {
        status = value
        log.info("MRY connection status: {}", value)
    }

    override fun stop() {
        subscription?.dispose()
        subscription = null
        status = MryConnectionStatus.DISCONNECTED
    }

    override fun isRunning(): Boolean = subscription?.isDisposed == false

    private companion object {
        const val REPLY_QUEUE_CAPACITY = 64
    }
}
