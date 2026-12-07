package com.seirs.radar.external.simulator

import com.seirs.radar.external.simulator.handshake.Expectations
import com.seirs.radar.external.simulator.handshake.HandshakeAction
import com.seirs.radar.external.simulator.handshake.HandshakeRule
import com.seirs.radar.external.simulator.handshake.anyOf
import com.seirs.radar.parser.SimulatorMessageCodec
import com.seirs.radar.parser.SimulatorMessageHeader
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration
import java.util.HexFormat
import kotlin.time.toKotlinDuration

@ConfigurationProperties("radar.simulator")
data class SimulatorConnectionProperties(
    val port: Int = 9100,
    val host: String = "127.0.0.1",
    val connectTimeout: Duration = Duration.ofSeconds(3),
    val reconnectDelay: Duration = Duration.ofSeconds(1),
    val handshake: SimulatorHandshakeProperties = SimulatorHandshakeProperties(),
) {
    init {
        require(port in 1..65535) { "Simulator port must be between 1 and 65535" }
        require(host.isNotBlank()) { "Simulator host must be nonblank" }
        require(connectTimeout >= Duration.ofMillis(1) && connectTimeout <= Duration.ofMillis(Int.MAX_VALUE.toLong())) {
            "Simulator connect timeout must fit in a positive millisecond integer"
        }
        require(!reconnectDelay.isZero && !reconnectDelay.isNegative) { "Simulator reconnect delay must be positive" }
    }
}

data class SimulatorHandshakeProperties(
    val rules: List<Rule> = emptyList(),
    val replies: Map<String, Reply> = emptyMap(),
) {
    enum class Kind { SEQUENCE, AT_LEAST_DISTINCT }

    data class Rule(
        val kind: Kind,
        val within: Duration,
        val expect: List<Expectation>,
        val count: Int? = null,
    )

    data class Expectation(
        val messageType: String,
        val reply: String? = null,
        val echo: Boolean = false,
    ) {
        init {
            require(!echo || reply == null) { "$messageType cannot configure both echo and a custom reply" }
        }
    }

    data class Reply(
        val messageName: String,
        val messageType: String,
        val messageCode: Int,
        val subCode: Int? = null,
        val bodyHex: String = "",
    )
}

internal data class SimulatorReply(
    val messageName: String,
    val messageType: String,
    val messageCode: Int,
    val subCode: Int?,
    val body: List<Byte>,
) {
    fun header(radarId: String, radarType: String) = SimulatorMessageHeader(
        messageName = messageName,
        messageType = messageType,
        messageCode = messageCode,
        subCode = subCode,
        direction = SimulatorMessageHeader.Direction.SENT,
        radarId = radarId,
        radarType = radarType,
    )
}

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty("radar.simulator.enabled", havingValue = "true")
@EnableConfigurationProperties(SimulatorConnectionProperties::class)
internal class SimulatorHandshakeConfiguration {
    @Bean
    fun simulatorConnection(
        settings: SimulatorConnectionProperties,
        ingest: IngestProperties,
        ingestor: RadarMessageIngestor,
    ): SimulatorConnection {
        val codec = SimulatorMessageCodec()
        val rules = compileHandshake(settings.handshake, codec, ingest.maxMessageBytes)
        return SimulatorConnection(settings, ingest, ingestor, codec, rules)
    }
}

internal fun compileHandshake(
    properties: SimulatorHandshakeProperties,
    codec: SimulatorMessageCodec,
    maxMessageBytes: Int,
): List<HandshakeRule<SimulatorReply>> {
    val replies = properties.replies.mapValues { (id, configured) ->
        require(id.isNotBlank()) { "Simulator reply ID must be nonblank" }
        require(configured.messageName.isNotBlank() && configured.messageType.isNotBlank()) {
            "Simulator reply '$id' needs a message name and type"
        }
        val body = try {
            HexFormat.of().parseHex(configured.bodyHex.filterNot(Char::isWhitespace))
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Simulator reply '$id' has invalid body hex", error)
        }
        SimulatorReply(configured.messageName, configured.messageType, configured.messageCode, configured.subCode, body.toList())
            .also { codec.encode(it.header("", ""), body, maxMessageBytes) }
    }

    return anyOf {
        properties.rules.forEach { rule ->
            val within = rule.within.toKotlinDuration()
            val define: Expectations<SimulatorReply>.() -> Unit = {
                rule.expect.forEach { expectation ->
                    val reply = expectation.reply?.let { id ->
                        HandshakeAction.Respond(
                            requireNotNull(replies[id]) { "Unknown simulator reply '$id' for ${expectation.messageType}" },
                        )
                    }
                    val action = if (expectation.echo) HandshakeAction.Echo else reply
                    expect(expectation.messageType, action)
                }
            }
            when (rule.kind) {
                SimulatorHandshakeProperties.Kind.SEQUENCE -> {
                    require(rule.count == null) { "Sequence rules do not take a match count" }
                    sequence(within, define)
                }
                SimulatorHandshakeProperties.Kind.AT_LEAST_DISTINCT -> {
                    val count = requireNotNull(rule.count) { "Distinct rules require a match count" }
                    atLeastDistinct(count, within, define)
                }
            }
        }
    }
}
