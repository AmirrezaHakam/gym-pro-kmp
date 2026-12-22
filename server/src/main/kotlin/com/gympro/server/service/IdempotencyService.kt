package com.gympro.server.service

import com.gympro.server.db.IdempotencyKeysTable
import com.gympro.server.plugins.AppException
import com.gympro.server.plugins.receiveBoundedBytes
import com.gympro.server.security.TokenHashUtil
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.application
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respondText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

class IdempotencyService(
    private val database: Database,
    @PublishedApi internal val json: Json,
) {
    @PublishedApi
    internal data class RequestScope(
        val staffId: String,
        val endpoint: String,
        val key: String,
        val requestHash: String,
    )

    @PublishedApi
    internal enum class State { IN_PROGRESS, COMPLETED, FAILED, AMBIGUOUS }

    @PublishedApi
    internal data class StoredResponse(val status: Int, val body: String)

    suspend inline fun <reified Req, reified Res> executeIdempotent(
        call: ApplicationCall,
        staffId: String,
        successStatus: HttpStatusCode = HttpStatusCode.OK,
        noinline afterCommit: (suspend (Res) -> Unit)? = null,
        crossinline block: (Req) -> Res,
    ) {
        val (scope, request) = readRequest<Req>(call, staffId)
        var freshResult: Res? = null
        val (status, body, fresh) = executeInTxWithFreshFlag(
            scope.key, scope.staffId, scope.endpoint, scope.requestHash, successStatus,
        ) {
            val result = block(request)
            freshResult = result
            json.encodeToString(result)
        }

        if (fresh && freshResult != null && afterCommit != null) {
            try {
                @Suppress("UNCHECKED_CAST")
                afterCommit(freshResult as Res)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                call.application.environment.log.warn("Idempotent mutation callback failed: {}", ex.javaClass.simpleName)
            }
        }
        call.respondStored(StoredResponse(status, body))
    }

    fun executeInTx(
        key: String,
        staffId: String,
        endpoint: String,
        requestHash: String,
        successStatus: HttpStatusCode,
        action: () -> String,
    ): Pair<Int, String> {
        val (status, body) = executeInTxWithFreshFlag(key, staffId, endpoint, requestHash, successStatus, action)
        return status to body
    }

    fun executeInTxWithFreshFlag(
        key: String,
        staffId: String,
        endpoint: String,
        requestHash: String,
        successStatus: HttpStatusCode,
        action: () -> String,
    ): Triple<Int, String, Boolean> = transaction(database) {
        val scope = RequestScope(staffId, endpoint, key, requestHash)
        if (!insertReservation(scope)) {
            val response = replay(scope)
            return@transaction Triple(response.status, response.body, false)
        }
        val response = StoredResponse(successStatus.value, action())
        updateReservation(scope, State.COMPLETED, response)
        Triple(response.status, response.body, true)
    }

    suspend inline fun <reified Req, reified Res> executeIdempotentOutsideTx(
        call: ApplicationCall,
        staffId: String,
        successStatus: HttpStatusCode = HttpStatusCode.OK,
        noinline outcomeIsUncertain: ((Res) -> Boolean)? = null,
        crossinline block: suspend (Req) -> Res,
    ) {
        val (scope, request) = readRequest<Req>(call, staffId)
        val existing = reserve(scope)
        if (existing != null) {
            call.respondStored(existing)
            return
        }

        val response = try {
            val result = block(request)
            val stored = StoredResponse(successStatus.value, json.encodeToString(result))
            val state = if (outcomeIsUncertain?.invoke(result) == true) State.AMBIGUOUS else State.COMPLETED
            finish(scope, state, stored)
            stored
        } catch (ex: AppException) {
            finishAfterError(scope, State.FAILED, StoredResponse(ex.status.value, json.encodeToString(ex.toResponse())), ex)
            throw ex
        } catch (ex: Exception) {
            finishAfterError(scope, State.AMBIGUOUS, null, ex)
            throw ex
        }
        call.respondStored(response)
    }

    // The production server holds the database lock before startup. A pending
    // reservation from a previous process may already have reached its provider.
    fun markInterruptedReservations() {
        transaction(database) {
            IdempotencyKeysTable.update({ IdempotencyKeysTable.state eq State.IN_PROGRESS.name }) {
                it[state] = State.AMBIGUOUS.name
            }
        }
    }

    @PublishedApi
    internal inline suspend fun <reified Req> readRequest(
        call: ApplicationCall,
        staffId: String,
    ): Pair<RequestScope, Req> {
        val key = call.request.headers["Idempotency-Key"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "IDEMPOTENCY_KEY_REQUIRED",
                messageFa = "هدر Idempotency-Key برای این عملیات الزامی است.",
            )
        val rawBody = call.receiveBoundedBytes(256 * 1024, "REQUEST_BODY_TOO_LARGE").decodeToString()
        val endpoint = "${call.request.httpMethod.value} ${call.request.path()}"
        val scope = RequestScope(staffId, endpoint, key, TokenHashUtil.sha256Hex("$endpoint|$rawBody"))
        val request: Req = try {
            val trimmed = rawBody.trim()
            if ((trimmed.isEmpty() || trimmed == "{}") && Req::class == Unit::class) {
                @Suppress("UNCHECKED_CAST")
                Unit as Req
            } else {
                json.decodeFromString(rawBody)
            }
        } catch (_: SerializationException) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_REQUEST_BODY",
                messageFa = "فرمت داده‌های ارسالی نامعتبر است.",
            )
        }
        return scope to request
    }

    @PublishedApi
    internal suspend fun ApplicationCall.respondStored(response: StoredResponse) {
        respondText(response.body, ContentType.Application.Json, HttpStatusCode.fromValue(response.status))
    }

    @PublishedApi
    internal fun reserve(scope: RequestScope): StoredResponse? = transaction(database) {
        if (insertReservation(scope)) null else replay(scope)
    }

    @PublishedApi
    internal fun finish(scope: RequestScope, state: State, response: StoredResponse?) {
        transaction(database) { updateReservation(scope, state, response) }
    }

    @PublishedApi
    internal fun finishAfterError(scope: RequestScope, state: State, response: StoredResponse?, original: Exception) {
        try {
            finish(scope, state, response)
        } catch (ex: Exception) {
            original.addSuppressed(ex)
        }
    }

    private fun insertReservation(scope: RequestScope): Boolean =
        IdempotencyKeysTable.insertIgnore {
            it[staffId] = scope.staffId
            it[endpoint] = scope.endpoint
            it[idempotencyKey] = scope.key
            it[requestHash] = scope.requestHash
            it[state] = State.IN_PROGRESS.name
            it[createdAtMs] = System.currentTimeMillis()
        }.insertedCount == 1

    private fun replay(scope: RequestScope): StoredResponse {
        val row = IdempotencyKeysTable.selectAll().where { scope.matches() }.single()
        if (row[IdempotencyKeysTable.requestHash] != scope.requestHash) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "IDEMPOTENCY_KEY_REUSED",
                messageFa = "کلید یکتای درخواست قبلاً با محتوای متفاوتی استفاده شده است.",
            )
        }
        val status = row[IdempotencyKeysTable.responseStatus]
        val body = row[IdempotencyKeysTable.responseBody]
        if (status != null && body != null) return StoredResponse(status, body)

        val pending = row[IdempotencyKeysTable.state] == State.IN_PROGRESS.name
        throw AppException(
            status = HttpStatusCode.Conflict,
            code = if (pending) "IDEMPOTENCY_IN_PROGRESS" else "IDEMPOTENCY_OUTCOME_UNKNOWN",
            messageFa = if (pending) "درخواست هنوز در حال پردازش است." else "نتیجه درخواست نامشخص است و نیاز به بررسی دارد.",
        )
    }

    private fun updateReservation(scope: RequestScope, newState: State, response: StoredResponse?) {
        val rows = IdempotencyKeysTable.update({
            scope.matches() and (IdempotencyKeysTable.state eq State.IN_PROGRESS.name)
        }) {
            it[state] = newState.name
            it[responseStatus] = response?.status
            it[responseBody] = response?.body
        }
        check(rows == 1) { "Expected one active idempotency reservation" }
    }

    private fun RequestScope.matches() =
        (IdempotencyKeysTable.staffId eq staffId) and
            (IdempotencyKeysTable.endpoint eq endpoint) and
            (IdempotencyKeysTable.idempotencyKey eq key)
}

fun HttpMethod.isMutating(): Boolean = this == HttpMethod.Post || this == HttpMethod.Put || this == HttpMethod.Patch || this == HttpMethod.Delete
