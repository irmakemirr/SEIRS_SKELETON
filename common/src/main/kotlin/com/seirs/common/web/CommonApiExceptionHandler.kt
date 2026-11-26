package com.seirs.common.web

import org.slf4j.LoggerFactory
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * [ApiException] türevlerini tek tip ProblemDetail yanıtına çevirir (status + detail).
 * Uygulama kendi @RestControllerAdvice'ını tanımlarsa, daha özel istisna eşleşmeleri ondan kazanır.
 */
@RestControllerAdvice
class CommonApiExceptionHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ApiException::class)
    fun handle(ex: ApiException): ProblemDetail {
        if (ex.status.is5xxServerError) log.warn("{}", ex.message, ex.cause)
        return ProblemDetail.forStatusAndDetail(ex.status, ex.message ?: ex.status.reasonPhrase)
    }
}
