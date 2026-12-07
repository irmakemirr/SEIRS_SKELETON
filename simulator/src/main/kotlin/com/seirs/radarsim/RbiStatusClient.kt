package com.seirs.radarsim

import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.time.Duration

@ConfigurationProperties("sim.rbi")
data class RbiStatusProperties(val baseUrl: String = "http://127.0.0.1:8080")

@Component
class RbiStatusClient(properties: RbiStatusProperties) {
    private val client = WebClient.create(properties.baseUrl)

    suspend fun handshakeComplete(): Boolean? = client.get()
        .uri("/api/v1/mry-connection")
        .retrieve()
        .bodyToMono(ConnectionStatus::class.java)
        .timeout(Duration.ofSeconds(1))
        .map { it.status == "HANDSHAKE" }
        .onErrorResume { Mono.empty() }
        .awaitSingleOrNull()

    private data class ConnectionStatus(val status: String)
}
