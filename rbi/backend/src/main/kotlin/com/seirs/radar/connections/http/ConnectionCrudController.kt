package com.seirs.radar.connections.http

import com.fasterxml.jackson.annotation.JsonProperty
import com.seirs.common.web.BadRequestException
import com.seirs.radar.connections.external.persistence.ExternalConnectionStore
import com.seirs.radar.connections.local.persistence.LocalConnectionStore
import com.seirs.radar.connections.nodal.persistence.NodalConnectionStore
import com.seirs.radar.connections.persistence.ConnectionDocument
import com.seirs.radar.connections.persistence.ConnectionStore
import com.seirs.radar.network.toIpAddressOrNull
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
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
import org.springframework.web.bind.support.WebExchangeBindException
import org.springframework.web.server.ResponseStatusException
import reactor.core.publisher.Mono
import java.util.UUID

private const val INVALID_IP = "Enter a valid IPv4 or IPv6 address in the IP field."

internal data class ConnectionRequest(
    @field:NotBlank(message = "Unit ID is required.") val unitId: String,
    @field:NotBlank(message = "Name is required.") val name: String,
    @field:NotBlank(message = "IP address is required.") val ip: String,
    @field:Min(1, message = "Port must be between 1 and 65535.")
    @field:Max(65535, message = "Port must be between 1 and 65535.") val port: Int,
    @field:NotBlank(message = "Type is required.") val type: String,
    @param:JsonProperty("sub-type") val subType: String? = null,
) {
    fun toDocument(id: String): ConnectionDocument {
        val address = ip.trim()
        if (address.toIpAddressOrNull() == null) throw BadRequestException(INVALID_IP)
        return ConnectionDocument(
            id = id,
            unitId = unitId.trim(),
            name = name.trim(),
            ip = address,
            port = port,
            type = type.trim(),
            subType = subType?.trim()?.ifEmpty { null },
        )
    }
}

internal data class ConnectionView(
    val id: String,
    val unitId: String?,
    val name: String,
    val ip: String,
    val port: Int,
    val type: String,
    @get:JsonProperty("sub-type") val subType: String?,
) {
    constructor(record: ConnectionDocument) : this(
        record.id, record.unitId, record.name, record.ip, record.port, record.type, record.subType,
    )
}

@RestController
@RequestMapping("/api/v1/{group:local|nodal|external}-connections")
internal class ConnectionCrudController(
    private val local: LocalConnectionStore,
    private val nodal: NodalConnectionStore,
    private val external: ExternalConnectionStore,
) {
    @GetMapping
    fun list(@PathVariable group: String): Mono<List<ConnectionView>> =
        store(group).list().map { records -> records.map(::ConnectionView) }

    @GetMapping("/{id}")
    fun get(@PathVariable group: String, @PathVariable id: String): Mono<ConnectionView> =
        store(group).find(id).requireRecord().map(::ConnectionView)

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@PathVariable group: String, @Valid @RequestBody request: ConnectionRequest): Mono<ConnectionView> =
        store(group).create(request.toDocument(UUID.randomUUID().toString())).afterWrite(group).map(::ConnectionView)

    @PutMapping("/{id}")
    fun update(
        @PathVariable group: String,
        @PathVariable id: String,
        @Valid @RequestBody request: ConnectionRequest,
    ): Mono<ConnectionView> = store(group).update(request.toDocument(id)).afterWrite(group).map(::ConnectionView)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable group: String, @PathVariable id: String): Mono<Void> =
        store(group).delete(id).afterWrite(group).then()

    @ExceptionHandler(WebExchangeBindException::class)
    fun validationError(error: WebExchangeBindException): ProblemDetail {
        val detail = error.fieldErrors.mapNotNull { it.defaultMessage }.distinct().joinToString(" ")
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail)
    }

    private fun store(group: String): ConnectionStore = when (group) {
        "local" -> local.records
        "nodal" -> nodal.records
        "external" -> external.records
        else -> throw ResponseStatusException(HttpStatus.NOT_FOUND)
    }

    private fun Mono<ConnectionDocument>.afterWrite(group: String): Mono<ConnectionDocument> =
        requireRecord().doOnNext { if (group == "local") local.notifyChange() }

    private fun Mono<ConnectionDocument>.requireRecord(): Mono<ConnectionDocument> =
        switchIfEmpty(Mono.error(ResponseStatusException(HttpStatus.NOT_FOUND, "Connection not found")))
}
