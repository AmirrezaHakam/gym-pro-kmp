package com.gympro.domain.repository

import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.SubscriptionWithFreezeDto
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.Locker
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.Product

interface AuthRepository {
    suspend fun login(identifier: String, password: String, deviceId: String, deviceName: String): Result<AuthResponse>
    suspend fun refresh(refreshToken: String, deviceId: String): Result<RefreshResponse>
    suspend fun pinSwitch(targetStaffId: String, pin: String, deviceId: String): Result<AuthResponse>
    suspend fun listStaff(activeOnly: Boolean = true): Result<List<StaffSummaryDto>>
}

interface MemberRepository {
    suspend fun searchMembers(query: String = "", page: Int = 1, pageSize: Int = 25): Result<PagedResponse<MemberSummaryDto>>
    suspend fun getMemberDetail(memberId: String): Result<MemberDetailDto>
    suspend fun createMember(request: CreateMemberRequest, idempotencyKey: String): Result<MemberDetailDto>
    suspend fun updateMember(memberId: String, request: UpdateMemberRequest, idempotencyKey: String): Result<MemberDetailDto>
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

interface PosRepository {
    suspend fun listProducts(category: String? = null, activeOnly: Boolean = true): Result<List<Product>>
    suspend fun listInvoices(shiftId: String? = null, page: Int = 1, pageSize: Int = 25): Result<PagedResponse<Invoice>>
}

interface ShiftRepository {
    suspend fun getCurrentShift(): Result<ShiftDetailDto?>
    suspend fun openShift(request: OpenShiftRequest, idempotencyKey: String): Result<ShiftDetailDto>
    suspend fun getShiftCashLedger(shiftId: String, page: Int = 1, pageSize: Int = 50): Result<PagedResponse<CashLedgerEntry>>
}

interface AuditRepository {
    suspend fun listAuditLogs(page: Int = 1, pageSize: Int = 30): Result<PagedResponse<AuditLog>>
}
