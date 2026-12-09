package com.gympro.server.service

import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.FreezeStatus
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.InvoiceItemType
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.ExpensesTable
import com.gympro.server.db.InventoryMovementsTable
import com.gympro.server.db.InvoiceItemsTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.LockersTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.MembershipPlansTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.ProductsTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.db.StaffUsersTable
import com.gympro.server.db.SubscriptionFreezesTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.db.WalletLedgerTable
import com.gympro.server.security.PasswordHasher
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private const val MS_PER_DAY = 86_400_000L

object SeedService {
    fun seedIfEmpty(database: Database, config: ServerConfig) {
        if (!config.seedEnabled) return

        transaction(database) {
            val nowMs = System.currentTimeMillis()
            val hasStaff = StaffUsersTable.selectAll().limit(1).any()
            var ownerId = StaffUsersTable.selectAll()
                .where { StaffUsersTable.username eq config.seedOwnerUsername }
                .limit(1)
                .firstOrNull()
                ?.get(StaffUsersTable.id)

            if (!hasStaff) {
                ownerId = UUID.randomUUID().toString()
                val initialPassword = if (config.demoSeedEnabled) {
                    config.seedOwnerPassword ?: ServerConfig.DEV_DEFAULT_SEED_OWNER_PASSWORD
                } else {
                    config.seedOwnerPassword ?: generateBootstrapPassword().also { generated ->
                        printBootstrapBanner(
                            username = config.seedOwnerUsername,
                            password = generated,
                        )
                    }
                }
                val requirePasswordChange = if (config.demoSeedEnabled || config.skipInitialOwnerPasswordRotationForTests) {
                    0
                } else {
                    1
                }
                StaffUsersTable.insert {
                    it[id] = ownerId
                    it[fullName] = "مدیر باشگاه"
                    it[username] = config.seedOwnerUsername
                    it[mobile] = config.seedOwnerMobile
                    it[role] = StaffRole.OWNER.name
                    it[passwordHash] = PasswordHasher.hash(initialPassword)
                    it[pinHash] = null
                    it[allowPinSwitch] = 0
                    it[isActive] = 1
                    it[mustChangePassword] = requirePasswordChange
                    it[createdAtMs] = nowMs
                    it[updatedAtMs] = nowMs
                }
            }

            val hasPlans = MembershipPlansTable.selectAll().limit(1).any()
            if (!hasPlans) {
                MembershipPlansTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[title] = "اشتراک ماهانه نامحدود"
                    it[planType] = PlanType.UNLIMITED_TIME.name
                    it[durationDays] = 30
                    it[includedSessions] = null
                    it[maxFreezeDays] = 7
                    it[priceToman] = 1_500_000L
                    it[isActive] = 1
                    it[sortOrder] = 1
                    it[createdAtMs] = nowMs
                    it[updatedAtMs] = nowMs
                }
                MembershipPlansTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[title] = "پکیج ۱۲ جلسه‌ای"
                    it[planType] = PlanType.SESSION_PACK.name
                    it[durationDays] = 45
                    it[includedSessions] = 12
                    it[maxFreezeDays] = 5
                    it[priceToman] = 1_200_000L
                    it[isActive] = 1
                    it[sortOrder] = 2
                    it[createdAtMs] = nowMs
                    it[updatedAtMs] = nowMs
                }
            }

            val hasLockers = LockersTable.selectAll().limit(1).any()
            if (!hasLockers) {
                for (i in 1..6) {
                    val code = "M-${i.toString().padStart(2, '0')}"
                    LockersTable.insert {
                        it[id] = UUID.randomUUID().toString()
                        it[lockerNumber] = code
                        it[zone] = "GENERAL"
                        it[status] = LockerStatus.AVAILABLE.name
                        it[currentCheckInId] = null
                        it[updatedAtMs] = nowMs
                    }
                }
            }

            val hasProducts = ProductsTable.selectAll().limit(1).any()
            if (!hasProducts) {
                val samples = listOf(
                    Triple("DRK-WATER-01", "آب معدنی بزرگ", "DRINK") to Triple(25_000L, 12_000L, 48),
                    Triple("DRK-ESPR-01", "اسپرسو دوبل", "PROTEIN_SHAKE") to Triple(85_000L, 35_000L, 30),
                    Triple("SUP-WHEY-01", "شیک پروتئین وی", "PROTEIN_SHAKE") to Triple(180_000L, 95_000L, 20),
                    Triple("BAR-PROT-01", "پروتئین بار شکلاتی", "SUPPLEMENT") to Triple(140_000L, 85_000L, 15),
                )
                samples.forEach { (meta, nums) ->
                    val (sku, name, cat) = meta
                    val (salePrice, cost, qty) = nums
                    ProductsTable.insert {
                        it[id] = UUID.randomUUID().toString()
                        it[ProductsTable.sku] = sku
                        it[ProductsTable.name] = name
                        it[category] = cat
                        it[salePriceToman] = salePrice
                        it[lastCostToman] = cost
                        it[wacCostToman] = cost
                        it[stockQty] = qty
                        it[minStockAlert] = 5
                        it[isActive] = 1
                        it[updatedAtMs] = nowMs
                    }
                }
            }

            if (config.demoSeedEnabled) {
                val isFreshDemoDb = !MembersTable.selectAll().limit(1).any() &&
                    !ShiftsTable.selectAll().limit(1).any()
                if (isFreshDemoDb) {
                    seedDemoStateInTx(
                        nowMs = nowMs,
                        ownerId = ownerId ?: StaffUsersTable.selectAll().first()[StaffUsersTable.id],
                    )
                }
            }
        }
    }

    private fun seedDemoStateInTx(nowMs: Long, ownerId: String) {
        val tehranZone = ZoneId.of("Asia/Tehran")
        val todayStartMs = LocalDate.now(tehranZone)
            .atStartOfDay(tehranZone)
            .toInstant()
            .toEpochMilli()
        val todayElapsedMs = (nowMs - todayStartMs).coerceAtLeast(60_000L)

        val closedShiftStartMs = todayStartMs - 16L * 3_600_000L
        val closedShiftEndMs = todayStartMs - 8L * 3_600_000L
        val openShiftStartMs = nowMs - minOf(3L * 3_600_000L, todayElapsedMs * 4L / 5L)
        val subSaleTodayMs = nowMs - minOf(90L * 60_000L, todayElapsedMs * 3L / 5L)
        val checkIn1Ms = nowMs - minOf(45L * 60_000L, todayElapsedMs * 2L / 5L)
        val checkIn2Ms = checkIn1Ms + 120_000L
        val posSaleMs = nowMs - minOf(20L * 60_000L, todayElapsedMs / 5L)
        val expenseMs = nowMs - minOf(10L * 60_000L, todayElapsedMs / 10L)

        // 1. Additional staff: MANAGER + RECEPTIONIST with PIN quick-switch
        val managerId = ensureStaffAccountInTx(
            username = "manager",
            mobile = "09120000002",
            fullName = "سعید کریمی (مدیر داخلی)",
            role = StaffRole.MANAGER,
            password = "Manager@1234",
            pin = "2222",
            nowMs = closedShiftStartMs,
        )
        val receptionId = ensureStaffAccountInTx(
            username = "reception",
            mobile = "09120000003",
            fullName = "نگار رضایی (پذیرش)",
            role = StaffRole.RECEPTIONIST,
            password = "Recep@1234",
            pin = "1234",
            nowMs = closedShiftStartMs,
        )

        AuditService.appendInTx(
            staffId = ownerId,
            actionType = "DEMO_STAFF_INITIALIZED",
            severity = AuditSeverity.INFO,
            entityType = "STAFF",
            entityId = managerId,
            description = "ایجاد حساب‌های مدیر داخلی و پذیرش نسخه دمو",
            timestampMs = closedShiftStartMs,
        )

        // Resolve seeded plans, lockers, products
        val plans = MembershipPlansTable.selectAll().toList()
        val unlimitedPlan = plans.first { it[MembershipPlansTable.planType] == PlanType.UNLIMITED_TIME.name }
        val sessionPackPlan = plans.first { it[MembershipPlansTable.planType] == PlanType.SESSION_PACK.name }

        val lockers = LockersTable.selectAll().toList().associateBy { it[LockersTable.lockerNumber] }
        val locker1 = lockers.getValue("M-01")
        val locker2 = lockers.getValue("M-02")

        val products = ProductsTable.selectAll().toList().associateBy { it[ProductsTable.sku] }
        val waterProd = products.getValue("DRK-WATER-01")
        val barProd = products.getValue("BAR-PROT-01")

        // Adjust initial stock of BAR-PROT-01 to 5 before selling 2 so stock ends at 3 (< minStockAlert 5)
        ProductsTable.update({ ProductsTable.id eq barProd[ProductsTable.id] }) {
            it[stockQty] = 5
            it[updatedAtMs] = closedShiftStartMs
        }

        // 2. Prior closed shift (yesterday) with clean reconciliation (0 discrepancy)
        val closedShiftId = UUID.randomUUID().toString()
        val closedOpeningCash = 1_000_000L
        val closedSubCash = 1_500_000L
        val closedExpectedCash = closedOpeningCash + closedSubCash
        ShiftsTable.insert {
            it[id] = closedShiftId
            it[title] = "شیفت صبح دیروز"
            it[openedByStaffId] = managerId
            it[closedByStaffId] = managerId
            it[status] = ShiftStatus.CLOSED.name
            it[openedAtMs] = closedShiftStartMs
            it[closedAtMs] = closedShiftEndMs
            it[openingCashToman] = closedOpeningCash
            it[expectedCashToman] = closedExpectedCash
            it[actualCountedCashToman] = closedExpectedCash
            it[discrepancyToman] = 0L
            it[expectedCardToman] = 1_200_000L
            it[actualCardToman] = 1_200_000L
            it[cardDiscrepancyToman] = 0L
            it[notes] = "تسویه کامل صندوق بدون مغایرت"
        }
        CashLedgerService.appendInTx(
            shiftId = closedShiftId,
            entryType = CashLedgerEntryType.OPENING_FLOAT,
            signedAmountToman = closedOpeningCash,
            referenceType = "SHIFT",
            referenceId = closedShiftId,
            note = "موجودی اولیه صندوق در شروع شیفت",
            staffId = managerId,
            createdAtMs = closedShiftStartMs,
        )
        AuditService.appendInTx(
            staffId = managerId,
            actionType = "SHIFT_OPENED",
            severity = AuditSeverity.INFO,
            entityType = "SHIFT",
            entityId = closedShiftId,
            description = "شروع شیفت صبح دیروز با تنخواه $closedOpeningCash تومان",
            metadataJson = """{"openingCashToman":$closedOpeningCash}""",
            timestampMs = closedShiftStartMs,
        )

        // 3. Seed 7 realistic Persian members
        val m1Id = insertMemberInTx("GYM-1001", "امیرحسین محمدی", "09121112233", 0L, 500_000L, closedShiftStartMs)
        val m2Id = insertMemberInTx("GYM-1002", "پارسا رضایی", "09122223344", 0L, 500_000L, closedShiftStartMs)
        val m3Id = insertMemberInTx("GYM-1003", "مهرداد کاظمی", "09123334455", 250_000L, 500_000L, closedShiftStartMs)
        val m4Id = insertMemberInTx("GYM-1004", "کیانوش فرهادی", "09124445566", 0L, 300_000L, closedShiftStartMs)
        val m5Id = insertMemberInTx("GYM-1005", "سهراب اکبری", "09125556677", 0L, 300_000L, closedShiftStartMs)
        val m6Id = insertMemberInTx("GYM-1006", "رضا جلالی", "09126667788", 0L, 300_000L, closedShiftStartMs)
        val m7Id = insertMemberInTx("GYM-1007", "نیما صادقی", "09127778899", 100_000L, 500_000L, closedShiftStartMs)

        // Seed wallet ledger history for m3 & m7
        WalletLedgerTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[memberId] = m3Id
            it[entryType] = WalletLedgerEntryType.TOPUP.name
            it[signedAmountToman] = 250_000L
            it[resultingBalanceToman] = 250_000L
            it[referenceInvoiceId] = null
            it[note] = "شارژ اولیه کیف پول عضو"
            it[staffId] = managerId
            it[createdAtMs] = closedShiftStartMs + 5_000L
        }
        WalletLedgerTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[memberId] = m7Id
            it[entryType] = WalletLedgerEntryType.TOPUP.name
            it[signedAmountToman] = 100_000L
            it[resultingBalanceToman] = 100_000L
            it[referenceInvoiceId] = null
            it[note] = "شارژ کیف پول عضو"
            it[staffId] = managerId
            it[createdAtMs] = closedShiftStartMs + 6_000L
        }

        // Subscriptions in yesterday's closed shift (m1 active unlimited + m2 active 12-session pack)
        var invoiceCounter = 1L
        val inv1Id = insertPaidPlanInvoiceInTx(
            invoiceNumber = formatInvoiceNumber(invoiceCounter++),
            shiftId = closedShiftId,
            staffId = managerId,
            memberId = m1Id,
            memberName = "امیرحسین محمدی",
            planId = unlimitedPlan[MembershipPlansTable.id],
            planTitle = unlimitedPlan[MembershipPlansTable.title],
            amountToman = unlimitedPlan[MembershipPlansTable.priceToman],
            channel = PaymentChannel.CASH,
            addCashLedger = true,
            createdAtMs = closedShiftStartMs + 600_000L,
        )
        val sub1Id = insertSubscriptionInTx(
            memberId = m1Id,
            planRow = unlimitedPlan,
            invoiceId = inv1Id,
            status = SubscriptionStatus.ACTIVE,
            startsAtMs = nowMs - 10L * MS_PER_DAY,
            originalEndsAtMs = nowMs + 20L * MS_PER_DAY,
            effectiveEndsAtMs = nowMs + 20L * MS_PER_DAY,
            remainingSessions = null,
            usedFreezeDays = 0,
            staffId = managerId,
            createdAtMs = closedShiftStartMs + 600_000L,
        )

        val inv2Id = insertPaidPlanInvoiceInTx(
            invoiceNumber = formatInvoiceNumber(invoiceCounter++),
            shiftId = closedShiftId,
            staffId = managerId,
            memberId = m2Id,
            memberName = "پارسا رضایی",
            planId = sessionPackPlan[MembershipPlansTable.id],
            planTitle = sessionPackPlan[MembershipPlansTable.title],
            amountToman = sessionPackPlan[MembershipPlansTable.priceToman],
            channel = PaymentChannel.POS_CARD,
            addCashLedger = false,
            createdAtMs = closedShiftStartMs + 1_200_000L,
        )
        val sub2Id = insertSubscriptionInTx(
            memberId = m2Id,
            planRow = sessionPackPlan,
            invoiceId = inv2Id,
            status = SubscriptionStatus.ACTIVE,
            startsAtMs = nowMs - 8L * MS_PER_DAY,
            originalEndsAtMs = nowMs + 37L * MS_PER_DAY,
            effectiveEndsAtMs = nowMs + 37L * MS_PER_DAY,
            remainingSessions = 8, // 1 session will be tied to the active check-in below
            usedFreezeDays = 0,
            staffId = managerId,
            createdAtMs = closedShiftStartMs + 1_200_000L,
        )

        // Frozen subscription (m4), Expiring-soon by date (m5, 2 days left), Expiring-soon by sessions (m6, 2 left), Expired (m7)
        val sub4Id = insertSubscriptionInTx(
            memberId = m4Id,
            planRow = unlimitedPlan,
            invoiceId = null,
            status = SubscriptionStatus.FROZEN,
            startsAtMs = nowMs - 15L * MS_PER_DAY,
            originalEndsAtMs = nowMs + 15L * MS_PER_DAY,
            effectiveEndsAtMs = nowMs + 18L * MS_PER_DAY,
            remainingSessions = null,
            usedFreezeDays = 3,
            staffId = managerId,
            createdAtMs = nowMs - 15L * MS_PER_DAY,
        )
        SubscriptionFreezesTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[subscriptionId] = sub4Id
            it[memberId] = m4Id
            it[freezeStartMs] = nowMs - 1L * MS_PER_DAY
            it[scheduledEndMs] = nowMs + 2L * MS_PER_DAY
            it[actualResumedMs] = null
            it[daysCredited] = 3
            it[reason] = "سفر کاری"
            it[status] = FreezeStatus.ACTIVE.name
            it[createdByStaffId] = managerId
            it[createdAtMs] = nowMs - 1L * MS_PER_DAY
        }

        insertSubscriptionInTx(
            memberId = m5Id,
            planRow = unlimitedPlan,
            invoiceId = null,
            status = SubscriptionStatus.ACTIVE,
            startsAtMs = nowMs - 28L * MS_PER_DAY,
            originalEndsAtMs = nowMs + 2L * MS_PER_DAY,
            effectiveEndsAtMs = nowMs + 2L * MS_PER_DAY,
            remainingSessions = null,
            usedFreezeDays = 0,
            staffId = managerId,
            createdAtMs = nowMs - 28L * MS_PER_DAY,
        )

        insertSubscriptionInTx(
            memberId = m6Id,
            planRow = sessionPackPlan,
            invoiceId = null,
            status = SubscriptionStatus.ACTIVE,
            startsAtMs = nowMs - 27L * MS_PER_DAY,
            originalEndsAtMs = nowMs + 18L * MS_PER_DAY,
            effectiveEndsAtMs = nowMs + 18L * MS_PER_DAY,
            remainingSessions = 2,
            usedFreezeDays = 0,
            staffId = managerId,
            createdAtMs = nowMs - 27L * MS_PER_DAY,
        )

        insertSubscriptionInTx(
            memberId = m7Id,
            planRow = unlimitedPlan,
            invoiceId = null,
            status = SubscriptionStatus.EXPIRED,
            startsAtMs = nowMs - 40L * MS_PER_DAY,
            originalEndsAtMs = nowMs - 10L * MS_PER_DAY,
            effectiveEndsAtMs = nowMs - 10L * MS_PER_DAY,
            remainingSessions = null,
            usedFreezeDays = 0,
            staffId = managerId,
            createdAtMs = nowMs - 40L * MS_PER_DAY,
        )

        // Close yesterday's shift in Audit Log
        AuditService.appendInTx(
            staffId = managerId,
            actionType = "SHIFT_CLOSED",
            severity = AuditSeverity.INFO,
            entityType = "SHIFT",
            entityId = closedShiftId,
            description = "بستن شیفت «شیفت صبح دیروز» | انتظار: $closedExpectedCash | شمارش: $closedExpectedCash | مغایرت: 0",
            metadataJson = """{"expectedCashToman":$closedExpectedCash,"actualCountedCashToman":$closedExpectedCash,"discrepancyToman":0}""",
            timestampMs = closedShiftEndMs,
        )

        // 4. Current open shift ("شیفت عصر" with 1,000,000 Toman float)
        val openShiftId = UUID.randomUUID().toString()
        val openFloat = 1_000_000L
        ShiftsTable.insert {
            it[id] = openShiftId
            it[title] = "شیفت عصر"
            it[openedByStaffId] = receptionId
            it[closedByStaffId] = null
            it[status] = ShiftStatus.OPEN.name
            it[openedAtMs] = openShiftStartMs
            it[closedAtMs] = null
            it[openingCashToman] = openFloat
            it[expectedCashToman] = openFloat
            it[actualCountedCashToman] = null
            it[discrepancyToman] = 0L
            it[expectedCardToman] = 0L
            it[actualCardToman] = null
            it[cardDiscrepancyToman] = 0L
            it[notes] = ""
        }
        CashLedgerService.appendInTx(
            shiftId = openShiftId,
            entryType = CashLedgerEntryType.OPENING_FLOAT,
            signedAmountToman = openFloat,
            referenceType = "SHIFT",
            referenceId = openShiftId,
            note = "موجودی اولیه صندوق در شروع شیفت",
            staffId = receptionId,
            createdAtMs = openShiftStartMs,
        )
        AuditService.appendInTx(
            staffId = receptionId,
            actionType = "SHIFT_OPENED",
            severity = AuditSeverity.INFO,
            entityType = "SHIFT",
            entityId = openShiftId,
            description = "شروع شیفت عصر با تنخواه $openFloat تومان",
            metadataJson = """{"openingCashToman":$openFloat}""",
            timestampMs = openShiftStartMs,
        )

        // Today's active subscription sale in the open shift (m3, paid via POS_CARD)
        val inv3Id = insertPaidPlanInvoiceInTx(
            invoiceNumber = formatInvoiceNumber(invoiceCounter++),
            shiftId = openShiftId,
            staffId = receptionId,
            memberId = m3Id,
            memberName = "مهرداد کاظمی",
            planId = unlimitedPlan[MembershipPlansTable.id],
            planTitle = unlimitedPlan[MembershipPlansTable.title],
            amountToman = unlimitedPlan[MembershipPlansTable.priceToman],
            channel = PaymentChannel.POS_CARD,
            addCashLedger = false,
            createdAtMs = subSaleTodayMs,
        )
        val sub3Id = insertSubscriptionInTx(
            memberId = m3Id,
            planRow = unlimitedPlan,
            invoiceId = inv3Id,
            status = SubscriptionStatus.ACTIVE,
            startsAtMs = subSaleTodayMs,
            originalEndsAtMs = subSaleTodayMs + 30L * MS_PER_DAY,
            effectiveEndsAtMs = subSaleTodayMs + 30L * MS_PER_DAY,
            remainingSessions = null,
            usedFreezeDays = 0,
            staffId = receptionId,
            createdAtMs = subSaleTodayMs,
        )
        AuditService.appendInTx(
            staffId = receptionId,
            actionType = "SUBSCRIPTION_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "SUBSCRIPTION",
            entityId = sub3Id,
            description = "فروش اشتراک ${unlimitedPlan[MembershipPlansTable.title]} به مهرداد کاظمی",
            metadataJson = """{"memberId":"$m3Id","invoiceId":"$inv3Id","totalPayableToman":${unlimitedPlan[MembershipPlansTable.priceToman]}}""",
            timestampMs = subSaleTodayMs,
        )

        // 5. Two currently checked-in members occupying lockers M-01 and M-02
        val chk1Id = UUID.randomUUID().toString()
        CheckInsTable.insert {
            it[id] = chk1Id
            it[memberId] = m1Id
            it[subscriptionId] = sub1Id
            it[lockerId] = locker1[LockersTable.id]
            it[shiftId] = openShiftId
            it[staffId] = receptionId
            it[idempotencyKey] = "demo-checkin-1"
            it[sessionDeducted] = 0
            it[status] = CheckInStatus.CHECKED_IN.name
            it[checkedInAtMs] = checkIn1Ms
            it[checkedOutAtMs] = null
            it[notes] = "ورود شیفت عصر"
        }
        LockersTable.update({ LockersTable.id eq locker1[LockersTable.id] }) {
            it[status] = LockerStatus.OCCUPIED.name
            it[currentCheckInId] = chk1Id
            it[updatedAtMs] = checkIn1Ms
        }
        AuditService.appendInTx(
            staffId = receptionId,
            actionType = "CHECKIN_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "CHECK_IN",
            entityId = chk1Id,
            description = "ثبت ورود امیرحسین محمدی",
            metadataJson = """{"memberId":"$m1Id","sessionDeducted":false}""",
            timestampMs = checkIn1Ms,
        )

        val chk2Id = UUID.randomUUID().toString()
        CheckInsTable.insert {
            it[id] = chk2Id
            it[memberId] = m2Id
            it[subscriptionId] = sub2Id
            it[lockerId] = locker2[LockersTable.id]
            it[shiftId] = openShiftId
            it[staffId] = receptionId
            it[idempotencyKey] = "demo-checkin-2"
            it[sessionDeducted] = 1
            it[status] = CheckInStatus.CHECKED_IN.name
            it[checkedInAtMs] = checkIn2Ms
            it[checkedOutAtMs] = null
            it[notes] = "ورود پکیج جلسه‌ای"
        }
        LockersTable.update({ LockersTable.id eq locker2[LockersTable.id] }) {
            it[status] = LockerStatus.OCCUPIED.name
            it[currentCheckInId] = chk2Id
            it[updatedAtMs] = checkIn2Ms
        }
        AuditService.appendInTx(
            staffId = receptionId,
            actionType = "CHECKIN_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "CHECK_IN",
            entityId = chk2Id,
            description = "ثبت ورود پارسا رضایی",
            metadataJson = """{"memberId":"$m2Id","sessionDeducted":true}""",
            timestampMs = checkIn2Ms,
        )

        // 6. Completed POS sale (cash + card split) driving BAR-PROT-01 stock below minStockAlert (5 -> 3)
        val posInvoiceId = UUID.randomUUID().toString()
        val posInvoiceNumber = formatInvoiceNumber(invoiceCounter++)
        val barQty = 2
        val waterQty = 2
        val barPrice = barProd[ProductsTable.salePriceToman]
        val barWac = barProd[ProductsTable.wacCostToman]
        val waterPrice = waterProd[ProductsTable.salePriceToman]
        val waterWac = waterProd[ProductsTable.wacCostToman]
        val posSubtotal = barQty * barPrice + waterQty * waterPrice // 280k + 50k = 330k
        val posCogs = barQty * barWac + waterQty * waterWac         // 170k + 24k = 194k
        val posCash = 130_000L
        val posCard = posSubtotal - posCash                        // 200k

        InvoicesTable.insert {
            it[id] = posInvoiceId
            it[invoiceNumber] = posInvoiceNumber
            it[invoiceType] = InvoiceType.POS.name
            it[memberId] = m3Id
            it[shiftId] = openShiftId
            it[staffId] = receptionId
            it[subtotalToman] = posSubtotal
            it[discountToman] = 0L
            it[totalPayableToman] = posSubtotal
            it[totalCogsToman] = posCogs
            it[status] = InvoiceStatus.PAID.name
            it[voidReason] = null
            it[voidedByStaffId] = null
            it[voidedAtMs] = null
            it[createdAtMs] = posSaleMs
        }

        ProductsTable.update({ ProductsTable.id eq barProd[ProductsTable.id] }) {
            it[stockQty] = 3
            it[updatedAtMs] = posSaleMs
        }
        InventoryMovementsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[productId] = barProd[ProductsTable.id]
            it[movementType] = InventoryMovementType.SALE_OUT.name
            it[qtyDelta] = -barQty
            it[unitCostToman] = barWac
            it[resultingStock] = 3
            it[resultingWac] = barWac
            it[referenceType] = "INVOICE"
            it[referenceId] = posInvoiceId
            it[note] = "فروش بوفه ($posInvoiceNumber)"
            it[staffId] = receptionId
            it[createdAtMs] = posSaleMs
        }
        InvoiceItemsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[invoiceId] = posInvoiceId
            it[itemType] = InvoiceItemType.PRODUCT.name
            it[referenceId] = barProd[ProductsTable.id]
            it[description] = barProd[ProductsTable.name]
            it[qty] = barQty
            it[unitPriceToman] = barPrice
            it[unitCostWacToman] = barWac
            it[lineTotalToman] = barQty * barPrice
        }

        val newWaterStock = waterProd[ProductsTable.stockQty] - waterQty
        ProductsTable.update({ ProductsTable.id eq waterProd[ProductsTable.id] }) {
            it[stockQty] = newWaterStock
            it[updatedAtMs] = posSaleMs
        }
        InventoryMovementsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[productId] = waterProd[ProductsTable.id]
            it[movementType] = InventoryMovementType.SALE_OUT.name
            it[qtyDelta] = -waterQty
            it[unitCostToman] = waterWac
            it[resultingStock] = newWaterStock
            it[resultingWac] = waterWac
            it[referenceType] = "INVOICE"
            it[referenceId] = posInvoiceId
            it[note] = "فروش بوفه ($posInvoiceNumber)"
            it[staffId] = receptionId
            it[createdAtMs] = posSaleMs
        }
        InvoiceItemsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[invoiceId] = posInvoiceId
            it[itemType] = InvoiceItemType.PRODUCT.name
            it[referenceId] = waterProd[ProductsTable.id]
            it[description] = waterProd[ProductsTable.name]
            it[qty] = waterQty
            it[unitPriceToman] = waterPrice
            it[unitCostWacToman] = waterWac
            it[lineTotalToman] = waterQty * waterPrice
        }

        PaymentsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[invoiceId] = posInvoiceId
            it[channel] = PaymentChannel.CASH.name
            it[amountToman] = posCash
            it[isReversal] = 0
            it[createdAtMs] = posSaleMs
        }
        PaymentsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[invoiceId] = posInvoiceId
            it[channel] = PaymentChannel.POS_CARD.name
            it[amountToman] = posCard
            it[isReversal] = 0
            it[createdAtMs] = posSaleMs
        }
        CashLedgerService.appendInTx(
            shiftId = openShiftId,
            entryType = CashLedgerEntryType.POS_CASH_IN,
            signedAmountToman = posCash,
            referenceType = "INVOICE",
            referenceId = posInvoiceId,
            note = "فروش بوفه و مکمل ($posInvoiceNumber)",
            staffId = receptionId,
            createdAtMs = posSaleMs,
        )
        AuditService.appendInTx(
            staffId = receptionId,
            actionType = "POS_CHECKOUT",
            severity = AuditSeverity.INFO,
            entityType = "INVOICE",
            entityId = posInvoiceId,
            description = "صدور فاکتور بوفه $posInvoiceNumber به مبلغ $posSubtotal تومان",
            metadataJson = """{"invoiceNumber":"$posInvoiceNumber","totalPayableToman":$posSubtotal}""",
            timestampMs = posSaleMs,
        )

        // 7. Cash operating expense (150,000 Toman) in open shift
        val expenseId = UUID.randomUUID().toString()
        val expenseAmount = 150_000L
        val expenseTitle = "خرید یخ و ملزومات نظافت بوفه"
        ExpensesTable.insert {
            it[id] = expenseId
            it[shiftId] = openShiftId
            it[title] = expenseTitle
            it[category] = ExpenseCategory.SUPPLIES_RESTOCK.name
            it[amountToman] = expenseAmount
            it[paidFrom] = ExpensePaidFrom.CASH_DRAWER.name
            it[staffId] = receptionId
            it[createdAtMs] = expenseMs
        }
        CashLedgerService.appendInTx(
            shiftId = openShiftId,
            entryType = CashLedgerEntryType.CASH_EXPENSE_OUT,
            signedAmountToman = -expenseAmount,
            referenceType = "EXPENSE",
            referenceId = expenseId,
            note = "هزینه نقدی: $expenseTitle",
            staffId = receptionId,
            createdAtMs = expenseMs,
        )
        AuditService.appendInTx(
            staffId = receptionId,
            actionType = "EXPENSE_RECORDED",
            severity = AuditSeverity.INFO,
            entityType = "EXPENSE",
            entityId = expenseId,
            description = "ثبت هزینه «$expenseTitle» به مبلغ $expenseAmount تومان (CASH_DRAWER)",
            metadataJson = """{"shiftId":"$openShiftId","category":"SUPPLIES_RESTOCK","amountToman":$expenseAmount}""",
            timestampMs = expenseMs,
        )

        ShiftService.syncShiftExpectedCardInTx(openShiftId)
    }

    private fun ensureStaffAccountInTx(
        username: String,
        mobile: String,
        fullName: String,
        role: StaffRole,
        password: String,
        pin: String,
        nowMs: Long,
    ): String {
        val existing = StaffUsersTable.selectAll()
            .where { StaffUsersTable.username eq username }
            .limit(1)
            .firstOrNull()
        if (existing != null) return existing[StaffUsersTable.id]

        val id = UUID.randomUUID().toString()
        StaffUsersTable.insert {
            it[StaffUsersTable.id] = id
            it[StaffUsersTable.fullName] = fullName
            it[StaffUsersTable.username] = username
            it[StaffUsersTable.mobile] = mobile
            it[StaffUsersTable.role] = role.name
            it[passwordHash] = PasswordHasher.hash(password)
            it[pinHash] = PasswordHasher.hash(pin)
            it[allowPinSwitch] = 1
            it[isActive] = 1
            it[mustChangePassword] = 0
            it[createdAtMs] = nowMs
            it[updatedAtMs] = nowMs
        }
        return id
    }

    private fun insertMemberInTx(
        code: String,
        fullName: String,
        mobile: String,
        walletBalanceToman: Long,
        creditDebtLimitToman: Long,
        createdAtMs: Long,
    ): String {
        val id = UUID.randomUUID().toString()
        MembersTable.insert {
            it[MembersTable.id] = id
            it[memberCode] = code
            it[MembersTable.fullName] = fullName
            it[MembersTable.mobile] = mobile
            it[nationalCode] = null
            it[emergencyContactName] = null
            it[emergencyContactPhone] = null
            it[photoPath] = null
            it[notes] = "عضو نمونه نسخه دمو"
            it[MembersTable.walletBalanceToman] = walletBalanceToman
            it[MembersTable.debtBalanceToman] = 0L
            it[MembersTable.creditDebtLimitToman] = creditDebtLimitToman
            it[isActive] = 1
            it[MembersTable.createdAtMs] = createdAtMs
            it[updatedAtMs] = createdAtMs
        }
        return id
    }

    private fun insertPaidPlanInvoiceInTx(
        invoiceNumber: String,
        shiftId: String,
        staffId: String,
        memberId: String,
        memberName: String,
        planId: String,
        planTitle: String,
        amountToman: Long,
        channel: PaymentChannel,
        addCashLedger: Boolean,
        createdAtMs: Long,
    ): String {
        val invoiceId = UUID.randomUUID().toString()
        InvoicesTable.insert {
            it[id] = invoiceId
            it[InvoicesTable.invoiceNumber] = invoiceNumber
            it[invoiceType] = InvoiceType.SUBSCRIPTION.name
            it[InvoicesTable.memberId] = memberId
            it[InvoicesTable.shiftId] = shiftId
            it[InvoicesTable.staffId] = staffId
            it[subtotalToman] = amountToman
            it[discountToman] = 0L
            it[totalPayableToman] = amountToman
            it[totalCogsToman] = 0L
            it[status] = InvoiceStatus.PAID.name
            it[voidReason] = null
            it[voidedByStaffId] = null
            it[voidedAtMs] = null
            it[InvoicesTable.createdAtMs] = createdAtMs
        }
        InvoiceItemsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[InvoiceItemsTable.invoiceId] = invoiceId
            it[itemType] = InvoiceItemType.PLAN.name
            it[referenceId] = planId
            it[description] = planTitle
            it[qty] = 1
            it[unitPriceToman] = amountToman
            it[unitCostWacToman] = 0L
            it[lineTotalToman] = amountToman
        }
        PaymentsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[PaymentsTable.invoiceId] = invoiceId
            it[PaymentsTable.channel] = channel.name
            it[PaymentsTable.amountToman] = amountToman
            it[isReversal] = 0
            it[PaymentsTable.createdAtMs] = createdAtMs
        }
        if (addCashLedger && channel == PaymentChannel.CASH) {
            CashLedgerService.appendInTx(
                shiftId = shiftId,
                entryType = CashLedgerEntryType.SUBSCRIPTION_CASH_IN,
                signedAmountToman = amountToman,
                referenceType = "INVOICE",
                referenceId = invoiceId,
                note = "فروش اشتراک $planTitle به $memberName",
                staffId = staffId,
                createdAtMs = createdAtMs,
            )
        }
        return invoiceId
    }

    private fun insertSubscriptionInTx(
        memberId: String,
        planRow: org.jetbrains.exposed.v1.core.ResultRow,
        invoiceId: String?,
        status: SubscriptionStatus,
        startsAtMs: Long,
        originalEndsAtMs: Long,
        effectiveEndsAtMs: Long,
        remainingSessions: Int?,
        usedFreezeDays: Int,
        staffId: String,
        createdAtMs: Long,
    ): String {
        val subId = UUID.randomUUID().toString()
        SubscriptionsTable.insert {
            it[id] = subId
            it[SubscriptionsTable.memberId] = memberId
            it[planId] = planRow[MembershipPlansTable.id]
            it[planTitleSnapshot] = planRow[MembershipPlansTable.title]
            it[planType] = planRow[MembershipPlansTable.planType]
            it[SubscriptionsTable.invoiceId] = invoiceId
            it[SubscriptionsTable.status] = status.name
            it[SubscriptionsTable.startsAtMs] = startsAtMs
            it[SubscriptionsTable.originalEndsAtMs] = originalEndsAtMs
            it[SubscriptionsTable.effectiveEndsAtMs] = effectiveEndsAtMs
            it[totalSessions] = planRow[MembershipPlansTable.includedSessions]
            it[SubscriptionsTable.remainingSessions] = remainingSessions
            it[maxFreezeDays] = planRow[MembershipPlansTable.maxFreezeDays]
            it[SubscriptionsTable.usedFreezeDays] = usedFreezeDays
            it[createdByStaffId] = staffId
            it[SubscriptionsTable.createdAtMs] = createdAtMs
            it[updatedAtMs] = createdAtMs
        }
        return subId
    }

    private fun formatInvoiceNumber(counter: Long): String =
        "INV-${counter.toString().padStart(6, '0')}"

    private fun generateBootstrapPassword(): String {
        val upper = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val lower = "abcdefghijklmnopqrstuvwxyz"
        val digits = "0123456789"
        val symbols = "!@#$%^&*()-_=+"
        val all = upper + lower + digits + symbols
        val random = SecureRandom()
        val chars = CharArray(16)
        chars[0] = upper[random.nextInt(upper.length)]
        chars[1] = lower[random.nextInt(lower.length)]
        chars[2] = digits[random.nextInt(digits.length)]
        chars[3] = symbols[random.nextInt(symbols.length)]
        for (i in 4 until chars.size) {
            chars[i] = all[random.nextInt(all.length)]
        }
        for (i in chars.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars)
    }

    private fun printBootstrapBanner(username: String, password: String) {
        println(
            buildString {
                appendLine("============================================================")
                appendLine("  GYMPRO ONE-TIME INITIAL OWNER CREDENTIALS (BOOTSTRAP)")
                appendLine("  Username : $username")
                appendLine("  Password : $password")
                appendLine("  Notice   : Password change is required on first login.")
                appendLine("============================================================")
            }
        )
    }
}
