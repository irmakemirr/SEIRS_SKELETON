package com.seirs.rkb.external.rbi

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBody

/**
 * RBI backend'e giden tüm çağrılar bu sınıf üzerinden yapılır (tek bağımlılık noktası).
 * RKB'nin ihtiyaç duyduğu RBI servisleri (örn. /api/v1/radar-records) buraya metot olarak eklenir.
 */
@Component
class RbiClient(@Qualifier("rbiWebClient") private val webClient: WebClient) {

    /** RBI'nin actuator health yanıtındaki "status" alanı (UP, DOWN ...). Erişilemezse istisna fırlatır. */
    suspend fun health(): String =
        webClient.get().uri("/actuator/health")
            .retrieve()
            .awaitBody<Map<String, Any?>>()["status"]?.toString() ?: "UNKNOWN"
}
