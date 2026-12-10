package com.seirs.radar.connections.http

import com.mongodb.reactivestreams.client.MongoClient
import com.seirs.radar.TestSupportConfig
import com.seirs.radar.connections.local.persistence.LocalConnectionStore
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.runBlocking
import org.bson.Document
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import reactor.test.StepVerifier
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSupportConfig::class)
class ConnectionCrudIT {
    @LocalServerPort private var port: Int = 0
    @Autowired private lateinit var mongoClient: MongoClient
    @Autowired private lateinit var mongo: ReactiveMongoTemplate
    private val client by lazy { WebTestClient.bindToServer().baseUrl("http://localhost:$port").build() }
    private val mapper = JsonMapper.builder().build()
    private val groups = listOf("local", "nodal", "external")
    private val fields = mapOf(
        "unitId" to "001", "name" to "Reference", "ip" to "127.0.0.1", "port" to 9100, "type" to "Radar 3", "sub-type" to "A",
    )

    @Test
    fun `each group supports CRUD and rejects IDs from other groups`() {
        val created = groups.associateWith { create(it) }
        try {
            created.forEach { (group, id) ->
                client.get().uri(path(group)).exchange().expectStatus().isOk
                    .expectBody().jsonPath("$[0].id").isEqualTo(id)
                    .jsonPath("$[0].unitId").isEqualTo("001")
                groups.filter { it != group }.forEach { other ->
                    client.get().uri(path(other) + "/$id").exchange().expectStatus().isNotFound
                }
                client.put().uri(path(group) + "/$id").bodyValue(fields + mapOf("unitId" to "002", "ip" to "::1", "sub-type" to "B"))
                    .exchange().expectStatus().isOk.expectBody().jsonPath("$['sub-type']").isEqualTo("B")
                    .jsonPath("$.id").isEqualTo(id)
                    .jsonPath("$.ip").isEqualTo("::1")
                client.get().uri(path(group) + "/$id").exchange()
                    .expectStatus().isOk.expectBody().jsonPath("$['sub-type']").isEqualTo("B")
                    .jsonPath("$.unitId").isEqualTo("002")
                client.post().uri(path(group)).bodyValue(fields + ("port" to 0)).exchange().expectStatus().isBadRequest
                    .expectBody().jsonPath("$.detail").isEqualTo("Port must be between 1 and 65535.")
                client.post().uri(path(group)).bodyValue(fields + ("ip" to "simulator")).exchange().expectStatus().isBadRequest
                    .expectBody().jsonPath("$.detail").isEqualTo("Enter a valid IPv4 or IPv6 address in the IP field.")
                client.post().uri(path(group)).bodyValue(fields + ("unitId" to " ")).exchange().expectStatus().isBadRequest
                    .expectBody().jsonPath("$.detail").isEqualTo("Unit ID is required.")
            }
        } finally {
            created.forEach { (group, id) -> delete(group, id) }
        }
        groups.forEach { group ->
            client.get().uri(path(group)).exchange().expectStatus().isOk.expectBody().json("[]")
        }
    }

    @Test
    fun `a legacy hostname must be replaced with an IP when editing`() {
        val id = UUID.randomUUID().toString()
        val legacy = Document("_id", id).append("name", "MRY-2").append("ip", "simulator")
            .append("port", 8001).append("type", "Radar2")
        runBlocking { mongo.insert(legacy, "local_connections").awaitSingle() }
        val endpoint = path("local") + "/$id"
        val edit = fields + mapOf("unitId" to "123", "name" to "MRY-2", "ip" to "simulator", "port" to 8001, "type" to "Radar 4")
        try {
            client.put().uri(endpoint).bodyValue(edit).exchange().expectStatus().isBadRequest
            client.put().uri(endpoint).bodyValue(edit + ("ip" to "different-host")).exchange().expectStatus().isBadRequest
            client.put().uri(endpoint).bodyValue(edit + ("ip" to "127.0.0.1")).exchange()
                .expectStatus().isOk.expectBody().jsonPath("$.ip").isEqualTo("127.0.0.1")
                .jsonPath("$.unitId").isEqualTo("123").jsonPath("$.type").isEqualTo("Radar 4")
            client.put().uri(endpoint).bodyValue(edit).exchange().expectStatus().isBadRequest
        } finally {
            delete("local", id)
        }
    }

    @Test
    fun `local connection details are read from REST and SSE carries status changes only`() {
        val events = client.get().uri(path("local") + "/events").accept(MediaType.TEXT_EVENT_STREAM)
            .exchange().expectStatus().isOk.returnResult(String::class.java).responseBody
        var created: String? = null
        var second: String? = null
        try {
            StepVerifier.create(events)
                .then { created = create("local") }
                .assertNext {
                    val row = mapper.readTree(it)
                    assertEquals(2, row.size())
                    assertEquals(created, row["id"].asString())
                    assertEquals("NOT_CONNECTED", row["status"].asString())
                }
                .then {
                    val endpoint = path("local") + "/${checkNotNull(created)}"
                    client.put().uri(endpoint).bodyValue(fields + ("name" to "Renamed")).exchange().expectStatus().isOk
                    client.get().uri(path("local")).exchange().expectStatus().isOk.expectBody()
                        .jsonPath("$[0].name").isEqualTo("Renamed")
                    second = create("local")
                }
                .assertNext {
                    val row = mapper.readTree(it)
                    assertEquals(2, row.size())
                    assertEquals(second, row["id"].asString())
                    assertEquals("NOT_CONNECTED", row["status"].asString())
                }
                .thenCancel()
                .verify(Duration.ofSeconds(10))
        } finally {
            created?.let { delete("local", it) }
            second?.let { delete("local", it) }
        }
    }

    @Test
    fun `empty local collection stays empty with a legacy MRY record present`(): Unit = runBlocking {
        val legacyMongo = ReactiveMongoTemplate(mongoClient, "connection_legacy_fixture")
        val legacyCollection = "mry_connection_settings"
        val legacyEndpoint = Document("_id", "mry").append("host", "localhost").append("port", 19102)
        try {
            legacyMongo.insert(legacyEndpoint, legacyCollection).awaitSingle()
            assertEquals(emptyList(), LocalConnectionStore(legacyMongo).records.list().awaitSingle())
        } finally {
            legacyMongo.dropCollection(legacyCollection).awaitSingleOrNull()
        }
    }

    private fun create(group: String): String {
        val response = client.post().uri(path(group)).bodyValue(fields).exchange()
            .expectStatus().isCreated.expectBody().returnResult()
        return mapper.readTree(response.responseBody)["id"].asString()
    }

    private fun delete(group: String, id: String) {
        client.delete().uri(path(group) + "/$id").exchange().expectStatus().isNoContent
    }

    private fun path(group: String): String = "/api/v1/$group-connections"
}
