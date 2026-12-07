package com.seirs.radar.external.mry.http

import com.seirs.radar.external.mry.MryConnection
import com.seirs.radar.external.mry.MryConnectionStatus
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal data class MryConnectionView(val status: MryConnectionStatus)

@RestController
internal class MryConnectionStatusController(private val connection: MryConnection) {
    @GetMapping("/api/v1/mry-connection")
    fun status(): ResponseEntity<MryConnectionView> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MryConnectionView(connection.status))
}
