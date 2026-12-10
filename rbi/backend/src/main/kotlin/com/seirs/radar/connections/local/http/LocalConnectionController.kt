package com.seirs.radar.connections.local.http

import com.seirs.radar.connections.local.application.LocalConnectionStatus
import com.seirs.radar.connections.local.application.LocalConnections
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.codec.ServerSentEvent
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import reactor.core.publisher.Flux
import java.time.Duration

internal data class LocalConnectionStatusEvent(
    val id: String,
    val status: LocalConnectionStatus,
)

@RestController
internal class LocalConnectionController(private val connections: LocalConnections) {
    @GetMapping("/api/v1/local-connections/events", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun events(): ResponseEntity<Flux<ServerSentEvent<LocalConnectionStatusEvent>>> {
        val statuses = statusChanges().map { ServerSentEvent.builder(it).build() }
        val keepalive = Flux.interval(Duration.ZERO, Duration.ofSeconds(20)).onBackpressureDrop().map {
            ServerSentEvent.builder<LocalConnectionStatusEvent>().comment("keepalive").build()
        }
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header("X-Accel-Buffering", "no")
            .body(Flux.merge(statuses, keepalive))
    }

    private fun statusChanges(): Flux<LocalConnectionStatusEvent> = Flux.defer {
        var previous = emptyMap<String, LocalConnectionStatus>()
        connections.events().concatMapIterable { states ->
            val current = states.associate { it.definition.id to it.status }
            val changes = current.mapNotNull { (id, status) ->
                if (previous[id] == status) null else LocalConnectionStatusEvent(id, status)
            }
            previous = current
            changes
        }
    }
}
