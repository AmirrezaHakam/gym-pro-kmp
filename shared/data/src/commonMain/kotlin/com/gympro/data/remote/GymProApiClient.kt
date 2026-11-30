package com.gympro.data.remote

import com.gympro.data.storage.AppConfigStore
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateLockerRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PinSwitchRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.RefreshTokenRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.SubscriptionWithFreezeDto
import com.gympro.domain.dto.UpdateLockerRequest
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.dto.VoidCheckInRequest
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.Locker
import com.gympro.domain.model.MembershipPlan
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

class ApiException(
    val httpStatus: Int,
    val code: String,
    val messageFa: String,
    val details: Map<String, String> = emptyMap(),
    val isNetworkError: Boolean = false,
) : Exception(messageFa)

class GymProApiClient(
    private val httpClient: HttpClient,
    private val appConfigStore: AppConfigStore,
    private val json: Json,
) {
    private fun baseUrl(): String = appConfigStore.getServerBaseUrl().trimEnd('/')

    // --- Auth & Staff ---

    suspend fun login(request: LoginRequest): AuthResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun refresh(request: RefreshTokenRequest): RefreshResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun pinSwitch(request: PinSwitchRequest): AuthResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/auth/pin-switch") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun listStaff(activeOnly: Boolean = true): List<StaffSummaryDto> =
        executeJson<ItemsResponse<StaffSummaryDto>> {
            httpClient.get("${baseUrl()}/api/v1/staff") {
                parameter("activeOnly", activeOnly)
            }
        }.items

    suspend fun createStaff(
        request: CreateStaffRequest,
        idempotencyKey: String? = null,
    ): StaffSummaryDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/staff") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    // --- Shifts ---

    suspend fun getCurrentShift(): ShiftDetailDto? {
        val rawText = executeRawText {
            httpClient.get("${baseUrl()}/api/v1/shifts/current")
        }
        val trimmed = rawText.trim()
        return if (trimmed.isEmpty() || trimmed == "null") {
            null
        } else {
            json.decodeFromString<ShiftDetailDto>(trimmed)
        }
    }

    suspend fun openShift(
        request: OpenShiftRequest,
        idempotencyKey: String? = null,
    ): ShiftDetailDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/shifts/open") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun getShiftCashLedger(
        shiftId: String,
        page: Int = 1,
        pageSize: Int = 50,
    ): PagedResponse<CashLedgerEntry> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/shifts/$shiftId/cash-ledger") {
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    // --- Members ---

    suspend fun searchMembers(
        query: String = "",
        status: String = "ALL",
        hasDebt: Boolean? = null,
        page: Int = 1,
        pageSize: Int = 25,
    ): PagedResponse<MemberSummaryDto> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/members") {
                parameter("q", query)
                parameter("status", status)
                hasDebt?.let { parameter("hasDebt", it) }
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    suspend fun getMemberDetail(memberId: String): MemberDetailDto =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/members/$memberId")
        }

    suspend fun createMember(
        request: CreateMemberRequest,
        idempotencyKey: String? = null,
    ): MemberDetailDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/members") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun updateMember(
        memberId: String,
        request: UpdateMemberRequest,
        idempotencyKey: String? = null,
    ): MemberDetailDto =
        executeJson {
            httpClient.patch("${baseUrl()}/api/v1/members/$memberId") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    // --- Membership Plans & Subscriptions ---

    suspend fun listPlans(activeOnly: Boolean = true): List<MembershipPlan> =
        executeJson<ItemsResponse<MembershipPlan>> {
            httpClient.get("${baseUrl()}/api/v1/plans") {
                parameter("activeOnly", activeOnly)
            }
        }.items

    suspend fun createPlan(
        request: CreatePlanRequest,
        idempotencyKey: String? = null,
    ): MembershipPlan =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/plans") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun updatePlan(
        planId: String,
        request: UpdatePlanRequest,
        idempotencyKey: String? = null,
    ): MembershipPlan =
        executeJson {
            httpClient.patch("${baseUrl()}/api/v1/plans/$planId") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun createSubscription(
        request: CreateSubscriptionRequest,
        idempotencyKey: String? = null,
    ): CreateSubscriptionResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/subscriptions") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun freezeSubscription(
        subscriptionId: String,
        request: FreezeSubscriptionRequest,
        idempotencyKey: String? = null,
    ): SubscriptionWithFreezeDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/subscriptions/$subscriptionId/freeze") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun unfreezeSubscription(
        subscriptionId: String,
        idempotencyKey: String? = null,
    ): SubscriptionWithFreezeDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/subscriptions/$subscriptionId/unfreeze") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody("{}")
            }
        }

    // --- Lockers & Check-Ins ---

    suspend fun listLockers(zone: String? = null): List<Locker> =
        executeJson<ItemsResponse<Locker>> {
            httpClient.get("${baseUrl()}/api/v1/lockers") {
                zone?.takeIf { it.isNotBlank() }?.let { parameter("zone", it) }
            }
        }.items

    suspend fun createLocker(
        request: CreateLockerRequest,
        idempotencyKey: String? = null,
    ): Locker =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/lockers") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun updateLocker(
        lockerId: String,
        request: UpdateLockerRequest,
        idempotencyKey: String? = null,
    ): Locker =
        executeJson {
            httpClient.patch("${baseUrl()}/api/v1/lockers/$lockerId") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun listActiveCheckIns(): List<ActiveCheckInDto> =
        executeJson<ItemsResponse<ActiveCheckInDto>> {
            httpClient.get("${baseUrl()}/api/v1/check-ins/active")
        }.items

    suspend fun checkIn(
        request: CreateCheckInRequest,
        idempotencyKey: String? = null,
    ): CheckInResultDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/check-ins") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun checkOut(
        checkInId: String,
        idempotencyKey: String? = null,
    ): CheckInResultDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/check-ins/$checkInId/checkout") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody("{}")
            }
        }

    suspend fun voidCheckIn(
        checkInId: String,
        request: VoidCheckInRequest,
        idempotencyKey: String? = null,
    ): CheckInResultDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/check-ins/$checkInId/void") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    // --- Execution & Error Envelope Parsing ---

    private suspend inline fun <reified T> executeJson(
        crossinline call: suspend () -> HttpResponse,
    ): T {
        val rawText = executeRawText(call)
        return try {
            json.decodeFromString<T>(rawText)
        } catch (ex: Exception) {
            throw ApiException(
                httpStatus = 500,
                code = "DECODE_ERROR",
                messageFa = "خطا در پردازش پاسخ سرور.",
                isNetworkError = false,
            )
        }
    }

    private suspend inline fun executeRawText(
        crossinline call: suspend () -> HttpResponse,
    ): String {
        val response = try {
            call()
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            throw ApiException(
                httpStatus = 0,
                code = "NETWORK_OFFLINE",
                messageFa = "ارتباط با سرور برقرار نشد. وضعیت شبکه یا آدرس سرور را بررسی کنید.",
                isNetworkError = true,
            )
        }

        val bodyText = response.bodyAsText()
        if (response.status.isSuccess()) {
            return bodyText
        }

        val parsedError = runCatching {
            json.decodeFromString<ApiErrorResponse>(bodyText)
        }.getOrNull()

        if (parsedError != null) {
            throw ApiException(
                httpStatus = response.status.value,
                code = parsedError.error.code,
                messageFa = parsedError.error.messageFa,
                details = parsedError.error.details,
                isNetworkError = false,
            )
        }

        throw ApiException(
            httpStatus = response.status.value,
            code = "HTTP_${response.status.value}",
            messageFa = "خطای سرور (${response.status.value})",
            isNetworkError = false,
        )
    }
}
