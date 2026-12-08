package com.seirs.radar.external.mry

import com.seirs.radar.external.mry.handshake.MryHandshakeProperties
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("radar.mry")
internal data class MryConnectionProperties(
    val initialPort: Int = 9100,
    val initialHost: String = "127.0.0.1",
    val connectTimeout: Duration = Duration.ofSeconds(3),
    val reconnectDelay: Duration = Duration.ofSeconds(1),
    val endpointRefreshInterval: Duration = Duration.ofSeconds(1),
    val handshake: MryHandshakeProperties = MryHandshakeProperties(),
) {
    init {
        MryEndpoint(initialHost, initialPort)
        require(connectTimeout >= Duration.ofMillis(1) && connectTimeout <= Duration.ofMillis(Int.MAX_VALUE.toLong())) {
            "MRY connect timeout must fit in a positive millisecond integer"
        }
        require(!reconnectDelay.isZero && !reconnectDelay.isNegative) { "MRY reconnect delay must be positive" }
        require(!endpointRefreshInterval.isZero && !endpointRefreshInterval.isNegative) {
            "MRY endpoint refresh interval must be positive"
        }
    }
}
