package com.gympro.server.service

import com.gympro.domain.calendar.JalaliCalendar
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.model.DebtLedgerEntryType
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.server.db.DebtLedgerTable
import com.gympro.server.db.ExpensesTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.WalletLedgerTable
import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.sum
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.LocalDate
import java.time.ZoneId

class FinancialReportService(
    private val database: Database,
) {
    fun getFinancialSummary(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): FinancialSummaryReportDto = transaction(database) {
        val (rangeStart, rangeEnd, nowMs) = resolveRange(fromMs, toMs)

        val invoicePeriod = (InvoicesTable.createdAtMs greaterEq rangeStart) and
            (InvoicesTable.createdAtMs lessEq rangeEnd)
        val paidInvoices = InvoicesTable.selectAll()
            .where { invoicePeriod and (InvoicesTable.status eq InvoiceStatus.PAID.name) }
            .toList()
        val voidedCount = InvoicesTable.selectAll()
            .where { invoicePeriod and (InvoicesTable.status eq InvoiceStatus.VOIDED.name) }
            .count().toInt()

        var subRevenue = 0L
        var posRevenue = 0L
        var posCogs = 0L
        var walletTopUp = 0L

        for (inv in paidInvoices) {
            val payable = inv[InvoicesTable.totalPayableToman]
            val cogs = inv[InvoicesTable.totalCogsToman]
            when (InvoiceType.valueOf(inv[InvoicesTable.invoiceType])) {
                InvoiceType.SUBSCRIPTION -> subRevenue += payable
                InvoiceType.POS, InvoiceType.MIXED -> {
                    posRevenue += payable
                    posCogs += cogs
                }
                InvoiceType.WALLET_TOPUP -> walletTopUp += payable
            }
        }

        val posGrossProfit = posRevenue - posCogs
        val totalGrossRevenue = subRevenue + posRevenue + walletTopUp

        val paidInvoiceIds = paidInvoices.map { it[InvoicesTable.id] }
        val revenueByChannel = linkedMapOf<PaymentChannel, Long>()
        if (paidInvoiceIds.isNotEmpty()) {
            PaymentsTable.selectAll()
                .where {
                    (PaymentsTable.invoiceId inList paidInvoiceIds) and
                        (PaymentsTable.isReversal eq 0)
                }
                .forEach { p ->
                    val ch = PaymentChannel.valueOf(p[PaymentsTable.channel])
                    revenueByChannel[ch] = (revenueByChannel[ch] ?: 0L) + p[PaymentsTable.amountToman]
                }
        }

        val settledTotal = DebtLedgerTable.signedAmountToman.sum()
        val debtSettledToman = -(DebtLedgerTable.select(settledTotal)
            .where {
                (DebtLedgerTable.createdAtMs greaterEq rangeStart) and
                    (DebtLedgerTable.createdAtMs lessEq rangeEnd) and
                    (DebtLedgerTable.entryType eq DebtLedgerEntryType.SETTLE_PAYMENT.name)
            }
            .single()[settledTotal] ?: 0L)
        val refundedSettledTotal = WalletLedgerTable.signedAmountToman.sum()
        val settledCreditRefundedToWalletToman = WalletLedgerTable.select(refundedSettledTotal)
            .where {
                (WalletLedgerTable.createdAtMs greaterEq rangeStart) and
                    (WalletLedgerTable.createdAtMs lessEq rangeEnd) and
                    (WalletLedgerTable.entryType eq WalletLedgerEntryType.REFUND.name) and
                    (WalletLedgerTable.note like "${PosAndInvoiceService.SETTLED_CREDIT_VOID_REFUND_NOTE_PREFIX}%")
            }
            .single()[refundedSettledTotal] ?: 0L
        val outstandingTotal = MembersTable.debtBalanceToman.sum()
        val totalOutstandingDebtToman = MembersTable.select(outstandingTotal).single()[outstandingTotal] ?: 0L

        val expenseRows = ExpensesTable.selectAll()
            .where {
                (ExpensesTable.createdAtMs greaterEq rangeStart) and
                    (ExpensesTable.createdAtMs lessEq rangeEnd)
            }
            .toList()

        val expensesByCategory = linkedMapOf<ExpenseCategory, Long>()
        var totalExpenses = 0L
        for (exp in expenseRows) {
            val cat = ExpenseCategory.valueOf(exp[ExpensesTable.category])
            val amt = exp[ExpensesTable.amountToman]
            totalExpenses += amt
            expensesByCategory[cat] = (expensesByCategory[cat] ?: 0L) + amt
        }

        val netOperatingProfit = totalGrossRevenue - posCogs - totalExpenses

        FinancialSummaryReportDto(
            fromMs = rangeStart,
            toMs = rangeEnd,
            fromShamsi = JalaliCalendar.toJalali(rangeStart).formatDateTime(),
            toShamsi = JalaliCalendar.toJalali(rangeEnd).formatDateTime(),
            totalGrossRevenueToman = totalGrossRevenue,
            subscriptionRevenueToman = subRevenue,
            posRevenueToman = posRevenue,
            posCogsToman = posCogs,
            posGrossProfitToman = posGrossProfit,
            walletTopUpToman = walletTopUp,
            debtChargedToman = revenueByChannel[PaymentChannel.CREDIT_DEBT] ?: 0L,
            debtSettledToman = debtSettledToman,
            settledCreditRefundedToWalletToman = settledCreditRefundedToWalletToman,
            totalExpensesToman = totalExpenses,
            netOperatingProfitToman = netOperatingProfit,
            paidInvoiceCount = paidInvoices.size,
            voidedInvoiceCount = voidedCount,
            revenueByChannel = revenueByChannel,
            expensesByCategory = expensesByCategory,
            generatedAtMs = nowMs,
            totalOutstandingDebtToman = totalOutstandingDebtToman,
        )
    }

    fun exportFinancialCsv(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): String {
        val summary = getFinancialSummary(fromMs, toMs)
        val rows = mutableListOf<List<String>>()
        rows += listOf("بخش", "شرح", "مبلغ یا مقدار", "از تاریخ شمسی", "تا تاریخ شمسی")

        fun addMetric(section: String, label: String, value: Long) {
            rows += listOf(section, label, value.toString(), summary.fromShamsi, summary.toShamsi)
        }

        addMetric("خلاصه مالی", "کل درآمد ناخالص (تومان)", summary.totalGrossRevenueToman)
        addMetric("خلاصه مالی", "درآمد اشتراک‌ها (تومان)", summary.subscriptionRevenueToman)
        addMetric("خلاصه مالی", "فروش بوفه و مکمل (تومان)", summary.posRevenueToman)
        addMetric("خلاصه مالی", "بهای تمام‌شده کالای فروخته‌شده COGS (تومان)", summary.posCogsToman)
        addMetric("خلاصه مالی", "سود ناخالص بوفه (تومان)", summary.posGrossProfitToman)
        addMetric("خلاصه مالی", "شارژ کیف پول (تومان)", summary.walletTopUpToman)
        addMetric("خلاصه مالی", "نسیه ثبت‌شده (تومان)", summary.debtChargedToman)
        addMetric("خلاصه مالی", "بدهی تسویه‌شده (تومان)", summary.debtSettledToman)
        addMetric(
            "خلاصه مالی",
            "بدهی تسویه‌شده برگشتی به کیف پول بابت ابطال (تومان)",
            summary.settledCreditRefundedToWalletToman,
        )
        rows += listOf("خلاصه مالی", "کل مانده بدهی فعلی اعضا (تومان)", summary.totalOutstandingDebtToman.toString(), "", "")
        addMetric("خلاصه مالی", "مجموع هزینه‌ها (تومان)", summary.totalExpensesToman)
        addMetric("خلاصه مالی", "سود عملیاتی خالص (تومان)", summary.netOperatingProfitToman)
        addMetric("خلاصه مالی", "تعداد فاکتورهای معتبر", summary.paidInvoiceCount.toLong())
        addMetric("خلاصه مالی", "تعداد فاکتورهای ابطالی", summary.voidedInvoiceCount.toLong())

        PaymentChannel.entries.forEach { ch ->
            val amt = summary.revenueByChannel[ch] ?: 0L
            if (amt > 0L) {
                addMetric("تفکیک روش پرداخت", channelLabelFa(ch), amt)
            }
        }

        ExpenseCategory.entries.forEach { cat ->
            val amt = summary.expensesByCategory[cat] ?: 0L
            if (amt > 0L) {
                addMetric("تفکیک هزینه‌ها", expenseCategoryLabelFa(cat), amt)
            }
        }

        return renderCsv(rows)
    }

    fun exportInvoicesCsv(
        fromMs: Long? = null,
        toMs: Long? = null,
    ): String = transaction(database) {
        val (rangeStart, rangeEnd, _) = resolveRange(fromMs, toMs)

        val invoiceRows = InvoicesTable.selectAll()
            .where {
                (InvoicesTable.createdAtMs greaterEq rangeStart) and
                    (InvoicesTable.createdAtMs lessEq rangeEnd)
            }
            .orderBy(InvoicesTable.createdAtMs, SortOrder.DESC)
            .toList()

        val memberIds = invoiceRows.mapNotNull { it[InvoicesTable.memberId] }.distinct()
        val membersById = if (memberIds.isEmpty()) {
            emptyMap()
        } else {
            MembersTable.selectAll()
                .where { MembersTable.id inList memberIds }
                .associate { it[MembersTable.id] to (it[MembersTable.fullName] to it[MembersTable.memberCode]) }
        }

        val invoiceIds = invoiceRows.map { it[InvoicesTable.id] }
        val paymentsByInvoice = if (invoiceIds.isEmpty()) {
            emptyMap()
        } else {
            PaymentsTable.selectAll()
                .where {
                    (PaymentsTable.invoiceId inList invoiceIds) and
                        (PaymentsTable.isReversal eq 0)
                }
                .groupBy { it[PaymentsTable.invoiceId] }
        }

        val rows = mutableListOf<List<String>>()
        rows += listOf(
            "شماره فاکتور",
            "تاریخ شمسی",
            "نوع فاکتور",
            "نام عضو",
            "کد عضویت",
            "جمع کل (تومان)",
            "تخفیف (تومان)",
            "قابل پرداخت (تومان)",
            "بهای تمام‌شده (تومان)",
            "روش‌های پرداخت",
            "وضعیت",
            "دلیل ابطال",
        )

        for (inv in invoiceRows) {
            val invId = inv[InvoicesTable.id]
            val memberId = inv[InvoicesTable.memberId]
            val memberMeta = memberId?.let { membersById[it] }
            val shamsiDate = JalaliCalendar.toJalali(inv[InvoicesTable.createdAtMs]).formatDateTime()
            val invType = invoiceTypeLabelFa(InvoiceType.valueOf(inv[InvoicesTable.invoiceType]))
            val invStatus = if (inv[InvoicesTable.status] == InvoiceStatus.PAID.name) "معتبر" else "ابطال‌شده"
            val paymentsSummary = paymentsByInvoice[invId]
                .orEmpty()
                .joinToString(" | ") { p ->
                    val ch = PaymentChannel.valueOf(p[PaymentsTable.channel])
                    "${channelLabelFa(ch)}: ${p[PaymentsTable.amountToman]}"
                }

            rows += listOf(
                inv[InvoicesTable.invoiceNumber],
                shamsiDate,
                invType,
                memberMeta?.first ?: "مشتری گذری",
                memberMeta?.second ?: "-",
                inv[InvoicesTable.subtotalToman].toString(),
                inv[InvoicesTable.discountToman].toString(),
                inv[InvoicesTable.totalPayableToman].toString(),
                inv[InvoicesTable.totalCogsToman].toString(),
                paymentsSummary,
                invStatus,
                inv[InvoicesTable.voidReason].orEmpty(),
            )
        }

        renderCsv(rows)
    }

    private fun resolveRange(fromMs: Long?, toMs: Long?): Triple<Long, Long, Long> {
        val nowMs = System.currentTimeMillis()
        val tehranZone = ZoneId.of("Asia/Tehran")
        val defaultFromMs = LocalDate.now(tehranZone)
            .minusDays(30)
            .atStartOfDay(tehranZone)
            .toInstant()
            .toEpochMilli()
        val start = fromMs ?: defaultFromMs
        val end = toMs ?: nowMs
        if (start > end) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_DATE_RANGE",
                messageFa = "تاریخ شروع گزارش نمی‌تواند از تاریخ پایان بزرگ‌تر باشد.",
            )
        }
        return Triple(start, end, nowMs)
    }

    private fun renderCsv(rows: List<List<String>>): String {
        val sb = StringBuilder("\uFEFF")
        rows.forEach { cols ->
            sb.append(cols.joinToString(",") { escapeCsvCell(it) })
            sb.append("\r\n")
        }
        return sb.toString()
    }

    private fun escapeCsvCell(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        if (!needsQuotes) return raw
        return "\"${raw.replace("\"", "\"\"")}\""
    }

    private fun channelLabelFa(channel: PaymentChannel): String = when (channel) {
        PaymentChannel.CASH -> "نقدی"
        PaymentChannel.POS_CARD -> "کارتخوان"
        PaymentChannel.BANK_TRANSFER -> "کارت به کارت"
        PaymentChannel.WALLET_DEDUCT -> "کیف پول"
        PaymentChannel.CREDIT_DEBT -> "نسیه"
    }

    private fun expenseCategoryLabelFa(category: ExpenseCategory): String = when (category) {
        ExpenseCategory.RENT_UTILITIES -> "اجاره و قبوض"
        ExpenseCategory.SUPPLIES_RESTOCK -> "تامین و خرید ملزومات"
        ExpenseCategory.EQUIPMENT_MAINTENANCE -> "تعمیر و نگهداری تجهیزات"
        ExpenseCategory.COACH_PAYOUT -> "تسویه مربیان"
        ExpenseCategory.STAFF_SALARY -> "حقوق پرسنل"
        ExpenseCategory.OTHER -> "سایر هزینه‌ها"
    }

    private fun invoiceTypeLabelFa(type: InvoiceType): String = when (type) {
        InvoiceType.SUBSCRIPTION -> "اشتراک"
        InvoiceType.POS -> "بوفه و کالا"
        InvoiceType.MIXED -> "ترکیبی"
        InvoiceType.WALLET_TOPUP -> "شارژ کیف پول"
    }
}
