package com.seirs.rkb

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import reactor.core.publisher.Mono
import reactor.netty.DisposableServer
import reactor.netty.http.server.HttpServer

/** RBI backend yerine rastgele portta sahte bir HTTP sunucusu açılır. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RbiStatusControllerIT {

    companion object {
        private val fakeRbi: DisposableServer = HttpServer.create()
            .host("127.0.0.1")
            .port(0)
            .route { routes ->
                routes.get("/actuator/health") { _, res ->
                    res.header("Content-Type", "application/json").sendString(Mono.just("""{"status":"UP"}"""))
                }
            }
            .bindNow()

        @JvmStatic
        @DynamicPropertySource
        fun rbiProps(registry: DynamicPropertyRegistry) {
            registry.add("rkb.rbi.base-url") { "http://127.0.0.1:${fakeRbi.port()}" }
        }
    }

    @LocalServerPort var port: Int = 0

    private val client by lazy { WebTestClient.bindToServer().baseUrl("http://localhost:$port").build() }

    @AfterAll
    fun stop() = fakeRbi.disposeNow()

    @Test
    fun `reports RBI status when reachable`() {
        client.get().uri("/api/v1/rbi-status").exchange()
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.reachable").isEqualTo(true)
            .jsonPath("$.status").isEqualTo("UP")
    }

    @Test
    fun `own health does not depend on RBI`() {
        client.get().uri("/actuator/health").exchange()
            .expectStatus().isOk
            .expectBody().jsonPath("$.status").isEqualTo("UP")
    }
}

/** RBI kapalıyken uç nokta hata fırlatmaz, reachable=false döner. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    // 1 numaralı porta bağlantı reddedilir
    properties = ["rkb.rbi.base-url=http://127.0.0.1:1", "rkb.rbi.connect-timeout=500ms"],
)
class RbiStatusUnreachableIT {

    @LocalServerPort var port: Int = 0

    @Test
    fun `reports unreachable when RBI is down`() {
        WebTestClient.bindToServer().baseUrl("http://localhost:$port").build()
            .get().uri("/api/v1/rbi-status").exchange()
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.reachable").isEqualTo(false)
            .jsonPath("$.status").isEqualTo("UNREACHABLE")
    }
}
