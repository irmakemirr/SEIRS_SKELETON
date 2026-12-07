package com.seirs.radar.external.simulator

import com.seirs.radar.external.simulator.handshake.Handshake
import com.seirs.radar.external.simulator.handshake.HandshakeAction
import com.seirs.radar.external.simulator.handshake.HandshakeRule
import com.seirs.radar.parser.RadarMessageParseException
import com.seirs.radar.parser.SimulatorMessageCodec
import com.seirs.radar.records.ingest.IngestContext
import com.seirs.radar.records.ingest.IngestProperties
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

enum class SimulatorConnectionStatus { DISABLED, DISCONNECTED, CONNECTED, HANDSHAKE }

internal class SimulatorConnection(
    private val simulator: SimulatorConnectionProperties,
    private val ingest: IngestProperties,
    private val ingestor: RadarMessageIngestor,
    private val codec: SimulatorMessageCodec,
    private val rules: List<HandshakeRule<SimulatorReply>>,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    final var status = SimulatorConnectionStatus.DISCONNECTED
        private set

    private var subscription: Disposable? = null

    override fun start() {
        if (isRunning) return
        val client = TcpClient.create().host(simulator.host).port(simulator.port)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, simulator.connectTimeout.toMillis().toInt())
            .doOnConnected {
                it.addHandlerLast(
                    LengthFieldBasedFrameDecoder(ingest.maxMessageBytes + Int.SIZE_BYTES, 0, Int.SIZE_BYTES, 0, Int.SIZE_BYTES),
                )
            }
            .handle(::exchange)
        subscription = Mono.defer {
            client.connect().flatMap { connection -> connection.onDispose().doOnCancel { connection.dispose() } }
        }.onErrorResume { error ->
            log.debug("Simulator connection failed: {}", error.message)
            Mono.empty()
        }.repeatWhen { it.delayElements(simulator.reconnectDelay) }.subscribe()
    }

    private fun exchange(inbound: NettyInbound, outbound: NettyOutbound): Mono<Void> {
        val handshake = Handshake(rules)
        val replies = Sinks.many().unicast().onBackpressureBuffer(ArrayBlockingQueue<ByteArray>(REPLY_QUEUE_CAPACITY))
        val context = IngestContext(Transport.TCP, "${simulator.host}:${simulator.port}")
        val received = inbound.receive().asByteArray()
            .doOnNext { raw ->
                if (!handshake.complete) {
                    replyFrame(handshake, raw)?.let { replies.emitNext(it, Sinks.EmitFailureHandler.FAIL_FAST) }
                    if (handshake.complete) updateStatus(SimulatorConnectionStatus.HANDSHAKE)
                }
            }
            .concatMap({ raw ->
                mono { ingestor.ingest(raw, context) }.onErrorResume { error ->
                    log.error("Could not record simulator message: {}", error.message)
                    Mono.empty()
                }
            }, 32)
            .doOnComplete { replies.tryEmitComplete() }
            .then()
        return Mono.firstWithSignal(received, outbound.sendByteArray(replies.asFlux()).then())
            .doOnSubscribe { updateStatus(SimulatorConnectionStatus.CONNECTED) }
            .doFinally { updateStatus(SimulatorConnectionStatus.DISCONNECTED) }
    }

    private fun replyFrame(handshake: Handshake<SimulatorReply>, raw: ByteArray): ByteArray? {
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
                codec.encode(message.header(header.radarId, header.radarType), message.body.toByteArray(), ingest.maxMessageBytes)
            }
        }
        return ByteBuffer.allocate(Int.SIZE_BYTES + reply.size).putInt(reply.size).put(reply).array()
    }

    private fun updateStatus(value: SimulatorConnectionStatus) {
        status = value
        log.info("Simulator connection status: {}", value)
    }

    override fun stop() {
        subscription?.dispose()
        subscription = null
        status = SimulatorConnectionStatus.DISCONNECTED
    }

    override fun isRunning(): Boolean = subscription?.isDisposed == false

    private companion object {
        const val REPLY_QUEUE_CAPACITY = 64
    }
}
