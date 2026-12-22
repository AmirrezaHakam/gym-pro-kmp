package com.gympro.server.service

import com.gympro.domain.calculator.CheckInValidationResult
import com.gympro.domain.calculator.SubscriptionValidityCalculator
import com.gympro.domain.dto.AccessAction
import com.gympro.domain.dto.AccessMethod
import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.AccessScanResultDto
import com.gympro.domain.dto.BiometricType
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerReleaseReason
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.BiometricConsentsTable
import com.gympro.server.db.BiometricCredentialsTable
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.LockerAssignmentsTable
import com.gympro.server.db.LockersTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.MemberAndPlanService.Companion.toSubscription
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class AccessScanService(
    private val database: Database,
    private val config: ServerConfig,
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {
    private data class ResolvedMember(
        val id: String,
        val fullName: String,
        val isActive: Boolean,
    )

    private data class CredentialRow(
        val id: String,
        val memberId: String,
        val type: String,
        val revokedAt: String?,
    )

    private data class AvailableLocker(
        val id: String,
        val number: String,
        val gender: String,
        val zone: String,
    )

    private data class ClaimedLocker(
        val id: String,
        val number: String,
    )

    fun scan(
        staffId: String,
        staffDeviceId: String,
        request: AccessScanRequest,
        preferredGender: LockerGender? = null,
        preferredZone: String? = null,
    ): AccessScanResultDto {
        if (request.action == AccessAction.DENIED) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_ACTION",
                messageFa = "اکشن ارسالی اسکن دسترسی معتبر نیست.",
            )
        }
        val isBiometric = request.method == AccessMethod.FACE || request.method == AccessMethod.FINGERPRINT
        if (isBiometric) {
            // Fail closed before any state mutation or template access when no key is configured.
            BiometricCrypto.requireKey(config.backupEncryptionKey)
        }

        val nowMs = request.occurredAtMs ?: System.currentTimeMillis()
        val effectiveDeviceId = request.deviceId?.trim()?.takeIf { it.isNotEmpty() } ?: staffDeviceId

        return transaction(database) {
            val memberResolution = resolveMemberInTx(request)
            if (memberResolution.denied != null) {
                return@transaction memberResolution.denied
            }
            val member = memberResolution.member!!
            val credentialId = memberResolution.credentialId

            if (!member.isActive) {
                return@transaction denied(
                    request = request,
                    nowMs = nowMs,
                    member = member,
                    credentialId = credentialId,
                    reasonCode = "MEMBER_INACTIVE",
                    messageFa = "حساب عضو غیرفعال است.",
                )
            }

            val openCheckIn = CheckInsTable.selectAll()
                .where {
                    (CheckInsTable.memberId eq member.id) and
                        CheckInsTable.checkedOutAtMs.isNull() and
                        (CheckInsTable.status eq CheckInStatus.CHECKED_IN.name)
                }
                .orderBy(CheckInsTable.checkedInAtMs, SortOrder.DESC)
                .limit(1)
                .firstOrNull()

            if (openCheckIn != null) {
                val elapsedMs = nowMs - openCheckIn[CheckInsTable.checkedInAtMs]
                if (elapsedMs in -DUPLICATE_SCAN_DEBOUNCE_MS..DUPLICATE_SCAN_DEBOUNCE_MS) {
                    val lockerId = openCheckIn[CheckInsTable.lockerId]
                    val lockerNumber = lockerId?.let { id ->
                        LockersTable.selectAll()
                            .where { LockersTable.id eq id }
                            .limit(1)
                            .firstOrNull()
                            ?.get(LockersTable.lockerNumber)
                    }
                    return@transaction AccessScanResultDto(
                        allowed = true,
                        action = AccessAction.CHECK_IN,
                        method = request.method,
                        memberId = member.id,
                        memberName = member.fullName,
                        credentialId = credentialId,
                        checkInId = openCheckIn[CheckInsTable.id],
                        lockerId = lockerId,
                        lockerNumber = lockerNumber,
                        reasonCode = null,
                        messageFa = "ورود در بازه ۶۰ ثانیه اخیر قبلاً ثبت شده است.",
                        occurredAtMs = nowMs,
                    )
                }
                return@transaction checkOutInTx(
                    staffId = staffId,
                    staffDeviceId = effectiveDeviceId,
                    request = request,
                    member = member,
                    credentialId = credentialId,
                    openCheckIn = openCheckIn,
                    nowMs = nowMs,
                )
            }

            return@transaction checkInInTx(
                staffId = staffId,
                staffDeviceId = effectiveDeviceId,
                request = request,
                member = member,
                credentialId = credentialId,
                preferredGender = preferredGender,
                preferredZone = preferredZone,
                nowMs = nowMs,
            )
        }
    }

    private fun resolveMemberInTx(request: AccessScanRequest): MemberResolution {
        return when (request.method) {
            AccessMethod.MANUAL -> {
                val memberId = request.memberId?.trim().orEmpty()
                if (memberId.isEmpty()) {
                    return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            reasonCode = "MEMBER_ID_REQUIRED",
                            messageFa = "شناسه عضو برای ورود دستی الزامی است.",
                        )
                    )
                }
                val member = findMemberByIdInTx(memberId)
                    ?: return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            memberId = memberId,
                            reasonCode = "MEMBER_NOT_FOUND",
                            messageFa = "عضو مورد نظر یافت نشد.",
                        )
                    )
                MemberResolution(member = member, credentialId = request.credentialId?.trim()?.takeIf { it.isNotEmpty() })
            }

            AccessMethod.QR -> {
                val payload = request.qrPayload?.trim().orEmpty()
                if (payload.isEmpty()) {
                    return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            reasonCode = "QR_PAYLOAD_REQUIRED",
                            messageFa = "داده QR برای اسکن الزامی است.",
                        )
                    )
                }
                val resolved = resolveQrPayloadInTx(payload)
                    ?: return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            reasonCode = "INVALID_QR_PAYLOAD",
                            messageFa = "داده QR معتبر نیست یا عضو مربوطه یافت نشد.",
                        )
                    )
                MemberResolution(
                    member = resolved.first,
                    credentialId = resolved.second
                        ?: request.credentialId?.trim()?.takeIf { it.isNotEmpty() },
                )
            }

            AccessMethod.FACE, AccessMethod.FINGERPRINT -> {
                val template = request.templateEncrypted?.trim().orEmpty()
                if (template.isEmpty()) {
                    return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            reasonCode = "TEMPLATE_REQUIRED",
                            messageFa = "قالب بیومتریک رمزنگاری‌شده الزامی است.",
                        )
                    )
                }
                val expectedType = if (request.method == AccessMethod.FACE) {
                    BiometricType.FACE.name
                } else {
                    BiometricType.FINGERPRINT.name
                }
                val credentialIdInput = request.credentialId?.trim()?.takeIf { it.isNotEmpty() }
                var resolvedCredentialId: String? = null
                val memberId: String
                if (credentialIdInput != null) {
                    val credential = findCredentialByIdInTx(credentialIdInput)
                        ?: return MemberResolution(
                            denied = denied(
                                request = request,
                                nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                                reasonCode = "CREDENTIAL_NOT_FOUND",
                                messageFa = "اطلاعات بیومتریک مورد نظر یافت نشد.",
                            )
                        )
                    if (credential.revokedAt != null) {
                        return MemberResolution(
                            denied = denied(
                                request = request,
                                nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                                reasonCode = "CREDENTIAL_REVOKED",
                                messageFa = "دسترسی بیومتریک مربوطه ابطال شده است.",
                            )
                        )
                    }
                    if (credential.type != expectedType) {
                        return MemberResolution(
                            denied = denied(
                                request = request,
                                nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                                memberId = credential.memberId,
                                credentialId = credential.id,
                                reasonCode = "CREDENTIAL_TYPE_MISMATCH",
                                messageFa = "نوع اطلاعات بیومتریک با روش اسکن مطابقت ندارد.",
                            )
                        )
                    }
                    memberId = credential.memberId
                    val bodyMemberId = request.memberId?.trim()?.takeIf { it.isNotEmpty() }
                    if (bodyMemberId != null && bodyMemberId != memberId) {
                        return MemberResolution(
                            denied = denied(
                                request = request,
                                nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                                memberId = memberId,
                                credentialId = credential.id,
                                reasonCode = "MEMBER_MISMATCH",
                                messageFa = "عضو درخواست با اطلاعات بیومتریک مطابقت ندارد.",
                            )
                        )
                    }
                    resolvedCredentialId = credential.id
                } else {
                    memberId = request.memberId?.trim().orEmpty()
                    if (memberId.isEmpty()) {
                        return MemberResolution(
                            denied = denied(
                                request = request,
                                nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                                reasonCode = "MEMBER_NOT_IDENTIFIED",
                                messageFa = "عضو از طریق اطلاعات بیومتریک شناسایی نشد.",
                            )
                        )
                    }
                }
                val member = findMemberByIdInTx(memberId)
                    ?: return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            memberId = memberId,
                            credentialId = resolvedCredentialId,
                            reasonCode = "MEMBER_NOT_FOUND",
                            messageFa = "عضو مورد نظر یافت نشد.",
                        )
                    )
                if (!hasActiveConsentInTx(member.id)) {
                    return MemberResolution(
                        denied = denied(
                            request = request,
                            nowMs = request.occurredAtMs ?: System.currentTimeMillis(),
                            member = member,
                            credentialId = resolvedCredentialId,
                            reasonCode = "CONSENT_REQUIRED",
                            messageFa = "رضایت بیومتریک فعال برای این عضو ثبت نشده است.",
                        )
                    )
                }
                MemberResolution(member = member, credentialId = resolvedCredentialId)
            }
        }
    }

    private fun checkInInTx(
        staffId: String,
        staffDeviceId: String,
        request: AccessScanRequest,
        member: ResolvedMember,
        credentialId: String?,
        preferredGender: LockerGender?,
        preferredZone: String?,
        nowMs: Long,
    ): AccessScanResultDto {
        val shiftId = ShiftService.requireOpenShiftIdInTx()

        val memberSubs = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.memberId eq member.id }
            .orderBy(SubscriptionsTable.startsAtMs, SortOrder.ASC)
            .map { it.toSubscription() }
        val subscription = memberSubs.firstOrNull { s ->
            s.status == SubscriptionStatus.ACTIVE &&
                s.startsAtMs <= nowMs &&
                nowMs <= s.effectiveEndsAtMs &&
                (s.remainingSessions == null || s.remainingSessions!! > 0)
        } ?: memberSubs.firstOrNull { s ->
            (s.status == SubscriptionStatus.ACTIVE || s.status == SubscriptionStatus.FROZEN) &&
                s.startsAtMs <= nowMs &&
                nowMs <= s.effectiveEndsAtMs
        } ?: memberSubs.firstOrNull { s ->
            (s.status == SubscriptionStatus.ACTIVE || s.status == SubscriptionStatus.FROZEN) &&
                s.startsAtMs > nowMs
        } ?: memberSubs.maxByOrNull { it.createdAtMs }

        if (subscription == null) {
            return denied(
                request = request,
                nowMs = nowMs,
                member = member,
                credentialId = credentialId,
                reasonCode = "NO_ACTIVE_SUBSCRIPTION",
                messageFa = "عضو هیچ اشتراک فعالی ندارد.",
            )
        }

        when (val validation = SubscriptionValidityCalculator.validateCheckIn(subscription, nowMs)) {
            is CheckInValidationResult.Valid -> Unit
            is CheckInValidationResult.Invalid -> return denied(
                request = request,
                nowMs = nowMs,
                member = member,
                credentialId = credentialId,
                reasonCode = validation.errorCode,
                messageFa = validation.messageFa,
            )
        }

        val updatedSubscription = SubscriptionValidityCalculator.deductSessionIfApplicable(subscription, nowMs)
        val sessionDeducted = subscription.remainingSessions != null &&
            updatedSubscription.remainingSessions != subscription.remainingSessions
        if (sessionDeducted) {
            SubscriptionsTable.update({ SubscriptionsTable.id eq subscription.id }) {
                it[remainingSessions] = updatedSubscription.remainingSessions
                it[status] = updatedSubscription.status.name
                it[updatedAtMs] = nowMs
            }
        }

        val checkInId = UUID.randomUUID().toString()
        val claimedLocker = claimLockerInTx(
            memberId = member.id,
            checkInId = checkInId,
            nowMs = nowMs,
            preferredGender = preferredGender,
            preferredZone = preferredZone,
        )

        CheckInsTable.insert {
            it[id] = checkInId
            it[memberId] = member.id
            it[subscriptionId] = subscription.id
            it[lockerId] = claimedLocker?.id
            it[CheckInsTable.shiftId] = shiftId
            it[CheckInsTable.staffId] = staffId
            it[CheckInsTable.idempotencyKey] = "access-$checkInId"
            it[CheckInsTable.sessionDeducted] = if (sessionDeducted) 1 else 0
            it[status] = CheckInStatus.CHECKED_IN.name
            it[checkedInAtMs] = nowMs
            it[checkedOutAtMs] = null
            it[notes] = ""
            it[entryMethod] = request.method.name
            it[exitMethod] = null
            it[deviceId] = staffDeviceId
        }

        val lockersFull = claimedLocker == null
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "ACCESS_CHECKIN",
            severity = if (lockersFull) AuditSeverity.WARNING else AuditSeverity.INFO,
            entityType = "CHECK_IN",
            entityId = checkInId,
            description = if (lockersFull) {
                "ورود ${member.fullName} با اسکن ${request.method.name} (کمد خالی موجود نیست)"
            } else {
                "ورود ${member.fullName} با اسکن ${request.method.name}"
            },
            metadataJson = auditMetadata(
                "memberId" to member.id,
                "method" to request.method.name,
                "credentialId" to credentialId,
                "lockerId" to claimedLocker?.id,
                "lockerNumber" to claimedLocker?.number,
                "lockersFull" to lockersFull,
                "deviceId" to staffDeviceId,
            ),
            timestampMs = nowMs,
        )

        broadcaster?.emitCheckInUpdated("IN", checkInId, member.fullName, claimedLocker?.id, nowMs)
        broadcaster?.emitSnapshotInTx(nowMs)

        return AccessScanResultDto(
            allowed = true,
            action = AccessAction.CHECK_IN,
            method = request.method,
            memberId = member.id,
            memberName = member.fullName,
            credentialId = credentialId,
            checkInId = checkInId,
            lockerId = claimedLocker?.id,
            lockerNumber = claimedLocker?.number,
            reasonCode = if (lockersFull) "LOCKERS_FULL" else null,
            messageFa = if (lockersFull) {
                "ورود ثبت شد اما کمد خالی موجود نیست."
            } else {
                "ورود با موفقیت ثبت شد."
            },
            occurredAtMs = nowMs,
        )
    }

    private fun checkOutInTx(
        staffId: String,
        staffDeviceId: String,
        request: AccessScanRequest,
        member: ResolvedMember,
        credentialId: String?,
        openCheckIn: ResultRow,
        nowMs: Long,
    ): AccessScanResultDto {
        val checkInId = openCheckIn[CheckInsTable.id]
        CheckInsTable.update({
            (CheckInsTable.id eq checkInId) and
                CheckInsTable.checkedOutAtMs.isNull() and
                (CheckInsTable.status eq CheckInStatus.CHECKED_IN.name)
        }) {
            it[status] = CheckInStatus.CHECKED_OUT.name
            it[checkedOutAtMs] = nowMs
            it[exitMethod] = request.method.name
            it[deviceId] = staffDeviceId
        }

        val lockerRow = findLockerToReleaseInTx(
            memberId = member.id,
            checkInId = checkInId,
            checkInLockerId = openCheckIn[CheckInsTable.lockerId],
        )
        var releasedLockerId: String? = null
        var releasedLockerNumber: String? = null
        if (lockerRow != null) {
            val lockerId = lockerRow[LockersTable.id]
            val updated = LockersTable.update({
                (LockersTable.id eq lockerId) and
                    (LockersTable.status eq "OCCUPIED") and
                    ((LockersTable.currentMemberId eq member.id) or (LockersTable.currentCheckInId eq checkInId))
            }) {
                it[status] = "AVAILABLE"
                it[currentMemberId] = null
                it[currentCheckInId] = null
                it[assignedAt] = null
                it[updatedAtMs] = nowMs
            }
            if (updated == 1) {
                releasedLockerId = lockerId
                releasedLockerNumber = lockerRow[LockersTable.lockerNumber]
            }
            LockerAssignmentsTable.update({
                (LockerAssignmentsTable.memberId eq member.id) and
                    LockerAssignmentsTable.releasedAt.isNull()
            }) {
                it[releasedAt] = nowMs.toString()
                it[releaseReason] = LockerReleaseReason.CHECKOUT.name
            }
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "ACCESS_CHECKOUT",
            severity = AuditSeverity.INFO,
            entityType = "CHECK_IN",
            entityId = checkInId,
            description = "خروج ${member.fullName} با اسکن ${request.method.name}",
            metadataJson = auditMetadata(
                "memberId" to member.id,
                "method" to request.method.name,
                "credentialId" to credentialId,
                "lockerId" to releasedLockerId,
                "deviceId" to staffDeviceId,
            ),
            timestampMs = nowMs,
        )

        broadcaster?.emitCheckInUpdated("OUT", checkInId, member.fullName, releasedLockerId, nowMs)
        broadcaster?.emitSnapshotInTx(nowMs)

        return AccessScanResultDto(
            allowed = true,
            action = AccessAction.CHECK_OUT,
            method = request.method,
            memberId = member.id,
            memberName = member.fullName,
            credentialId = credentialId,
            checkInId = checkInId,
            lockerId = releasedLockerId,
            lockerNumber = releasedLockerNumber,
            reasonCode = null,
            messageFa = "خروج با موفقیت ثبت شد.",
            occurredAtMs = nowMs,
        )
    }

    private fun claimLockerInTx(
        memberId: String,
        checkInId: String,
        nowMs: Long,
        preferredGender: LockerGender?,
        preferredZone: String?,
    ): ClaimedLocker? {
        val available = LockersTable.selectAll()
            .where { LockersTable.status eq "AVAILABLE" }
            .map { row ->
                AvailableLocker(
                    id = row[LockersTable.id],
                    number = row[LockersTable.lockerNumber],
                    gender = row[LockersTable.gender],
                    zone = row[LockersTable.zone],
                )
            }
        if (available.isEmpty()) return null

        val genderFiltered = available.filter { locker ->
            when (preferredGender) {
                null, LockerGender.ANY -> true
                LockerGender.MALE -> locker.gender == LockerGender.MALE.name || locker.gender == LockerGender.ANY.name
                LockerGender.FEMALE -> locker.gender == LockerGender.FEMALE.name || locker.gender == LockerGender.ANY.name
            }
        }
        if (genderFiltered.isEmpty()) return null

        val preferredZoneTrimmed = preferredZone?.trim()?.takeIf { it.isNotEmpty() }
        val zoneFiltered = if (preferredZoneTrimmed != null) {
            genderFiltered.filter { it.zone.equals(preferredZoneTrimmed, ignoreCase = true) }
        } else {
            emptyList()
        }
        val pool = if (zoneFiltered.isNotEmpty()) zoneFiltered else genderFiltered
        val candidates = if (preferredGender == LockerGender.MALE || preferredGender == LockerGender.FEMALE) {
            pool.sortedWith(compareBy<AvailableLocker>({ it.gender != preferredGender.name }, { it.number }))
        } else {
            pool.sortedBy { it.number }
        }

        for (candidate in candidates) {
            val updated = LockersTable.update({
                (LockersTable.id eq candidate.id) and
                    (LockersTable.status eq "AVAILABLE") and
                    LockersTable.currentMemberId.isNull()
            }) {
                it[status] = "OCCUPIED"
                it[currentMemberId] = memberId
                it[currentCheckInId] = checkInId
                it[assignedAt] = nowMs.toString()
                it[updatedAtMs] = nowMs
            }
            if (updated == 1) {
                LockerAssignmentsTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[LockerAssignmentsTable.lockerId] = candidate.id
                    it[LockerAssignmentsTable.memberId] = memberId
                    it[attendanceId] = checkInId
                    it[assignedAt] = nowMs.toString()
                    it[releasedAt] = null
                    it[releaseReason] = null
                }
                return ClaimedLocker(id = candidate.id, number = candidate.number)
            }
        }
        return null
    }

    private fun findLockerToReleaseInTx(
        memberId: String,
        checkInId: String,
        checkInLockerId: String?,
    ): ResultRow? {
        val byMember = LockersTable.selectAll()
            .where {
                (LockersTable.currentMemberId eq memberId) and
                    (LockersTable.status eq "OCCUPIED")
            }
            .limit(1)
            .firstOrNull()
        if (byMember != null) return byMember
        if (checkInLockerId == null) return null
        return LockersTable.selectAll()
            .where {
                (LockersTable.id eq checkInLockerId) and
                    (LockersTable.currentCheckInId eq checkInId) and
                    (LockersTable.status eq "OCCUPIED")
            }
            .limit(1)
            .firstOrNull()
    }

    private fun resolveQrPayloadInTx(payload: String): Pair<ResolvedMember, String?>? {
        val candidate = payload.removePrefix("member:").removePrefix("MEMBER:")
        val directMember = findMemberByIdInTx(candidate)
        if (directMember != null) return directMember to null
        val byCode = MembersTable.selectAll()
            .where { MembersTable.memberCode eq candidate }
            .limit(1)
            .firstOrNull()
            ?.toResolvedMember()
        if (byCode != null) return byCode to null
        val byMobile = MembersTable.selectAll()
            .where { MembersTable.mobile eq candidate }
            .limit(1)
            .firstOrNull()
            ?.toResolvedMember()
        if (byMobile != null) return byMobile to null
        val credential = findCredentialByIdInTx(candidate)
        if (credential != null && credential.revokedAt == null) {
            val member = findMemberByIdInTx(credential.memberId) ?: return null
            return member to credential.id
        }
        return null
    }

    private fun findMemberByIdInTx(memberId: String): ResolvedMember? =
        MembersTable.selectAll()
            .where { MembersTable.id eq memberId }
            .limit(1)
            .firstOrNull()
            ?.toResolvedMember()

    private fun ResultRow.toResolvedMember(): ResolvedMember = ResolvedMember(
        id = this[MembersTable.id],
        fullName = this[MembersTable.fullName],
        isActive = this[MembersTable.isActive] == 1,
    )

    private fun findCredentialByIdInTx(credentialId: String): CredentialRow? =
        BiometricCredentialsTable.selectAll()
            .where { BiometricCredentialsTable.id eq credentialId }
            .limit(1)
            .firstOrNull()
            ?.let { row ->
                CredentialRow(
                    id = row[BiometricCredentialsTable.id],
                    memberId = row[BiometricCredentialsTable.memberId],
                    type = row[BiometricCredentialsTable.type],
                    revokedAt = row[BiometricCredentialsTable.revokedAt],
                )
            }

    private fun hasActiveConsentInTx(memberId: String): Boolean =
        BiometricConsentsTable.selectAll()
            .where {
                (BiometricConsentsTable.memberId eq memberId) and
                    (BiometricConsentsTable.consentGiven eq 1) and
                    BiometricConsentsTable.revokedAt.isNull()
            }
            .limit(1)
            .any()

    private data class MemberResolution(
        val member: ResolvedMember? = null,
        val credentialId: String? = null,
        val denied: AccessScanResultDto? = null,
    )

    private fun denied(
        request: AccessScanRequest,
        nowMs: Long,
        member: ResolvedMember? = null,
        memberId: String? = null,
        credentialId: String? = null,
        reasonCode: String,
        messageFa: String,
    ): AccessScanResultDto = AccessScanResultDto(
        allowed = false,
        action = AccessAction.DENIED,
        method = request.method,
        memberId = member?.id ?: memberId ?: request.memberId?.trim()?.takeIf { it.isNotEmpty() },
        memberName = member?.fullName,
        credentialId = credentialId ?: request.credentialId?.trim()?.takeIf { it.isNotEmpty() },
        checkInId = null,
        lockerId = null,
        lockerNumber = null,
        reasonCode = reasonCode,
        messageFa = messageFa,
        occurredAtMs = nowMs,
    )

    private fun auditMetadata(vararg entries: Pair<String, Any?>): String = buildJsonObject {
        entries.forEach { (key, value) ->
            if (value != null) {
                when (value) {
                    is Boolean -> put(key, JsonPrimitive(value))
                    is Number -> put(key, JsonPrimitive(value))
                    is String -> put(key, JsonPrimitive(value))
                    else -> put(key, JsonPrimitive(value.toString()))
                }
            }
        }
    }.toString()

    companion object {
        private const val DUPLICATE_SCAN_DEBOUNCE_MS = 60_000L
    }
}
