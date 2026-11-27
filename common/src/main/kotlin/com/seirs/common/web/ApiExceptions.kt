package com.seirs.common.web

import org.springframework.http.HttpStatus

/**
 * Tüm backend'lerde HTTP hata yanıtına (RFC 9457 ProblemDetail) dönüşen istisnaların tabanı.
 * [CommonApiExceptionHandler] tarafından [status] ve mesajla ProblemDetail'e çevrilir.
 * Ürüne özgü istisnalar bu sınıflardan türetilir (örn. RadarRecordNotFoundException : NotFoundException).
 */
abstract class ApiException(val status: HttpStatus, message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/** 400: istemci geçersiz parametre/gövde gönderdi. */
open class BadRequestException(message: String) : ApiException(HttpStatus.BAD_REQUEST, message)

/** 404: istenen kaynak yok. */
open class NotFoundException(message: String) : ApiException(HttpStatus.NOT_FOUND, message)

/** 409: kaynak mevcut durumla çakışıyor. */
open class ConflictException(message: String) : ApiException(HttpStatus.CONFLICT, message)

/** 502: bağımlı olunan başka bir servis (örn. RKB için RBI) hatalı yanıt verdi ya da erişilemedi. */
open class UpstreamServiceException(service: String, message: String, cause: Throwable? = null) :
    ApiException(HttpStatus.BAD_GATEWAY, "$service: $message", cause)
