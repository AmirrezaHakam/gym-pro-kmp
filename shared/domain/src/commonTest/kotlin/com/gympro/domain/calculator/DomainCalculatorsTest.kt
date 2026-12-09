package com.gympro.domain.calculator

import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.FreezeStatus
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionFreeze
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DomainCalculatorsTest {
    private val dayMs = 86_400_000L

    private fun sampleSub(
        planType: PlanType = PlanType.SESSION_PACK,
        status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
        startsAtMs: Long = 1_000_000_000_000L,
        durationDays: Int = 30,
        totalSessions: Int? = 12,
        remainingSessions: Int? = 12,
        maxFreezeDays: Int = 10,
        usedFreezeDays: Int = 0,
    ): Subscription {
        val ends = SubscriptionValidityCalculator.computeInitialEndsAtMs(startsAtMs, durationDays)
        return Subscription(
            id = "sub-1",
            memberId = "mem-1",
            planId = "plan-1",
            planTitleSnapshot = "12 Sessions",
            planType = planType,
            status = status,
            startsAtMs = startsAtMs,
            originalEndsAtMs = ends,
            effectiveEndsAtMs = ends,
            totalSessions = totalSessions,
            remainingSessions = remainingSessions,
            maxFreezeDays = maxFreezeDays,
            usedFreezeDays = usedFreezeDays,
            createdByStaffId = "staff-1",
            createdAtMs = startsAtMs,
            updatedAtMs = startsAtMs,
        )
    }

    @Test
    fun `subscription validity detects expiry, frozen, and session depletion`() {
        val sub = sampleSub(totalSessions = 1, remainingSessions = 1)
        val now = sub.startsAtMs + dayMs

        assertIs<CheckInValidationResult.Valid>(SubscriptionValidityCalculator.validateCheckIn(sub, now))

        val afterDeduct = SubscriptionValidityCalculator.deductSessionIfApplicable(sub, now)
        assertEquals(0, afterDeduct.remainingSessions)
        assertEquals(SubscriptionStatus.DEPLETED, afterDeduct.status)

        val depletedCheck = SubscriptionValidityCalculator.validateCheckIn(afterDeduct, now + 1000)
        val invalidDepleted = assertIs<CheckInValidationResult.Invalid>(depletedCheck)
        assertEquals("NO_SESSIONS_REMAINING", invalidDepleted.errorCode)

        val restored = SubscriptionValidityCalculator.restoreSessionOnVoid(afterDeduct, now + 2000)
        assertEquals(1, restored.remainingSessions)
        assertEquals(SubscriptionStatus.ACTIVE, restored.status)

        val expiredCheck = SubscriptionValidityCalculator.validateCheckIn(
            restored,
            restored.effectiveEndsAtMs + 1L,
        )
        val invalidExpired = assertIs<CheckInValidationResult.Invalid>(expiredCheck)
        assertEquals("SUBSCRIPTION_EXPIRED", invalidExpired.errorCode)

        val futureCheck = SubscriptionValidityCalculator.validateCheckIn(
            restored,
            restored.startsAtMs - 1L,
        )
        val invalidFuture = assertIs<CheckInValidationResult.Invalid>(futureCheck)
        assertEquals("SUBSCRIPTION_NOT_STARTED_YET", invalidFuture.errorCode)
    }

    @Test
    fun `subscription freeze and unfreeze shifts effectiveEndsAtMs accurately`() {
        val activeSub = sampleSub(planType = PlanType.UNLIMITED_TIME, totalSessions = null, remainingSessions = null)
        assertIs<FreezeValidationResult.Valid>(FreezeQuotaCalculator.validateFreezeRequest(activeSub, 5))
        assertIs<FreezeValidationResult.Invalid>(FreezeQuotaCalculator.validateFreezeRequest(activeSub, 11))

        val freezeStart = activeSub.startsAtMs + 5 * dayMs
        val frozenSub = activeSub.copy(status = SubscriptionStatus.FROZEN)
        val freezeRecord = SubscriptionFreeze(
            id = "frz-1",
            subscriptionId = frozenSub.id,
            memberId = frozenSub.memberId,
            freezeStartMs = freezeStart,
            scheduledEndMs = freezeStart + 5 * dayMs,
            status = FreezeStatus.ACTIVE,
            createdByStaffId = "staff-1",
            createdAtMs = freezeStart,
        )

        // Resumed 3 days and 2 hours later -> ceil = 4 days credited
        val resumeMs = freezeStart + 3 * dayMs + 2 * 3_600_000L
        val result = SubscriptionValidityCalculator.computeUnfreeze(frozenSub, freezeRecord, resumeMs)

        assertEquals(4, result.daysCredited)
        assertEquals(4, result.updatedSubscription.usedFreezeDays)
        assertEquals(frozenSub.effectiveEndsAtMs + 4 * dayMs, result.updatedSubscription.effectiveEndsAtMs)
        assertEquals(SubscriptionStatus.ACTIVE, result.updatedSubscription.status)
        assertEquals(FreezeStatus.COMPLETED, result.updatedFreeze.status)
    }

    @Test
    fun `wac inventory calculator uses integer half-up rounding`() {
        // Empty stock -> exact purchase cost
        val first = WacInventoryCalculator.calculateStockIn(
            currentStock = 0,
            currentWacToman = 0L,
            qtyAdded = 10,
            unitPurchaseCostToman = 100_000L,
        )
        assertEquals(10, first.newStockQty)
        assertEquals(100_000L, first.newWacCostToman)

        // 10 @ 100_000 + 5 @ 130_000 = 1_650_000 / 15 = 110_000
        val second = WacInventoryCalculator.calculateStockIn(
            currentStock = first.newStockQty,
            currentWacToman = first.newWacCostToman,
            qtyAdded = 5,
            unitPurchaseCostToman = 130_000L,
        )
        assertEquals(15, second.newStockQty)
        assertEquals(110_000L, second.newWacCostToman)

        // Half-up check: 1 @ 10 + 1 @ 11 = 21 / 2 = 10.5 -> 11
        val halfUp = WacInventoryCalculator.calculateNewWac(
            currentStock = 1,
            currentWacToman = 10L,
            qtyAdded = 1,
            unitPurchaseCostToman = 11L,
        )
        assertEquals(11L, halfUp)
    }

    @Test
    fun `cash drawer reconciler sums all ledger entry types accurately`() {
        val entries = listOf(
            CashLedgerEntry("1", "s1", CashLedgerEntryType.OPENING_FLOAT, 500_000L, "SHIFT", "s1", "", "u1", 1L),
            CashLedgerEntry("2", "s1", CashLedgerEntryType.SUBSCRIPTION_CASH_IN, 1_200_000L, "INVOICE", "i1", "", "u1", 2L),
            CashLedgerEntry("3", "s1", CashLedgerEntryType.POS_CASH_IN, 350_000L, "INVOICE", "i2", "", "u1", 3L),
            CashLedgerEntry("4", "s1", CashLedgerEntryType.WALLET_TOPUP_CASH_IN, 200_000L, "INVOICE", "i3", "", "u1", 4L),
            CashLedgerEntry("5", "s1", CashLedgerEntryType.DEBT_SETTLEMENT_CASH_IN, 120_000L, "DEBT_SETTLEMENT", "d1", "", "u1", 5L),
            CashLedgerEntry("6", "s1", CashLedgerEntryType.CASH_EXPENSE_OUT, -150_000L, "EXPENSE", "e1", "", "u1", 6L),
            CashLedgerEntry("7", "s1", CashLedgerEntryType.VOID_CASH_REFUND_OUT, -100_000L, "INVOICE", "i2", "", "u1", 7L),
        )
        // Expected: 500k + 1200k + 350k + 200k + 120k - 150k - 100k = 2_120_000
        val summary = CashDrawerReconciler.reconcile(entries, actualCountedCashToman = 2_100_000L)
        assertEquals(500_000L, summary.openingFloatToman)
        assertEquals(1_200_000L, summary.subscriptionCashInToman)
        assertEquals(350_000L, summary.posCashInToman)
        assertEquals(200_000L, summary.walletTopUpCashInToman)
        assertEquals(120_000L, summary.debtSettlementCashInToman)
        assertEquals(150_000L, summary.cashExpensesOutToman)
        assertEquals(100_000L, summary.voidCashRefundsOutToman)
        assertEquals(2_120_000L, summary.expectedCashInDrawerToman)
        assertEquals(-20_000L, summary.discrepancyToman)
    }

    @Test
    fun `audit hash payload builder formats deterministic canonical string`() {
        val payload = AuditHashPayloadBuilder.buildCanonicalPayload(
            previousHash = AuditHashPayloadBuilder.GENESIS_PREVIOUS_HASH,
            sequenceNumber = 1L,
            timestampMs = 1764400000000L,
            staffId = "staff-1",
            actionType = "CHECKIN_CREATED",
            entityType = "CHECK_IN",
            entityId = "chk-1",
            metadataJson = """{"memberId":"m1"}""",
        )
        assertEquals(64, AuditHashPayloadBuilder.GENESIS_PREVIOUS_HASH.length)
        assertEquals(
            "${"0".repeat(64)}|1|1764400000000|staff-1|CHECKIN_CREATED|CHECK_IN|chk-1|{\"memberId\":\"m1\"}",
            payload,
        )
    }

    @Test
    fun `rbac policy enforces owner, manager, and receptionist boundaries`() {
        assertTrue(RbacPolicy.hasPermission(StaffRole.OWNER, Permission.MANAGE_STAFF))
        assertTrue(RbacPolicy.hasPermission(StaffRole.OWNER, Permission.CLOSE_SHIFT))
        assertFalse(RbacPolicy.hasPermission(StaffRole.OWNER, Permission.PIN_QUICK_SWITCH))

        assertTrue(RbacPolicy.hasPermission(StaffRole.MANAGER, Permission.VOID_CHECKIN))
        assertTrue(RbacPolicy.hasPermission(StaffRole.MANAGER, Permission.CLOSE_SHIFT))
        assertTrue(RbacPolicy.hasPermission(StaffRole.MANAGER, Permission.VERIFY_AUDIT_CHAIN))

        assertTrue(RbacPolicy.hasPermission(StaffRole.RECEPTIONIST, Permission.PERFORM_CHECKIN_AND_FREEZE))
        assertTrue(RbacPolicy.hasPermission(StaffRole.RECEPTIONIST, Permission.OPEN_SHIFT))
        assertTrue(RbacPolicy.hasPermission(StaffRole.RECEPTIONIST, Permission.PIN_QUICK_SWITCH))
        assertFalse(RbacPolicy.hasPermission(StaffRole.RECEPTIONIST, Permission.CLOSE_SHIFT))
        assertFalse(RbacPolicy.hasPermission(StaffRole.RECEPTIONIST, Permission.MANAGE_PLANS))
        assertFalse(RbacPolicy.hasPermission(StaffRole.RECEPTIONIST, Permission.VOID_CHECKIN))
    }
}
