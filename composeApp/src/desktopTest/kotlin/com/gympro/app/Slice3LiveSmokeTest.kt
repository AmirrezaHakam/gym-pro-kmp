package com.gympro.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.gympro.app.feature.dashboard.DashboardViewModel
import com.gympro.app.feature.settings.SettingsViewModel
import com.gympro.app.feature.shift.ShiftViewModel
import com.gympro.data.local.GymCacheDatabase
import com.gympro.data.local.RoomGymLocalCache
import com.gympro.data.remote.ApiException
import com.gympro.data.remote.GymProApiClient
import com.gympro.data.remote.HttpClientFactory
import com.gympro.data.remote.LiveMetricsSocketClient
import com.gympro.data.remote.SocketConnectionState
import com.gympro.data.repository.AdminRepositoryImpl
import com.gympro.data.repository.AuditRepositoryImpl
import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.repository.CheckInRepositoryImpl
import com.gympro.data.repository.DashboardRepositoryImpl
import com.gympro.data.repository.ExpenseRepositoryImpl
import com.gympro.data.repository.MemberRepositoryImpl
import com.gympro.data.repository.PosRepositoryImpl
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.ShiftRepositoryImpl
import com.gympro.data.repository.SubscriptionRepositoryImpl
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.InMemoryAppConfigStore
import com.gympro.data.storage.InMemoryTokenStore
import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class ClientStack(
    baseUrl: String,
    cacheDir: File,
    deviceName: String,
) : AutoCloseable {
    val json = HttpClientFactory.createJson()
    val tokenStore = InMemoryTokenStore()
    val appConfigStore = InMemoryAppConfigStore(
        initialBaseUrl = baseUrl,
        deviceName = deviceName,
    )
    val sessionManager = SessionManager(tokenStore, appConfigStore)
    val db: GymCacheDatabase = Room.databaseBuilder<GymCacheDatabase>(
        name = File(cacheDir, "gym-cache.db").absolutePath,
    )
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
    val cache = RoomGymLocalCache(db, json)

    val httpClient: HttpClient = HttpClientFactory.create(
        engine = CIO.create(),
        tokenStore = tokenStore,
        appConfigStore = appConfigStore,
        json = json,
        onSessionInvalidated = { sessionManager.onLoggedOut() },
        enableLogging = false,
    )

    val apiClient = GymProApiClient(httpClient, appConfigStore, json)
    val socketClient = LiveMetricsSocketClient(httpClient, appConfigStore, tokenStore, json)

    val authRepo = AuthRepositoryImpl(apiClient, httpClient, sessionManager, appConfigStore)
    val shiftRepo = ShiftRepositoryImpl(apiClient, cache, sessionManager)
    val memberRepo = MemberRepositoryImpl(apiClient, cache, sessionManager)
    val subRepo = SubscriptionRepositoryImpl(apiClient, cache, sessionManager)
    val checkInRepo = CheckInRepositoryImpl(apiClient, cache, sessionManager)
    val productRepo = com.gympro.data.repository.ProductRepositoryImpl(apiClient, cache, sessionManager)
    val posRepo = PosRepositoryImpl(apiClient, cache, sessionManager)
    val expenseRepo = ExpenseRepositoryImpl(apiClient, cache, sessionManager)
    val dashboardRepo = DashboardRepositoryImpl(apiClient, cache, sessionManager, socketClient)
    val auditRepo = AuditRepositoryImpl(apiClient, sessionManager)
    val adminRepo = AdminRepositoryImpl(apiClient, sessionManager)

    val viewModelStore = ViewModelStore()

    fun createDashboardViewModel(): DashboardViewModel = provideVm(DashboardViewModel::class) {
        DashboardViewModel(dashboardRepo, socketClient, sessionManager)
    }

    fun createShiftViewModel(): ShiftViewModel = provideVm(ShiftViewModel::class) {
        ShiftViewModel(shiftRepo, expenseRepo)
    }

    fun createSettingsViewModel(): SettingsViewModel = provideVm(SettingsViewModel::class) {
        SettingsViewModel(
            subscriptionRepository = subRepo,
            checkInRepository = checkInRepo,
            lockerAdminRepository = checkInRepo,
            authRepository = authRepo,
            staffAdminRepository = authRepo,
            auditRepository = auditRepo,
            adminRepository = adminRepo,
        )
    }

    private fun <T : ViewModel> provideVm(clazz: KClass<T>, create: () -> T): T {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: KClass<VM>, extras: CreationExtras): VM =
                create() as VM
        }
        return ViewModelProvider.create(viewModelStore, factory)[clazz]
    }

    override fun close() {
        runCatching { viewModelStore.clear() }
        runCatching { httpClient.close() }
        runCatching { db.close() }
    }
}

class Slice3LiveSmokeTest {

    private suspend fun awaitCondition(
        timeoutMs: Long = 5_000L,
        pollMs: Long = 50L,
        description: String,
        predicate: suspend () -> Boolean,
    ) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(pollMs)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun allFourSlice3LiveSmokeLoopsPassAgainstRealServer() {
        val baseUrl = System.getProperty("gympro.e2e.url")?.trim()?.takeIf { it.isNotEmpty() }
        if (baseUrl == null) {
            println("Skipping Slice3LiveSmokeTest because -Dgympro.e2e.url is not set.")
            return
        }
        val backupDirPath = System.getProperty("gympro.e2e.backupDir")?.trim()?.takeIf { it.isNotEmpty() }
            ?: error("-Dgympro.e2e.backupDir must be set when running Slice3LiveSmokeTest")
        val backupDir = File(backupDirPath)

        val mainExecutor = Executors.newSingleThreadExecutor()
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(mainDispatcher)

        val tempRoot = Files.createTempDirectory("gympro-e2e-clients-").toFile()
        val clientA = ClientStack(baseUrl, File(tempRoot, "clientA"), "Owner-Mobile-Sim")
        val clientB = ClientStack(baseUrl, File(tempRoot, "clientB"), "Reception-Windows-Sim")

        try {
            runBlocking {
                // =========================================================================
                // Loop 1: Setup & Real WebSocket Live Sync
                // =========================================================================
                val initialPassword = System.getProperty("gympro.e2e.ownerPassword")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "SmokeOwner!2026"
                var ownerAuth = clientA.authRepo.login(
                    identifier = "owner",
                    password = initialPassword,
                    deviceId = clientA.appConfigStore.getOrCreateDeviceId(),
                    deviceName = clientA.appConfigStore.getDeviceName(),
                ).getOrThrow()
                if (ownerAuth.staff.mustChangePassword) {
                    val rotatedPassword = "SmokeOwnerRotated!2026"
                    clientA.authRepo.changePassword(
                        ChangePasswordRequest(
                            currentPassword = initialPassword,
                            newPassword = rotatedPassword,
                        )
                    ).getOrThrow()
                    ownerAuth = clientA.authRepo.login(
                        identifier = "owner",
                        password = rotatedPassword,
                        deviceId = clientA.appConfigStore.getOrCreateDeviceId(),
                        deviceName = clientA.appConfigStore.getDeviceName(),
                    ).getOrThrow()
                }
                assertEquals(StaffRole.OWNER, ownerAuth.staff.role)

                // Create a dedicated Receptionist operator for Client B
                val recepStaff = clientA.authRepo.createStaff(
                    request = CreateStaffRequest(
                        fullName = "پذیرش تست زنده",
                        username = "recep_live",
                        mobile = "09120000088",
                        role = StaffRole.RECEPTIONIST,
                        password = "Recep@1234",
                        pin = "4321",
                        allowPinSwitch = true,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                ).getOrThrow()
                assertEquals(StaffRole.RECEPTIONIST, recepStaff.role)

                val dashboardVmA = clientA.createDashboardViewModel()
                val wsConnectStartMs = System.currentTimeMillis()
                dashboardVmA.startObserving()

                awaitCondition(timeoutMs = 5_000L, description = "Client A WebSocket CONNECTED + initial summary") {
                    dashboardVmA.connectionState.value == SocketConnectionState.CONNECTED &&
                        dashboardVmA.uiState.value.summary != null
                }
                val wsConnectLatencyMs = System.currentTimeMillis() - wsConnectStartMs
                println("[E2E Loop 1] Client A WS connected in ${wsConnectLatencyMs}ms")

                // Client B logs in as Receptionist
                val recepAuth = clientB.authRepo.login(
                    identifier = "recep_live",
                    password = "Recep@1234",
                    deviceId = clientB.appConfigStore.getOrCreateDeviceId(),
                    deviceName = clientB.appConfigStore.getDeviceName(),
                ).getOrThrow()
                assertEquals(StaffRole.RECEPTIONIST, recepAuth.staff.role)

                // Client B opens shift with 500,000 Toman
                val openedShift = clientB.shiftRepo.openShift(
                    request = OpenShiftRequest(title = "شیفت تست زنده", openingCashToman = 500_000L),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                ).getOrThrow()
                assertEquals(500_000L, openedShift.liveExpectedCashToman)

                // Client B creates member + sells active 12-session pack paid in CASH
                val plans = clientB.subRepo.listPlans(activeOnly = true).getOrThrow()
                val sessionPackPlan = plans.first { it.planType == PlanType.SESSION_PACK }
                val memberDetail = clientB.memberRepo.createMember(
                    request = CreateMemberRequest(
                        fullName = "کیانوش احمدی",
                        mobile = "09121112233",
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                ).getOrThrow()

                val subResp = clientB.subRepo.createSubscription(
                    request = CreateSubscriptionRequest(
                        memberId = memberDetail.member.id,
                        planId = sessionPackPlan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, sessionPackPlan.priceToman)),
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                ).getOrThrow()
                assertEquals(12, subResp.subscription.remainingSessions)

                // Client B performs check-in with an AVAILABLE locker
                val lockers = clientB.checkInRepo.listLockers().getOrThrow()
                val freeLocker = lockers.first { it.status == LockerStatus.AVAILABLE }
                val checkInRes = clientB.checkInRepo.checkIn(
                    request = CreateCheckInRequest(
                        memberId = memberDetail.member.id,
                        subscriptionId = subResp.subscription.id,
                        lockerId = freeLocker.id,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                ).getOrThrow()
                assertEquals(11, checkInRes.subscription.remainingSessions)
                assertEquals(LockerStatus.OCCUPIED, checkInRes.locker?.status)

                // Client B records a CASH_DRAWER expense of 50,000 Toman via ShiftViewModel
                val shiftVmB = clientB.createShiftViewModel()
                shiftVmB.loadAll(canViewPastShifts = false)
                awaitCondition(timeoutMs = 5_000L, description = "Client B ShiftViewModel loads current shift") {
                    shiftVmB.uiState.value.currentShift != null && !shiftVmB.uiState.value.isLoading
                }
                shiftVmB.openExpenseDialog()
                shiftVmB.updateExpenseForm(
                    title = "خرید آب معدنی و دستمال",
                    category = ExpenseCategory.SUPPLIES_RESTOCK,
                    amountInput = "50000",
                    paidFrom = ExpensePaidFrom.CASH_DRAWER,
                )
                var clientBMutationFinishMs = System.currentTimeMillis()
                shiftVmB.submitExpense {}
                awaitCondition(timeoutMs = 5_000L, description = "Client B expense submission completed") {
                    !shiftVmB.uiState.value.isSubmitting &&
                        shiftVmB.uiState.value.expenses.any { it.amountToman == 50_000L }
                }
                clientBMutationFinishMs = System.currentTimeMillis()

                val expectedDrawerCash = 500_000L + sessionPackPlan.priceToman - 50_000L

                // Assert Client A automatically receives live WS update without manual reload
                awaitCondition(timeoutMs = 5_000L, description = "Client A DashboardViewModel auto-syncs Loop 1 metrics") {
                    val sum = dashboardVmA.uiState.value.summary
                    sum != null &&
                        sum.snapshot.activeCheckInsCount == 1 &&
                        sum.snapshot.occupiedLockersCount == 1 &&
                        sum.snapshot.liveShiftCashToman == expectedDrawerCash &&
                        sum.todayExpensesToman == 50_000L &&
                        sum.todaySubscriptionRevenueToman == sessionPackPlan.priceToman
                }
                val wsSyncLatencyMs = System.currentTimeMillis() - clientBMutationFinishMs
                val loop1Summary = assertNotNull(dashboardVmA.uiState.value.summary)
                assertEquals(1, loop1Summary.snapshot.activeCheckInsCount)
                assertEquals(1, loop1Summary.snapshot.occupiedLockersCount)
                assertEquals(expectedDrawerCash, loop1Summary.snapshot.liveShiftCashToman)
                assertNotNull(clientA.db.dashboardDao().getLatest(), "Room dashboard cache should be populated")
                println(
                    "[E2E Loop 1] PASS: syncLatency=${wsSyncLatencyMs}ms, " +
                        "activeCheckIns=${loop1Summary.snapshot.activeCheckInsCount}, " +
                        "occupiedLockers=${loop1Summary.snapshot.occupiedLockersCount}, " +
                        "expectedCash=$expectedDrawerCash"
                )

                // =========================================================================
                // Loop 2: Shift Close RBAC + Discrepancy Warning (> 50,000 Toman shortage)
                // =========================================================================
                awaitCondition(timeoutMs = 5_000L, description = "Client B ShiftViewModel reflects updated live cash") {
                    shiftVmB.uiState.value.currentShift?.liveExpectedCashToman == expectedDrawerCash &&
                        !shiftVmB.uiState.value.isLoading
                }

                val countedCash = expectedDrawerCash - 75_000L

                // Receptionist must receive 403 RBAC_DENIED when attempting to close shift
                val recCloseResult = clientB.shiftRepo.closeShift(
                    shiftId = openedShift.shift.id,
                    request = CloseShiftRequest(
                        actualCountedCashToman = countedCash,
                        notes = "تلاش غیرمجاز پذیرش",
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
                assertTrue(recCloseResult.isFailure, "RECEPTIONIST must not be allowed to close shift")
                val recCloseEx = recCloseResult.exceptionOrNull() as? ApiException
                assertNotNull(recCloseEx)
                assertEquals(403, recCloseEx.httpStatus)
                assertEquals("RBAC_DENIED", recCloseEx.code)

                // Owner closes the shift with mandatory discrepancy explanation
                val shiftVmA = clientA.createShiftViewModel()
                shiftVmA.loadAll(canViewPastShifts = true)
                awaitCondition(timeoutMs = 5_000L, description = "Client A ShiftViewModel loads open shift") {
                    !shiftVmA.uiState.value.isLoading &&
                        shiftVmA.uiState.value.currentShift?.liveExpectedCashToman == expectedDrawerCash
                }
                shiftVmA.openCloseShiftDialog()
                shiftVmA.onCountedCashChange(countedCash.toString())
                shiftVmA.onCloseShiftNotesChange("کسری آزمایشی ۷۵ هزار تومانی")
                val closeTriggeredAtMs = System.currentTimeMillis()
                shiftVmA.submitCloseShift {}

                awaitCondition(timeoutMs = 5_000L, description = "Client A closes shift and reloads shift history") {
                    !shiftVmA.uiState.value.isSubmitting &&
                        shiftVmA.uiState.value.currentShift == null &&
                        shiftVmA.uiState.value.successMessage != null &&
                        shiftVmA.uiState.value.shiftHistory.isNotEmpty()
                }
                val closedSummary = shiftVmA.uiState.value.shiftHistory.first()
                assertEquals(ShiftStatus.CLOSED, closedSummary.shift.status)
                assertEquals(expectedDrawerCash, closedSummary.shift.expectedCashToman)
                assertEquals(countedCash, closedSummary.shift.actualCountedCashToman)
                assertEquals(-75_000L, closedSummary.shift.discrepancyToman)
                assertEquals(1, closedSummary.expenseCount)
                assertEquals(50_000L, closedSummary.totalExpensesToman)

                // Assert Client A received discrepancy alert + updated snapshot over WebSocket
                awaitCondition(timeoutMs = 5_000L, description = "Client A receives WS discrepancy alert and closed shift snapshot") {
                    val stateA = dashboardVmA.uiState.value
                    stateA.summary?.snapshot?.openShiftId == null &&
                        stateA.recentLiveAlerts.any { it.contains("75000") && it.contains("مغایرت") } &&
                        (stateA.summary?.recentShiftAlerts?.any { it.contains("75000") } == true)
                }
                val alertLatencyMs = System.currentTimeMillis() - closeTriggeredAtMs
                println(
                    "[E2E Loop 2] PASS: alertLatency=${alertLatencyMs}ms, " +
                        "expectedCash=${closedSummary.shift.expectedCashToman}, " +
                        "counted=$countedCash, " +
                        "discrepancy=${closedSummary.shift.discrepancyToman}, " +
                        "alerts=${dashboardVmA.uiState.value.recentLiveAlerts}"
                )

                // =========================================================================
                // Loop 3: Audit Chain Integrity Verification
                // =========================================================================
                val settingsVmA = clientA.createSettingsViewModel()
                settingsVmA.loadAuditLogs()
                awaitCondition(timeoutMs = 5_000L, description = "Client A loads audit logs") {
                    !settingsVmA.uiState.value.isLoadingAudit && settingsVmA.uiState.value.auditLogs.isNotEmpty()
                }
                settingsVmA.verifyAuditChain()
                awaitCondition(timeoutMs = 5_000L, description = "Client A verifies audit chain") {
                    !settingsVmA.uiState.value.isVerifyingChain && settingsVmA.uiState.value.auditVerifyResult != null
                }
                val verifyResult = assertNotNull(settingsVmA.uiState.value.auditVerifyResult)
                assertTrue(verifyResult.valid, "Audit chain must be valid: ${verifyResult.message}")
                assertNull(verifyResult.brokenAtSequence)
                assertTrue(verifyResult.totalRecords >= 5L, "Expected >= 5 audit records, got ${verifyResult.totalRecords}")
                println(
                    "[E2E Loop 3] PASS: auditChainValid=${verifyResult.valid}, " +
                        "totalRecords=${verifyResult.totalRecords}, brokenAt=${verifyResult.brokenAtSequence}"
                )

                // =========================================================================
                // Loop 4: Manual SQLite Backup Verification on Disk
                // =========================================================================
                settingsVmA.triggerBackup()
                awaitCondition(timeoutMs = 10_000L, description = "Client A triggers online SQLite backup") {
                    !settingsVmA.uiState.value.isBackingUp && settingsVmA.uiState.value.lastBackup != null
                }
                val backupResp = assertNotNull(settingsVmA.uiState.value.lastBackup)
                val backupFile = File(backupDir, backupResp.filename)
                assertTrue(backupFile.exists(), "Backup file should exist at ${backupFile.absolutePath}")
                assertTrue(backupFile.length() > 0L, "Backup file size must be > 0 bytes")
                assertEquals(backupFile.length(), backupResp.sizeBytes)

                val integrityCheckResult: String
                val backedUpMembersCount: Long
                val backedUpShiftsCount: Long
                val backupConn = BundledSQLiteDriver().open(backupFile.absolutePath)
                try {
                    backupConn.prepare("PRAGMA integrity_check").use { stmt ->
                        assertTrue(stmt.step(), "PRAGMA integrity_check must return a row")
                        integrityCheckResult = stmt.getText(0)
                    }
                    backupConn.prepare("SELECT COUNT(*) FROM members").use { stmt ->
                        assertTrue(stmt.step())
                        backedUpMembersCount = stmt.getLong(0)
                    }
                    backupConn.prepare("SELECT COUNT(*) FROM shifts").use { stmt ->
                        assertTrue(stmt.step())
                        backedUpShiftsCount = stmt.getLong(0)
                    }
                } finally {
                    backupConn.close()
                }
                assertEquals("ok", integrityCheckResult.lowercase())
                assertTrue(backedUpMembersCount >= 1L)
                assertTrue(backedUpShiftsCount >= 1L)
                println(
                    "[E2E Loop 4] PASS: backupFile=${backupFile.name}, " +
                        "sizeBytes=${backupFile.length()}, integrityCheck=$integrityCheckResult, " +
                        "members=$backedUpMembersCount, shifts=$backedUpShiftsCount"
                )
            }
        } finally {
            clientA.close()
            clientB.close()
            tempRoot.deleteRecursively()
            Dispatchers.resetMain()
            mainDispatcher.close()
            mainExecutor.shutdownNow()
        }
    }
}
