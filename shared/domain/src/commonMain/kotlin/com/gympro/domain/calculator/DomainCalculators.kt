package com.gympro.domain.calculator

import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.FreezeStatus
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionFreeze
import com.gympro.domain.model.SubscriptionStatus
import kotlin.math.ceil
import kotlin.math.max

private const val MS_PER_DAY: Long = 86_400_000L

sealed interface CheckInValidationResult {
    data object Valid : CheckInValidationResult
    data class Invalid(val errorCode: String, val messageFa: String) : CheckInValidationResult
}

sealed interface FreezeValidationResult {
    data object Valid : FreezeValidationResult
    data class Invalid(val errorCode: String, val messageFa: String) : FreezeValidationResult
}

data class UnfreezeResult(
    val updatedSubscription: Subscription,
    val updatedFreeze: SubscriptionFreeze,
    val daysCredited: Int,
)

object FreezeQuotaCalculator {
    fun remainingFreezeDays(subscription: Subscription): Int =
        (subscription.maxFreezeDays - subscription.usedFreezeDays).coerceAtLeast(0)

    fun validateFreezeRequest(subscription: Subscription, requestedDays: Int): FreezeValidationResult {
        if (requestedDays <= 0) {
            return FreezeValidationResult.Invalid(
                errorCode = "INVALID_FREEZE_DAYS",
                messageFa = "تعداد روز فریز باید بیشتر از صفر باشد.",
            )
        }
        if (subscription.status != SubscriptionStatus.ACTIVE) {
            return FreezeValidationResult.Invalid(
                errorCode = "SUBSCRIPTION_NOT_ACTIVE",
                messageFa = "فقط اشتراک فعال قابل فریز است.",
            )
        }
        val remaining = remainingFreezeDays(subscription)
        if (requestedDays > remaining) {
            return FreezeValidationResult.Invalid(
                errorCode = "FREEZE_QUOTA_EXCEEDED",
                messageFa = "سقف روزهای مجاز فریز کافی نیست (باقی‌مانده: $remaining روز).",
            )
        }
        return FreezeValidationResult.Valid
    }
}

object SubscriptionValidityCalculator {
    fun computeInitialEndsAtMs(startsAtMs: Long, durationDays: Int): Long {
        require(durationDays > 0) { "durationDays must be > 0" }
        return startsAtMs + durationDays.toLong() * MS_PER_DAY
    }

    fun validateCheckIn(subscription: Subscription, nowMs: Long): CheckInValidationResult {
        return when (subscription.status) {
            SubscriptionStatus.FROZEN -> CheckInValidationResult.Invalid(
                errorCode = "SUBSCRIPTION_FROZEN",
                messageFa = "اشتراک عضو در حال حاضر فریز است.",
            )
            SubscriptionStatus.CANCELED -> CheckInValidationResult.Invalid(
                errorCode = "SUBSCRIPTION_CANCELED",
                messageFa = "اشتراک عضو لغو شده است.",
            )
            SubscriptionStatus.DEPLETED -> CheckInValidationResult.Invalid(
                errorCode = "NO_SESSIONS_REMAINING",
                messageFa = "تعداد جلسات اشتراک به پایان رسیده است.",
            )
            SubscriptionStatus.EXPIRED -> CheckInValidationResult.Invalid(
                errorCode = "SUBSCRIPTION_EXPIRED",
                messageFa = "اعتبار اشتراک عضو به پایان رسیده است.",
            )
            SubscriptionStatus.ACTIVE -> {
                if (nowMs < subscription.startsAtMs) {
                    CheckInValidationResult.Invalid(
                        errorCode = "SUBSCRIPTION_NOT_STARTED_YET",
                        messageFa = "تاریخ شروع اشتراک هنوز فرا نرسیده است.",
                    )
                } else if (nowMs > subscription.effectiveEndsAtMs) {
                    CheckInValidationResult.Invalid(
                        errorCode = "SUBSCRIPTION_EXPIRED",
                        messageFa = "اعتبار اشتراک عضو به پایان رسیده است.",
                    )
                } else if (subscription.remainingSessions != null && subscription.remainingSessions <= 0) {
                    CheckInValidationResult.Invalid(
                        errorCode = "NO_SESSIONS_REMAINING",
                        messageFa = "تعداد جلسات اشتراک به پایان رسیده است.",
                    )
                } else {
                    CheckInValidationResult.Valid
                }
            }
        }
    }

    fun deductSessionIfApplicable(subscription: Subscription, nowMs: Long): Subscription {
        val rem = subscription.remainingSessions ?: return subscription
        require(rem > 0) { "Cannot deduct session when remainingSessions <= 0" }
        val newRemaining = rem - 1
        val newStatus = if (newRemaining == 0) SubscriptionStatus.DEPLETED else subscription.status
        return subscription.copy(
            remainingSessions = newRemaining,
            status = newStatus,
            updatedAtMs = nowMs,
        )
    }

    fun restoreSessionOnVoid(subscription: Subscription, nowMs: Long): Subscription {
        val rem = subscription.remainingSessions ?: return subscription
        val maxSessions = subscription.totalSessions ?: Int.MAX_VALUE
        val newRemaining = (rem + 1).coerceAtMost(maxSessions)
        val newStatus = when {
            subscription.status == SubscriptionStatus.CANCELED -> SubscriptionStatus.CANCELED
            subscription.status == SubscriptionStatus.FROZEN -> SubscriptionStatus.FROZEN
            nowMs > subscription.effectiveEndsAtMs -> SubscriptionStatus.EXPIRED
            else -> SubscriptionStatus.ACTIVE
        }
        return subscription.copy(
            remainingSessions = newRemaining,
            status = newStatus,
            updatedAtMs = nowMs,
        )
    }

    fun computeUnfreeze(
        subscription: Subscription,
        freeze: SubscriptionFreeze,
        nowMs: Long,
    ): UnfreezeResult {
        require(subscription.status == SubscriptionStatus.FROZEN) {
            "Subscription must be FROZEN to unfreeze"
        }
        require(freeze.status == FreezeStatus.ACTIVE) {
            "Freeze record must be ACTIVE"
        }

        val elapsedMs = (nowMs - freeze.freezeStartMs).coerceAtLeast(0L)
        val rawElapsedDays = max(1, ceil(elapsedMs.toDouble() / MS_PER_DAY.toDouble()).toInt())
        val remainingQuota = FreezeQuotaCalculator.remainingFreezeDays(subscription)
        val daysCredited = rawElapsedDays.coerceAtMost(remainingQuota)

        val newEffectiveEndsAtMs = subscription.effectiveEndsAtMs + daysCredited.toLong() * MS_PER_DAY
        val newUsedFreezeDays = subscription.usedFreezeDays + daysCredited
        val newStatus = when {
            subscription.remainingSessions != null && subscription.remainingSessions <= 0 -> SubscriptionStatus.DEPLETED
            nowMs > newEffectiveEndsAtMs -> SubscriptionStatus.EXPIRED
            else -> SubscriptionStatus.ACTIVE
        }

        return UnfreezeResult(
            updatedSubscription = subscription.copy(
                effectiveEndsAtMs = newEffectiveEndsAtMs,
                usedFreezeDays = newUsedFreezeDays,
                status = newStatus,
                updatedAtMs = nowMs,
            ),
            updatedFreeze = freeze.copy(
                actualResumedMs = nowMs,
                daysCredited = daysCredited,
                status = FreezeStatus.COMPLETED,
            ),
            daysCredited = daysCredited,
        )
    }
}

data class WacStockInResult(
    val newStockQty: Int,
    val newWacCostToman: Long,
    val newLastCostToman: Long,
)

object WacInventoryCalculator {
    fun calculateNewWac(
        currentStock: Int,
        currentWacToman: Long,
        qtyAdded: Int,
        unitPurchaseCostToman: Long,
    ): Long {
        require(currentStock >= 0) { "currentStock must be >= 0" }
        require(currentWacToman >= 0L) { "currentWacToman must be >= 0" }
        require(qtyAdded > 0) { "qtyAdded must be > 0" }
        require(unitPurchaseCostToman >= 0L) { "unitPurchaseCostToman must be >= 0" }

        val qCurr = currentStock.toLong()
        val totalQty = qCurr + qtyAdded.toLong()
        if (qCurr == 0L) return unitPurchaseCostToman

        // Integer-safe half-up division without floating point error:
        // Divide (qCurr * currentWac + qtyAdded * unitCost + totalQty/2) / totalQty,
        // using quotient/remainder split to prevent Long multiplication overflow.
        val currValQ = currentWacToman / totalQty
        val currValR = currentWacToman % totalQty
        val addValQ = unitPurchaseCostToman / totalQty
        val addValR = unitPurchaseCostToman % totalQty

        val baseSum = qCurr * currValQ + qtyAdded.toLong() * addValQ
        val remSum = qCurr * currValR + qtyAdded.toLong() * addValR + (totalQty / 2L)
        return baseSum + (remSum / totalQty)
    }

    fun calculateStockIn(
        currentStock: Int,
        currentWacToman: Long,
        qtyAdded: Int,
        unitPurchaseCostToman: Long,
    ): WacStockInResult {
        val newWac = calculateNewWac(
            currentStock = currentStock,
            currentWacToman = currentWacToman,
            qtyAdded = qtyAdded,
            unitPurchaseCostToman = unitPurchaseCostToman,
        )
        return WacStockInResult(
            newStockQty = currentStock + qtyAdded,
            newWacCostToman = newWac,
            newLastCostToman = unitPurchaseCostToman,
        )
    }
}

data class ShiftReconciliationSummary(
    val openingFloatToman: Long,
    val subscriptionCashInToman: Long,
    val posCashInToman: Long,
    val walletTopUpCashInToman: Long,
    val debtSettlementCashInToman: Long = 0L,
    val cashExpensesOutToman: Long,
    val voidCashRefundsOutToman: Long,
    val expectedCashInDrawerToman: Long,
    val actualCountedCashToman: Long,
    val discrepancyToman: Long,
)

object CashDrawerReconciler {
    fun expectedCashInDrawerToman(entries: List<CashLedgerEntry>): Long =
        entries.sumOf { it.signedAmountToman }

    fun reconcile(
        entries: List<CashLedgerEntry>,
        actualCountedCashToman: Long,
    ): ShiftReconciliationSummary {
        var openingFloat = 0L
        var subCashIn = 0L
        var posCashIn = 0L
        var walletCashIn = 0L
        var debtSettlementCashIn = 0L
        var expensesOut = 0L
        var refundsOut = 0L

        for (entry in entries) {
            when (entry.entryType) {
                CashLedgerEntryType.OPENING_FLOAT -> openingFloat += entry.signedAmountToman
                CashLedgerEntryType.SUBSCRIPTION_CASH_IN -> subCashIn += entry.signedAmountToman
                CashLedgerEntryType.POS_CASH_IN -> posCashIn += entry.signedAmountToman
                CashLedgerEntryType.WALLET_TOPUP_CASH_IN -> walletCashIn += entry.signedAmountToman
                CashLedgerEntryType.DEBT_SETTLEMENT_CASH_IN -> debtSettlementCashIn += entry.signedAmountToman
                CashLedgerEntryType.CASH_EXPENSE_OUT -> expensesOut += -entry.signedAmountToman
                CashLedgerEntryType.VOID_CASH_REFUND_OUT -> refundsOut += -entry.signedAmountToman
            }
        }

        val expected = expectedCashInDrawerToman(entries)
        return ShiftReconciliationSummary(
            openingFloatToman = openingFloat,
            subscriptionCashInToman = subCashIn,
            posCashInToman = posCashIn,
            walletTopUpCashInToman = walletCashIn,
            debtSettlementCashInToman = debtSettlementCashIn,
            cashExpensesOutToman = expensesOut,
            voidCashRefundsOutToman = refundsOut,
            expectedCashInDrawerToman = expected,
            actualCountedCashToman = actualCountedCashToman,
            discrepancyToman = actualCountedCashToman - expected,
        )
    }
}

object AuditHashPayloadBuilder {
    const val GENESIS_PREVIOUS_HASH: String =
        "0000000000000000000000000000000000000000000000000000000000000000"

    fun buildCanonicalPayload(
        previousHash: String,
        sequenceNumber: Long,
        timestampMs: Long,
        staffId: String,
        actionType: String,
        entityType: String,
        entityId: String,
        metadataJson: String,
    ): String {
        return "$previousHash|$sequenceNumber|$timestampMs|$staffId|$actionType|$entityType|$entityId|$metadataJson"
    }
}
