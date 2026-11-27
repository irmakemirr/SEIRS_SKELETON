package com.seirs.rkb.config

import io.netty.channel.ChannelOption
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient
import java.time.Duration

/**
 * RBI backend bağlantı ayarları (rkb.rbi.*).
 * RBI ayrı makinede çalıştığı için adres ortama göre verilir:
 *   yerel IDE: http://127.0.0.1:<RBI_API_PORT>, compose: http://rbi-backend:8080, uzak: DevOps'un verdiği adres.
 */
@ConfigurationProperties("rkb.rbi")
data class RbiClientProperties(
    val baseUrl: String,
    val connectTimeout: Duration = Duration.ofSeconds(2),
    val responseTimeout: Duration = Duration.ofSeconds(5),
)

@Configuration(proxyBeanMethods = false)
class RbiClientConfig {

    /** Boot'un auto-config ettiği builder kullanılır (ortak codec ve observability ayarları gelir). */
    @Bean
    fun rbiWebClient(builder: WebClient.Builder, props: RbiClientProperties): WebClient {
        val http = HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, props.connectTimeout.toMillis().toInt())
            .responseTimeout(props.responseTimeout)
        return builder
            .baseUrl(props.baseUrl)
            .clientConnector(ReactorClientHttpConnector(http))
            .build()
    }
}
