package com.gympro.server.plugins

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentLength
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray

@PublishedApi
internal suspend fun ApplicationCall.receiveBoundedBytes(maxBytes: Int, code: String): ByteArray {
    fun tooLarge(): Nothing = throw AppException(
        status = HttpStatusCode.PayloadTooLarge,
        code = code,
        messageFa = "حجم بدنه درخواست بیش از حد مجاز است.",
        details = mapOf("maxBytes" to maxBytes.toString()),
    )

    if ((request.contentLength() ?: 0L) > maxBytes) tooLarge()
    val body = receiveChannel().readBuffer(maxBytes.toLong() + 1).readByteArray()
    if (body.size > maxBytes) tooLarge()
    return body
}
