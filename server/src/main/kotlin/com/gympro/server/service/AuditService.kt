package com.gympro.server.service

import com.gympro.domain.calculator.AuditHashPayloadBuilder
import com.gympro.domain.model.AuditSeverity
import com.gympro.server.db.AuditLogsTable
import com.gympro.server.db.StaffUsersTable
import com.gympro.server.security.TokenHashUtil
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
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
}
