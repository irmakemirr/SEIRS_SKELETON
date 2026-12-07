package com.seirs.radar.external.mry

import com.seirs.radar.external.mry.handshake.MryHandshakeProperties
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("radar.mry")
internal data class MryConnectionProperties(
    val port: Int = 9100,
    val host: String = "127.0.0.1",
    val connectTimeout: Duration = Duration.ofSeconds(3),
    val reconnectDelay: Duration = Duration.ofSeconds(1),
    val handshake: MryHandshakeProperties = MryHandshakeProperties(),
) {
    init {
        require(port in 1..65535) { "MRY port must be between 1 and 65535" }
        require(host.isNotBlank()) { "MRY host must be nonblank" }
        require(connectTimeout >= Duration.ofMillis(1) && connectTimeout <= Duration.ofMillis(Int.MAX_VALUE.toLong())) {
            "MRY connect timeout must fit in a positive millisecond integer"
        }
        require(!reconnectDelay.isZero && !reconnectDelay.isNegative) { "MRY reconnect delay must be positive" }
    }
}
