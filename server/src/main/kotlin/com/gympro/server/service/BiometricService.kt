package com.gympro.server.service

import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.BiometricProvider
import com.gympro.domain.dto.BiometricType
import com.gympro.domain.model.AuditSeverity
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.BiometricConsentsTable
import com.gympro.server.db.BiometricCredentialsTable
import com.gympro.server.db.MembersTable
import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class BiometricService(
    private val database: Database,
    private val config: ServerConfig,
) {
    fun enrollInTx(
        staffId: String,
        pathMemberId: String,
        request: BiometricEnrollRequest,
        nowMs: Long = System.currentTimeMillis(),
    ): BiometricCredentialSummaryDto = transaction(database) {
        val memberId = pathMemberId.trim()
        if (memberId.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "شناسه عضو الزامی است.",
            )
        }
        if (request.memberId.trim() != memberId) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "MEMBER_MISMATCH",
                messageFa = "شناسه عضو در مسیر و بدنه درخواست یکسان نیست.",
            )
        }
        requireMemberExistsInTx(memberId)

        val template = request.templateEncrypted.trim()
        if (template.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "TEMPLATE_REQUIRED",
                messageFa = "قالب بیومتریک رمزنگاری‌شده الزامی است.",
            )
        }

        val hasActiveConsent = hasActiveConsentInTx(memberId)
        if (!hasActiveConsent && !request.consentGiven) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "CONSENT_REQUIRED",
                messageFa = "رضایت عضو برای ثبت اطلاعات بیومتریک الزامی است.",
            )
        }

        val encryptedTemplate = BiometricCrypto.encrypt(template, config.backupEncryptionKey)
        if (request.consentGiven && !hasActiveConsent) {
            BiometricConsentsTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[BiometricConsentsTable.memberId] = memberId
                it[consentGiven] = 1
                it[signedAt] = nowMs.toString()
                it[revokedAt] = null
            }
        }

        val credentialId = UUID.randomUUID().toString()
        BiometricCredentialsTable.insert {
            it[id] = credentialId
            it[BiometricCredentialsTable.memberId] = memberId
            it[type] = request.type.name
            it[provider] = request.provider.name
            it[templateEncrypted] = encryptedTemplate
            it[qualityScore] = request.qualityScore
            it[createdAt] = nowMs.toString()
            it[revokedAt] = null
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "BIOMETRIC_ENROLLED",
            severity = AuditSeverity.INFO,
            entityType = "BIOMETRIC_CREDENTIAL",
            entityId = credentialId,
            description = "ثبت بیومتریک ${request.type.name} برای عضو",
            metadataJson = """{"memberId":"$memberId","type":"${request.type.name}","provider":"${request.provider.name}"}""",
            timestampMs = nowMs,
        )

        BiometricCredentialsTable.selectAll()
            .where { BiometricCredentialsTable.id eq credentialId }
            .single()
            .toSummary()
    }

    fun listActiveSummaries(memberId: String): List<BiometricCredentialSummaryDto> = transaction(database) {
        val normalizedMemberId = memberId.trim()
        requireMemberExistsInTx(normalizedMemberId)
        BiometricCredentialsTable.selectAll()
            .where {
                (BiometricCredentialsTable.memberId eq normalizedMemberId) and
                    BiometricCredentialsTable.revokedAt.isNull()
            }
            .orderBy(BiometricCredentialsTable.createdAt, SortOrder.ASC)
            .map { it.toSummary() }
    }

    fun revokeInTx(
        staffId: String,
        memberId: String,
        credentialId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): BiometricCredentialSummaryDto = transaction(database) {
        val normalizedMemberId = memberId.trim()
        requireMemberExistsInTx(normalizedMemberId)
        val row = BiometricCredentialsTable.selectAll()
            .where {
                (BiometricCredentialsTable.id eq credentialId) and
                    (BiometricCredentialsTable.memberId eq normalizedMemberId)
            }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "BIOMETRIC_CREDENTIAL_NOT_FOUND",
                messageFa = "اطلاعات بیومتریک مورد نظر یافت نشد.",
            )

        if (row[BiometricCredentialsTable.revokedAt] != null) {
            return@transaction row.toSummary()
        }

        BiometricCredentialsTable.update({ BiometricCredentialsTable.id eq credentialId }) {
            it[revokedAt] = nowMs.toString()
        }
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "BIOMETRIC_REVOKED",
            severity = AuditSeverity.INFO,
            entityType = "BIOMETRIC_CREDENTIAL",
            entityId = credentialId,
            description = "ابطال دسترسی بیومتریک عضو",
            metadataJson = """{"memberId":"$normalizedMemberId"}""",
            timestampMs = nowMs,
        )
        BiometricCredentialsTable.selectAll()
            .where { BiometricCredentialsTable.id eq credentialId }
            .single()
            .toSummary()
    }

    internal fun hasActiveConsentInTx(memberId: String): Boolean =
        BiometricConsentsTable.selectAll()
            .where {
                (BiometricConsentsTable.memberId eq memberId) and
                    (BiometricConsentsTable.consentGiven eq 1) and
                    BiometricConsentsTable.revokedAt.isNull()
            }
            .limit(1)
            .any()

    private fun requireMemberExistsInTx(memberId: String) {
        val exists = MembersTable.selectAll()
            .where { MembersTable.id eq memberId }
            .limit(1)
            .any()
        if (!exists) {
            throw AppException(
                status = HttpStatusCode.NotFound,
                code = "MEMBER_NOT_FOUND",
                messageFa = "عضو مورد نظر یافت نشد.",
            )
        }
    }

    internal fun parseEpochMs(raw: String?): Long? = raw?.trim()?.toLongOrNull()

    private fun ResultRow.toSummary(): BiometricCredentialSummaryDto = BiometricCredentialSummaryDto(
        id = this[BiometricCredentialsTable.id],
        memberId = this[BiometricCredentialsTable.memberId],
        type = BiometricType.valueOf(this[BiometricCredentialsTable.type]),
        provider = BiometricProvider.valueOf(this[BiometricCredentialsTable.provider]),
        qualityScore = this[BiometricCredentialsTable.qualityScore],
        createdAtMs = parseEpochMs(this[BiometricCredentialsTable.createdAt]) ?: 0L,
        revokedAtMs = parseEpochMs(this[BiometricCredentialsTable.revokedAt]),
    )
}
