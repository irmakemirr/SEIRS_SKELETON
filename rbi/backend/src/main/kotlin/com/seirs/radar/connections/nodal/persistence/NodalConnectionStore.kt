package com.seirs.radar.connections.nodal.persistence

import com.seirs.radar.connections.persistence.ConnectionStore
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.stereotype.Repository

@Repository
internal class NodalConnectionStore(mongo: ReactiveMongoTemplate) {
    val records = ConnectionStore(mongo, "nodal_connections")
}
