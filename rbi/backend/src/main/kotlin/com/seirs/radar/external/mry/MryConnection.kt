package com.seirs.radar.external.mry

import com.seirs.common.handshake.Handshake
import com.seirs.common.handshake.HandshakeAction
import com.seirs.common.handshake.HandshakeRule
import com.seirs.radar.external.mry.handshake.SsmMessageCatalog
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
import reactor.core.publisher.Flux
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
    private val loadEndpoint: () -> Mono<MryEndpoint>,
    private val maxMessageBytes: Int,
    private val ingestor: RadarMessageIngestor,
    private val codec: ReferenceMessageCodec,
    private val catalog: SsmMessageCatalog,
    private val rules: List<HandshakeRule>,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var activeRun: ConnectionRun? = null

    val status: MryConnectionStatus
        get() = activeRun?.session?.status ?: MryConnectionStatus.DISCONNECTED

    @Synchronized
    override fun start() {
        if (isRunning) return
        val run = ConnectionRun()
        activeRun = run
        run.subscription = Mono.defer(loadEndpoint)
            .onErrorResume { error ->
                log.warn("Could not read the MRY endpoint: {}", error.message)
                Mono.empty()
            }
            .repeatWhen { it.delayElements(settings.endpointRefreshInterval) }
            .distinctUntilChanged()
            .switchMap { endpoint -> connect(run, endpoint) }
            .subscribe()
    }

    private fun connect(run: ConnectionRun, endpoint: MryEndpoint): Flux<Void> =
        Mono.defer {
            val session = Session()
            run.session = session
            val client = TcpClient.create().host(endpoint.host).port(endpoint.port)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, settings.connectTimeout.toMillis().toInt())
                .doOnConnected {
                    it.addHandlerLast(
                        LengthFieldBasedFrameDecoder(maxMessageBytes + Int.SIZE_BYTES, 0, Int.SIZE_BYTES, 0, Int.SIZE_BYTES),
                    )
                }
                .handle { inbound, outbound -> exchange(session, endpoint, inbound, outbound) }
            client.connect().flatMap { connection -> connection.onDispose().doOnCancel { connection.dispose() } }
        }.onErrorResume { error ->
            log.debug("MRY connection failed: {}", error.message)
            Mono.empty()
        }.repeatWhen { it.delayElements(settings.reconnectDelay) }

    private fun exchange(
        session: Session,
        endpoint: MryEndpoint,
        inbound: NettyInbound,
        outbound: NettyOutbound,
    ): Mono<Void> {
        val handshake = Handshake(rules)
        val replies = Sinks.many().unicast().onBackpressureBuffer(ArrayBlockingQueue<ByteArray>(REPLY_QUEUE_CAPACITY))
        val context = IngestContext(Transport.TCP, "${endpoint.host}:${endpoint.port}")
        val received = inbound.receive().asByteArray()
            .doOnNext { raw ->
                if (!handshake.complete) {
                    replyFrame(handshake, raw)?.let { replies.emitNext(it, Sinks.EmitFailureHandler.FAIL_FAST) }
                    if (handshake.complete) updateStatus(session, MryConnectionStatus.HANDSHAKE)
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
            .doOnSubscribe { updateStatus(session, MryConnectionStatus.CONNECTED) }
            .doFinally { updateStatus(session, MryConnectionStatus.DISCONNECTED) }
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

    private fun updateStatus(session: Session, value: MryConnectionStatus) {
        session.status = value
        log.info("MRY connection status: {}", value)
    }

    @Synchronized
    override fun stop() {
        val run = activeRun
        activeRun = null
        run?.subscription?.dispose()
    }

    override fun isRunning(): Boolean = activeRun?.subscription?.isDisposed == false

    private class ConnectionRun {
        @Volatile var session: Session? = null
        @Volatile var subscription: Disposable? = null
    }

    private class Session {
        @Volatile var status = MryConnectionStatus.DISCONNECTED
    }

    private companion object {
        const val REPLY_QUEUE_CAPACITY = 64
    }
}
