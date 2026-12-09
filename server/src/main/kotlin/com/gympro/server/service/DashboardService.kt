package com.gympro.server.service

import com.gympro.domain.calculator.CashDrawerReconciler
import com.gympro.domain.dto.DailyTrendPointDto
import com.gympro.domain.dto.ExpiringSubscriptionDto
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import com.gympro.domain.dto.LowStockProductDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.ExpensesTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.LockersTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.ProductsTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.service.ShiftService.Companion.toCashLedgerEntry
import com.gympro.server.service.ShiftService.Companion.toShift
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil

private const val MS_PER_DAY = 86_400_000L
private const val DISCREPANCY_ALERT_THRESHOLD_TOMAN = 50_000L

class DashboardService(
    private val database: Database,
    private val shiftService: ShiftService,
) {
    fun getSnapshot(): LiveMetricsSnapshotDto = transaction(database) {
        computeSnapshotInTx()
    }

    fun listExpiringSubscriptions(withinDays: Int = 7): List<ExpiringSubscriptionDto> = transaction(database) {
        computeExpiringSubscriptionsInTx(
            nowMs = System.currentTimeMillis(),
            withinDays = withinDays.coerceIn(1, 60),
        )
    }

    fun getOwnerDashboard(fromMs: Long? = null, toMs: Long? = null): OwnerDashboardDto {
        val activeShift: ShiftDetailDto? = shiftService.getCurrentShift()

        return transaction(database) {
            val nowMs = System.currentTimeMillis()
            val tehranZone = ZoneId.of("Asia/Tehran")
            val defaultFromMs = LocalDate.now(tehranZone)
                .atStartOfDay(tehranZone)
                .toInstant()
                .toEpochMilli()

            val rangeStart = fromMs ?: defaultFromMs
            val rangeEnd = toMs ?: nowMs

            val snapshot = computeSnapshotInTx(nowMs)

            val paidInvoices = InvoicesTable.selectAll()
                .where {
                    (InvoicesTable.status eq InvoiceStatus.PAID.name) and
                        (InvoicesTable.createdAtMs greaterEq rangeStart) and
                        (InvoicesTable.createdAtMs lessEq rangeEnd)
                }
                .toList()

            var totalRevenue = 0L
            var subRevenue = 0L
            var posRevenue = 0L
            var posProfit = 0L
            var walletTopUp = 0L

            for (inv in paidInvoices) {
                val payable = inv[InvoicesTable.totalPayableToman]
                val cogs = inv[InvoicesTable.totalCogsToman]
                val type = InvoiceType.valueOf(inv[InvoicesTable.invoiceType])
                totalRevenue += payable
                when (type) {
                    InvoiceType.SUBSCRIPTION -> subRevenue += payable
                    InvoiceType.POS, InvoiceType.MIXED -> {
                        posRevenue += payable
                        posProfit += (payable - cogs)
                    }
                    InvoiceType.WALLET_TOPUP -> walletTopUp += payable
                }
            }

            val invoiceIds = paidInvoices.map { it[InvoicesTable.id] }
            val revenueByChannel = mutableMapOf<PaymentChannel, Long>()
            if (invoiceIds.isNotEmpty()) {
                PaymentsTable.selectAll()
                    .where {
                        (PaymentsTable.invoiceId inList invoiceIds) and
                            (PaymentsTable.isReversal eq 0)
                    }
                    .forEach { p ->
                        val ch = PaymentChannel.valueOf(p[PaymentsTable.channel])
                        revenueByChannel[ch] = (revenueByChannel[ch] ?: 0L) + p[PaymentsTable.amountToman]
                    }
            }

            val todayExpenses = ExpensesTable.selectAll()
                .where {
                    (ExpensesTable.createdAtMs greaterEq rangeStart) and
                        (ExpensesTable.createdAtMs lessEq rangeEnd)
                }
                .sumOf { it[ExpensesTable.amountToman] }

            val expiringSubs = computeExpiringSubscriptionsInTx(nowMs = nowMs, withinDays = 7)

            val lowStock = ProductsTable.selectAll()
                .where { ProductsTable.isActive eq 1 }
                .filter { it[ProductsTable.stockQty] <= it[ProductsTable.minStockAlert] }
                .sortedBy { it[ProductsTable.stockQty] }
                .take(20)
                .map {
                    LowStockProductDto(
                        productId = it[ProductsTable.id],
                        sku = it[ProductsTable.sku],
                        name = it[ProductsTable.name],
                        category = it[ProductsTable.category],
                        stockQty = it[ProductsTable.stockQty],
                        minStockAlert = it[ProductsTable.minStockAlert],
                    )
                }

            val shiftAlerts = ShiftsTable.selectAll()
                .where { ShiftsTable.status eq ShiftStatus.CLOSED.name }
                .orderBy(ShiftsTable.closedAtMs, SortOrder.DESC)
                .limit(15)
                .map { it.toShift() }
                .filter { abs(it.discrepancyToman) > DISCREPANCY_ALERT_THRESHOLD_TOMAN }
                .take(5)
                .map { s ->
                    val dir = if (s.discrepancyToman > 0L) "اضافی" else "کسری"
                    "مغایرت صندوق در شیفت «${s.title}»: ${abs(s.discrepancyToman)} تومان $dir"
                }

            val weeklyTrend = computeWeeklyTrendInTx(todayTehran = LocalDate.now(tehranZone), tehranZone = tehranZone)

            OwnerDashboardDto(
                snapshot = snapshot,
                activeShift = activeShift,
                todayRevenueToman = totalRevenue,
                todaySubscriptionRevenueToman = subRevenue,
                todayPosRevenueToman = posRevenue,
                todayPosGrossProfitToman = posProfit,
                todayWalletTopUpToman = walletTopUp,
                todayExpensesToman = todayExpenses,
                revenueByChannel = revenueByChannel,
                expiringSubscriptions = expiringSubs,
                lowStockProducts = lowStock,
                recentShiftAlerts = shiftAlerts,
                weeklyTrend = weeklyTrend,
                generatedAtMs = nowMs,
            )
        }
    }

    private fun computeWeeklyTrendInTx(
        todayTehran: LocalDate,
        tehranZone: ZoneId,
    ): List<DailyTrendPointDto> {
        val oldestDay = todayTehran.minusDays(6)
        val weekStartMs = oldestDay.atStartOfDay(tehranZone).toInstant().toEpochMilli()
        val weekEndMs = todayTehran.plusDays(1).atStartOfDay(tehranZone).toInstant().toEpochMilli() - 1L

        val revenueByBucket = LongArray(7)
        val checkInsByBucket = IntArray(7)

        InvoicesTable.selectAll()
            .where {
                (InvoicesTable.status eq InvoiceStatus.PAID.name) and
                    (InvoicesTable.createdAtMs greaterEq weekStartMs) and
                    (InvoicesTable.createdAtMs lessEq weekEndMs)
            }
            .forEach { inv ->
                val bucket = ((inv[InvoicesTable.createdAtMs] - weekStartMs) / MS_PER_DAY).toInt()
                if (bucket in 0..6) {
                    revenueByBucket[bucket] += inv[InvoicesTable.totalPayableToman]
                }
            }

        CheckInsTable.selectAll()
            .where {
                (CheckInsTable.status neq CheckInStatus.VOIDED.name) and
                    (CheckInsTable.checkedInAtMs greaterEq weekStartMs) and
                    (CheckInsTable.checkedInAtMs lessEq weekEndMs)
            }
            .forEach { chk ->
                val bucket = ((chk[CheckInsTable.checkedInAtMs] - weekStartMs) / MS_PER_DAY).toInt()
                if (bucket in 0..6) {
                    checkInsByBucket[bucket] += 1
                }
            }

        return (0..6).map { idx ->
            DailyTrendPointDto(
                dateEpochMs = weekStartMs + idx.toLong() * MS_PER_DAY,
                revenueToman = revenueByBucket[idx],
                checkInsCount = checkInsByBucket[idx],
            )
        }
    }

    private fun computeExpiringSubscriptionsInTx(
        nowMs: Long,
        withinDays: Int,
    ): List<ExpiringSubscriptionDto> {
        val cutoffMs = nowMs + withinDays.toLong() * MS_PER_DAY
        val activeSubs = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.status eq SubscriptionStatus.ACTIVE.name }
            .orderBy(SubscriptionsTable.effectiveEndsAtMs, SortOrder.ASC)
            .filter { row ->
                val endsAt = row[SubscriptionsTable.effectiveEndsAtMs]
                val remSessions = row[SubscriptionsTable.remainingSessions]
                endsAt <= cutoffMs || (remSessions != null && remSessions <= 2)
            }
            .take(20)

        if (activeSubs.isEmpty()) return emptyList()
        val memberIds = activeSubs.map { it[SubscriptionsTable.memberId] }.distinct()
        val membersById = MembersTable.selectAll()
            .where { MembersTable.id inList memberIds }
            .associateBy { it[MembersTable.id] }

        return activeSubs.mapNotNull { row ->
            val member = membersById[row[SubscriptionsTable.memberId]] ?: return@mapNotNull null
            val endsAt = row[SubscriptionsTable.effectiveEndsAtMs]
            val daysRemaining = ceil((endsAt - nowMs).toDouble() / MS_PER_DAY.toDouble())
                .toInt()
                .coerceAtLeast(0)
            ExpiringSubscriptionDto(
                subscriptionId = row[SubscriptionsTable.id],
                memberId = member[MembersTable.id],
                memberName = member[MembersTable.fullName],
                memberMobile = member[MembersTable.mobile],
                planTitle = row[SubscriptionsTable.planTitleSnapshot],
                effectiveEndsAtMs = endsAt,
                remainingSessions = row[SubscriptionsTable.remainingSessions],
                daysRemaining = daysRemaining,
            )
        }
    }

    companion object {
        fun computeSnapshotInTx(nowMs: Long = System.currentTimeMillis()): LiveMetricsSnapshotDto {
            val activeCheckIns = CheckInsTable.selectAll()
                .where { CheckInsTable.status eq CheckInStatus.CHECKED_IN.name }
                .count()
                .toInt()

            val allLockers = LockersTable.selectAll().toList()
            val occupiedLockers = allLockers.count { it[LockersTable.status] == LockerStatus.OCCUPIED.name }

            val openShiftRow = ShiftsTable.selectAll()
                .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
                .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
                .limit(1)
                .firstOrNull()
            val openShiftId = openShiftRow?.get(ShiftsTable.id)

            val liveShiftCash = if (openShiftId != null) {
                val entries = CashLedgerTable.selectAll()
                    .where { CashLedgerTable.shiftId eq openShiftId }
                    .map { it.toCashLedgerEntry() }
                CashDrawerReconciler.expectedCashInDrawerToman(entries)
            } else {
                0L
            }

            val liveShiftRevenue = if (openShiftId != null) {
                InvoicesTable.selectAll()
                    .where {
                        (InvoicesTable.shiftId eq openShiftId) and
                            (InvoicesTable.status eq InvoiceStatus.PAID.name)
                    }
                    .sumOf { it[InvoicesTable.totalPayableToman] }
            } else {
                0L
            }

            val lowStockCount = ProductsTable.selectAll()
                .where { ProductsTable.isActive eq 1 }
                .count { it[ProductsTable.stockQty] <= it[ProductsTable.minStockAlert] }

            val cutoffMs = nowMs + 7L * MS_PER_DAY
            val expiringCount = SubscriptionsTable.selectAll()
                .where { SubscriptionsTable.status eq SubscriptionStatus.ACTIVE.name }
                .count { row ->
                    val endsAt = row[SubscriptionsTable.effectiveEndsAtMs]
                    val remSessions = row[SubscriptionsTable.remainingSessions]
                    endsAt <= cutoffMs || (remSessions != null && remSessions <= 2)
                }

            return LiveMetricsSnapshotDto(
                activeCheckInsCount = activeCheckIns,
                occupiedLockersCount = occupiedLockers,
                totalLockersCount = allLockers.size,
                openShiftId = openShiftId,
                liveShiftCashToman = liveShiftCash,
                liveShiftRevenueToman = liveShiftRevenue,
                lowStockCount = lowStockCount,
                expiringSubsCount = expiringCount,
            )
        }
    }
}
