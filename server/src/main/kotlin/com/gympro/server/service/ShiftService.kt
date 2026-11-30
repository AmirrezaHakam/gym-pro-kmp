package com.gympro.server.service

import com.gympro.domain.calculator.CashDrawerReconciler
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID

class ShiftService(private val database: Database) {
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

        CashLedgerTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[CashLedgerTable.shiftId] = shiftId
            it[entryType] = CashLedgerEntryType.OPENING_FLOAT.name
            it[signedAmountToman] = request.openingCashToman
            it[referenceType] = "SHIFT"
            it[referenceId] = shiftId
            it[note] = "موجودی اولیه صندوق در شروع شیفت"
            it[CashLedgerTable.staffId] = staffId
            it[createdAtMs] = nowMs
        }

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

        val invoiceIds = InvoicesTable.selectAll()
            .where { InvoicesTable.shiftId eq shift.id }
            .map { it[InvoicesTable.id] }
        val breakdown = if (invoiceIds.isEmpty()) {
            emptyMap()
        } else {
            val map = mutableMapOf<PaymentChannel, Long>()
            PaymentsTable.selectAll()
                .where { PaymentsTable.invoiceId inList invoiceIds }
                .forEach { p ->
                    val ch = PaymentChannel.valueOf(p[PaymentsTable.channel])
                    val sign = if (p[PaymentsTable.isReversal] == 1) -1L else 1L
                    map[ch] = (map[ch] ?: 0L) + sign * p[PaymentsTable.amountToman]
                }
            map
        }

        ShiftDetailDto(
            shift = shift,
            liveExpectedCashToman = liveExpected,
            paymentBreakdownToman = breakdown,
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
