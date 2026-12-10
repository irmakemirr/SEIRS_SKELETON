package com.seirs.radar.connections.local.persistence

import com.seirs.radar.connections.persistence.ConnectionStore
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks

@Repository
internal class LocalConnectionStore(mongo: ReactiveMongoTemplate) {
    val records = ConnectionStore(mongo, "local_connections")
    private val changes = Sinks.many().replay().latestOrDefault(Unit)

    fun changes(): Flux<Unit> = changes.asFlux().onBackpressureLatest()

    @Synchronized
    fun notifyChange() {
        changes.emitNext(Unit, Sinks.EmitFailureHandler.FAIL_FAST)
    }
}
