package com.gympro.data.local

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.gympro.data.remote.HttpClientFactory
import com.gympro.data.repository.SessionManager
import com.gympro.data.storage.InMemoryAppConfigStore
import com.gympro.data.storage.InMemoryTokenStore
import com.gympro.data.storage.TokenSession
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.model.CheckIn
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.Expense
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceItem
import com.gympro.domain.model.InvoiceItemType
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.Payment
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Product
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RoomCacheRoundTripTest {
    private val json = HttpClientFactory.createJson()

    @Test
    fun memberCacheIsIsolatedByStaffServerAndSessionExpiry() = runTest {
        val db = Room.inMemoryDatabaseBuilder<GymCacheDatabase>()
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        try {
            val cache = RoomGymLocalCache(db, json)
            val config = InMemoryAppConfigStore(initialBaseUrl = "https://first.example")
            val tokens = InMemoryTokenStore()
            var now = 100L
            val sessions = SessionManager(tokens, config) { now }
            fun signIn(id: String) {
                val staff = StaffSummaryDto(id, id, id, "", StaffRole.RECEPTIONIST, false, true)
                sessions.onAuthenticated(TokenSession("access", "refresh", 200, staff, "device"))
            }
            val member = Member("m1", "GYM-1001", "Cached Member", "09121234567", createdAtMs = 1, updatedAtMs = 1)
            signIn("first")
            val firstRequest = sessions.scopedCache(cache)
            firstRequest.upsertMember(member)
            val restored = SessionManager(tokens, config) { now }
            assertEquals(member, restored.scopedCache(cache).getMemberById(member.id))

            signIn("second")
            val secondScope = sessions.scopedCache(cache)
            assertNull(secondScope.getMemberById(member.id))
            firstRequest.upsertMember(member)
            assertEquals(emptyList(), secondScope.searchMembers("", 10, 0))
            secondScope.upsertMember(member)

            config.setServerBaseUrl("https://second.example")
            signIn("second")
            val secondServer = sessions.scopedCache(cache)
            assertNull(secondServer.getMemberById(member.id))
            secondServer.upsertMember(member)
            now = 200
            assertNull(secondServer.getMemberById(member.id))

            now = 150
            secondServer.upsertMember(member)
            sessions.onLoggedOut()
            assertNull(secondServer.getMemberById(member.id))
            signIn("second")
            assertNull(sessions.scopedCache(cache).getMemberById(member.id))
        } finally {
            db.close()
        }
    }

    @Test
    fun roomCacheEntitiesRoundTripWithBundledSqliteDriver() = runTest {
        val tempDir = Files.createTempDirectory("gympro-room-test").toFile()
        val dbFile = File(tempDir, "cache.db")
        val db = Room.databaseBuilder<GymCacheDatabase>(name = dbFile.absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

        try {
            val member = Member(
                id = "m-1",
                memberCode = "GYM-1001",
                fullName = "سارا محمدی",
                mobile = "09121234567",
                walletBalanceToman = 250_000L,
                debtBalanceToman = 75_000L,
                creditDebtLimitToman = 100_000L,
                isActive = true,
                createdAtMs = 1000L,
                updatedAtMs = 1000L,
            )
            db.memberDao().upsert(member.toEntity())
            val foundMembers = db.memberDao().search("سارا", limit = 10, offset = 0)
            assertEquals(1, foundMembers.size)
            assertEquals(member, foundMembers.first().toDomain())

            val plan = MembershipPlan(
                id = "plan-1",
                title = "۱۲ جلسه‌ای",
                planType = PlanType.SESSION_PACK,
                durationDays = 45,
                includedSessions = 12,
                maxFreezeDays = 5,
                priceToman = 1_200_000L,
                isActive = true,
                sortOrder = 1,
                createdAtMs = 1000L,
                updatedAtMs = 1000L,
            )
            db.planDao().upsert(plan.toEntity())
            assertEquals(listOf(plan), db.planDao().list(activeOnly = true).map { it.toDomain() })

            val sub = Subscription(
                id = "sub-1",
                memberId = "m-1",
                planId = "plan-1",
                planTitleSnapshot = "۱۲ جلسه‌ای",
                planType = PlanType.SESSION_PACK,
                status = SubscriptionStatus.ACTIVE,
                startsAtMs = 1000L,
                originalEndsAtMs = 2000L,
                effectiveEndsAtMs = 2000L,
                totalSessions = 12,
                remainingSessions = 11,
                maxFreezeDays = 5,
                usedFreezeDays = 0,
                createdByStaffId = "staff-1",
                createdAtMs = 1000L,
                updatedAtMs = 1000L,
            )
            db.subscriptionDao().upsert(sub.toEntity())
            assertEquals(listOf(sub), db.subscriptionDao().getByMemberId("m-1").map { it.toDomain() })

            val locker = Locker(
                id = "lock-1",
                lockerNumber = "M-01",
                zone = "GENERAL",
                status = LockerStatus.OCCUPIED,
                currentCheckInId = "chk-1",
                updatedAtMs = 1500L,
            )
            db.lockerDao().upsert(locker.toEntity())
            assertEquals(listOf(locker), db.lockerDao().list(null).map { it.toDomain() })

            val checkInDto = ActiveCheckInDto(
                checkIn = CheckIn(
                    id = "chk-1",
                    memberId = "m-1",
                    subscriptionId = "sub-1",
                    lockerId = "lock-1",
                    shiftId = "shift-1",
                    staffId = "staff-1",
                    idempotencyKey = "idem-1",
                    sessionDeducted = true,
                    status = CheckInStatus.CHECKED_IN,
                    checkedInAtMs = 1500L,
                ),
                memberName = "سارا محمدی",
                memberCode = "GYM-1001",
                lockerNumber = "M-01",
                remainingSessions = 11,
                effectiveEndsAtMs = 2000L,
            )
            db.activeCheckInDao().upsert(checkInDto.toEntity())
            assertEquals(listOf(checkInDto), db.activeCheckInDao().listAll().map { it.toDomain() })
            db.activeCheckInDao().deleteById("chk-1")
            assertEquals(0, db.activeCheckInDao().listAll().size)

            val shiftDto = ShiftDetailDto(
                shift = Shift(
                    id = "shift-1",
                    title = "شیفت صبح",
                    openedByStaffId = "staff-1",
                    status = ShiftStatus.OPEN,
                    openedAtMs = 1000L,
                    openingCashToman = 500_000L,
                    expectedCashToman = 500_000L,
                    expectedCardToman = 900_000L,
                ),
                liveExpectedCashToman = 1_700_000L,
                paymentBreakdownToman = mapOf(PaymentChannel.CASH to 1_200_000L),
            )
            db.shiftDao().upsert(shiftDto.toEntity(json))
            val loadedShift = db.shiftDao().getCurrent()?.toDomain(json)
            assertNotNull(loadedShift)
            assertEquals(shiftDto, loadedShift)
            db.shiftDao().clearAll()
            assertNull(db.shiftDao().getCurrent())

            val pending = PendingMutationEntity(
                idempotencyKey = "pending-1",
                endpoint = "/api/v1/check-ins",
                method = "POST",
                payloadJson = """{"memberId":"m-1"}""",
                createdAtMs = 2000L,
            )
            db.pendingMutationDao().enqueue(pending)
            assertEquals(listOf(pending), db.pendingMutationDao().listAll())
            db.pendingMutationDao().deleteByKey("pending-1")
            assertEquals(0, db.pendingMutationDao().listAll().size)

            val product = Product(
                id = "prod-1",
                sku = "SUP-WHEY-01",
                name = "پروتئین وی ۱ کیلویی",
                category = "SUPPLEMENT",
                salePriceToman = 2_400_000L,
                lastCostToman = 1_800_000L,
                wacCostToman = 1_750_000L,
                stockQty = 12,
                minStockAlert = 3,
                isActive = true,
                updatedAtMs = 3000L,
            )
            db.productDao().upsert(product.toEntity())
            assertEquals(
                listOf(product),
                db.productDao().list(query = "وی", category = null, lowStockOnly = false, activeOnly = true).map { it.toDomain() },
            )

            val invoice = Invoice(
                id = "inv-1",
                invoiceNumber = "INV-000010",
                invoiceType = InvoiceType.POS,
                memberId = "m-1",
                shiftId = "shift-1",
                staffId = "staff-1",
                subtotalToman = 2_400_000L,
                discountToman = 100_000L,
                totalPayableToman = 2_300_000L,
                totalCogsToman = 1_750_000L,
                status = InvoiceStatus.PAID,
                createdAtMs = 3500L,
                items = listOf(
                    InvoiceItem(
                        id = "item-1",
                        invoiceId = "inv-1",
                        itemType = InvoiceItemType.PRODUCT,
                        referenceId = "prod-1",
                        description = "پروتئین وی ۱ کیلویی",
                        qty = 1,
                        unitPriceToman = 2_400_000L,
                        unitCostWacToman = 1_750_000L,
                        lineTotalToman = 2_400_000L,
                    )
                ),
                payments = listOf(
                    Payment(
                        id = "pay-1",
                        invoiceId = "inv-1",
                        channel = PaymentChannel.POS_CARD,
                        amountToman = 2_300_000L,
                        isReversal = false,
                        createdAtMs = 3500L,
                    )
                ),
            )
            db.invoiceDao().upsert(invoice.toEntity(json))
            val loadedInvoice = db.invoiceDao().getById("inv-1")?.toDomain(json)
            assertNotNull(loadedInvoice)
            assertEquals(invoice, loadedInvoice)
            assertEquals(
                1L,
                db.invoiceDao().count(shiftId = "shift-1", memberId = null, status = InvoiceStatus.PAID.name),
            )

            // Slice 3 entities: ExpenseEntity, ShiftHistoryEntity, DashboardSnapshotEntity
            val expense = Expense(
                id = "exp-1",
                shiftId = "shift-1",
                title = "آب معدنی بوفه",
                category = ExpenseCategory.SUPPLIES_RESTOCK,
                amountToman = 150_000L,
                paidFrom = ExpensePaidFrom.CASH_DRAWER,
                staffId = "staff-1",
                createdAtMs = 4000L,
            )
            db.expenseDao().upsert(expense.toEntity())
            assertEquals(listOf(expense), db.expenseDao().list("shift-1", limit = 10, offset = 0).map { it.toDomain() })
            assertEquals(1L, db.expenseDao().count("shift-1"))

            val shiftHistory = ShiftSummaryDto(
                shift = Shift(
                    id = "shift-old-1",
                    title = "شیفت دیروز",
                    openedByStaffId = "staff-1",
                    closedByStaffId = "staff-1",
                    status = ShiftStatus.CLOSED,
                    openedAtMs = 1000L,
                    closedAtMs = 5000L,
                    openingCashToman = 500_000L,
                    expectedCashToman = 1_200_000L,
                    actualCountedCashToman = 1_200_000L,
                    discrepancyToman = 0L,
                    expectedCardToman = 800_000L,
                    actualCardToman = 800_000L,
                    cardDiscrepancyToman = 0L,
                    notes = "تسویه کامل",
                ),
                liveExpectedCashToman = 1_200_000L,
                expenseCount = 2,
                totalExpensesToman = 180_000L,
            )
            db.shiftHistoryDao().upsert(shiftHistory.toEntity())
            assertEquals(listOf(shiftHistory), db.shiftHistoryDao().list(limit = 10, offset = 0).map { it.toDomain() })
            assertEquals(1L, db.shiftHistoryDao().count())

            val dashboard = OwnerDashboardDto(
                snapshot = LiveMetricsSnapshotDto(
                    activeCheckInsCount = 7,
                    occupiedLockersCount = 7,
                    totalLockersCount = 25,
                    openShiftId = "shift-1",
                    liveShiftCashToman = 1_700_000L,
                    liveShiftRevenueToman = 3_500_000L,
                    lowStockCount = 2,
                    expiringSubsCount = 3,
                ),
                todayRevenueToman = 3_500_000L,
                todaySubscriptionRevenueToman = 2_000_000L,
                todayPosRevenueToman = 1_500_000L,
                todayPosGrossProfitToman = 500_000L,
                todayWalletTopUpToman = 400_000L,
                todayExpensesToman = 150_000L,
                revenueByChannel = mapOf(PaymentChannel.POS_CARD to 2_500_000L, PaymentChannel.CASH to 1_000_000L),
                generatedAtMs = 6000L,
            )
            db.dashboardDao().upsert(dashboard.toEntity(json))
            val loadedDash = db.dashboardDao().getLatest()?.toDomain(json)
            assertNotNull(loadedDash)
            assertEquals(dashboard, loadedDash)
        } finally {
            db.close()
            tempDir.deleteRecursively()
        }
    }
}
