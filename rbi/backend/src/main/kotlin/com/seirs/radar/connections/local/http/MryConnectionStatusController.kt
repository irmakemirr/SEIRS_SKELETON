package com.seirs.radar.connections.local.http

import com.seirs.radar.connections.local.application.LocalConnectionStatus
import com.seirs.radar.connections.local.application.LocalConnections
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal data class MryConnectionView(val status: String)

@RestController
internal class MryConnectionStatusController(private val connections: LocalConnections) {
    @GetMapping("/api/v1/mry-connection")
    fun status(): ResponseEntity<MryConnectionView> {
        val status = when (connections.referenceMryStatus()) {
            LocalConnectionStatus.NOT_CONNECTED -> "DISCONNECTED"
            LocalConnectionStatus.HANDSHAKE_PENDING -> "CONNECTED"
            LocalConnectionStatus.CONNECTED -> "HANDSHAKE"
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MryConnectionView(status))
    }
}
