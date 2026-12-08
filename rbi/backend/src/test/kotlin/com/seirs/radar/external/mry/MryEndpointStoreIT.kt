package com.seirs.radar.external.mry

import com.seirs.radar.TestSupportConfig
import com.seirs.radar.external.mry.persistence.MryEndpointDocument
import com.seirs.radar.external.mry.persistence.MryEndpointStore
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import kotlin.test.assertEquals

@SpringBootTest
@Import(TestSupportConfig::class)
class MryEndpointStoreIT {
    @Autowired private lateinit var store: MryEndpointStore
    @Autowired private lateinit var settings: MryConnectionProperties
    @Autowired private lateinit var mongo: ReactiveMongoTemplate

    @Test
    fun `the persisted endpoint takes precedence over startup values`(): Unit = runBlocking {
        val initial = MryEndpoint(settings.initialHost, settings.initialPort)
        assertEquals(initial, store.current().awaitSingle())
        val changed = MryEndpoint("localhost", 19100)
        try {
            mongo.save(MryEndpointDocument("mry", changed.host, changed.port)).awaitSingle()
            val restartedStore = MryEndpointStore(mongo, settings.copy(initialPort = 19101))
            assertEquals(changed, store.current().awaitSingle())
            assertEquals(changed, restartedStore.current().awaitSingle())
        } finally {
            mongo.save(MryEndpointDocument("mry", initial.host, initial.port)).awaitSingle()
        }
    }
}
