package com.seirs.radar.connections.external.persistence

import com.seirs.radar.connections.persistence.ConnectionStore
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.stereotype.Repository

@Repository
internal class ExternalConnectionStore(mongo: ReactiveMongoTemplate) {
    val records = ConnectionStore(mongo, "external_connections")
}
