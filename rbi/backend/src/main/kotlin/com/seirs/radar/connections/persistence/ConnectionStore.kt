package com.seirs.radar.connections.persistence

import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.mapping.Field
import org.springframework.data.mongodb.core.mapping.FieldType
import org.springframework.data.mongodb.core.mapping.MongoId
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import reactor.core.publisher.Mono

internal data class ConnectionDocument(
    @MongoId(FieldType.STRING) val id: String,
    val name: String,
    val ip: String,
    val port: Int,
    val type: String,
    @Field("sub-type", write = Field.Write.ALWAYS) val subType: String? = null,
    val unitId: String? = null,
)

internal class ConnectionStore(private val mongo: ReactiveMongoTemplate, private val collection: String) {
    fun list(): Mono<List<ConnectionDocument>> =
        mongo.find(Query().with(Sort.by("name", "_id")), ConnectionDocument::class.java, collection).collectList()

    fun find(id: String): Mono<ConnectionDocument> = mongo.findById(id, ConnectionDocument::class.java, collection)

    fun create(connection: ConnectionDocument): Mono<ConnectionDocument> = mongo.insert(connection, collection)

    fun update(connection: ConnectionDocument): Mono<ConnectionDocument> = mongo.findAndModify(
        byId(connection.id),
        Update().set("name", connection.name).set("ip", connection.ip).set("port", connection.port)
            .set("type", connection.type).set("subType", connection.subType).set("unitId", connection.unitId),
        FindAndModifyOptions.options().returnNew(true),
        ConnectionDocument::class.java,
        collection,
    )

    fun delete(id: String): Mono<ConnectionDocument> =
        mongo.findAndRemove(byId(id), ConnectionDocument::class.java, collection)

    private fun byId(id: String): Query = Query.query(Criteria.where("id").`is`(id))
}
