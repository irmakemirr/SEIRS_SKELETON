package com.seirs.radar.connections.local.application

import com.seirs.common.ssm.SsmHandshakeProperties
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("radar.mry")
internal data class MryConnectionProperties(
    val connectTimeout: Duration = Duration.ofSeconds(3),
    val reconnectDelay: Duration = Duration.ofSeconds(1),
    val handshake: SsmHandshakeProperties = SsmHandshakeProperties(),
) {
    init {
        require(connectTimeout >= Duration.ofMillis(1) && connectTimeout <= Duration.ofMillis(Int.MAX_VALUE.toLong())) {
            "MRY connect timeout must fit in a positive millisecond integer"
        }
        require(!reconnectDelay.isZero && !reconnectDelay.isNegative) { "MRY reconnect delay must be positive" }
    }
}
