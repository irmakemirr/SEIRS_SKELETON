package com.seirs.radar.external.mry.handshake

import com.seirs.common.handshake.Expectations
import com.seirs.common.handshake.HandshakeAction
import com.seirs.common.handshake.HandshakeRule
import com.seirs.common.handshake.anyOf
import com.seirs.radar.external.mry.MryConnection
import com.seirs.radar.external.mry.MryConnectionProperties
import com.seirs.radar.external.mry.persistence.MryEndpointStore
import com.seirs.radar.parser.ReferenceMessageCodec
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.ClassPathResource
import tools.jackson.databind.ObjectMapper
import java.time.Duration
import kotlin.time.toKotlinDuration

internal data class MryHandshakeProperties(val rules: List<Rule> = emptyList()) {
    enum class Kind { SEQUENCE, AT_LEAST_DISTINCT }

    data class Rule(
        val kind: Kind,
        val within: Duration,
        val expect: List<Expectation>,
        val count: Int? = null,
    )

    data class Expectation(
        val ssmMessageId: String,
        val replySsmMessageId: String? = null,
        val echo: Boolean = false,
    ) {
        init {
            require(!echo || replySsmMessageId == null) {
                "$ssmMessageId cannot configure both echo and an SSM response"
            }
        }
    }
}

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MryConnectionProperties::class)
internal class MryHandshakeConfiguration {
    @Bean
    fun mryConnection(
        settings: MryConnectionProperties,
        ingest: IngestProperties,
        ingestor: RadarMessageIngestor,
        endpointStore: MryEndpointStore,
        objectMapper: ObjectMapper,
    ): MryConnection {
        val codec = ReferenceMessageCodec()
        val catalog = SsmMessageCatalog(ClassPathResource("SSM.json"), objectMapper, codec, ingest.maxMessageBytes)
        val rules = compileHandshake(settings.handshake, catalog)
        return MryConnection(settings, endpointStore::current, ingest.maxMessageBytes, ingestor, codec, catalog, rules)
    }
}

internal fun compileHandshake(
    properties: MryHandshakeProperties,
    catalog: SsmMessageCatalog,
): List<HandshakeRule> = anyOf {
    properties.rules.forEach { rule ->
        val within = rule.within.toKotlinDuration()
        val define: Expectations.() -> Unit = {
            rule.expect.forEach { expectation ->
                catalog.requireMessage(expectation.ssmMessageId)
                val action = when {
                    expectation.echo -> HandshakeAction.Echo
                    expectation.replySsmMessageId != null -> {
                        catalog.validateResponse(expectation.replySsmMessageId)
                        HandshakeAction.Respond(expectation.replySsmMessageId)
                    }
                    else -> null
                }
                expect(expectation.ssmMessageId, action)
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
