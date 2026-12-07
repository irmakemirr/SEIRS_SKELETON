package com.seirs.radarsim

import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import reactor.netty.ChannelBindException

/** API gövdesi: mesaj tanımı (FIELDS modunda başlık alanları zorunlu, RAW modunda yok sayılır). */
data class MessageRequest(
    val name: String,
    val protocol: Protocol,
    val periodMs: Long,
    val mode: EncodingMode,
    val payloadHex: String = "",
    val radarId: String? = null,
    val radarType: String? = null,
    val messageName: String? = null,
    val messageType: String? = null,
    val messageCode: Int? = null,
    val subCode: Int? = null,
    val direction: Direction? = null,
) {
    fun toDefinition(): MessageDefinition {
        val header = if (mode == EncodingMode.FIELDS) {
            HeaderFields(
                radarId = radarId.orEmpty(),
                radarType = radarType.orEmpty(),
                messageName = messageName.orEmpty(),
                messageType = messageType.orEmpty(),
                messageCode = messageCode ?: throw InvalidMessageException("messageCode is required in FIELDS mode"),
                subCode = subCode,
                direction = direction ?: Direction.RECEIVED,
            )
        } else {
            null
        }
        return MessageDefinition(name.trim(), protocol, periodMs, mode, header, payloadHex)
    }
}

@RestController
@RequestMapping("/api")
class SimulatorController(
    private val messages: MessageService,
    private val target: TargetHolder,
    private val tcpListener: TcpListener,
    private val rbiStatus: RbiStatusClient,
) {
    @GetMapping("/tcp-listener")
    suspend fun tcpListenerStatus(): TcpListenerStatus {
        val status = tcpListener.status()
        if (!status.connected) return status
        val handshake = rbiStatus.handshakeComplete()
        val current = tcpListener.status()
        return if (current.connected) current.copy(handshakeComplete = handshake) else current
    }

    @PutMapping("/tcp-listener")
    suspend fun configureTcpListener(@RequestBody body: TcpListenerRequest): TcpListenerStatus =
        tcpListener.configure(body)

    @GetMapping("/target")
    fun getTarget(): Target = target.current

    @PutMapping("/target")
    fun setTarget(@RequestBody body: Target): Target {
        target.set(body)
        return target.current
    }

    @GetMapping("/messages")
    fun list(): List<MessageView> = messages.list()

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@RequestBody request: MessageRequest): MessageView = messages.create(request.toDefinition())

    @PutMapping("/messages/{id}")
    fun update(@PathVariable id: String, @RequestBody request: MessageRequest): MessageView =
        messages.update(id, request.toDefinition())

    @DeleteMapping("/messages/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: String) = messages.delete(id)

    @PostMapping("/messages/{id}/send")
    suspend fun sendOnce(@PathVariable id: String): MessageView = messages.sendOnce(id)
}

@RestControllerAdvice
class SimulatorExceptionHandler {
    @ExceptionHandler(ChannelBindException::class)
    fun bindFailed(e: ChannelBindException) =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message ?: "TCP port is unavailable")

    @ExceptionHandler(InvalidMessageException::class)
    fun invalid(e: InvalidMessageException) = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message ?: "Invalid message")

    @ExceptionHandler(MessageNotFoundException::class)
    fun notFound(e: MessageNotFoundException) = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message ?: "Not found")

    @ExceptionHandler(SendFailedException::class)
    fun sendFailed(e: SendFailedException) =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "Send failed: ${e.message}")
}
