package com.seirs.radar.connections.local.application

import com.seirs.common.ssm.ReferenceMessageCodec
import com.seirs.common.ssm.SsmMessageCatalog
import com.seirs.common.ssm.compileSsmHandshake
import com.seirs.radar.connections.local.persistence.LocalConnectionStore
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.ClassPathResource
import reactor.util.retry.Retry
import tools.jackson.databind.ObjectMapper

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MryConnectionProperties::class)
internal class LocalConnectionsConfiguration {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun localConnections(
        settings: MryConnectionProperties,
        ingest: IngestProperties,
        ingestor: RadarMessageIngestor,
        store: LocalConnectionStore,
        objectMapper: ObjectMapper,
    ): LocalConnections {
        val codec = ReferenceMessageCodec()
        val catalog = SsmMessageCatalog(ClassPathResource("SSM.json"), objectMapper, codec, ingest.maxMessageBytes)
        val referenceRules = compileSsmHandshake(settings.handshake, catalog)
        val tcp = LocalTcpConnection(settings, ingest.maxMessageBytes, ingestor, codec, catalog)
        val definitions = store.changes().concatMap {
            store.records.list().retryWhen(
                Retry.fixedDelay(Long.MAX_VALUE, settings.reconnectDelay)
                    .doBeforeRetry { log.warn("Could not load local connections: {}", it.failure().message) },
            )
        }
        return LocalConnections(definitions, tcp) { definition ->
            referenceRules.takeIf { definition.type == MRY_TYPE }
        }
    }
}
