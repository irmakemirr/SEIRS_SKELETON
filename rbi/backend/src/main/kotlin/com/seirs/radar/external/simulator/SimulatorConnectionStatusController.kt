package com.seirs.radar.external.simulator

import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal data class SimulatorConnectionView(val status: SimulatorConnectionStatus)

@RestController
internal class SimulatorConnectionStatusController(private val simulator: SimulatorConnection) {
    @GetMapping("/api/v1/simulator-connection")
    fun status(): ResponseEntity<SimulatorConnectionView> {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(SimulatorConnectionView(simulator.status))
    }
}
