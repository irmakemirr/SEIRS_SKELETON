package com.seirs.rkb.presentation

import com.seirs.common.web.UpstreamServiceException
import com.seirs.rkb.external.rbi.RbiClient
import org.slf4j.LoggerFactory
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class RbiStatusResponse(val reachable: Boolean, val status: String)

/**
 * RKB -> RBI bağlantısını doğrulamak için örnek uç nokta (iskelet; yerel kurulum ve deploy kontrolü için).
 * RBI'ye erişilemese de 200 döner; RKB'nin kendi sağlığı (/actuator/health) RBI'ye bağlı değildir,
 * böylece RBI kesintisi RKB'yi zincirleme olarak "DOWN" göstermez.
 */
@RestController
@RequestMapping("/api/v1/rbi-status")
class RbiStatusController(private val rbiClient: RbiClient) {

    private val log = LoggerFactory.getLogger(javaClass)

    @GetMapping
    suspend fun status(): RbiStatusResponse =
        try {
            RbiStatusResponse(reachable = true, status = rbiClient.health())
        } catch (ex: UpstreamServiceException) {
            log.warn("RBI backend unreachable: {}", ex.message)
            RbiStatusResponse(reachable = false, status = "UNREACHABLE")
        }
}
