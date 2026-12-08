package com.seirs.radar.external.mry.handshake

import com.fasterxml.jackson.annotation.JsonProperty
import com.seirs.radar.parser.ReferenceMessageCodec
import com.seirs.radar.parser.ReferenceMessageHeader
import org.springframework.core.io.Resource
import tools.jackson.databind.ObjectMapper
import java.util.HexFormat

internal class SsmMessageCatalog(
    source: Resource,
    objectMapper: ObjectMapper,
    private val codec: ReferenceMessageCodec,
    private val maxMessageBytes: Int,
) {
    private val messages = source.inputStream.use { objectMapper.readValue(it, Array<SsmMessage>::class.java) }
    private val byId = messages.associateBy { it.id }
    private val byWireId = messages.associateBy { WireId(it.messageCode, it.subCode) }

    init {
        require(messages.isNotEmpty()) { "SSM message catalog is empty" }
        require(byId.size == messages.size) { "SSM message catalog contains duplicate message IDs" }
        require(byWireId.size == messages.size) { "SSM message catalog contains duplicate wire codes" }
    }

    fun identify(header: ReferenceMessageHeader): String? =
        byWireId[WireId(header.messageCode, header.subCode)]?.id

    fun requireMessage(id: String) {
        message(id)
    }

    fun encode(id: String, request: ReferenceMessageHeader): ByteArray =
        encode(message(id), request.radarId, request.radarType)

    fun validateResponse(id: String) {
        encode(message(id), "", "")
    }

    private fun message(id: String): SsmMessage =
        requireNotNull(byId[id]) { "Unknown SSM message ID '$id'" }

    private fun encode(message: SsmMessage, radarId: String, radarType: String): ByteArray {
        val header = ReferenceMessageHeader(
            messageName = message.messageName,
            messageType = message.messageType,
            messageCode = message.messageCode,
            subCode = message.subCode,
            direction = ReferenceMessageHeader.Direction.SENT,
            radarId = radarId,
            radarType = radarType,
        )
        return codec.encode(header, message.body, maxMessageBytes)
    }

    private data class WireId(val messageCode: Int, val subCode: Int?)
}

private data class SsmMessage(
    @JsonProperty("ssm-message-id") val id: String,
    val messageName: String,
    val messageType: String,
    val messageCode: Int,
    val subCode: Int? = null,
    val bodyHex: String = "",
) {
    init {
        require(id.isNotBlank()) { "SSM message ID must be nonblank" }
        require(messageName.isNotBlank() && messageType.isNotBlank()) {
            "SSM message '$id' needs a message name and type"
        }
    }

    val body: ByteArray = try {
        HexFormat.of().parseHex(bodyHex.filterNot(Char::isWhitespace))
    } catch (error: IllegalArgumentException) {
        throw IllegalArgumentException("SSM message '$id' has invalid body hex", error)
    }
}
