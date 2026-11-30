package com.gympro.server.plugins

import com.gympro.domain.dto.ApiErrorDetail
import com.gympro.domain.dto.ApiErrorResponse
import io.ktor.http.HttpStatusCode

class AppException(
    val status: HttpStatusCode,
    val code: String,
    val messageFa: String,
    val details: Map<String, String> = emptyMap(),
) : RuntimeException("$code: $messageFa") {
    fun toResponse(): ApiErrorResponse = ApiErrorResponse(
        error = ApiErrorDetail(
            code = code,
            messageFa = messageFa,
            details = details,
        )
    )
}
