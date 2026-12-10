package com.seirs.messagecodec

import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.io.InputStream
import java.util.HexFormat

class ReferenceMessageCatalog(
    source: InputStream,
    private val codec: ReferenceMessageCodec,
    private val maxMessageBytes: Int,
) {
    private val messages = source.use { catalogMapper.readValue(it, Array<MessageDefinition>::class.java) }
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

    private fun message(id: String): MessageDefinition =
        requireNotNull(byId[id]) { "Unknown SSM message ID '$id'" }

    private fun encode(message: MessageDefinition, radarId: String, radarType: String): ByteArray {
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

    companion object {
        private val catalogMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()

        fun loadBundled(codec: ReferenceMessageCodec, maxMessageBytes: Int): ReferenceMessageCatalog {
            val source = checkNotNull(ReferenceMessageCatalog::class.java.getResourceAsStream("SSM.json")) {
                "Bundled SSM message catalog is missing"
            }
            return ReferenceMessageCatalog(source, codec, maxMessageBytes)
        }
    }
}

private data class MessageDefinition(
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
