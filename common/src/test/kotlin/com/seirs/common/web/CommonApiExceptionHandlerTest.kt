package com.seirs.common.web

import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class CommonApiExceptionHandlerTest {

    private val handler = CommonApiExceptionHandler()

    @Test
    fun `maps api exceptions to problem detail with their status and message`() {
        val cases = listOf(
            BadRequestException("bad") to HttpStatus.BAD_REQUEST,
            NotFoundException("missing") to HttpStatus.NOT_FOUND,
            ConflictException("conflict") to HttpStatus.CONFLICT,
            UpstreamServiceException("rbi", "down") to HttpStatus.BAD_GATEWAY,
        )
        for ((ex, status) in cases) {
            val problem = handler.handle(ex)
            assertEquals(status.value(), problem.status)
            assertEquals(ex.message, problem.detail)
        }
    }

    @Test
    fun `subclasses keep base status`() {
        class RecordNotFound(id: String) : NotFoundException("Record not found: $id")
        assertEquals(404, handler.handle(RecordNotFound("42")).status)
    }
}
