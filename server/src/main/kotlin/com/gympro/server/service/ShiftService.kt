package com.gympro.server.service

import com.gympro.domain.calculator.CashDrawerReconciler
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.ExpensesTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.plugins.AppException
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID
import kotlin.math.abs

private const val DISCREPANCY_ALERT_THRESHOLD_TOMAN = 50_000L

class ShiftService(
    private val database: Database,
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {
    fun openShiftInTx(staffId: String, request: OpenShiftRequest): ShiftDetailDto {
        if (request.openingCashToman < 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_OPENING_CASH",
                messageFa = "مبلغ تنخواه اولیه نمی‌تواند منفی باشد.",
            )
        }

        val alreadyOpen = ShiftsTable.selectAll()
            .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
            .limit(1)
            .any()
        if (alreadyOpen) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "SHIFT_ALREADY_OPEN",
                messageFa = "هم‌اکنون یک شیفت باز وجود دارد.",
            )
        }

        val nowMs = System.currentTimeMillis()
        val shiftId = UUID.randomUUID().toString()
        val title = request.title.trim().ifEmpty { "شیفت پذیرش" }

        ShiftsTable.insert {
            it[id] = shiftId
            it[ShiftsTable.title] = title
            it[openedByStaffId] = staffId
            it[closedByStaffId] = null
            it[status] = ShiftStatus.OPEN.name
            it[openedAtMs] = nowMs
            it[closedAtMs] = null
            it[openingCashToman] = request.openingCashToman
            it[expectedCashToman] = request.openingCashToman
            it[actualCountedCashToman] = null
            it[discrepancyToman] = 0L
            it[notes] = ""
        }

        CashLedgerService.appendInTx(
            shiftId = shiftId,
            entryType = CashLedgerEntryType.OPENING_FLOAT,
            signedAmountToman = request.openingCashToman,
            referenceType = "SHIFT",
            referenceId = shiftId,
            note = "موجودی اولیه صندوق در شروع شیفت",
            staffId = staffId,
            createdAtMs = nowMs,
        )

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "SHIFT_OPENED",
            severity = AuditSeverity.INFO,
            entityType = "SHIFT",
            entityId = shiftId,
            description = "شروع شیفت $title با تنخواه ${request.openingCashToman} تومان",
            metadataJson = """{"openingCashToman":${request.openingCashToman}}""",
            timestampMs = nowMs,
        )

        broadcaster?.emitShiftEvent(action = "OPENED", shiftId = shiftId, nowMs = nowMs)
        broadcaster?.emitSnapshotInTx(nowMs = nowMs)

        val shift = Shift(
            id = shiftId,
            title = title,
            openedByStaffId = staffId,
            closedByStaffId = null,
            status = ShiftStatus.OPEN,
            openedAtMs = nowMs,
            closedAtMs = null,
            openingCashToman = request.openingCashToman,
            expectedCashToman = request.openingCashToman,
            actualCountedCashToman = null,
            discrepancyToman = 0L,
            notes = "",
        )
        return ShiftDetailDto(
            shift = shift,
            liveExpectedCashToman = request.openingCashToman,
            paymentBreakdownToman = emptyMap(),
        )
    }

    fun closeShiftInTx(
        staffId: String,
        shiftIdOrCurrent: String,
        request: CloseShiftRequest,
    ): ShiftDetailDto {
        if (request.actualCountedCashToman < 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_COUNTED_CASH",
                messageFa = "مبلغ شمارش‌شده صندوق نمی‌تواند منفی باشد.",
            )
        }

        val shiftRow = if (shiftIdOrCurrent == "current") {
            ShiftsTable.selectAll()
                .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
                .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "NO_OPEN_SHIFT",
                    messageFa = "هیچ شیفت بازی برای بستن وجود ندارد.",
                )
        } else {
            ShiftsTable.selectAll()
                .where { ShiftsTable.id eq shiftIdOrCurrent }
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "SHIFT_NOT_FOUND",
                    messageFa = "شیفت مورد نظر یافت نشد.",
                )
        }

        val existingShift = shiftRow.toShift()
        if (existingShift.status == ShiftStatus.CLOSED) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "SHIFT_ALREADY_CLOSED",
                messageFa = "این شیفت قبلاً بسته شده است.",
            )
        }

        val nowMs = System.currentTimeMillis()
        val ledgerEntries = CashLedgerTable.selectAll()
            .where { CashLedgerTable.shiftId eq existingShift.id }
            .map { it.toCashLedgerEntry() }
        val reconciliation = CashDrawerReconciler.reconcile(
            entries = ledgerEntries,
            actualCountedCashToman = request.actualCountedCashToman,
        )
        val cleanedNotes = request.notes.trim()
        if (reconciliation.discrepancyToman != 0L && cleanedNotes.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "DISCREPANCY_REASON_REQUIRED",
                messageFa = "در صورت وجود مغایرت صندوق (کسری یا اضافی)، ثبت دلیل در فیلد توضیحات الزامی است.",
                details = mapOf("discrepancyToman" to reconciliation.discrepancyToman.toString()),
            )
        }

        ShiftsTable.update({ ShiftsTable.id eq existingShift.id }) {
            it[closedByStaffId] = staffId
            it[closedAtMs] = nowMs
            it[expectedCashToman] = reconciliation.expectedCashInDrawerToman
            it[actualCountedCashToman] = reconciliation.actualCountedCashToman
            it[discrepancyToman] = reconciliation.discrepancyToman
            it[status] = ShiftStatus.CLOSED.name
            it[notes] = cleanedNotes
        }

        val hasMajorDiscrepancy = abs(reconciliation.discrepancyToman) > DISCREPANCY_ALERT_THRESHOLD_TOMAN
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "SHIFT_CLOSED",
            severity = if (hasMajorDiscrepancy) AuditSeverity.WARNING else AuditSeverity.INFO,
            entityType = "SHIFT",
            entityId = existingShift.id,
            description = "بستن شیفت «${existingShift.title}» | انتظار: ${reconciliation.expectedCashInDrawerToman} | شمارش: ${reconciliation.actualCountedCashToman} | مغایرت: ${reconciliation.discrepancyToman}",
            metadataJson = """{"expectedCashToman":${reconciliation.expectedCashInDrawerToman},"actualCountedCashToman":${reconciliation.actualCountedCashToman},"discrepancyToman":${reconciliation.discrepancyToman}}""",
            timestampMs = nowMs,
        )

        broadcaster?.emitShiftEvent(
            action = "CLOSED",
            shiftId = existingShift.id,
            discrepancyToman = reconciliation.discrepancyToman,
            nowMs = nowMs,
        )
        if (hasMajorDiscrepancy) {
            val dir = if (reconciliation.discrepancyToman > 0L) "اضافی" else "کسری"
            broadcaster?.emitAlert(
                severity = "WARNING",
                code = "SHIFT_DISCREPANCY",
                messageFa = "مغایرت صندوق در شیفت «${existingShift.title}»: ${abs(reconciliation.discrepancyToman)} تومان $dir",
                nowMs = nowMs,
            )
        }
        broadcaster?.emitSnapshotInTx(nowMs = nowMs)

        val breakdown = computePaymentBreakdownInTx(existingShift.id)
        val closedShift = existingShift.copy(
            closedByStaffId = staffId,
            closedAtMs = nowMs,
            expectedCashToman = reconciliation.expectedCashInDrawerToman,
            actualCountedCashToman = reconciliation.actualCountedCashToman,
            discrepancyToman = reconciliation.discrepancyToman,
            status = ShiftStatus.CLOSED,
            notes = cleanedNotes,
        )
        return ShiftDetailDto(
            shift = closedShift,
            liveExpectedCashToman = reconciliation.expectedCashInDrawerToman,
            paymentBreakdownToman = breakdown,
        )
    }

    fun getCurrentShift(): ShiftDetailDto? = transaction(database) {
        val row = ShiftsTable.selectAll()
            .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
            .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
            .limit(1)
            .firstOrNull()
            ?: return@transaction null

        val shift = row.toShift()
        val ledgerEntries = CashLedgerTable.selectAll()
            .where { CashLedgerTable.shiftId eq shift.id }
            .map { it.toCashLedgerEntry() }
        val liveExpected = CashDrawerReconciler.expectedCashInDrawerToman(ledgerEntries)
        val breakdown = computePaymentBreakdownInTx(shift.id)

        ShiftDetailDto(
            shift = shift,
            liveExpectedCashToman = liveExpected,
            paymentBreakdownToman = breakdown,
        )
    }

    fun listShifts(page: Int, pageSize: Int): PagedResponse<ShiftSummaryDto> = transaction(database) {
        val allShifts = ShiftsTable.selectAll()
            .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
            .map { it.toShift() }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val from = ((safePage - 1) * safeSize).coerceAtMost(allShifts.size)
        val to = (from + safeSize).coerceAtMost(allShifts.size)
        val slice = allShifts.subList(from, to)

        val summaries = slice.map { shift ->
            val ledgerEntries = CashLedgerTable.selectAll()
                .where { CashLedgerTable.shiftId eq shift.id }
                .map { it.toCashLedgerEntry() }
            val expectedCash = CashDrawerReconciler.expectedCashInDrawerToman(ledgerEntries)
            val expenses = ExpensesTable.selectAll()
                .where { ExpensesTable.shiftId eq shift.id }
                .toList()
            ShiftSummaryDto(
                shift = shift,
                liveExpectedCashToman = expectedCash,
                expenseCount = expenses.size,
                totalExpensesToman = expenses.sumOf { it[ExpensesTable.amountToman] },
            )
        }

        PagedResponse(
            items = summaries,
            page = safePage,
            pageSize = safeSize,
            totalCount = allShifts.size.toLong(),
        )
    }

    fun getShiftCashLedger(
        shiftId: String,
        actorRole: StaffRole,
        page: Int,
        pageSize: Int,
    ): PagedResponse<CashLedgerEntry> = transaction(database) {
        val shiftRow = ShiftsTable.selectAll()
            .where { ShiftsTable.id eq shiftId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "SHIFT_NOT_FOUND",
                messageFa = "شیفت مورد نظر یافت نشد.",
            )

        if (actorRole == StaffRole.RECEPTIONIST && shiftRow[ShiftsTable.status] != ShiftStatus.OPEN.name) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "RBAC_DENIED",
                messageFa = "دسترسی به تاریخچه صندوق شیفت‌های بسته فقط برای مدیر مجاز است.",
            )
        }

        val allEntries = CashLedgerTable.selectAll()
            .where { CashLedgerTable.shiftId eq shiftId }
            .orderBy(CashLedgerTable.createdAtMs, SortOrder.ASC)
            .map { it.toCashLedgerEntry() }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 200)
        val from = ((safePage - 1) * safeSize).coerceAtMost(allEntries.size)
        val to = (from + safeSize).coerceAtMost(allEntries.size)

        PagedResponse(
            items = allEntries.subList(from, to),
            page = safePage,
            pageSize = safeSize,
            totalCount = allEntries.size.toLong(),
        )
    }

    private fun computePaymentBreakdownInTx(shiftId: String): Map<PaymentChannel, Long> {
        val invoiceIds = InvoicesTable.selectAll()
            .where { InvoicesTable.shiftId eq shiftId }
            .map { it[InvoicesTable.id] }
        if (invoiceIds.isEmpty()) return emptyMap()
        val map = mutableMapOf<PaymentChannel, Long>()
        PaymentsTable.selectAll()
            .where { PaymentsTable.invoiceId inList invoiceIds }
            .forEach { p ->
                val ch = PaymentChannel.valueOf(p[PaymentsTable.channel])
                val sign = if (p[PaymentsTable.isReversal] == 1) -1L else 1L
                map[ch] = (map[ch] ?: 0L) + sign * p[PaymentsTable.amountToman]
            }
        return map
    }

    companion object {
        fun requireOpenShiftIdInTx(): String {
            val row = ShiftsTable.selectAll()
                .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
                .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "NO_OPEN_SHIFT",
                    messageFa = "هیچ شیفت بازی وجود ندارد. ابتدا شیفت را باز کنید.",
                )
            return row[ShiftsTable.id]
        }

        fun ResultRow.toShift(): Shift = Shift(
            id = this[ShiftsTable.id],
            title = this[ShiftsTable.title],
            openedByStaffId = this[ShiftsTable.openedByStaffId],
            closedByStaffId = this[ShiftsTable.closedByStaffId],
            status = ShiftStatus.valueOf(this[ShiftsTable.status]),
            openedAtMs = this[ShiftsTable.openedAtMs],
            closedAtMs = this[ShiftsTable.closedAtMs],
            openingCashToman = this[ShiftsTable.openingCashToman],
            expectedCashToman = this[ShiftsTable.expectedCashToman],
            actualCountedCashToman = this[ShiftsTable.actualCountedCashToman],
            discrepancyToman = this[ShiftsTable.discrepancyToman],
            notes = this[ShiftsTable.notes],
        )

        fun ResultRow.toCashLedgerEntry(): CashLedgerEntry = CashLedgerEntry(
            id = this[CashLedgerTable.id],
            shiftId = this[CashLedgerTable.shiftId],
            entryType = CashLedgerEntryType.valueOf(this[CashLedgerTable.entryType]),
            signedAmountToman = this[CashLedgerTable.signedAmountToman],
            referenceType = this[CashLedgerTable.referenceType],
            referenceId = this[CashLedgerTable.referenceId],
            note = this[CashLedgerTable.note],
            staffId = this[CashLedgerTable.staffId],
            createdAtMs = this[CashLedgerTable.createdAtMs],
        )
    }
}
