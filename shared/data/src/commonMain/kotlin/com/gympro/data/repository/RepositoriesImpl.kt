package com.gympro.data.repository

import com.gympro.data.local.GymLocalCache
import com.gympro.data.remote.ApiException
import com.gympro.data.remote.GymProApiClient
import com.gympro.data.remote.LiveMetricsSocketClient
import com.gympro.data.remote.clearCachedBearerTokens
import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.TokenSession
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
import com.gympro.domain.dto.CreateLockerRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.LiveEventDto
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.LockerCreateRequest
import com.gympro.domain.dto.LockerGender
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
import com.gympro.domain.dto.LockerStatus as LockerStatusDto
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.Expense
import com.gympro.domain.model.InventoryMovement
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.Product
import com.gympro.domain.model.SmsLog
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.repository.AdminRepository
import com.gympro.domain.repository.AuditRepository
import com.gympro.domain.repository.AuthRepository
import com.gympro.domain.repository.BiometricRepository
import com.gympro.domain.repository.CheckInRepository
import com.gympro.domain.repository.GateAndLockerRepository
import com.gympro.domain.repository.DashboardRepository
import com.gympro.domain.repository.ExpenseRepository
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.PosRepository
import com.gympro.domain.repository.ProductRepository
import com.gympro.domain.repository.ReportRepository
import com.gympro.domain.repository.RetentionSmsRepository
import com.gympro.domain.repository.ShiftRepository
import com.gympro.domain.repository.SubscriptionRepository
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

interface StaffAdminRepository {
    suspend fun createStaff(request: CreateStaffRequest, idempotencyKey: String): Result<StaffSummaryDto>
    suspend fun unlockStaff(staffId: String, idempotencyKey: String): Result<StaffSummaryDto>
    fun logout()
}

interface LockerAdminRepository {
    suspend fun createLocker(request: CreateLockerRequest, idempotencyKey: String): Result<Locker>
    suspend fun updateLocker(lockerId: String, request: UpdateLockerRequest, idempotencyKey: String): Result<Locker>
}

class AuthRepositoryImpl(
    private val api: GymProApiClient,
    private val httpClient: HttpClient,
    private val sessionManager: SessionManager,
    private val appConfigStore: AppConfigStore,
) : AuthRepository, StaffAdminRepository {

    override suspend fun login(
        identifier: String,
        password: String,
        deviceId: String,
        deviceName: String,
    ): Result<AuthResponse> = executeOnline(sessionManager) {
        val serverBaseUrl = appConfigStore.getServerBaseUrl()
        val resp = api.login(
            LoginRequest(
                identifier = identifier,
                password = password,
                deviceId = deviceId,
                deviceName = deviceName,
            )
        )
        sessionManager.onAuthenticated(
            TokenSession(
                accessToken = resp.accessToken,
                refreshToken = resp.refreshToken,
                expiresAtMs = resp.expiresAtMs,
                staff = resp.staff,
                deviceId = deviceId,
                serverBaseUrl = serverBaseUrl,
            )
        )
        httpClient.clearCachedBearerTokens()
        resp
    }

    override suspend fun refresh(refreshToken: String, deviceId: String): Result<RefreshResponse> =
        executeOnline(sessionManager) {
            api.refresh(RefreshTokenRequest(refreshToken = refreshToken, deviceId = deviceId))
        }

    override suspend fun pinSwitch(
        targetStaffId: String,
        pin: String,
        deviceId: String,
    ): Result<AuthResponse> = executeOnline(sessionManager) {
        val serverBaseUrl = appConfigStore.getServerBaseUrl()
        val resp = api.pinSwitch(
            PinSwitchRequest(
                targetStaffId = targetStaffId,
                pin = pin,
                deviceId = deviceId,
            )
        )
        sessionManager.onAuthenticated(
            TokenSession(
                accessToken = resp.accessToken,
                refreshToken = resp.refreshToken,
                expiresAtMs = resp.expiresAtMs,
                staff = resp.staff,
                deviceId = deviceId,
                serverBaseUrl = serverBaseUrl,
            )
        )
        httpClient.clearCachedBearerTokens()
        resp
    }

    override suspend fun listStaff(activeOnly: Boolean): Result<List<StaffSummaryDto>> =
        executeOnline(sessionManager) {
            api.listStaff(activeOnly)
        }

    override suspend fun createStaff(
        request: CreateStaffRequest,
        idempotencyKey: String,
    ): Result<StaffSummaryDto> = executeOnline(sessionManager) {
        api.createStaff(request, idempotencyKey)
    }

    override suspend fun unlockStaff(
        staffId: String,
        idempotencyKey: String,
    ): Result<StaffSummaryDto> = executeOnline(sessionManager) {
        api.unlockStaff(staffId, idempotencyKey)
    }

    override suspend fun changePassword(request: ChangePasswordRequest): Result<StaffSummaryDto> =
        executeOnline(sessionManager) {
            val updated = api.changePassword(request)
            sessionManager.updateStaff(updated)
            httpClient.clearCachedBearerTokens()
            updated
        }

    override suspend fun getSystemInfo(): Result<SystemInfoDto> =
        executeOnline(sessionManager) {
            api.getSystemInfo()
        }

    override fun logout() {
        httpClient.clearCachedBearerTokens()
        sessionManager.onLoggedOut()
    }

    fun defaultDeviceId(): String = appConfigStore.getOrCreateDeviceId()
    fun defaultDeviceName(): String = appConfigStore.getDeviceName()
}

class ShiftRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : ShiftRepository {

    override suspend fun getCurrentShift(): Result<ShiftDetailDto?> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.getCurrentShift()
            sessionManager.markOnline()
            if (remote == null) {
                operationCache.clearCurrentShift()
            } else {
                operationCache.saveCurrentShift(remote)
            }
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                Result.success(operationCache.getCurrentShift())
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun openShift(
        request: OpenShiftRequest,
        idempotencyKey: String,
    ): Result<ShiftDetailDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val opened = api.openShift(request, idempotencyKey)
        operationCache.saveCurrentShift(opened)
        opened
    }

    override suspend fun closeShift(
        shiftId: String,
        request: CloseShiftRequest,
        idempotencyKey: String,
    ): Result<ShiftDetailDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val closed = api.closeShift(shiftId, request, idempotencyKey)
        operationCache.clearCurrentShift()
        closed
    }

    override suspend fun listShifts(
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<ShiftSummaryDto>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listShifts(page, pageSize)
            sessionManager.markOnline()
            operationCache.upsertShiftHistory(remote.items)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val safePage = page.coerceAtLeast(1)
                val safeSize = pageSize.coerceIn(1, 100)
                val offset = (safePage - 1) * safeSize
                val cached = operationCache.listShiftHistory(safeSize, offset)
                val total = operationCache.countShiftHistory()
                Result.success(PagedResponse(items = cached, page = safePage, pageSize = safeSize, totalCount = total))
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun getShiftCashLedger(
        shiftId: String,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<CashLedgerEntry>> = executeOnline(sessionManager) {
        api.getShiftCashLedger(shiftId, page, pageSize)
    }
}

class MemberRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : MemberRepository {

    override suspend fun searchMembers(
        query: String,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<MemberSummaryDto>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.searchMembers(query = query, page = page, pageSize = pageSize)
            sessionManager.markOnline()
            operationCache.upsertMembers(remote.items.map { it.member })
            val activeSubs = remote.items.mapNotNull { it.activeSubscription }
            if (activeSubs.isNotEmpty()) {
                operationCache.upsertSubscriptions(activeSubs)
            }
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val safePage = page.coerceAtLeast(1)
                val safeSize = pageSize.coerceIn(1, 100)
                val offset = (safePage - 1) * safeSize
                val members = operationCache.searchMembers(query.trim(), safeSize, offset)
                val total = operationCache.countMembers(query.trim())
                val summaries = members.map { member ->
                    val subs = operationCache.getSubscriptionsByMemberId(member.id)
                    val activeSub = subs.firstOrNull {
                        it.status == SubscriptionStatus.ACTIVE || it.status == SubscriptionStatus.FROZEN
                    }
                    MemberSummaryDto(member = member, activeSubscription = activeSub)
                }
                Result.success(
                    PagedResponse(
                        items = summaries,
                        page = safePage,
                        pageSize = safeSize,
                        totalCount = total,
                    )
                )
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun getMemberDetail(memberId: String): Result<MemberDetailDto> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.getMemberDetail(memberId)
            sessionManager.markOnline()
            operationCache.upsertMember(remote.member)
            operationCache.upsertSubscriptions(remote.subscriptions)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val cachedMember = operationCache.getMemberById(memberId)
                if (cachedMember != null) {
                    val subs = operationCache.getSubscriptionsByMemberId(memberId)
                    Result.success(
                        MemberDetailDto(
                            member = cachedMember,
                            subscriptions = subs,
                            recentCheckIns = emptyList(),
                        )
                    )
                } else {
                    Result.failure(ex)
                }
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun createMember(
        request: CreateMemberRequest,
        idempotencyKey: String,
    ): Result<MemberDetailDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val created = api.createMember(request, idempotencyKey)
        operationCache.upsertMember(created.member)
        created
    }

    override suspend fun updateMember(
        memberId: String,
        request: UpdateMemberRequest,
        idempotencyKey: String,
    ): Result<MemberDetailDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val updated = api.updateMember(memberId, request, idempotencyKey)
        operationCache.upsertMember(updated.member)
        operationCache.upsertSubscriptions(updated.subscriptions)
        updated
    }

    override suspend fun topUpWallet(
        memberId: String,
        request: WalletTopUpRequest,
        idempotencyKey: String,
    ): Result<WalletTopUpResponse> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val resp = api.topUpWallet(memberId, request, idempotencyKey)
        operationCache.getMemberById(memberId)?.let { cached ->
            operationCache.upsertMember(cached.copy(walletBalanceToman = resp.newBalanceToman))
        }
        resp
    }

    override suspend fun getWalletLedger(
        memberId: String,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<WalletLedgerEntry>> = executeOnline(sessionManager) {
        api.getWalletLedger(memberId, page, pageSize)
    }

    override suspend fun settleDebt(
        memberId: String,
        request: DebtSettlementRequest,
        idempotencyKey: String,
    ): Result<DebtSettlementResponse> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val resp = api.settleDebt(memberId, request, idempotencyKey)
        operationCache.upsertMember(resp.member)
        resp
    }

    override suspend fun getDebtLedger(
        memberId: String,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<DebtLedgerEntry>> = executeOnline(sessionManager) {
        api.getDebtLedger(memberId, page, pageSize)
    }

    override suspend fun uploadMemberPhoto(
        memberId: String,
        imageBytes: ByteArray,
        contentType: String,
    ): Result<Member> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val updated = api.uploadMemberPhoto(memberId, imageBytes, contentType)
        operationCache.upsertMember(updated)
        updated
    }

    override suspend fun getMemberPhotoBytes(memberId: String): Result<ByteArray?> =
        executeOnline(sessionManager) {
            api.getMemberPhotoBytes(memberId)
        }
}

class SubscriptionRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : SubscriptionRepository {

    override suspend fun listPlans(activeOnly: Boolean): Result<List<MembershipPlan>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listPlans(activeOnly)
            sessionManager.markOnline()
            operationCache.upsertPlans(remote)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                Result.success(operationCache.listPlans(activeOnly))
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun createPlan(
        request: CreatePlanRequest,
        idempotencyKey: String,
    ): Result<MembershipPlan> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val plan = api.createPlan(request, idempotencyKey)
        operationCache.upsertPlan(plan)
        plan
    }

    override suspend fun updatePlan(
        planId: String,
        request: UpdatePlanRequest,
        idempotencyKey: String,
    ): Result<MembershipPlan> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val plan = api.updatePlan(planId, request, idempotencyKey)
        operationCache.upsertPlan(plan)
        plan
    }

    override suspend fun createSubscription(
        request: CreateSubscriptionRequest,
        idempotencyKey: String,
    ): Result<CreateSubscriptionResponse> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val resp = api.createSubscription(request, idempotencyKey)
        operationCache.upsertSubscription(resp.subscription)
        resp
    }

    override suspend fun freezeSubscription(
        subscriptionId: String,
        request: FreezeSubscriptionRequest,
        idempotencyKey: String,
    ): Result<SubscriptionWithFreezeDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val resp = api.freezeSubscription(subscriptionId, request, idempotencyKey)
        operationCache.upsertSubscription(resp.subscription)
        resp
    }

    override suspend fun unfreezeSubscription(
        subscriptionId: String,
        idempotencyKey: String,
    ): Result<SubscriptionWithFreezeDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val resp = api.unfreezeSubscription(subscriptionId, idempotencyKey)
        operationCache.upsertSubscription(resp.subscription)
        resp
    }
}

class CheckInRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : CheckInRepository, LockerAdminRepository {

    override suspend fun listActiveCheckIns(): Result<List<ActiveCheckInDto>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listActiveCheckIns()
            sessionManager.markOnline()
            operationCache.clearActiveCheckIns()
            operationCache.upsertActiveCheckIns(remote)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                Result.success(operationCache.listActiveCheckIns())
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun checkIn(
        request: CreateCheckInRequest,
        idempotencyKey: String,
    ): Result<CheckInResultDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val result = api.checkIn(request, idempotencyKey)
        operationCache.upsertSubscription(result.subscription)
        result.locker?.let { operationCache.upsertLocker(it) }
        val memberCode = operationCache.getMemberById(result.checkIn.memberId)?.memberCode ?: ""
        operationCache.upsertActiveCheckIn(
            ActiveCheckInDto(
                checkIn = result.checkIn,
                memberName = result.memberName,
                memberCode = memberCode,
                lockerNumber = result.locker?.lockerNumber,
                remainingSessions = result.subscription.remainingSessions,
                effectiveEndsAtMs = result.subscription.effectiveEndsAtMs,
                hasPhoto = result.hasPhoto,
            )
        )
        result
    }

    override suspend fun checkOut(
        checkInId: String,
        idempotencyKey: String,
    ): Result<CheckInResultDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val result = api.checkOut(checkInId, idempotencyKey)
        operationCache.deleteActiveCheckInById(checkInId)
        result.locker?.let { operationCache.upsertLocker(it) }
        result
    }

    override suspend fun voidCheckIn(
        checkInId: String,
        reason: String,
        idempotencyKey: String,
    ): Result<CheckInResultDto> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val result = api.voidCheckIn(checkInId, VoidCheckInRequest(reason), idempotencyKey)
        operationCache.deleteActiveCheckInById(checkInId)
        operationCache.upsertSubscription(result.subscription)
        result.locker?.let { operationCache.upsertLocker(it) }
        result
    }

    override suspend fun listLockers(zone: String?): Result<List<Locker>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listLockers(zone = zone).map { it.toLegacyLocker() }
            sessionManager.markOnline()
            if (zone.isNullOrBlank()) {
                operationCache.clearLockers()
            }
            operationCache.upsertLockers(remote)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                Result.success(operationCache.listLockers(zone))
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun createLocker(
        request: CreateLockerRequest,
        idempotencyKey: String,
    ): Result<Locker> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val locker = api.createLocker(request, idempotencyKey)
        operationCache.upsertLocker(locker)
        locker
    }

    override suspend fun updateLocker(
        lockerId: String,
        request: UpdateLockerRequest,
        idempotencyKey: String,
    ): Result<Locker> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val locker = api.updateLocker(lockerId, request, idempotencyKey)
        operationCache.upsertLocker(locker)
        locker
    }
}

class ProductRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : ProductRepository {

    override suspend fun listProducts(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
    ): Result<List<Product>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listProducts(query, category, lowStockOnly, activeOnly)
            sessionManager.markOnline()
            if (query.isBlank() && category.isNullOrBlank() && !lowStockOnly && !activeOnly) {
                operationCache.clearProducts()
            }
            operationCache.upsertProducts(remote)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                Result.success(
                    operationCache.listProducts(
                        query = query.trim(),
                        category = category?.trim()?.takeIf { it.isNotEmpty() },
                        lowStockOnly = lowStockOnly,
                        activeOnly = activeOnly,
                    )
                )
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun createProduct(
        request: CreateProductRequest,
        idempotencyKey: String,
    ): Result<Product> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val created = api.createProduct(request, idempotencyKey)
        operationCache.upsertProduct(created)
        created
    }

    override suspend fun updateProduct(
        productId: String,
        request: UpdateProductRequest,
        idempotencyKey: String,
    ): Result<Product> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val updated = api.updateProduct(productId, request, idempotencyKey)
        operationCache.upsertProduct(updated)
        updated
    }

    override suspend fun stockIn(
        productId: String,
        request: StockInRequest,
        idempotencyKey: String,
    ): Result<Product> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val updated = api.stockIn(productId, request, idempotencyKey)
        operationCache.upsertProduct(updated)
        updated
    }

    override suspend fun adjustInventory(
        productId: String,
        request: AdjustInventoryRequest,
        idempotencyKey: String,
    ): Result<Product> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val updated = api.adjustInventory(productId, request, idempotencyKey)
        operationCache.upsertProduct(updated)
        updated
    }

    override suspend fun listMovements(
        productId: String?,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<InventoryMovement>> = executeOnline(sessionManager) {
        api.listMovements(productId, page, pageSize)
    }
}

class PosRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : PosRepository {

    override suspend fun checkout(
        request: PosCheckoutRequest,
        idempotencyKey: String,
    ): Result<Invoice> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val invoice = api.posCheckout(request, idempotencyKey)
        operationCache.upsertInvoice(invoice)
        invoice
    }

    override suspend fun listInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<Invoice>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listInvoices(shiftId, memberId, status, page, pageSize)
            sessionManager.markOnline()
            operationCache.upsertInvoices(remote.items)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val safePage = page.coerceAtLeast(1)
                val safeSize = pageSize.coerceIn(1, 100)
                val offset = (safePage - 1) * safeSize
                val normalizedShift = shiftId?.takeIf { it.isNotBlank() }
                val normalizedMember = memberId?.takeIf { it.isNotBlank() }
                val cached = operationCache.listInvoices(
                    shiftId = normalizedShift,
                    memberId = normalizedMember,
                    status = status,
                    limit = safeSize,
                    offset = offset,
                )
                val total = operationCache.countInvoices(
                    shiftId = normalizedShift,
                    memberId = normalizedMember,
                    status = status,
                )
                Result.success(
                    PagedResponse(
                        items = cached,
                        page = safePage,
                        pageSize = safeSize,
                        totalCount = total,
                    )
                )
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun getInvoiceDetail(invoiceId: String): Result<Invoice> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.getInvoiceDetail(invoiceId)
            sessionManager.markOnline()
            operationCache.upsertInvoice(remote)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val cached = operationCache.getInvoiceById(invoiceId)
                if (cached != null) Result.success(cached) else Result.failure(ex)
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun voidInvoice(
        invoiceId: String,
        reason: String,
        idempotencyKey: String,
    ): Result<Invoice> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val voided = api.voidInvoice(invoiceId, VoidInvoiceRequest(reason), idempotencyKey)
        operationCache.upsertInvoice(voided)
        voided
    }
}

class ExpenseRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
) : ExpenseRepository {

    override suspend fun listExpenses(
        shiftId: String?,
        page: Int,
        pageSize: Int,
    ): Result<PagedResponse<Expense>> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.listExpenses(shiftId, page, pageSize)
            sessionManager.markOnline()
            operationCache.upsertExpenses(remote.items)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val safePage = page.coerceAtLeast(1)
                val safeSize = pageSize.coerceIn(1, 100)
                val offset = (safePage - 1) * safeSize
                val normalizedShift = shiftId?.takeIf { it.isNotBlank() }
                val cached = operationCache.listExpenses(normalizedShift, safeSize, offset)
                val total = operationCache.countExpenses(normalizedShift)
                Result.success(PagedResponse(items = cached, page = safePage, pageSize = safeSize, totalCount = total))
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override suspend fun createExpense(
        request: CreateExpenseRequest,
        idempotencyKey: String,
    ): Result<Expense> = executeOnline(sessionManager) {
        val operationCache = sessionManager.scopedCache(cache)
        val created = api.createExpense(request, idempotencyKey)
        operationCache.upsertExpense(created)
        created
    }
}

class DashboardRepositoryImpl(
    private val api: GymProApiClient,
    private val cache: GymLocalCache,
    private val sessionManager: SessionManager,
    private val socketClient: LiveMetricsSocketClient,
) : DashboardRepository {

    override suspend fun getSummary(fromMs: Long?, toMs: Long?): Result<OwnerDashboardDto> {
        val operationCache = sessionManager.scopedCache(cache)
        return try {
            val remote = api.getDashboardSummary(fromMs, toMs)
            sessionManager.markOnline()
            if (fromMs == null && toMs == null) {
                operationCache.saveLatestDashboard(remote)
            }
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: ApiException) {
            if (ex.isNetworkError) {
                sessionManager.markOffline()
                val cached = operationCache.getLatestDashboard()
                if (cached != null) Result.success(cached) else Result.failure(ex)
            } else {
                Result.failure(ex)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    override fun observeLiveEvents(): Flow<LiveEventDto> = socketClient.observeLiveEvents()
}

class AuditRepositoryImpl(
    private val api: GymProApiClient,
    private val sessionManager: SessionManager,
) : AuditRepository {

    override suspend fun listAuditLogs(
        page: Int,
        pageSize: Int,
        actionType: String?,
        severity: AuditSeverity?,
    ): Result<PagedResponse<AuditLog>> = executeOnline(sessionManager) {
        api.listAuditLogs(page, pageSize, actionType, severity)
    }

    override suspend fun verifyChain(): Result<AuditVerifyResponse> = executeOnline(sessionManager) {
        api.verifyAuditChain()
    }
}

class AdminRepositoryImpl(
    private val api: GymProApiClient,
    private val sessionManager: SessionManager,
) : AdminRepository {

    override suspend fun triggerBackup(idempotencyKey: String): Result<BackupResponse> =
        executeOnline(sessionManager) {
            api.triggerBackup(idempotencyKey)
        }

    override suspend fun verifyLatestBackup(): Result<BackupVerifyResponse> =
        executeOnline(sessionManager) {
            api.verifyLatestBackup()
        }

    override suspend fun getSystemHealth(): Result<SystemHealthDto> =
        executeOnline(sessionManager) {
            api.getSystemHealth()
        }
}

class ReportRepositoryImpl(
    private val api: GymProApiClient,
    private val sessionManager: SessionManager,
) : ReportRepository {

    override suspend fun getFinancialSummary(
        fromMs: Long?,
        toMs: Long?,
    ): Result<FinancialSummaryReportDto> = executeOnline(sessionManager) {
        api.getFinancialSummary(fromMs, toMs)
    }

    override suspend fun exportFinancialCsv(
        fromMs: Long?,
        toMs: Long?,
    ): Result<String> = executeOnline(sessionManager) {
        api.exportFinancialCsv(fromMs, toMs)
    }

    override suspend fun exportInvoicesCsv(
        fromMs: Long?,
        toMs: Long?,
    ): Result<String> = executeOnline(sessionManager) {
        api.exportInvoicesCsv(fromMs, toMs)
    }
}

class RetentionSmsRepositoryImpl(
    private val api: GymProApiClient,
    private val sessionManager: SessionManager,
) : RetentionSmsRepository {

    override suspend fun getAtRiskMembers(): Result<List<AtRiskMemberDto>> =
        executeOnline(sessionManager) {
            api.getAtRiskMembers()
        }

    override suspend fun sendReminder(
        request: SendReminderRequest,
        idempotencyKey: String,
    ): Result<SmsLog> = executeOnline(sessionManager) {
        api.sendReminder(request, idempotencyKey)
    }

    override suspend fun listSmsLogs(
        page: Int,
        pageSize: Int,
    ): Result<SmsLogsPageDto> = executeOnline(sessionManager) {
        api.listSmsLogs(page, pageSize)
    }
}

class GateAndLockerRepositoryImpl(
    private val api: GymProApiClient,
    private val sessionManager: SessionManager,
) : GateAndLockerRepository {
    override suspend fun scanAccess(request: AccessScanRequest): Result<AccessScanResultDto> =
        executeOnline(sessionManager) { api.scanAccess(request) }

    override suspend fun listLockers(
        status: LockerStatusDto?,
        gender: LockerGender?,
        zone: String?,
    ): Result<List<LockerViewDto>> =
        executeOnline(sessionManager) { api.listLockers(status = status, gender = gender, zone = zone) }

    override suspend fun createLocker(request: LockerCreateRequest): Result<LockerViewDto> =
        executeOnline(sessionManager) { api.createLocker(request) }

    override suspend fun updateLocker(
        lockerId: String,
        request: LockerUpdateRequest,
    ): Result<LockerViewDto> =
        executeOnline(sessionManager) { api.updateLocker(lockerId, request) }

    override suspend fun forceReleaseLocker(lockerId: String): Result<LockerViewDto> =
        executeOnline(sessionManager) { api.forceReleaseLocker(lockerId) }
}

class BiometricRepositoryImpl(
    private val api: GymProApiClient,
    private val sessionManager: SessionManager,
) : BiometricRepository {
    override suspend fun enrollBiometric(
        memberId: String,
        request: BiometricEnrollRequest,
    ): Result<BiometricCredentialSummaryDto> =
        executeOnline(sessionManager) { api.enrollBiometric(memberId, request) }

    override suspend fun listBiometrics(memberId: String): Result<List<BiometricCredentialSummaryDto>> =
        executeOnline(sessionManager) { api.listBiometrics(memberId) }

    override suspend fun revokeBiometric(
        memberId: String,
        credentialId: String,
    ): Result<BiometricCredentialSummaryDto> =
        executeOnline(sessionManager) { api.revokeBiometric(memberId, credentialId) }
}

private fun LockerViewDto.toLegacyLocker(): Locker = Locker(
    id = id,
    lockerNumber = lockerNumber,
    zone = zone,
    status = when (status) {
        LockerStatusDto.AVAILABLE -> LockerStatus.AVAILABLE
        LockerStatusDto.OCCUPIED -> LockerStatus.OCCUPIED
        LockerStatusDto.MAINTENANCE -> LockerStatus.OUT_OF_SERVICE
    },
    currentCheckInId = currentCheckInId,
    updatedAtMs = updatedAtMs,
)

private suspend inline fun <T> executeOnline(
    sessionManager: SessionManager,
    crossinline block: suspend () -> T,
): Result<T> {
    return try {
        val res = block()
        sessionManager.markOnline()
        Result.success(res)
    } catch (ce: CancellationException) {
        throw ce
    } catch (ex: ApiException) {
        if (ex.isNetworkError) {
            sessionManager.markOffline()
        } else {
            sessionManager.markOnline()
        }
        Result.failure(ex)
    } catch (ex: Exception) {
        Result.failure(ex)
    }
}

fun LockerStatus.isAssignable(): Boolean = this == LockerStatus.AVAILABLE
