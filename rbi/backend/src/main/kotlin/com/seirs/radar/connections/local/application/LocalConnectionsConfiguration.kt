package com.seirs.radar.connections.local.application

import com.seirs.messagecodec.ReferenceMessageCatalog
import com.seirs.messagecodec.ReferenceMessageCodec
import com.seirs.radar.connections.HandshakeSequenceProperties
import com.seirs.radar.connections.local.persistence.LocalConnectionStore
import com.seirs.radar.records.ingest.IngestProperties
import com.seirs.radar.records.ingest.RadarMessageIngestor
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import reactor.util.retry.Retry

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MryConnectionProperties::class, HandshakeSequenceProperties::class)
internal class LocalConnectionsConfiguration {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun localConnections(
        settings: MryConnectionProperties,
        handshakeSequence: HandshakeSequenceProperties,
        ingest: IngestProperties,
        ingestor: RadarMessageIngestor,
        store: LocalConnectionStore,
    ): LocalConnections {
        val codec = ReferenceMessageCodec()
        val catalog = ReferenceMessageCatalog.loadBundled(codec, ingest.maxMessageBytes)
        val tcp = LocalTcpConnection(settings, ingest.maxMessageBytes, ingestor, codec, catalog)
        val definitions = store.changes().concatMap {
            store.records.list().retryWhen(
                Retry.fixedDelay(Long.MAX_VALUE, settings.reconnectDelay)
                    .doBeforeRetry { log.warn("Could not load local connections: {}", it.failure().message) },
            )
        }
        return LocalConnections(definitions, tcp, handshakeSequence.compileLocal(catalog))
    }
}
