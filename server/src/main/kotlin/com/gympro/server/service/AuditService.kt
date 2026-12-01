package com.gympro.server.service

import com.gympro.domain.calculator.AuditHashPayloadBuilder
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.AuditSeverity
import com.gympro.server.db.AuditLogsTable
import com.gympro.server.db.StaffUsersTable
import com.gympro.server.security.TokenHashUtil
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID

object AuditService {
    /**
     * Appends a tamper-evident SHA-256 hash-chained audit record inside the caller's active transaction.
     */
    fun appendInTx(
        staffId: String,
        actionType: String,
        severity: AuditSeverity,
        entityType: String,
        entityId: String,
        description: String,
        metadataJson: String = "{}",
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val staffName = StaffUsersTable
            .selectAll()
            .where { StaffUsersTable.id eq staffId }
            .limit(1)
            .firstOrNull()
            ?.get(StaffUsersTable.fullName)
            ?: "System"

        val latest = AuditLogsTable
            .selectAll()
            .orderBy(AuditLogsTable.sequenceNumber, SortOrder.DESC)
            .limit(1)
            .firstOrNull()

        val nextSeq = (latest?.get(AuditLogsTable.sequenceNumber) ?: 0L) + 1L
        val prevHash = latest?.get(AuditLogsTable.currentHash)
            ?: AuditHashPayloadBuilder.GENESIS_PREVIOUS_HASH

        val payload = AuditHashPayloadBuilder.buildCanonicalPayload(
            previousHash = prevHash,
            sequenceNumber = nextSeq,
            timestampMs = timestampMs,
            staffId = staffId,
            actionType = actionType,
            entityType = entityType,
            entityId = entityId,
            metadataJson = metadataJson,
        )
        val currentHash = TokenHashUtil.sha256Hex(payload)

        AuditLogsTable.insert {
            it[id] = UUID.randomUUID().toString()
            it[sequenceNumber] = nextSeq
            it[AuditLogsTable.timestampMs] = timestampMs
            it[AuditLogsTable.staffId] = staffId
            it[AuditLogsTable.staffName] = staffName
            it[AuditLogsTable.actionType] = actionType
            it[AuditLogsTable.severity] = severity.name
            it[AuditLogsTable.entityType] = entityType
            it[AuditLogsTable.entityId] = entityId
            it[AuditLogsTable.description] = description
            it[AuditLogsTable.metadataJson] = metadataJson
            it[previousHash] = prevHash
            it[AuditLogsTable.currentHash] = currentHash
        }
    }

    fun listAuditLogs(
        database: Database,
        page: Int,
        pageSize: Int,
        actionType: String? = null,
        severity: AuditSeverity? = null,
        entityType: String? = null,
        staffId: String? = null,
    ): PagedResponse<AuditLog> = transaction(database) {
        val actionFilter = actionType?.trim()?.takeIf { it.isNotEmpty() }
        val entityFilter = entityType?.trim()?.takeIf { it.isNotEmpty() }
        val staffFilter = staffId?.trim()?.takeIf { it.isNotEmpty() }

        val filtered = AuditLogsTable.selectAll()
            .orderBy(AuditLogsTable.sequenceNumber, SortOrder.DESC)
            .filter { row ->
                (actionFilter == null || row[AuditLogsTable.actionType].contains(actionFilter, ignoreCase = true)) &&
                    (severity == null || row[AuditLogsTable.severity] == severity.name) &&
                    (entityFilter == null || row[AuditLogsTable.entityType].equals(entityFilter, ignoreCase = true)) &&
                    (staffFilter == null || row[AuditLogsTable.staffId] == staffFilter)
            }
            .map { it.toAuditLog() }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 200)
        val from = ((safePage - 1) * safeSize).coerceAtMost(filtered.size)
        val to = (from + safeSize).coerceAtMost(filtered.size)

        PagedResponse(
            items = filtered.subList(from, to),
            page = safePage,
            pageSize = safeSize,
            totalCount = filtered.size.toLong(),
        )
    }

    fun verifyChain(database: Database): AuditVerifyResponse = transaction(database) {
        val rows = AuditLogsTable.selectAll()
            .orderBy(AuditLogsTable.sequenceNumber, SortOrder.ASC)
            .map { it.toAuditLog() }

        val total = rows.size.toLong()
        var expectedPrevHash = AuditHashPayloadBuilder.GENESIS_PREVIOUS_HASH
        var expectedSeq = 1L

        for (row in rows) {
            if (row.sequenceNumber != expectedSeq || row.previousHash != expectedPrevHash) {
                return@transaction AuditVerifyResponse(
                    valid = false,
                    totalRecords = total,
                    brokenAtSequence = row.sequenceNumber,
                    message = "گسست در زنجیره هش یا شماره ترتیب در ردیف ${row.sequenceNumber}",
                )
            }

            val payload = AuditHashPayloadBuilder.buildCanonicalPayload(
                previousHash = row.previousHash,
                sequenceNumber = row.sequenceNumber,
                timestampMs = row.timestampMs,
                staffId = row.staffId,
                actionType = row.actionType,
                entityType = row.entityType,
                entityId = row.entityId,
                metadataJson = row.metadataJson,
            )
            val computedHash = TokenHashUtil.sha256Hex(payload)
            if (computedHash != row.currentHash) {
                return@transaction AuditVerifyResponse(
                    valid = false,
                    totalRecords = total,
                    brokenAtSequence = row.sequenceNumber,
                    message = "عدم تطابق هش SHA-256 در ردیف ${row.sequenceNumber} (احتمال دستکاری)",
                )
            }

            expectedPrevHash = row.currentHash
            expectedSeq += 1L
        }

        AuditVerifyResponse(
            valid = true,
            totalRecords = total,
            brokenAtSequence = null,
            message = "زنجیره لاگ حسابرسی ($total رکورد) کاملاً معتبر و دست‌نخورده است.",
        )
    }

    private fun ResultRow.toAuditLog(): AuditLog = AuditLog(
        id = this[AuditLogsTable.id],
        sequenceNumber = this[AuditLogsTable.sequenceNumber],
        timestampMs = this[AuditLogsTable.timestampMs],
        staffId = this[AuditLogsTable.staffId],
        staffName = this[AuditLogsTable.staffName],
        actionType = this[AuditLogsTable.actionType],
        severity = AuditSeverity.valueOf(this[AuditLogsTable.severity]),
        entityType = this[AuditLogsTable.entityType],
        entityId = this[AuditLogsTable.entityId],
        description = this[AuditLogsTable.description],
        metadataJson = this[AuditLogsTable.metadataJson],
        previousHash = this[AuditLogsTable.previousHash],
        currentHash = this[AuditLogsTable.currentHash],
    )
}
