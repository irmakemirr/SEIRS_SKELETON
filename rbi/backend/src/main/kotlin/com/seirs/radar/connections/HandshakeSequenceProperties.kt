package com.seirs.radar.connections

import com.seirs.common.handshake.HandshakeProfileProperties
import com.seirs.common.handshake.HandshakeRule
import com.seirs.common.handshake.compileHandshakeRules
import com.seirs.messagecodec.ReferenceMessageCatalog
import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("handshake-sequence")
internal data class HandshakeSequenceProperties(
    val local: Map<String, Map<String, HandshakeProfileProperties>> = emptyMap(),
    val external: Map<String, Map<String, HandshakeProfileProperties>> = emptyMap(),
    val nodal: Map<String, Map<String, HandshakeProfileProperties>> = emptyMap(),
) {
    fun compileLocal(catalog: ReferenceMessageCatalog): Map<String, Map<String, List<HandshakeRule>>> =
        local.mapValues { (_, profiles) ->
            profiles.mapValues { (_, profile) ->
                compileHandshakeRules(profile, catalog::requireMessage, catalog::validateResponse)
            }
        }
}
