package com.gympro.server.service

import com.gympro.server.db.IdempotencyKeysTable
import com.gympro.server.plugins.AppException
import com.gympro.server.security.TokenHashUtil
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

class IdempotencyService(
    private val database: Database,
    @PublishedApi internal val json: Json,
) {
    /**
     * Executes [block] inside an Exposed transaction coupled with atomic idempotency_keys deduplication.
     * Ensures that duplicate retries with the same Idempotency-Key & payload return the exact prior
     * response without re-executing business mutations, while mismatched payloads return 422.
     */
    suspend inline fun <reified Req, reified Res> executeIdempotent(
        call: ApplicationCall,
        staffId: String,
        successStatus: HttpStatusCode = HttpStatusCode.OK,
        noinline afterCommit: (suspend (Res) -> Unit)? = null,
        crossinline block: (Req) -> Res,
    ) {
        val key = call.request.headers["Idempotency-Key"]?.trim()
        if (key.isNullOrEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "IDEMPOTENCY_KEY_REQUIRED",
                messageFa = "هدر Idempotency-Key برای این عملیات الزامی است.",
            )
        }

        val rawBody = call.receiveText()
        val endpoint = "${call.request.httpMethod.value} ${call.request.path()}"
        val requestHash = TokenHashUtil.sha256Hex("$endpoint|$rawBody")

        val decodedRequest: Req = try {
            val trimmed = rawBody.trim()
            if ((trimmed.isEmpty() || trimmed == "{}") && Req::class == Unit::class) {
                @Suppress("UNCHECKED_CAST")
                Unit as Req
            } else {
                json.decodeFromString(rawBody)
            }
        } catch (ex: Exception) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_REQUEST_BODY",
                messageFa = "فرمت داده‌های ارسالی نامعتبر است.",
            )
        }

        var freshResult: Res? = null
        val (statusToSend, jsonToSend, wasFresh) = executeInTxWithFreshFlag(
            key = key,
            staffId = staffId,
            endpoint = endpoint,
            requestHash = requestHash,
            successStatus = successStatus,
        ) {
            val result = block(decodedRequest)
            freshResult = result
            json.encodeToString(result)
        }

        if (wasFresh && freshResult != null && afterCommit != null) {
            runCatching { afterCommit(freshResult as Res) }
        }

        call.respondText(
            text = jsonToSend,
            contentType = ContentType.Application.Json,
            status = HttpStatusCode.fromValue(statusToSend),
        )
    }

    fun executeInTx(
        key: String,
        staffId: String,
        endpoint: String,
        requestHash: String,
        successStatus: HttpStatusCode,
        action: () -> String,
    ): Pair<Int, String> {
        val (status, body, _) = executeInTxWithFreshFlag(
            key = key,
            staffId = staffId,
            endpoint = endpoint,
            requestHash = requestHash,
            successStatus = successStatus,
            action = action,
        )
        return status to body
    }

    fun executeInTxWithFreshFlag(
        key: String,
        staffId: String,
        endpoint: String,
        requestHash: String,
        successStatus: HttpStatusCode,
        action: () -> String,
    ): Triple<Int, String, Boolean> {
        return transaction(database) {
            val existing = IdempotencyKeysTable
                .selectAll()
                .where { IdempotencyKeysTable.idempotencyKey eq key }
                .limit(1)
                .firstOrNull()

            if (existing != null) {
                val storedHash = existing[IdempotencyKeysTable.requestHash]
                if (storedHash != requestHash) {
                    throw AppException(
                        status = HttpStatusCode.UnprocessableEntity,
                        code = "IDEMPOTENCY_KEY_REUSED",
                        messageFa = "کلید یکتای درخواست قبلاً با محتوای متفاوتی استفاده شده است.",
                    )
                }
                return@transaction Triple(
                    existing[IdempotencyKeysTable.responseStatus],
                    existing[IdempotencyKeysTable.responseBody],
                    false,
                )
            }

            val responseBody = action()
            val statusCode = successStatus.value
            val nowMs = System.currentTimeMillis()

            IdempotencyKeysTable.insert {
                it[idempotencyKey] = key
                it[IdempotencyKeysTable.staffId] = staffId
                it[IdempotencyKeysTable.endpoint] = endpoint
                it[IdempotencyKeysTable.requestHash] = requestHash
                it[responseStatus] = statusCode
                it[IdempotencyKeysTable.responseBody] = responseBody
                it[createdAtMs] = nowMs
            }

            Triple(statusCode, responseBody, true)
        }
    }

    suspend inline fun <reified Req, reified Res> executeIdempotentOutsideTx(
        call: ApplicationCall,
        staffId: String,
        successStatus: HttpStatusCode = HttpStatusCode.OK,
        crossinline block: suspend (Req) -> Res,
    ) {
        val key = call.request.headers["Idempotency-Key"]?.trim()
        if (key.isNullOrEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "IDEMPOTENCY_KEY_REQUIRED",
                messageFa = "هدر Idempotency-Key برای این عملیات الزامی است.",
            )
        }

        val rawBody = call.receiveText()
        val endpoint = "${call.request.httpMethod.value} ${call.request.path()}"
        val requestHash = TokenHashUtil.sha256Hex("$endpoint|$rawBody")

        val decodedRequest: Req = try {
            val trimmed = rawBody.trim()
            if ((trimmed.isEmpty() || trimmed == "{}") && Req::class == Unit::class) {
                @Suppress("UNCHECKED_CAST")
                Unit as Req
            } else {
                json.decodeFromString(rawBody)
            }
        } catch (ex: Exception) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_REQUEST_BODY",
                messageFa = "فرمت داده‌های ارسالی نامعتبر است.",
            )
        }

        val existingPair = findExistingIdempotentResponse(key = key, requestHash = requestHash)
        if (existingPair != null) {
            call.respondText(
                text = existingPair.second,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.fromValue(existingPair.first),
            )
            return
        }

        val result = block(decodedRequest)
        val responseBody = json.encodeToString(result)
        val statusCode = successStatus.value
        storeIdempotentResponse(
            key = key,
            staffId = staffId,
            endpoint = endpoint,
            requestHash = requestHash,
            statusCode = statusCode,
            responseBody = responseBody,
        )

        call.respondText(
            text = responseBody,
            contentType = ContentType.Application.Json,
            status = successStatus,
        )
    }

    @PublishedApi
    internal fun findExistingIdempotentResponse(key: String, requestHash: String): Pair<Int, String>? {
        return transaction(database) {
            val existing = IdempotencyKeysTable
                .selectAll()
                .where { IdempotencyKeysTable.idempotencyKey eq key }
                .limit(1)
                .firstOrNull()
                ?: return@transaction null
            val storedHash = existing[IdempotencyKeysTable.requestHash]
            if (storedHash != requestHash) {
                throw AppException(
                    status = HttpStatusCode.UnprocessableEntity,
                    code = "IDEMPOTENCY_KEY_REUSED",
                    messageFa = "کلید یکتای درخواست قبلاً با محتوای متفاوتی استفاده شده است.",
                )
            }
            existing[IdempotencyKeysTable.responseStatus] to existing[IdempotencyKeysTable.responseBody]
        }
    }

    @PublishedApi
    internal fun storeIdempotentResponse(
        key: String,
        staffId: String,
        endpoint: String,
        requestHash: String,
        statusCode: Int,
        responseBody: String,
    ) {
        val nowMs = System.currentTimeMillis()
        transaction(database) {
            val stillMissing = IdempotencyKeysTable
                .selectAll()
                .where { IdempotencyKeysTable.idempotencyKey eq key }
                .limit(1)
                .firstOrNull() == null
            if (stillMissing) {
                IdempotencyKeysTable.insert {
                    it[idempotencyKey] = key
                    it[IdempotencyKeysTable.staffId] = staffId
                    it[IdempotencyKeysTable.endpoint] = endpoint
                    it[IdempotencyKeysTable.requestHash] = requestHash
                    it[responseStatus] = statusCode
                    it[IdempotencyKeysTable.responseBody] = responseBody
                    it[createdAtMs] = nowMs
                }
            }
        }
    }
}

fun HttpMethod.isMutating(): Boolean =
    this == HttpMethod.Post || this == HttpMethod.Put || this == HttpMethod.Patch || this == HttpMethod.Delete
