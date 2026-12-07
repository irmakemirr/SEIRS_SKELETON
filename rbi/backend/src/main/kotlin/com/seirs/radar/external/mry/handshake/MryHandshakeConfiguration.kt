package com.seirs.radar.external.mry.handshake

import com.seirs.radar.external.mry.MryConnection
import com.seirs.radar.external.mry.MryConnectionProperties
import com.seirs.radar.parser.ReferenceMessageCodec
import com.seirs.radar.parser.ReferenceMessageHeader
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration
import java.util.HexFormat
import kotlin.time.toKotlinDuration

internal data class MryHandshakeProperties(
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

internal data class MryReply(
    val messageName: String,
    val messageType: String,
    val messageCode: Int,
    val subCode: Int?,
    val body: List<Byte>,
) {
    fun header(radarId: String, radarType: String) = ReferenceMessageHeader(
        messageName = messageName,
        messageType = messageType,
        messageCode = messageCode,
        subCode = subCode,
        direction = ReferenceMessageHeader.Direction.SENT,
        radarId = radarId,
        radarType = radarType,
    )
}

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MryConnectionProperties::class)
internal class MryHandshakeConfiguration {
    @Bean
    fun mryConnection(
        settings: MryConnectionProperties,
        ingest: IngestProperties,
        ingestor: RadarMessageIngestor,
    ): MryConnection {
        val codec = ReferenceMessageCodec()
        val rules = compileHandshake(settings.handshake, codec, ingest.maxMessageBytes)
        return MryConnection(settings, ingest.maxMessageBytes, ingestor, codec, rules)
    }
}

private fun compileHandshake(
    properties: MryHandshakeProperties,
    codec: ReferenceMessageCodec,
    maxMessageBytes: Int,
): List<HandshakeRule<MryReply>> {
    val replies = properties.replies.mapValues { (id, configured) ->
        require(id.isNotBlank()) { "MRY reply ID must be nonblank" }
        require(configured.messageName.isNotBlank() && configured.messageType.isNotBlank()) {
            "MRY reply '$id' needs a message name and type"
        }
        val body = try {
            HexFormat.of().parseHex(configured.bodyHex.filterNot(Char::isWhitespace))
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("MRY reply '$id' has invalid body hex", error)
        }
        MryReply(configured.messageName, configured.messageType, configured.messageCode, configured.subCode, body.toList())
            .also { codec.encode(it.header("", ""), body, maxMessageBytes) }
    }

    return anyOf {
        properties.rules.forEach { rule ->
            val within = rule.within.toKotlinDuration()
            val define: Expectations<MryReply>.() -> Unit = {
                rule.expect.forEach { expectation ->
                    val reply = expectation.reply?.let { id ->
                        HandshakeAction.Respond(
                            requireNotNull(replies[id]) { "Unknown MRY reply '$id' for ${expectation.messageType}" },
                        )
                    }
                    val action = if (expectation.echo) HandshakeAction.Echo else reply
                    expect(expectation.messageType, action)
                }
            }
            when (rule.kind) {
                MryHandshakeProperties.Kind.SEQUENCE -> {
                    require(rule.count == null) { "Sequence rules do not take a match count" }
                    sequence(within, define)
                }
                MryHandshakeProperties.Kind.AT_LEAST_DISTINCT -> {
                    val count = requireNotNull(rule.count) { "Distinct rules require a match count" }
                    atLeastDistinct(count, within, define)
                }
            }
        }
    }
}
