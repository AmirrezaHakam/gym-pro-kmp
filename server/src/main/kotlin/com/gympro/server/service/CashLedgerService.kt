package com.gympro.server.service

import com.gympro.domain.calculator.CashDrawerReconciler
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.service.ShiftService.Companion.toCashLedgerEntry
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

object CashLedgerService {
    fun appendInTx(
        shiftId: String,
        entryType: CashLedgerEntryType,
        signedAmountToman: Long,
        referenceType: String,
        referenceId: String,
        note: String,
        staffId: String,
        createdAtMs: Long = System.currentTimeMillis(),
    ): Long {
        CashLedgerTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[CashLedgerTable.shiftId] = shiftId
            it[CashLedgerTable.entryType] = entryType.name
            it[CashLedgerTable.signedAmountToman] = signedAmountToman
            it[CashLedgerTable.referenceType] = referenceType
            it[CashLedgerTable.referenceId] = referenceId
            it[CashLedgerTable.note] = note
            it[CashLedgerTable.staffId] = staffId
            it[CashLedgerTable.createdAtMs] = createdAtMs
        }
        return syncShiftExpectedCashInTx(shiftId)
    }

    fun expectedCashInDrawerInTx(shiftId: String): Long {
        val entries = CashLedgerTable.selectAll()
            .where { CashLedgerTable.shiftId eq shiftId }
            .map { it.toCashLedgerEntry() }
        return CashDrawerReconciler.expectedCashInDrawerToman(entries)
    }

    fun syncShiftExpectedCashInTx(shiftId: String): Long {
        val expectedCash = expectedCashInDrawerInTx(shiftId)
        ShiftsTable.update({ ShiftsTable.id eq shiftId }) {
            it[expectedCashToman] = expectedCash
        }
        return expectedCash
    }
}
