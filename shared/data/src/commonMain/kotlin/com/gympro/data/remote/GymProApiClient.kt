package com.gympro.data.remote

import com.gympro.data.storage.AppConfigStore
import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.AccessScanResultDto
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.AdjustInventoryRequest
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.BackupVerifyResponse
import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.CreateLockerRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.ExpiringSubscriptionDto
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.LockerCreateRequest
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.LockerUpdateRequest
import com.gympro.domain.dto.LockerViewDto
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PinSwitchRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.RefreshTokenRequest
import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.dto.SmsLogsPageDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.StockInRequest
import com.gympro.domain.dto.SubscriptionWithFreezeDto
import com.gympro.domain.dto.SystemHealthDto
import com.gympro.domain.dto.SystemInfoDto
import com.gympro.domain.dto.UpdateLockerRequest
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.dto.UpdateProductRequest
import com.gympro.domain.dto.VoidCheckInRequest
import com.gympro.domain.dto.VoidInvoiceRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.dto.WalletTopUpResponse
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.Expense
import com.gympro.domain.model.InventoryMovement
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.Locker
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.Product
import com.gympro.domain.model.SmsLog
import com.gympro.domain.model.WalletLedgerEntry
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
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

    suspend fun changePassword(request: ChangePasswordRequest): StaffSummaryDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/auth/change-password") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun getSystemInfo(): SystemInfoDto =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/system/info")
        }

    suspend fun unlockStaff(
        staffId: String,
        idempotencyKey: String? = null,
    ): StaffSummaryDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/staff/$staffId/unlock") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody("{}")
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

    suspend fun uploadMemberPhoto(
        memberId: String,
        imageBytes: ByteArray,
        contentType: String,
    ): Member =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/members/$memberId/photo") {
                contentType(ContentType.parse(contentType))
                setBody(imageBytes)
            }
        }

    suspend fun getMemberPhotoBytes(memberId: String): ByteArray? {
        val response = try {
            httpClient.get("${baseUrl()}/api/v1/members/$memberId/photo")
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
        if (response.status == HttpStatusCode.NotFound) {
            return null
        }
        if (response.status.isSuccess()) {
            return response.readRawBytes()
        }
        val bodyText = response.bodyAsText()
        val parsedError = runCatching {
            json.decodeFromString<ApiErrorResponse>(bodyText)
        }.getOrNull()
        throw ApiException(
            httpStatus = response.status.value,
            code = parsedError?.error?.code ?: "HTTP_${response.status.value}",
            messageFa = parsedError?.error?.messageFa ?: "خطای سرور (${response.status.value})",
            details = parsedError?.error?.details ?: emptyMap(),
            isNetworkError = false,
        )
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

    suspend fun listLockers(
        status: LockerStatus? = null,
        gender: LockerGender? = null,
        zone: String? = null,
    ): List<LockerViewDto> =
        executeJson<ItemsResponse<LockerViewDto>> {
            httpClient.get("${baseUrl()}/api/v1/lockers") {
                status?.let { parameter("status", it.name) }
                gender?.let { parameter("gender", it.name) }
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

    // --- Phase 2: Biometrics & Lockers ---

    suspend fun scanAccess(request: AccessScanRequest): AccessScanResultDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/access/scan") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun createLocker(request: LockerCreateRequest): LockerViewDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/lockers") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun updateLocker(
        lockerId: String,
        request: LockerUpdateRequest,
    ): LockerViewDto =
        executeJson {
            httpClient.patch("${baseUrl()}/api/v1/lockers/$lockerId") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun forceReleaseLocker(lockerId: String): LockerViewDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/lockers/$lockerId/force-release") {
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
        }

    suspend fun enrollBiometric(
        memberId: String,
        request: BiometricEnrollRequest,
    ): BiometricCredentialSummaryDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/members/$memberId/biometrics") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun listBiometrics(memberId: String): List<BiometricCredentialSummaryDto> =
        executeJson<ItemsResponse<BiometricCredentialSummaryDto>> {
            httpClient.get("${baseUrl()}/api/v1/members/$memberId/biometrics")
        }.items

    suspend fun revokeBiometric(
        memberId: String,
        credentialId: String,
    ): BiometricCredentialSummaryDto =
        executeJson {
            httpClient.delete("${baseUrl()}/api/v1/members/$memberId/biometrics/$credentialId")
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

    // --- Member Wallet ---

    suspend fun topUpWallet(
        memberId: String,
        request: WalletTopUpRequest,
        idempotencyKey: String? = null,
    ): WalletTopUpResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/members/$memberId/wallet-topup") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun getWalletLedger(
        memberId: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): PagedResponse<WalletLedgerEntry> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/members/$memberId/wallet-ledger") {
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    suspend fun settleDebt(
        memberId: String,
        request: DebtSettlementRequest,
        idempotencyKey: String? = null,
    ): DebtSettlementResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/members/$memberId/debt-settlement") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun getDebtLedger(
        memberId: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): PagedResponse<DebtLedgerEntry> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/members/$memberId/debt-ledger") {
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    // --- Products & WAC Inventory ---

    suspend fun listProducts(
        query: String = "",
        category: String? = null,
        lowStockOnly: Boolean = false,
        activeOnly: Boolean = true,
    ): List<Product> =
        executeJson<ItemsResponse<Product>> {
            httpClient.get("${baseUrl()}/api/v1/products") {
                if (query.isNotBlank()) parameter("q", query)
                category?.takeIf { it.isNotBlank() }?.let { parameter("category", it) }
                if (lowStockOnly) parameter("lowStockOnly", true)
                parameter("activeOnly", activeOnly)
            }
        }.items

    suspend fun createProduct(
        request: CreateProductRequest,
        idempotencyKey: String? = null,
    ): Product =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/products") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun updateProduct(
        productId: String,
        request: UpdateProductRequest,
        idempotencyKey: String? = null,
    ): Product =
        executeJson {
            httpClient.patch("${baseUrl()}/api/v1/products/$productId") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun stockIn(
        productId: String,
        request: StockInRequest,
        idempotencyKey: String? = null,
    ): Product =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/products/$productId/stock-in") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun adjustInventory(
        productId: String,
        request: AdjustInventoryRequest,
        idempotencyKey: String? = null,
    ): Product =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/products/$productId/adjust") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun listMovements(
        productId: String? = null,
        page: Int = 1,
        pageSize: Int = 30,
    ): PagedResponse<InventoryMovement> =
        executeJson {
            val url = if (!productId.isNullOrBlank()) {
                "${baseUrl()}/api/v1/products/$productId/movements"
            } else {
                "${baseUrl()}/api/v1/inventory-movements"
            }
            httpClient.get(url) {
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    // --- POS & Invoices ---

    suspend fun posCheckout(
        request: PosCheckoutRequest,
        idempotencyKey: String? = null,
    ): Invoice =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/pos/checkout") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun listInvoices(
        shiftId: String? = null,
        memberId: String? = null,
        status: InvoiceStatus? = null,
        page: Int = 1,
        pageSize: Int = 25,
    ): PagedResponse<Invoice> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/invoices") {
                shiftId?.takeIf { it.isNotBlank() }?.let { parameter("shiftId", it) }
                memberId?.takeIf { it.isNotBlank() }?.let { parameter("memberId", it) }
                status?.let { parameter("status", it.name) }
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    suspend fun getInvoiceDetail(invoiceId: String): Invoice =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/invoices/$invoiceId")
        }

    suspend fun voidInvoice(
        invoiceId: String,
        request: VoidInvoiceRequest,
        idempotencyKey: String? = null,
    ): Invoice =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/invoices/$invoiceId/void") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    // --- Slice 3: Shift Close & History, Expenses, Dashboard, Audit & Backup ---

    suspend fun closeShift(
        shiftId: String,
        request: CloseShiftRequest,
        idempotencyKey: String? = null,
    ): ShiftDetailDto =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/shifts/$shiftId/close") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun listShifts(
        page: Int = 1,
        pageSize: Int = 20,
    ): PagedResponse<ShiftSummaryDto> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/shifts") {
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    suspend fun listExpenses(
        shiftId: String? = null,
        page: Int = 1,
        pageSize: Int = 50,
    ): PagedResponse<Expense> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/expenses") {
                shiftId?.takeIf { it.isNotBlank() }?.let { parameter("shiftId", it) }
                parameter("page", page)
                parameter("pageSize", pageSize)
            }
        }

    suspend fun createExpense(
        request: CreateExpenseRequest,
        idempotencyKey: String? = null,
    ): Expense =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/expenses") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun getDashboardSummary(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): OwnerDashboardDto =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/dashboard/summary") {
                fromMs?.let { parameter("fromMs", it) }
                toMs?.let { parameter("toMs", it) }
            }
        }

    suspend fun listExpiringSubscriptions(withinDays: Int = 7): List<ExpiringSubscriptionDto> =
        executeJson<ItemsResponse<ExpiringSubscriptionDto>> {
            httpClient.get("${baseUrl()}/api/v1/subscriptions/expiring") {
                parameter("withinDays", withinDays)
            }
        }.items

    suspend fun listAuditLogs(
        page: Int = 1,
        pageSize: Int = 30,
        actionType: String? = null,
        severity: AuditSeverity? = null,
    ): PagedResponse<AuditLog> =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/audit-logs") {
                parameter("page", page)
                parameter("pageSize", pageSize)
                actionType?.takeIf { it.isNotBlank() }?.let { parameter("actionType", it) }
                severity?.let { parameter("severity", it.name) }
            }
        }

    suspend fun verifyAuditChain(): AuditVerifyResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/audit-logs/verify") {
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
        }

    suspend fun triggerBackup(idempotencyKey: String? = null): BackupResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/admin/backup") {
                idempotencyKey?.let { header("Idempotency-Key", it) }
            }
        }

    suspend fun verifyLatestBackup(): BackupVerifyResponse =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/admin/backup/verify-latest")
        }

    suspend fun getSystemHealth(): SystemHealthDto =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/admin/health")
        }

    // --- Reports & CSV Exports (v1.2.0) ---

    suspend fun getFinancialSummary(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): FinancialSummaryReportDto =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/reports/financial-summary") {
                fromMs?.let { parameter("fromMs", it) }
                toMs?.let { parameter("toMs", it) }
            }
        }

    suspend fun exportFinancialCsv(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): String =
        executeRawText {
            httpClient.get("${baseUrl()}/api/v1/reports/export/financial.csv") {
                fromMs?.let { parameter("fromMs", it) }
                toMs?.let { parameter("toMs", it) }
            }
        }

    suspend fun exportInvoicesCsv(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): String =
        executeRawText {
            httpClient.get("${baseUrl()}/api/v1/reports/export/invoices.csv") {
                fromMs?.let { parameter("fromMs", it) }
                toMs?.let { parameter("toMs", it) }
            }
        }

    // --- Tier 1: Churn Radar & Iranian SMS Panel (v1.4.0) ---

    suspend fun getAtRiskMembers(): List<AtRiskMemberDto> =
        executeJson<ItemsResponse<AtRiskMemberDto>> {
            httpClient.get("${baseUrl()}/api/v1/retention/at-risk")
        }.items

    suspend fun sendReminder(
        request: SendReminderRequest,
        idempotencyKey: String? = null,
    ): SmsLog =
        executeJson {
            httpClient.post("${baseUrl()}/api/v1/sms/send-reminder") {
                contentType(ContentType.Application.Json)
                idempotencyKey?.let { header("Idempotency-Key", it) }
                setBody(request)
            }
        }

    suspend fun listSmsLogs(
        page: Int = 1,
        pageSize: Int = 30,
    ): SmsLogsPageDto =
        executeJson {
            httpClient.get("${baseUrl()}/api/v1/sms/logs") {
                parameter("page", page)
                parameter("pageSize", pageSize)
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

        val retryAfter = response.headers["Retry-After"]?.trim()?.takeIf { it.isNotEmpty() }

        if (parsedError != null) {
            val details = if (retryAfter != null && "retryAfterSeconds" !in parsedError.error.details) {
                parsedError.error.details + ("retryAfterSeconds" to retryAfter)
            } else {
                parsedError.error.details
            }
            throw ApiException(
                httpStatus = response.status.value,
                code = parsedError.error.code,
                messageFa = parsedError.error.messageFa,
                details = details,
                isNetworkError = false,
            )
        }

        throw ApiException(
            httpStatus = response.status.value,
            code = "HTTP_${response.status.value}",
            messageFa = "خطای سرور (${response.status.value})",
            details = if (retryAfter != null) mapOf("retryAfterSeconds" to retryAfter) else emptyMap(),
            isNetworkError = false,
        )
    }
}
