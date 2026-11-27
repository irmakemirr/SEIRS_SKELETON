package com.seirs.rkb.external.rbi

import com.seirs.common.web.UpstreamServiceException
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientException
import org.springframework.web.reactive.function.client.awaitBody

/**
 * RBI backend'e giden tüm çağrılar bu sınıf üzerinden yapılır (tek bağımlılık noktası).
 * RKB'nin ihtiyaç duyduğu RBI servisleri (örn. /api/v1/radar-records) buraya metot olarak eklenir.
 *
 * Erişim/HTTP hataları :common'daki [UpstreamServiceException]'a çevrilir; yakalanmazsa
 * CommonApiExceptionHandler bunu 502 ProblemDetail olarak döner.
 */
@Component
class RbiClient(@Qualifier("rbiWebClient") private val webClient: WebClient) {

    /** RBI'nin actuator health yanıtındaki "status" alanı (UP, DOWN ...). */
    suspend fun health(): String = call("health") {
        webClient.get().uri("/actuator/health")
            .retrieve()
            .awaitBody<Map<String, Any?>>()["status"]?.toString() ?: "UNKNOWN"
    }

    private suspend fun <T> call(operation: String, block: suspend () -> T): T =
        try {
            block()
        } catch (ex: WebClientException) {
            throw UpstreamServiceException(SERVICE, "$operation failed: ${ex.message}", ex)
        }

    private companion object {
        const val SERVICE = "RBI"
    }
}
