package com.seirs.radar.connections.local.application

import com.seirs.common.handshake.HandshakeRule
import com.seirs.radar.connections.persistence.ConnectionDocument
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import reactor.core.Disposable
import reactor.core.Disposables
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks

internal const val MRY_TYPE = "MRY"

internal enum class LocalConnectionStatus { NOT_CONNECTED, HANDSHAKE_PENDING, CONNECTED }

internal data class LocalConnectionState(
    val definition: ConnectionDocument,
    val status: LocalConnectionStatus,
)

internal class LocalConnections(
    private val definitions: Flux<List<ConnectionDocument>>,
    private val tcp: LocalTcpConnection,
    private val handshakeRules: Map<String, Map<String, List<HandshakeRule>>>,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)
    private val snapshots = Sinks.many().replay().latest<List<LocalConnectionState>>()
    private var connections = emptyMap<String, TrackedConnection>()
    private var run: Disposable.Swap? = null

    fun events(): Flux<List<LocalConnectionState>> = snapshots.asFlux().onBackpressureLatest()

    @Synchronized
    fun referenceMryStatus(): LocalConnectionStatus {
        val reference = connections["mry"]?.takeIf { it.definition.type == MRY_TYPE }
            ?: connections.values.firstOrNull { it.definition.type == MRY_TYPE }
        return reference?.status ?: LocalConnectionStatus.NOT_CONNECTED
    }

    @Synchronized
    override fun start() {
        if (run != null) return
        val subscription = Disposables.swap()
        run = subscription
        subscription.update(definitions.distinctUntilChanged().subscribe({ reconcile(subscription, it) }, { error ->
            log.error("Could not load local connections", error)
        }))
    }

    @Synchronized
    private fun reconcile(subscription: Disposable.Swap, definitions: List<ConnectionDocument>) {
        if (run !== subscription) return
        val previous = connections
        connections = definitions.associateBy({ it.id }) { definition ->
            val existing = previous[definition.id]
            if (existing != null && existing.definition.sameEndpoint(definition)) {
                existing.definition = definition
                existing
            } else {
                TrackedConnection(definition)
            }
        }
        previous.values.filter { connections[it.definition.id] !== it }.forEach { it.client?.dispose() }
        publishSnapshot()

        connections.values.filter { it.client == null }.forEach { tracked ->
            val definition = tracked.definition
            val rules = handshakeRules[definition.type]?.get(definition.subType ?: "default")
            tracked.client = tcp.connect(definition, rules) {
                updateStatus(tracked, it)
            }.subscribe()
        }
    }

    @Synchronized
    private fun updateStatus(connection: TrackedConnection, status: LocalConnectionStatus) {
        val id = connection.definition.id
        if (connections[id] !== connection || connection.status == status) return
        connection.status = status
        log.info("Local connection {} status: {}", id, status)
        publishSnapshot()
    }

    private fun publishSnapshot() {
        snapshots.tryEmitNext(connections.values.map { LocalConnectionState(it.definition, it.status) })
    }

    @Synchronized
    override fun stop() {
        val subscription = run ?: return
        run = null
        subscription.dispose()
        val previous = connections
        connections = emptyMap()
        previous.values.forEach { it.client?.dispose() }
        publishSnapshot()
    }

    @Synchronized
    override fun isRunning(): Boolean = run != null

    private fun ConnectionDocument.sameEndpoint(other: ConnectionDocument): Boolean =
        ip == other.ip && port == other.port && type == other.type && subType == other.subType

    private class TrackedConnection(var definition: ConnectionDocument) {
        var status = LocalConnectionStatus.NOT_CONNECTED
        var client: Disposable? = null
    }
}
