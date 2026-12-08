package com.seirs.radar.external.mry.persistence

import com.seirs.radar.external.mry.MryConnectionProperties
import com.seirs.radar.external.mry.MryEndpoint
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Repository
import reactor.core.publisher.Mono

@Repository
internal class MryEndpointStore(
    private val mongo: ReactiveMongoTemplate,
    private val settings: MryConnectionProperties,
) {
    fun current(): Mono<MryEndpoint> =
        mongo.findById(ENDPOINT_ID, MryEndpointDocument::class.java)
            .switchIfEmpty(Mono.defer(::initialize))
            .map { MryEndpoint(it.host, it.port) }

    private fun initialize(): Mono<MryEndpointDocument> =
        mongo.findAndModify(
            Query.query(Criteria.where("_id").`is`(ENDPOINT_ID)),
            Update().setOnInsert("host", settings.initialHost).setOnInsert("port", settings.initialPort),
            FindAndModifyOptions.options().upsert(true).returnNew(true),
            MryEndpointDocument::class.java,
        )

    private companion object {
        const val ENDPOINT_ID = "mry"
    }
}

@Document("mry_connection_settings")
internal data class MryEndpointDocument(@Id val id: String, val host: String, val port: Int)
