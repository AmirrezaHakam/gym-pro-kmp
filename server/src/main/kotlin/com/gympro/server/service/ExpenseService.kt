package com.gympro.server.service

import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.Expense
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import com.gympro.server.db.ExpensesTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.plugins.AppException
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID

private const val RECEPTIONIST_MAX_CASH_EXPENSE_TOMAN = 500_000L

class ExpenseService(
    private val database: Database,
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {
    fun createExpenseInTx(
        staffId: String,
        actorRole: StaffRole,
        request: CreateExpenseRequest,
    ): Expense {
        val title = request.title.trim()
        if (title.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_EXPENSE_TITLE",
                messageFa = "عنوان هزینه نمی‌تواند خالی باشد.",
            )
        }
        if (request.amountToman <= 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_EXPENSE_AMOUNT",
                messageFa = "مبلغ هزینه باید بیشتر از صفر باشد.",
            )
        }

        val isPayroll = request.category == ExpenseCategory.COACH_PAYOUT ||
            request.category == ExpenseCategory.STAFF_SALARY
        if (isPayroll && !RbacPolicy.hasPermission(actorRole, Permission.RECORD_PAYROLL_EXPENSE)) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "RBAC_DENIED",
                messageFa = "ثبت پرداخت حقوق یا دستمزد مربی فقط برای مالک یا مدیر مجاز است.",
            )
        }

        if (request.paidFrom == ExpensePaidFrom.CASH_DRAWER &&
            actorRole == StaffRole.RECEPTIONIST &&
            request.amountToman > RECEPTIONIST_MAX_CASH_EXPENSE_TOMAN
        ) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "RBAC_DENIED",
                messageFa = "ثبت هزینه نقدی بالای ۵۰۰,۰۰۰ تومان از صندوق فقط برای مالک یا مدیر مجاز است.",
            )
        }

        val shiftId = ShiftService.requireOpenShiftIdInTx()

        if (request.paidFrom == ExpensePaidFrom.CASH_DRAWER) {
            val liveExpectedCash = CashLedgerService.expectedCashInDrawerInTx(shiftId)
            if (request.amountToman > liveExpectedCash) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "INSUFFICIENT_DRAWER_CASH",
                    messageFa = "موجودی نقدی صندوق (${liveExpectedCash} تومان) برای پرداخت این هزینه کافی نیست.",
                    details = mapOf(
                        "availableCashToman" to liveExpectedCash.toString(),
                        "requestedAmountToman" to request.amountToman.toString(),
                    ),
                )
            }
        }

        val nowMs = System.currentTimeMillis()
        val expenseId = UUID.randomUUID().toString()

        ExpensesTable.insert {
            it[id] = expenseId
            it[ExpensesTable.shiftId] = shiftId
            it[ExpensesTable.title] = title
            it[category] = request.category.name
            it[amountToman] = request.amountToman
            it[paidFrom] = request.paidFrom.name
            it[ExpensesTable.staffId] = staffId
            it[createdAtMs] = nowMs
        }

        if (request.paidFrom == ExpensePaidFrom.CASH_DRAWER) {
            CashLedgerService.appendInTx(
                shiftId = shiftId,
                entryType = CashLedgerEntryType.CASH_EXPENSE_OUT,
                signedAmountToman = -request.amountToman,
                referenceType = "EXPENSE",
                referenceId = expenseId,
                note = "هزینه نقدی: $title",
                staffId = staffId,
                createdAtMs = nowMs,
            )
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "EXPENSE_RECORDED",
            severity = AuditSeverity.INFO,
            entityType = "EXPENSE",
            entityId = expenseId,
            description = "ثبت هزینه «$title» به مبلغ ${request.amountToman} تومان (${request.paidFrom.name})",
            metadataJson = """{"shiftId":"$shiftId","category":"${request.category.name}","amountToman":${request.amountToman},"paidFrom":"${request.paidFrom.name}"}""",
            timestampMs = nowMs,
        )

        broadcaster?.emitShiftEvent(action = "EXPENSE", shiftId = shiftId, nowMs = nowMs)
        broadcaster?.emitSnapshotInTx(nowMs = nowMs)

        return Expense(
            id = expenseId,
            shiftId = shiftId,
            title = title,
            category = request.category,
            amountToman = request.amountToman,
            paidFrom = request.paidFrom,
            staffId = staffId,
            createdAtMs = nowMs,
        )
    }

    fun listExpenses(
        shiftId: String?,
        actorRole: StaffRole,
        page: Int,
        pageSize: Int,
    ): PagedResponse<Expense> = transaction(database) {
        val targetShiftId = shiftId?.trim()?.takeIf { it.isNotEmpty() }
        if (targetShiftId != null && actorRole == StaffRole.RECEPTIONIST) {
            val shiftRow = ShiftsTable.selectAll()
                .where { ShiftsTable.id eq targetShiftId }
                .limit(1)
                .firstOrNull()
            if (shiftRow == null || shiftRow[ShiftsTable.status] != ShiftStatus.OPEN.name) {
                throw AppException(
                    status = HttpStatusCode.Forbidden,
                    code = "RBAC_DENIED",
                    messageFa = "دسترسی به هزینه‌های شیفت‌های بسته فقط برای مدیر مجاز است.",
                )
            }
        }

        val effectiveShiftId = if (targetShiftId != null) {
            targetShiftId
        } else if (actorRole == StaffRole.RECEPTIONIST) {
            ShiftsTable.selectAll()
                .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
                .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
                .limit(1)
                .firstOrNull()
                ?.get(ShiftsTable.id)
                ?: return@transaction PagedResponse(emptyList(), page.coerceAtLeast(1), pageSize.coerceIn(1, 200), 0L)
        } else {
            null
        }

        val rows = if (effectiveShiftId != null) {
            ExpensesTable.selectAll()
                .where { ExpensesTable.shiftId eq effectiveShiftId }
                .orderBy(ExpensesTable.createdAtMs, SortOrder.DESC)
                .map { it.toExpense() }
        } else {
            ExpensesTable.selectAll()
                .orderBy(ExpensesTable.createdAtMs, SortOrder.DESC)
                .map { it.toExpense() }
        }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 200)
        val from = ((safePage - 1) * safeSize).coerceAtMost(rows.size)
        val to = (from + safeSize).coerceAtMost(rows.size)

        PagedResponse(
            items = rows.subList(from, to),
            page = safePage,
            pageSize = safeSize,
            totalCount = rows.size.toLong(),
        )
    }

    companion object {
        fun ResultRow.toExpense(): Expense = Expense(
            id = this[ExpensesTable.id],
            shiftId = this[ExpensesTable.shiftId],
            title = this[ExpensesTable.title],
            category = ExpenseCategory.valueOf(this[ExpensesTable.category]),
            amountToman = this[ExpensesTable.amountToman],
            paidFrom = ExpensePaidFrom.valueOf(this[ExpensesTable.paidFrom]),
            staffId = this[ExpensesTable.staffId],
            createdAtMs = this[ExpensesTable.createdAtMs],
        )
    }
}
