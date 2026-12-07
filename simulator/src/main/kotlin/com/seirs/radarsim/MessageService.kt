package com.seirs.radarsim

import jakarta.annotation.PreDestroy
import kotlinx.coroutines.CancellationException
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class MessageNotFoundException(id: String) : RuntimeException("Message not found: $id")

@ConfigurationProperties("sim.presets")
data class MessagePresets(val messages: List<MessageDefinition> = emptyList())

/** Mesajın anlık durumu (API'ye dönen görünüm). */
data class MessageView(
    val id: String,
    val definition: MessageDefinition,
    val sizeBytes: Int,
    val preview: String,
    val sentCount: Long,
    val errorCount: Long,
    val lastSentAt: Instant?,
    val lastError: String?,
)

/** Stores message definitions and sends one frame or datagram per request. */
@Service
class MessageService(
    private val udp: UdpSender,
    private val tcpListener: TcpListener,
    presets: MessagePresets,
) {
    private val messages = ConcurrentHashMap<String, SimMessage>()

    init {
        presets.messages.forEach(::create)
    }

    private class SimMessage(val id: String, var definition: MessageDefinition, var encoded: ByteArray) {
        val sent = AtomicLong()
        val errors = AtomicLong()
        @Volatile var lastSentAt: Instant? = null
        @Volatile var lastError: String? = null
    }

    fun list(): List<MessageView> = messages.values.map { it.view() }.sortedBy { it.definition.name.lowercase() }

    fun get(id: String): MessageView = find(id).view()

    fun create(definition: MessageDefinition): MessageView {
        val message = SimMessage(UUID.randomUUID().toString(), definition, definition.encode())
        messages[message.id] = message
        return message.view()
    }

    fun update(id: String, definition: MessageDefinition): MessageView {
        val message = find(id)
        val encoded = definition.encode()
        synchronized(message) {
            message.definition = definition
            message.encoded = encoded
        }
        return message.view()
    }

    fun delete(id: String) {
        messages.remove(id) ?: throw MessageNotFoundException(id)
    }

    suspend fun sendOnce(id: String): MessageView {
        val message = find(id)
        val (definition, bytes) = synchronized(message) { message.definition to message.encoded }
        try {
            when (definition.protocol) {
                Protocol.TCP -> tcpListener.send(bytes)
                Protocol.UDP -> udp.send(bytes)
            }
            message.sent.incrementAndGet()
            message.lastSentAt = Instant.now()
            message.lastError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message.errors.incrementAndGet()
            val error = e.message ?: e.javaClass.simpleName
            message.lastError = error
            throw (e as? SendFailedException ?: SendFailedException(error, e))
        }
        return message.view()
    }

    private fun find(id: String) = messages[id] ?: throw MessageNotFoundException(id)

    private fun SimMessage.view(): MessageView {
        val (definition, encoded) = synchronized(this) { definition to encoded }
        return MessageView(
            id = id,
            definition = definition,
            sizeBytes = encoded.size,
            preview = Hex.encode(encoded, limit = 48),
            sentCount = sent.get(),
            errorCount = errors.get(),
            lastSentAt = lastSentAt,
            lastError = lastError,
        )
    }

    @PreDestroy
    fun shutdown() {
        udp.close()
    }
}

class SendFailedException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
