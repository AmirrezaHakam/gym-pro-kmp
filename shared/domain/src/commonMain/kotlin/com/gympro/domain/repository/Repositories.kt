package com.gympro.domain.repository

import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.AccessScanResultDto
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.AdjustInventoryRequest
import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.BackupVerifyResponse
import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.LiveEventDto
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
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.dto.SmsLogsPageDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.StockInRequest
import com.gympro.domain.dto.SubscriptionWithFreezeDto
import com.gympro.domain.dto.SystemHealthDto
import com.gympro.domain.dto.SystemInfoDto
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.dto.UpdateProductRequest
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
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    suspend fun login(identifier: String, password: String, deviceId: String, deviceName: String): Result<AuthResponse>
    suspend fun refresh(refreshToken: String, deviceId: String): Result<RefreshResponse>
    suspend fun pinSwitch(targetStaffId: String, pin: String, deviceId: String): Result<AuthResponse>
    suspend fun listStaff(activeOnly: Boolean = true): Result<List<StaffSummaryDto>>
    suspend fun changePassword(request: ChangePasswordRequest): Result<StaffSummaryDto>
    suspend fun getSystemInfo(): Result<SystemInfoDto>
}

interface MemberRepository {
    suspend fun searchMembers(query: String = "", page: Int = 1, pageSize: Int = 25): Result<PagedResponse<MemberSummaryDto>>
    suspend fun getMemberDetail(memberId: String): Result<MemberDetailDto>
    suspend fun createMember(request: CreateMemberRequest, idempotencyKey: String): Result<MemberDetailDto>
    suspend fun updateMember(memberId: String, request: UpdateMemberRequest, idempotencyKey: String): Result<MemberDetailDto>
    suspend fun topUpWallet(memberId: String, request: WalletTopUpRequest, idempotencyKey: String): Result<WalletTopUpResponse>
    suspend fun getWalletLedger(memberId: String, page: Int = 1, pageSize: Int = 30): Result<PagedResponse<WalletLedgerEntry>>
    suspend fun settleDebt(memberId: String, request: DebtSettlementRequest, idempotencyKey: String): Result<DebtSettlementResponse>
    suspend fun getDebtLedger(memberId: String, page: Int = 1, pageSize: Int = 30): Result<PagedResponse<DebtLedgerEntry>>
    suspend fun uploadMemberPhoto(memberId: String, imageBytes: ByteArray, contentType: String): Result<Member>
    suspend fun getMemberPhotoBytes(memberId: String): Result<ByteArray?>
}

interface SubscriptionRepository {
    suspend fun listPlans(activeOnly: Boolean = true): Result<List<MembershipPlan>>
    suspend fun createPlan(request: CreatePlanRequest, idempotencyKey: String): Result<MembershipPlan>
    suspend fun updatePlan(planId: String, request: UpdatePlanRequest, idempotencyKey: String): Result<MembershipPlan>
    suspend fun createSubscription(request: CreateSubscriptionRequest, idempotencyKey: String): Result<CreateSubscriptionResponse>
    suspend fun freezeSubscription(subscriptionId: String, request: FreezeSubscriptionRequest, idempotencyKey: String): Result<SubscriptionWithFreezeDto>
    suspend fun unfreezeSubscription(subscriptionId: String, idempotencyKey: String): Result<SubscriptionWithFreezeDto>
}

interface CheckInRepository {
    suspend fun listActiveCheckIns(): Result<List<ActiveCheckInDto>>
    suspend fun checkIn(request: CreateCheckInRequest, idempotencyKey: String): Result<CheckInResultDto>
    suspend fun checkOut(checkInId: String, idempotencyKey: String): Result<CheckInResultDto>
    suspend fun voidCheckIn(checkInId: String, reason: String, idempotencyKey: String): Result<CheckInResultDto>
    suspend fun listLockers(zone: String? = null): Result<List<Locker>>
}

interface GateAndLockerRepository {
    suspend fun scanAccess(request: AccessScanRequest): Result<AccessScanResultDto>
    suspend fun listLockers(
        status: LockerStatus? = null,
        gender: LockerGender? = null,
        zone: String? = null,
    ): Result<List<LockerViewDto>>
    suspend fun createLocker(request: LockerCreateRequest): Result<LockerViewDto>
    suspend fun updateLocker(lockerId: String, request: LockerUpdateRequest): Result<LockerViewDto>
    suspend fun forceReleaseLocker(lockerId: String): Result<LockerViewDto>
}

interface BiometricRepository {
    suspend fun enrollBiometric(
        memberId: String,
        request: BiometricEnrollRequest,
    ): Result<BiometricCredentialSummaryDto>
    suspend fun listBiometrics(memberId: String): Result<List<BiometricCredentialSummaryDto>>
    suspend fun revokeBiometric(
        memberId: String,
        credentialId: String,
    ): Result<BiometricCredentialSummaryDto>
}

interface ProductRepository {
    suspend fun listProducts(
        query: String = "",
        category: String? = null,
        lowStockOnly: Boolean = false,
        activeOnly: Boolean = true,
    ): Result<List<Product>>
    suspend fun createProduct(request: CreateProductRequest, idempotencyKey: String): Result<Product>
    suspend fun updateProduct(productId: String, request: UpdateProductRequest, idempotencyKey: String): Result<Product>
    suspend fun stockIn(productId: String, request: StockInRequest, idempotencyKey: String): Result<Product>
    suspend fun adjustInventory(productId: String, request: AdjustInventoryRequest, idempotencyKey: String): Result<Product>
    suspend fun listMovements(productId: String? = null, page: Int = 1, pageSize: Int = 30): Result<PagedResponse<InventoryMovement>>
}

interface PosRepository {
    suspend fun checkout(request: PosCheckoutRequest, idempotencyKey: String): Result<Invoice>
    suspend fun listInvoices(
        shiftId: String? = null,
        memberId: String? = null,
        status: InvoiceStatus? = null,
        page: Int = 1,
        pageSize: Int = 25,
    ): Result<PagedResponse<Invoice>>
    suspend fun getInvoiceDetail(invoiceId: String): Result<Invoice>
    suspend fun voidInvoice(invoiceId: String, reason: String, idempotencyKey: String): Result<Invoice>
}

interface ShiftRepository {
    suspend fun getCurrentShift(): Result<ShiftDetailDto?>
    suspend fun openShift(request: OpenShiftRequest, idempotencyKey: String): Result<ShiftDetailDto>
    suspend fun closeShift(shiftId: String, request: CloseShiftRequest, idempotencyKey: String): Result<ShiftDetailDto>
    suspend fun listShifts(page: Int = 1, pageSize: Int = 20): Result<PagedResponse<ShiftSummaryDto>>
    suspend fun getShiftCashLedger(shiftId: String, page: Int = 1, pageSize: Int = 50): Result<PagedResponse<CashLedgerEntry>>
}

interface ExpenseRepository {
    suspend fun listExpenses(shiftId: String? = null, page: Int = 1, pageSize: Int = 50): Result<PagedResponse<Expense>>
    suspend fun createExpense(request: CreateExpenseRequest, idempotencyKey: String): Result<Expense>
}

interface DashboardRepository {
    suspend fun getSummary(fromMs: Long? = null, toMs: Long? = null): Result<OwnerDashboardDto>
    fun observeLiveEvents(): Flow<LiveEventDto>
}

interface AuditRepository {
    suspend fun listAuditLogs(
        page: Int = 1,
        pageSize: Int = 30,
        actionType: String? = null,
        severity: AuditSeverity? = null,
    ): Result<PagedResponse<AuditLog>>
    suspend fun verifyChain(): Result<AuditVerifyResponse>
}

interface AdminRepository {
    suspend fun triggerBackup(idempotencyKey: String): Result<BackupResponse>
    suspend fun verifyLatestBackup(): Result<BackupVerifyResponse>
    suspend fun getSystemHealth(): Result<SystemHealthDto>
}

interface ReportRepository {
    suspend fun getFinancialSummary(fromMs: Long? = null, toMs: Long? = null): Result<FinancialSummaryReportDto>
    suspend fun exportFinancialCsv(fromMs: Long? = null, toMs: Long? = null): Result<String>
    suspend fun exportInvoicesCsv(fromMs: Long? = null, toMs: Long? = null): Result<String>
}

interface RetentionSmsRepository {
    suspend fun getAtRiskMembers(): Result<List<AtRiskMemberDto>>
    suspend fun sendReminder(request: SendReminderRequest, idempotencyKey: String): Result<SmsLog>
    suspend fun listSmsLogs(page: Int = 1, pageSize: Int = 30): Result<SmsLogsPageDto>
}
