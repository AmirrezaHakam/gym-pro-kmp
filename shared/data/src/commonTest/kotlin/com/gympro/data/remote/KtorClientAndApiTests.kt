package com.gympro.data.remote

import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.SessionState
import com.gympro.data.storage.InMemoryAppConfigStore
import com.gympro.data.storage.InMemoryTokenStore
import com.gympro.data.storage.THEME_MODE_DARK
import com.gympro.data.storage.THEME_MODE_LIGHT
import com.gympro.data.storage.THEME_MODE_SYSTEM
import com.gympro.data.storage.TokenSession
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.dto.LiveEventDto
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.SystemHealthDto
import com.gympro.domain.dto.SystemInfoDto
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.dto.WalletTopUpResponse
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.DebtLedgerEntryType
import com.gympro.domain.model.Expense
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KtorClientAndApiTests {
    private val json = HttpClientFactory.createJson()

    private val testStaff = StaffSummaryDto(
        id = "staff-1",
        fullName = "علی رضایی",
        username = "ali",
        mobile = "09120000002",
        role = StaffRole.MANAGER,
        allowPinSwitch = true,
        isActive = true,
    )

    @Test
    fun bearerTokenInjectionAnd401RefreshRetryUpdatesTokenStore() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "expired-access",
                refreshToken = "valid-refresh-1",
                expiresAtMs = 1000L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        val recordedAuthHeaders = mutableListOf<String?>()
        var plansAttempt = 0
        var refreshCalled = false

        val mockEngine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/plans" -> {
                    plansAttempt++
                    recordedAuthHeaders += request.headers[HttpHeaders.Authorization]
                    if (plansAttempt == 1) {
                        respond(
                            content = """{"error":{"code":"UNAUTHORIZED","messageFa":"توکن منقضی شده"}}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    } else {
                        val samplePlan = MembershipPlan(
                            id = "plan-1",
                            title = "ماهانه",
                            planType = PlanType.UNLIMITED_TIME,
                            durationDays = 30,
                            includedSessions = null,
                            maxFreezeDays = 7,
                            priceToman = 1_500_000L,
                            isActive = true,
                            sortOrder = 1,
                            createdAtMs = 100L,
                            updatedAtMs = 100L,
                        )
                        respond(
                            content = """{"items":[${json.encodeToString(samplePlan)}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
                "/api/v1/auth/refresh" -> {
                    refreshCalled = true
                    val bodyText = request.body.toByteArray().decodeToString()
                    assertTrue(bodyText.contains("valid-refresh-1"))
                    respond(
                        content = json.encodeToString(
                            RefreshResponse(
                                accessToken = "fresh-access-2",
                                refreshToken = "fresh-refresh-2",
                                expiresAtMs = 9_999_999L,
                            )
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        val plans = api.listPlans(activeOnly = true)

        assertTrue(refreshCalled, "Expected /api/v1/auth/refresh to be invoked on 401")
        assertEquals(2, plansAttempt)
        assertEquals(listOf<String?>("Bearer expired-access", "Bearer fresh-access-2"), recordedAuthHeaders)
        assertEquals("fresh-access-2", tokenStore.loadSession()?.accessToken)
        assertEquals("fresh-refresh-2", tokenStore.loadSession()?.refreshToken)
        assertEquals(1, plans.size)
        assertEquals("plan-1", plans.first().id)
    }

    @Test
    fun automaticAndExplicitIdempotencyKeyHeadersOnMutations() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        val capturedKeys = mutableMapOf<String, String?>()

        val mockEngine = MockEngine { request ->
            capturedKeys[request.url.encodedPath] = request.headers["Idempotency-Key"]
            when (request.url.encodedPath) {
                "/api/v1/plans" -> {
                    val plan = MembershipPlan(
                        id = "p-1",
                        title = "تست",
                        planType = PlanType.UNLIMITED_TIME,
                        durationDays = 30,
                        includedSessions = null,
                        maxFreezeDays = 5,
                        priceToman = 1_000_000L,
                        isActive = true,
                        sortOrder = 0,
                        createdAtMs = 1L,
                        updatedAtMs = 1L,
                    )
                    respond(
                        content = json.encodeToString(plan),
                        status = HttpStatusCode.Created,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/check-ins" -> {
                    respond(
                        content = """{"error":{"code":"NO_OPEN_SHIFT","messageFa":"شیفت باز نیست"}}""",
                        status = HttpStatusCode.Conflict,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        // 1. Omitted key -> plugin injects UUIDv4 automatically
        api.createPlan(
            CreatePlanRequest(
                title = "تست",
                planType = PlanType.UNLIMITED_TIME,
                durationDays = 30,
                priceToman = 1_000_000L,
            ),
            idempotencyKey = null,
        )
        val autoKey = capturedKeys["/api/v1/plans"]
        assertNotNull(autoKey)
        assertEquals(36, autoKey.length)

        // 2. Explicit key -> preserved
        val explicitKey = "11111111-2222-4333-8444-555555555555"
        runCatching {
            api.checkIn(CreateCheckInRequest(memberId = "m-1"), idempotencyKey = explicitKey)
        }
        assertEquals(explicitKey, capturedKeys["/api/v1/check-ins"])
    }

    @Test
    fun getCurrentShiftDeserializesBothNullAndShiftDetailDto() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        var callCount = 0
        val expectedDto = ShiftDetailDto(
            shift = Shift(
                id = "shift-1",
                title = "شیفت عصر",
                openedByStaffId = "staff-1",
                status = ShiftStatus.OPEN,
                openedAtMs = 1_700_000_000_000L,
                openingCashToman = 500_000L,
                expectedCashToman = 500_000L,
            ),
            liveExpectedCashToman = 2_000_000L,
            paymentBreakdownToman = mapOf(PaymentChannel.CASH to 1_500_000L),
        )

        val mockEngine = MockEngine {
            callCount++
            val body = if (callCount == 1) "null" else json.encodeToString(expectedDto)
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        assertNull(api.getCurrentShift())
        val second = api.getCurrentShift()
        assertNotNull(second)
        assertEquals("shift-1", second.shift.id)
        assertEquals(2_000_000L, second.liveExpectedCashToman)
        assertEquals(1_500_000L, second.paymentBreakdownToman[PaymentChannel.CASH])
    }

    @Test
    fun slice2PosCheckoutPropagatesIdempotencyKeyAndMapsInsufficientStock409() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        val capturedKeys = mutableListOf<String?>()
        var posCallCount = 0

        val mockEngine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/pos/checkout" -> {
                    posCallCount++
                    capturedKeys += request.headers["Idempotency-Key"]
                    if (posCallCount == 1) {
                        respond(
                            content = """{"error":{"code":"INSUFFICIENT_STOCK","messageFa":"موجودی کالا کافی نیست","details":{"availableStock":"2"}}}""",
                            status = HttpStatusCode.Conflict,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    } else {
                        val invoice = Invoice(
                            id = "inv-1",
                            invoiceNumber = "INV-000001",
                            invoiceType = InvoiceType.POS,
                            memberId = "m-1",
                            shiftId = "shift-1",
                            staffId = "staff-1",
                            subtotalToman = 100_000L,
                            discountToman = 0L,
                            totalPayableToman = 100_000L,
                            totalCogsToman = 60_000L,
                            status = InvoiceStatus.PAID,
                            createdAtMs = 5000L,
                        )
                        respond(
                            content = json.encodeToString(invoice),
                            status = HttpStatusCode.Created,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
                "/api/v1/members/m-1/wallet-topup" -> {
                    capturedKeys += request.headers["Idempotency-Key"]
                    val topUpInvoice = Invoice(
                        id = "inv-topup",
                        invoiceNumber = "INV-000002",
                        invoiceType = InvoiceType.WALLET_TOPUP,
                        memberId = "m-1",
                        shiftId = "shift-1",
                        staffId = "staff-1",
                        subtotalToman = 200_000L,
                        discountToman = 0L,
                        totalPayableToman = 200_000L,
                        status = InvoiceStatus.PAID,
                        createdAtMs = 6000L,
                    )
                    respond(
                        content = json.encodeToString(
                            WalletTopUpResponse(invoice = topUpInvoice, newBalanceToman = 350_000L)
                        ),
                        status = HttpStatusCode.Created,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        val ex = assertFailsWith<ApiException> {
            api.posCheckout(
                request = PosCheckoutRequest(
                    memberId = "m-1",
                    items = listOf(PosCheckoutItemRequest("prod-1", 5)),
                    payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 250_000L)),
                ),
                idempotencyKey = "pos-key-1",
            )
        }
        assertEquals(409, ex.httpStatus)
        assertEquals("INSUFFICIENT_STOCK", ex.code)
        assertEquals("2", ex.details["availableStock"])

        val invoice = api.posCheckout(
            request = PosCheckoutRequest(
                memberId = "m-1",
                items = listOf(PosCheckoutItemRequest("prod-1", 2)),
                payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 100_000L)),
            ),
            idempotencyKey = "pos-key-2",
        )
        assertEquals("INV-000001", invoice.invoiceNumber)

        val topUp = api.topUpWallet(
            memberId = "m-1",
            request = WalletTopUpRequest(amountToman = 200_000L, paymentChannel = PaymentChannel.CASH),
            idempotencyKey = "wallet-key-1",
        )
        assertEquals(350_000L, topUp.newBalanceToman)
        assertEquals(listOf<String?>("pos-key-1", "pos-key-2", "wallet-key-1"), capturedKeys)
    }

    @Test
    fun slice3EndpointsAndLiveSocketUrlHelperWorkCorrectly() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://192.168.1.10:8080/", deviceId = "dev-1")

        val mockEngine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/shifts/current/close" -> {
                    val closed = ShiftDetailDto(
                        shift = Shift(
                            id = "shift-1",
                            title = "شیفت عصر",
                            openedByStaffId = "staff-1",
                            closedByStaffId = "staff-1",
                            status = ShiftStatus.CLOSED,
                            openedAtMs = 1000L,
                            closedAtMs = 2000L,
                            openingCashToman = 500_000L,
                            expectedCashToman = 1_500_000L,
                            actualCountedCashToman = 1_450_000L,
                            discrepancyToman = -50_000L,
                            notes = "کسری جزئی",
                        ),
                        liveExpectedCashToman = 1_500_000L,
                        paymentBreakdownToman = mapOf(PaymentChannel.CASH to 1_000_000L),
                    )
                    respond(
                        content = json.encodeToString(closed),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/expenses" -> {
                    val exp = Expense(
                        id = "exp-1",
                        shiftId = "shift-1",
                        title = "آب معدنی",
                        category = ExpenseCategory.SUPPLIES_RESTOCK,
                        amountToman = 120_000L,
                        paidFrom = ExpensePaidFrom.CASH_DRAWER,
                        staffId = "staff-1",
                        createdAtMs = 3000L,
                    )
                    respond(
                        content = json.encodeToString(exp),
                        status = HttpStatusCode.Created,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/dashboard/summary" -> {
                    val dash = OwnerDashboardDto(
                        snapshot = LiveMetricsSnapshotDto(
                            activeCheckInsCount = 4,
                            occupiedLockersCount = 4,
                            totalLockersCount = 20,
                            openShiftId = "shift-1",
                            liveShiftCashToman = 1_500_000L,
                            liveShiftRevenueToman = 3_200_000L,
                            lowStockCount = 1,
                            expiringSubsCount = 2,
                        ),
                        todayRevenueToman = 3_200_000L,
                        todaySubscriptionRevenueToman = 2_000_000L,
                        todayPosRevenueToman = 1_200_000L,
                        todayPosGrossProfitToman = 400_000L,
                        todayWalletTopUpToman = 300_000L,
                        todayExpensesToman = 120_000L,
                        revenueByChannel = mapOf(PaymentChannel.CASH to 1_000_000L),
                        generatedAtMs = 4000L,
                    )
                    respond(
                        content = json.encodeToString(dash),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/audit-logs" -> {
                    val paged = PagedResponse(
                        items = listOf(
                            AuditLog(
                                id = "aud-1",
                                sequenceNumber = 1L,
                                timestampMs = 1000L,
                                staffId = "staff-1",
                                staffName = "علی رضایی",
                                actionType = "SHIFT_CLOSED",
                                severity = AuditSeverity.WARNING,
                                entityType = "Shift",
                                entityId = "shift-1",
                                description = "بستن شیفت",
                                metadataJson = "{}",
                                previousHash = "GENESIS",
                                currentHash = "abc123",
                            )
                        ),
                        page = 1,
                        pageSize = 30,
                        totalCount = 1L,
                    )
                    respond(
                        content = json.encodeToString(paged),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/audit-logs/verify" -> {
                    respond(
                        content = json.encodeToString(
                            AuditVerifyResponse(valid = true, totalRecords = 12L, brokenAtSequence = null, message = "ok")
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/admin/backup" -> {
                    respond(
                        content = json.encodeToString(
                            BackupResponse(
                                filename = "gympro-backup-1.db.enc",
                                sizeBytes = 65_536L,
                                createdAtMs = 5000L,
                                encrypted = true,
                            )
                        ),
                        status = HttpStatusCode.Created,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/admin/health" -> {
                    respond(
                        content = json.encodeToString(
                            SystemHealthDto(
                                version = "1.2.0",
                                uptimeSeconds = 120L,
                                dbStatus = "ok",
                                dbSizeBytes = 131_072L,
                                dbDiskFreeBytes = 10_000_000_000L,
                                backupDiskFreeBytes = 10_000_000_000L,
                                lowDiskWarning = false,
                                lastBackupAtMs = 5000L,
                                lastBackupEncrypted = true,
                                backupStatus = "OK",
                                activeWebSocketClients = 2,
                            )
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        val closed = api.closeShift("current", CloseShiftRequest(1_450_000L, notes = "کسری جزئی"), idempotencyKey = "close-1")
        assertEquals(ShiftStatus.CLOSED, closed.shift.status)
        assertEquals(-50_000L, closed.shift.discrepancyToman)

        val expense = api.createExpense(
            CreateExpenseRequest("آب معدنی", ExpenseCategory.SUPPLIES_RESTOCK, 120_000L, ExpensePaidFrom.CASH_DRAWER),
            idempotencyKey = "exp-key-1",
        )
        assertEquals(120_000L, expense.amountToman)

        val summary = api.getDashboardSummary()
        assertEquals(4, summary.snapshot.activeCheckInsCount)
        assertEquals(400_000L, summary.todayPosGrossProfitToman)

        val logs = api.listAuditLogs(severity = AuditSeverity.WARNING)
        assertEquals(1, logs.items.size)

        val verify = api.verifyAuditChain()
        assertTrue(verify.valid)
        assertEquals(12L, verify.totalRecords)

        val backup = api.triggerBackup(idempotencyKey = "bkp-1")
        assertEquals("gympro-backup-1.db.enc", backup.filename)
        assertTrue(backup.encrypted)

        val health = api.getSystemHealth()
        assertEquals("1.2.0", health.version)
        assertEquals("ok", health.dbStatus)
        assertEquals("OK", health.backupStatus)
        assertTrue(health.lastBackupEncrypted)
        assertEquals(2, health.activeWebSocketClients)

        assertEquals(
            "ws://192.168.1.10:8080/ws/v1/live",
            LiveMetricsSocketClient.buildLiveWebSocketUrl(configStore.getServerBaseUrl()),
        )
        assertEquals(
            "wss://gym.example.ir/ws/v1/live",
            LiveMetricsSocketClient.buildLiveWebSocketUrl("https://gym.example.ir/"),
        )
        val socketClient = LiveMetricsSocketClient(client, configStore, tokenStore, json)
        val rawEvent = json.encodeToString(
            LiveEventDto(eventId = "ev-1", type = "CHECKIN_UPDATED", timestampMs = 100L, payloadJson = "{}")
        )
        val parsed = socketClient.parseEvent(rawEvent)
        assertNotNull(parsed)
        assertEquals("CHECKIN_UPDATED", parsed.type)
    }

    @Test
    fun publicSystemInfoSkipsCachedBearerAndLoginSuppliesFreshTokenOnFirstDashboardAttempt() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "stale-access",
                refreshToken = "stale-refresh",
                expiresAtMs = 1_000L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        var systemInfoAuthHeader: String? = "unset"
        var dashboardAuthHeader: String? = "unset"
        var dashboardAttempts = 0
        var refreshAttempts = 0

        val mockEngine = MockEngine { request ->
            val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            when (request.url.encodedPath) {
                "/api/v1/system/info" -> {
                    systemInfoAuthHeader = request.headers[HttpHeaders.Authorization]
                    respond(
                        content = json.encodeToString(
                            SystemInfoDto(
                                version = "1.0.1",
                                buildTimestamp = "2026-01-01T00:00:00Z",
                                demoMode = true,
                            )
                        ),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/auth/login" -> {
                    respond(
                        content = json.encodeToString(
                            AuthResponse(
                                accessToken = "fresh-access",
                                refreshToken = "fresh-refresh",
                                expiresAtMs = 9_999_999L,
                                staff = testStaff,
                            )
                        ),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/dashboard/summary" -> {
                    dashboardAttempts++
                    dashboardAuthHeader = request.headers[HttpHeaders.Authorization]
                    respond(
                        content = json.encodeToString(sampleDashboard()),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/auth/refresh" -> {
                    refreshAttempts++
                    respond(
                        content = """{"error":{"code":"UNAUTHORIZED","messageFa":"نشست منقضی شده"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val sessionManager = SessionManager(tokenStore)
        val client = HttpClientFactory.create(
            engine = mockEngine,
            tokenStore = tokenStore,
            appConfigStore = configStore,
            json = json,
            onSessionInvalidated = { sessionManager.onLoggedOut() },
        )
        val api = GymProApiClient(client, configStore, json)
        val authRepository = AuthRepositoryImpl(api, client, sessionManager, configStore)

        api.getSystemInfo()
        authRepository.login("ali", "secret123", "dev-1", "Desktop").getOrThrow()
        api.getDashboardSummary()

        assertNull(systemInfoAuthHeader, "Public /system/info must not send Authorization")
        assertEquals("Bearer fresh-access", dashboardAuthHeader)
        assertEquals(1, dashboardAttempts)
        assertEquals(0, refreshAttempts)
        assertEquals("fresh-access", tokenStore.loadSession()?.accessToken)
    }

    @Test
    fun api401WithFailedRefreshClearsSessionAndInvalidatesSessionManager() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "stale-access",
                refreshToken = "stale-refresh",
                expiresAtMs = 1_000L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")
        val sessionManager = SessionManager(tokenStore)

        var dashboardAttempts = 0
        var refreshAttempts = 0
        var systemInfoAuthHeader: String? = "unset"

        val mockEngine = MockEngine { request ->
            val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            when (request.url.encodedPath) {
                "/api/v1/dashboard/summary" -> {
                    dashboardAttempts++
                    respond(
                        content = """{"error":{"code":"UNAUTHORIZED","messageFa":"احراز هویت الزامی است یا توکن منقضی شده است."}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/auth/refresh" -> {
                    refreshAttempts++
                    respond(
                        content = """{"error":{"code":"UNAUTHORIZED","messageFa":"توکن تازه‌سازی نامعتبر است"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/system/info" -> {
                    systemInfoAuthHeader = request.headers[HttpHeaders.Authorization]
                    respond(
                        content = json.encodeToString(
                            SystemInfoDto(
                                version = "1.0.1",
                                buildTimestamp = "2026-01-01T00:00:00Z",
                                demoMode = true,
                            )
                        ),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(
            engine = mockEngine,
            tokenStore = tokenStore,
            appConfigStore = configStore,
            json = json,
            onSessionInvalidated = { sessionManager.onLoggedOut() },
        )
        val api = GymProApiClient(client, configStore, json)

        val ex = assertFailsWith<ApiException> { api.getDashboardSummary() }
        assertEquals(401, ex.httpStatus)
        assertEquals(1, dashboardAttempts)
        assertEquals(1, refreshAttempts)
        assertEquals(SessionState.Unauthenticated, sessionManager.sessionState.value)
        assertNull(tokenStore.loadSession())

        api.getSystemInfo()
        assertNull(systemInfoAuthHeader, "Cleared session must not leave a cached bearer token behind")
    }

    @Test
    fun v120DebtSettlementChannelAliasAndFinancialReportsDeserializeCleanly() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        // Verify "WALLET" alias deserializes cleanly to PaymentChannel.WALLET_DEDUCT
        val decodedWalletReq = json.decodeFromString<DebtSettlementRequest>(
            """{"amountToman":50000,"channel":"WALLET","note":"alias test"}"""
        )
        assertEquals(PaymentChannel.WALLET_DEDUCT, decodedWalletReq.channel)

        val mockEngine = MockEngine { request ->
            val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            when (request.url.encodedPath) {
                "/api/v1/members/m-1/debt-settlement" -> {
                    val member = Member(
                        id = "m-1",
                        memberCode = "MEM-1001",
                        fullName = "عضو نمونه",
                        mobile = "09121234567",
                        walletBalanceToman = 50_000L,
                        debtBalanceToman = 0L,
                        creditDebtLimitToman = 300_000L,
                        createdAtMs = 1000L,
                        updatedAtMs = 2000L,
                    )
                    val entry = DebtLedgerEntry(
                        id = "dl-1",
                        memberId = "m-1",
                        entryType = DebtLedgerEntryType.SETTLE_PAYMENT,
                        signedAmountToman = -50_000L,
                        resultingDebtToman = 0L,
                        paymentChannel = PaymentChannel.WALLET_DEDUCT,
                        shiftId = "shift-1",
                        note = "از کیف پول",
                        staffId = "staff-1",
                        createdAtMs = 2000L,
                    )
                    respond(
                        content = json.encodeToString(DebtSettlementResponse(member = member, debtEntry = entry)),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/reports/financial-summary" -> {
                    val report = FinancialSummaryReportDto(
                        fromMs = 1000L,
                        toMs = 2000L,
                        fromShamsi = "1405/01/01 00:00",
                        toShamsi = "1405/01/30 23:59",
                        totalGrossRevenueToman = 1_500_000L,
                        subscriptionRevenueToman = 1_000_000L,
                        posRevenueToman = 500_000L,
                        posCogsToman = 300_000L,
                        posGrossProfitToman = 200_000L,
                        walletTopUpToman = 0L,
                        debtChargedToman = 200_000L,
                        debtSettledToman = 50_000L,
                        totalExpensesToman = 100_000L,
                        netOperatingProfitToman = 1_100_000L,
                        paidInvoiceCount = 3,
                        voidedInvoiceCount = 0,
                        generatedAtMs = 2000L,
                    )
                    respond(
                        content = json.encodeToString(report),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
                "/api/v1/reports/export/financial.csv" -> {
                    respond(
                        content = "\uFEFFبخش,شرح,مبلغ\r\nخلاصه,درآمد,1500000\r\n",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "text/csv; charset=utf-8"),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        val settled = api.settleDebt(
            memberId = "m-1",
            request = DebtSettlementRequest(amountToman = 50_000L, channel = PaymentChannel.WALLET_DEDUCT, note = "از کیف پول"),
            idempotencyKey = "debt-key-1",
        )
        assertEquals(0L, settled.member.debtBalanceToman)
        assertEquals(-50_000L, settled.debtEntry.signedAmountToman)

        val summary = api.getFinancialSummary()
        assertEquals(1_500_000L, summary.totalGrossRevenueToman)
        assertEquals(1_100_000L, summary.netOperatingProfitToman)

        val csv = api.exportFinancialCsv()
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("درآمد"))
    }

    @Test
    fun inMemoryAppConfigStoreNormalizesAndEmitsThemeMode() {
        val store = InMemoryAppConfigStore()
        assertEquals(THEME_MODE_SYSTEM, store.getThemeMode())
        assertEquals(THEME_MODE_SYSTEM, store.themeModeFlow.value)

        store.setThemeMode("dark")
        assertEquals(THEME_MODE_DARK, store.getThemeMode())
        assertEquals(THEME_MODE_DARK, store.themeModeFlow.value)

        store.setThemeMode("  light ")
        assertEquals(THEME_MODE_LIGHT, store.getThemeMode())
        assertEquals(THEME_MODE_LIGHT, store.themeModeFlow.value)

        store.setThemeMode("unexpected")
        assertEquals(THEME_MODE_SYSTEM, store.getThemeMode())
        assertEquals(THEME_MODE_SYSTEM, store.themeModeFlow.value)
    }

    private fun sampleDashboard(): OwnerDashboardDto = OwnerDashboardDto(
        snapshot = LiveMetricsSnapshotDto(
            activeCheckInsCount = 2,
            occupiedLockersCount = 1,
            totalLockersCount = 10,
            openShiftId = "shift-1",
            liveShiftCashToman = 1_000_000L,
            liveShiftRevenueToman = 2_000_000L,
            lowStockCount = 0,
            expiringSubsCount = 1,
        ),
        todayRevenueToman = 2_000_000L,
        todaySubscriptionRevenueToman = 1_200_000L,
        todayPosRevenueToman = 800_000L,
        todayPosGrossProfitToman = 300_000L,
        todayWalletTopUpToman = 0L,
        todayExpensesToman = 50_000L,
        generatedAtMs = 1000L,
    )
}
