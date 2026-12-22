package com.gympro.server.service

import com.gympro.domain.calculator.CheckInValidationResult
import com.gympro.domain.calculator.SubscriptionValidityCalculator
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateLockerRequest
import com.gympro.domain.dto.LockerCreateRequest as LockerCreateRequestV2
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerReleaseReason
import com.gympro.domain.dto.LockerStatus as LockerStatusDto
import com.gympro.domain.dto.LockerUpdateRequest as LockerUpdateRequestV2
import com.gympro.domain.dto.UpdateLockerRequest
import com.gympro.domain.dto.VoidCheckInRequest
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.LockerAssignmentsTable
import com.gympro.server.db.LockersTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.MemberAndPlanService.Companion.toCheckIn
import com.gympro.server.service.MemberAndPlanService.Companion.toMember
import com.gympro.server.service.MemberAndPlanService.Companion.toSubscription
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

/**
 * Wire projection for Phase 2 locker management. It also carries the legacy `Locker` fields
 * (`lockerNumber`, `currentCheckInId`, `updatedAtMs`) so existing Slice 1 clients keep decoding.
 */
@Serializable
data class LockerView(
    val id: String,
    val number: String,
    val lockerNumber: String,
    val gender: LockerGender,
    val zone: String,
    val status: LockerStatusDto,
    val currentMemberId: String? = null,
    val currentMemberName: String? = null,
    val currentCheckInId: String? = null,
    val assignedAtMs: Long? = null,
    val updatedAtMs: Long,
)

class CheckInAndLockerService(
    private val database: Database,
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {
    fun listLockers(zone: String?): List<Locker> = transaction(database) {
        val query = if (!zone.isNullOrBlank()) {
            LockersTable.selectAll().where { LockersTable.zone eq zone.trim() }
        } else {
            LockersTable.selectAll()
        }
        query.orderBy(LockersTable.lockerNumber, SortOrder.ASC).map { it.toLocker() }
    }

    fun createLockerInTx(staffId: String, request: CreateLockerRequest): Locker {
        val num = request.lockerNumber.trim()
        if (num.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_LOCKER_NUMBER",
                messageFa = "شماره کمد الزامی است.",
            )
        }
        val exists = LockersTable.selectAll().where { LockersTable.lockerNumber eq num }.limit(1).any()
        if (exists) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "LOCKER_EXISTS",
                messageFa = "کمدی با این شماره قبلاً ثبت شده است.",
            )
        }
        val id = UUID.randomUUID().toString()
        val nowMs = System.currentTimeMillis()
        LockersTable.insert {
            it[LockersTable.id] = id
            it[lockerNumber] = num
            it[zone] = request.zone.trim().ifEmpty { "GENERAL" }
            it[status] = LockerStatus.AVAILABLE.name
            it[currentCheckInId] = null
            it[updatedAtMs] = nowMs
        }
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "LOCKER_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "LOCKER",
            entityId = id,
            description = "ایجاد کمد $num",
            timestampMs = nowMs,
        )
        return LockersTable.selectAll().where { LockersTable.id eq id }.single().toLocker()
    }

    fun updateLockerInTx(staffId: String, lockerId: String, request: UpdateLockerRequest): Locker {
        val existing = LockersTable.selectAll()
            .where { LockersTable.id eq lockerId }
            .limit(1)
            .firstOrNull()
            ?.toLocker()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "LOCKER_NOT_FOUND",
                messageFa = "کمد مورد نظر یافت نشد.",
            )
        if (existing.status == LockerStatus.OCCUPIED && request.status == LockerStatus.OUT_OF_SERVICE) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "LOCKER_OCCUPIED",
                messageFa = "کمد در حال حاضر در اختیار عضو است.",
            )
        }
        val nowMs = System.currentTimeMillis()
        LockersTable.update({ LockersTable.id eq lockerId }) {
            it[status] = request.status.name
            if (request.status == LockerStatus.AVAILABLE) {
                it[currentCheckInId] = null
            }
            it[updatedAtMs] = nowMs
        }
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "LOCKER_UPDATED",
            severity = AuditSeverity.INFO,
            entityType = "LOCKER",
            entityId = lockerId,
            description = "تغییر وضعیت کمد ${existing.lockerNumber} به ${request.status.name}",
            timestampMs = nowMs,
        )
        return LockersTable.selectAll().where { LockersTable.id eq lockerId }.single().toLocker()
    }

    fun listActiveCheckIns(): List<ActiveCheckInDto> = transaction(database) {
        CheckInsTable.selectAll()
            .where { CheckInsTable.status eq CheckInStatus.CHECKED_IN.name }
            .orderBy(CheckInsTable.checkedInAtMs, SortOrder.DESC)
            .map { row ->
                val chk = row.toCheckIn()
                val member = MembersTable.selectAll()
                    .where { MembersTable.id eq chk.memberId }
                    .single()
                    .toMember()
                val sub = SubscriptionsTable.selectAll()
                    .where { SubscriptionsTable.id eq chk.subscriptionId }
                    .single()
                    .toSubscription()
                val lockerNumber = chk.lockerId?.let { lId ->
                    LockersTable.selectAll()
                        .where { LockersTable.id eq lId }
                        .limit(1)
                        .firstOrNull()
                        ?.get(LockersTable.lockerNumber)
                }
                ActiveCheckInDto(
                    checkIn = chk,
                    memberName = member.fullName,
                    memberCode = member.memberCode,
                    lockerNumber = lockerNumber,
                    remainingSessions = sub.remainingSessions,
                    effectiveEndsAtMs = sub.effectiveEndsAtMs,
                    hasPhoto = member.hasPhoto,
                )
            }
    }

    fun checkInInTx(
        staffId: String,
        idempotencyKey: String,
        request: CreateCheckInRequest,
        nowMs: Long = System.currentTimeMillis(),
    ): CheckInResultDto {
        val shiftId = ShiftService.requireOpenShiftIdInTx()

        val member = MembersTable.selectAll()
            .where { MembersTable.id eq request.memberId }
            .limit(1)
            .firstOrNull()
            ?.toMember()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "MEMBER_NOT_FOUND",
                messageFa = "عضو مورد نظر یافت نشد.",
            )

        if (!member.isActive) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "MEMBER_INACTIVE",
                messageFa = "حساب عضو غیرفعال است.",
            )
        }

        val alreadyIn = CheckInsTable.selectAll()
            .where {
                (CheckInsTable.memberId eq member.id) and
                    (CheckInsTable.status eq CheckInStatus.CHECKED_IN.name)
            }
            .limit(1)
            .any()
        if (alreadyIn) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "ALREADY_CHECKED_IN",
                messageFa = "این عضو هم‌اکنون در باشگاه حضور دارد.",
            )
        }

        val sub = if (request.subscriptionId != null) {
            SubscriptionsTable.selectAll()
                .where {
                    (SubscriptionsTable.id eq request.subscriptionId!!) and
                        (SubscriptionsTable.memberId eq member.id)
                }
                .limit(1)
                .firstOrNull()
                ?.toSubscription()
        } else {
            val memberSubs = SubscriptionsTable.selectAll()
                .where { SubscriptionsTable.memberId eq member.id }
                .orderBy(SubscriptionsTable.startsAtMs, SortOrder.ASC)
                .map { it.toSubscription() }

            memberSubs.firstOrNull { s ->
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
        } ?: throw AppException(
            status = HttpStatusCode.Conflict,
            code = "NO_ACTIVE_SUBSCRIPTION",
            messageFa = "عضو هیچ اشتراک فعالی ندارد.",
        )

        when (val validation = SubscriptionValidityCalculator.validateCheckIn(sub, nowMs)) {
            is CheckInValidationResult.Valid -> Unit
            is CheckInValidationResult.Invalid -> throw AppException(
                status = HttpStatusCode.Conflict,
                code = validation.errorCode,
                messageFa = validation.messageFa,
                details = mapOf("subscriptionId" to sub.id),
            )
        }

        val checkInId = UUID.randomUUID().toString()
        val updatedLocker: Locker? = request.lockerId?.let { lId ->
            val locker = LockersTable.selectAll()
                .where { LockersTable.id eq lId }
                .limit(1)
                .firstOrNull()
                ?.toLocker()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "LOCKER_NOT_FOUND",
                    messageFa = "کمد انتخاب‌شده یافت نشد.",
                )
            if (locker.status != LockerStatus.AVAILABLE) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "LOCKER_OCCUPIED",
                    messageFa = "کمد ${locker.lockerNumber} در دسترس نیست.",
                )
            }
            LockersTable.update({ LockersTable.id eq lId }) {
                it[status] = LockerStatus.OCCUPIED.name
                it[currentCheckInId] = checkInId
                it[updatedAtMs] = nowMs
            }
            LockersTable.selectAll().where { LockersTable.id eq lId }.single().toLocker()
        }

        val updatedSub = SubscriptionValidityCalculator.deductSessionIfApplicable(sub, nowMs)
        val sessionDeducted = sub.remainingSessions != null && updatedSub.remainingSessions != sub.remainingSessions
        if (sessionDeducted) {
            SubscriptionsTable.update({ SubscriptionsTable.id eq sub.id }) {
                it[remainingSessions] = updatedSub.remainingSessions
                it[status] = updatedSub.status.name
                it[updatedAtMs] = nowMs
            }
        }

        CheckInsTable.insert {
            it[id] = checkInId
            it[memberId] = member.id
            it[subscriptionId] = sub.id
            it[lockerId] = request.lockerId
            it[CheckInsTable.shiftId] = shiftId
            it[CheckInsTable.staffId] = staffId
            it[CheckInsTable.idempotencyKey] = idempotencyKey
            it[CheckInsTable.sessionDeducted] = if (sessionDeducted) 1 else 0
            it[status] = CheckInStatus.CHECKED_IN.name
            it[checkedInAtMs] = nowMs
            it[checkedOutAtMs] = null
            it[notes] = request.notes.trim()
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "CHECKIN_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "CHECK_IN",
            entityId = checkInId,
            description = "ثبت ورود ${member.fullName}",
            metadataJson = """{"memberId":"${member.id}","sessionDeducted":$sessionDeducted}""",
            timestampMs = nowMs,
        )

        val checkIn = CheckInsTable.selectAll().where { CheckInsTable.id eq checkInId }.single().toCheckIn()
        broadcaster?.emitCheckInUpdated("IN", checkInId, member.fullName, request.lockerId, nowMs)
        broadcaster?.emitSnapshotInTx(nowMs)
        return CheckInResultDto(
            checkIn = checkIn,
            subscription = updatedSub,
            locker = updatedLocker,
            memberName = member.fullName,
            hasPhoto = member.hasPhoto,
        )
    }

    fun checkOutInTx(
        staffId: String,
        checkInId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): CheckInResultDto {
        val checkIn = CheckInsTable.selectAll()
            .where { CheckInsTable.id eq checkInId }
            .limit(1)
            .firstOrNull()
            ?.toCheckIn()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "CHECKIN_NOT_FOUND",
                messageFa = "رکورد ورود یافت نشد.",
            )

        if (checkIn.status != CheckInStatus.CHECKED_IN) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "CHECKIN_NOT_ACTIVE",
                messageFa = "این عضو هم‌اکنون در باشگاه حاضر نیست.",
            )
        }

        CheckInsTable.update({ CheckInsTable.id eq checkInId }) {
            it[status] = CheckInStatus.CHECKED_OUT.name
            it[checkedOutAtMs] = nowMs
        }

        val releasedLocker = checkIn.lockerId?.let { lId ->
            LockersTable.update({ (LockersTable.id eq lId) and (LockersTable.currentCheckInId eq checkInId) }) {
                it[status] = LockerStatus.AVAILABLE.name
                it[currentCheckInId] = null
                it[updatedAtMs] = nowMs
            }
            LockersTable.selectAll().where { LockersTable.id eq lId }.limit(1).firstOrNull()?.toLocker()
        }

        val member = MembersTable.selectAll().where { MembersTable.id eq checkIn.memberId }.single().toMember()
        val sub = SubscriptionsTable.selectAll().where { SubscriptionsTable.id eq checkIn.subscriptionId }.single().toSubscription()

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "CHECKIN_CHECKED_OUT",
            severity = AuditSeverity.INFO,
            entityType = "CHECK_IN",
            entityId = checkInId,
            description = "ثبت خروج ${member.fullName}",
            timestampMs = nowMs,
        )

        val updatedCheckIn = CheckInsTable.selectAll().where { CheckInsTable.id eq checkInId }.single().toCheckIn()
        broadcaster?.emitCheckInUpdated("OUT", checkInId, member.fullName, checkIn.lockerId, nowMs)
        broadcaster?.emitSnapshotInTx(nowMs)
        return CheckInResultDto(
            checkIn = updatedCheckIn,
            subscription = sub,
            locker = releasedLocker,
            memberName = member.fullName,
            hasPhoto = member.hasPhoto,
        )
    }

    fun voidCheckInInTx(
        staffId: String,
        checkInId: String,
        request: VoidCheckInRequest,
        nowMs: Long = System.currentTimeMillis(),
    ): CheckInResultDto {
        if (request.reason.isBlank()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VOID_REASON_REQUIRED",
                messageFa = "دلیل لغو ورود الزامی است.",
            )
        }

        val checkIn = CheckInsTable.selectAll()
            .where { CheckInsTable.id eq checkInId }
            .limit(1)
            .firstOrNull()
            ?.toCheckIn()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "CHECKIN_NOT_FOUND",
                messageFa = "رکورد ورود یافت نشد.",
            )

        if (checkIn.status == CheckInStatus.VOIDED) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "CHECKIN_ALREADY_VOIDED",
                messageFa = "این ورود قبلاً لغو شده است.",
            )
        }

        CheckInsTable.update({ CheckInsTable.id eq checkInId }) {
            it[status] = CheckInStatus.VOIDED.name
            it[checkedOutAtMs] = checkIn.checkedOutAtMs ?: nowMs
            it[notes] = "${checkIn.notes} [VOID: ${request.reason.trim()}]".trim()
        }

        val releasedLocker = checkIn.lockerId?.let { lId ->
            LockersTable.update({ (LockersTable.id eq lId) and (LockersTable.currentCheckInId eq checkInId) }) {
                it[status] = LockerStatus.AVAILABLE.name
                it[currentCheckInId] = null
                it[updatedAtMs] = nowMs
            }
            LockersTable.selectAll().where { LockersTable.id eq lId }.limit(1).firstOrNull()?.toLocker()
        }

        val sub = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.id eq checkIn.subscriptionId }
            .single()
            .toSubscription()

        val finalSub = if (checkIn.sessionDeducted) {
            val restored = SubscriptionValidityCalculator.restoreSessionOnVoid(sub, nowMs)
            SubscriptionsTable.update({ SubscriptionsTable.id eq sub.id }) {
                it[remainingSessions] = restored.remainingSessions
                it[status] = restored.status.name
                it[updatedAtMs] = nowMs
            }
            restored
        } else {
            sub
        }

        val member = MembersTable.selectAll().where { MembersTable.id eq checkIn.memberId }.single().toMember()

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "CHECKIN_VOIDED",
            severity = AuditSeverity.WARNING,
            entityType = "CHECK_IN",
            entityId = checkInId,
            description = "لغو ورود ${member.fullName}: ${request.reason.trim()}",
            metadataJson = """{"sessionRestored":${checkIn.sessionDeducted}}""",
            timestampMs = nowMs,
        )

        val updatedCheckIn = CheckInsTable.selectAll().where { CheckInsTable.id eq checkInId }.single().toCheckIn()
        broadcaster?.emitCheckInUpdated("VOID", checkInId, member.fullName, checkIn.lockerId, nowMs)
        broadcaster?.emitSnapshotInTx(nowMs)
        return CheckInResultDto(
            checkIn = updatedCheckIn,
            subscription = finalSub,
            locker = releasedLocker,
            memberName = member.fullName,
            hasPhoto = member.hasPhoto,
        )
    }

    fun listLockerViews(
        status: LockerStatusDto?,
        gender: LockerGender?,
        zone: String?,
    ): List<LockerView> = transaction(database) {
        LockersTable.selectAll()
            .orderBy(LockersTable.lockerNumber, SortOrder.ASC)
            .map { it.toLockerView() }
            .filter { view ->
                (status == null || view.status == status) &&
                    (gender == null || view.gender == gender) &&
                    (zone.isNullOrBlank() || view.zone.equals(zone.trim(), ignoreCase = true))
            }
    }

    fun createLockerV2InTx(
        staffId: String,
        request: LockerCreateRequestV2,
        nowMs: Long = System.currentTimeMillis(),
    ): LockerView = transaction(database) {
        val number = request.number.trim()
        if (number.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_LOCKER_NUMBER",
                messageFa = "شماره کمد الزامی است.",
            )
        }
        val exists = LockersTable.selectAll()
            .where { LockersTable.lockerNumber eq number }
            .limit(1)
            .any()
        if (exists) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "LOCKER_EXISTS",
                messageFa = "کمدی با این شماره قبلاً ثبت شده است.",
            )
        }
        val lockerZone = request.zone.trim().ifEmpty { "MAIN" }
        val id = UUID.randomUUID().toString()
        LockersTable.insert {
            it[LockersTable.id] = id
            it[lockerNumber] = number
            it[zone] = lockerZone
            it[gender] = request.gender.name
            it[status] = DB_STATUS_AVAILABLE
            it[currentCheckInId] = null
            it[currentMemberId] = null
            it[assignedAt] = null
            it[updatedAtMs] = nowMs
        }
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "LOCKER_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "LOCKER",
            entityId = id,
            description = "ایجاد کمد $number",
            metadataJson = """{"number":"$number","gender":"${request.gender.name}","zone":"$lockerZone"}""",
            timestampMs = nowMs,
        )
        LockersTable.selectAll().where { LockersTable.id eq id }.single().toLockerView()
    }

    fun updateLockerV2InTx(
        staffId: String,
        lockerId: String,
        request: LockerUpdateRequestV2,
        nowMs: Long = System.currentTimeMillis(),
    ): LockerView = transaction(database) {
        val existing = LockersTable.selectAll()
            .where { LockersTable.id eq lockerId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "LOCKER_NOT_FOUND",
                messageFa = "کمد مورد نظر یافت نشد.",
            )
        val existingStatus = lockerDtoStatus(existing[LockersTable.status])
        val requestedStatus = request.status
        if (existingStatus == LockerStatusDto.OCCUPIED) {
            if (requestedStatus != null && requestedStatus != LockerStatusDto.OCCUPIED) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "LOCKER_OCCUPIED",
                    messageFa = "کمد در حال حاضر در اختیار عضو است.",
                )
            }
        } else if (requestedStatus != null) {
            if (requestedStatus == LockerStatusDto.OCCUPIED) {
                throw AppException(
                    status = HttpStatusCode.BadRequest,
                    code = "INVALID_LOCKER_STATUS",
                    messageFa = "وضعیت کمد را نمی‌توان به صورت دستی اشغال کرد.",
                )
            }
        }

        val newNumber = request.number?.trim()?.takeIf { it.isNotEmpty() }
        if (newNumber != null && newNumber != existing[LockersTable.lockerNumber]) {
            val duplicate = LockersTable.selectAll()
                .where { (LockersTable.lockerNumber eq newNumber) and (LockersTable.id neq lockerId) }
                .limit(1)
                .any()
            if (duplicate) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "LOCKER_EXISTS",
                    messageFa = "کمدی با این شماره قبلاً ثبت شده است.",
                )
            }
        }
        val newZone = request.zone?.trim()?.takeIf { it.isNotEmpty() }
        val newGender = request.gender
        val targetStatus = requestedStatus ?: existingStatus
        LockersTable.update({ LockersTable.id eq lockerId }) {
            if (newNumber != null) it[lockerNumber] = newNumber
            if (newGender != null) it[gender] = newGender.name
            if (newZone != null) it[zone] = newZone
            it[status] = dbStatus(targetStatus)
            if (targetStatus == LockerStatusDto.AVAILABLE) {
                it[currentCheckInId] = null
                it[currentMemberId] = null
                it[assignedAt] = null
            }
            it[updatedAtMs] = nowMs
        }
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "LOCKER_UPDATED",
            severity = AuditSeverity.INFO,
            entityType = "LOCKER",
            entityId = lockerId,
            description = "به‌روزرسانی کمد ${newNumber ?: existing[LockersTable.lockerNumber]}",
            metadataJson = """{"status":"${targetStatus.name}"}""",
            timestampMs = nowMs,
        )
        LockersTable.selectAll().where { LockersTable.id eq lockerId }.single().toLockerView()
    }

    fun forceReleaseLockerInTx(
        staffId: String,
        lockerId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): LockerView = transaction(database) {
        val existing = LockersTable.selectAll()
            .where { LockersTable.id eq lockerId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "LOCKER_NOT_FOUND",
                messageFa = "کمد مورد نظر یافت نشد.",
            )
        if (lockerDtoStatus(existing[LockersTable.status]) != LockerStatusDto.OCCUPIED) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "LOCKER_NOT_OCCUPIED",
                messageFa = "کمد مورد نظر در حال حاضر اشغال نیست.",
            )
        }
        val previousMemberId = existing[LockersTable.currentMemberId]
        val previousCheckInId = existing[LockersTable.currentCheckInId]
        LockersTable.update({ LockersTable.id eq lockerId }) {
            it[status] = DB_STATUS_AVAILABLE
            it[currentCheckInId] = null
            it[currentMemberId] = null
            it[assignedAt] = null
            it[updatedAtMs] = nowMs
        }
        LockerAssignmentsTable.update({
            (LockerAssignmentsTable.lockerId eq lockerId) and
                LockerAssignmentsTable.releasedAt.isNull()
        }) {
            it[releasedAt] = nowMs.toString()
            it[releaseReason] = LockerReleaseReason.STAFF_OVERRIDE.name
        }
        AuditService.appendInTx(
            staffId = staffId,
            actionType = "LOCKER_FORCE_RELEASED",
            severity = AuditSeverity.WARNING,
            entityType = "LOCKER",
            entityId = lockerId,
            description = "آزادسازی دستی کمد ${existing[LockersTable.lockerNumber]}",
            metadataJson = buildString {
                append("{")
                append("\"lockerNumber\":\"${existing[LockersTable.lockerNumber]}\"")
                if (previousMemberId != null) append(",\"previousMemberId\":\"$previousMemberId\"")
                if (previousCheckInId != null) append(",\"previousCheckInId\":\"$previousCheckInId\"")
                append("}")
            },
            timestampMs = nowMs,
        )
        broadcaster?.emitSnapshotInTx(nowMs)
        LockersTable.selectAll().where { LockersTable.id eq lockerId }.single().toLockerView()
    }

    private fun ResultRow.toLockerView(): LockerView {
        val memberId = this[LockersTable.currentMemberId]
        val memberName = memberId?.let { id ->
            MembersTable.selectAll()
                .where { MembersTable.id eq id }
                .limit(1)
                .firstOrNull()
                ?.get(MembersTable.fullName)
        }
        val storedStatus = this[LockersTable.status]
        val mappedStatus = lockerDtoStatus(storedStatus)
        return LockerView(
            id = this[LockersTable.id],
            number = this[LockersTable.lockerNumber],
            lockerNumber = this[LockersTable.lockerNumber],
            gender = runCatching { LockerGender.valueOf(this[LockersTable.gender]) }
                .getOrDefault(LockerGender.ANY),
            zone = this[LockersTable.zone],
            status = mappedStatus,
            currentMemberId = memberId,
            currentMemberName = memberName,
            currentCheckInId = this[LockersTable.currentCheckInId],
            assignedAtMs = this[LockersTable.assignedAt]?.trim()?.toLongOrNull(),
            updatedAtMs = this[LockersTable.updatedAtMs],
        )
    }

    private fun lockerDtoStatus(dbStatus: String): LockerStatusDto = when (dbStatus) {
        DB_STATUS_AVAILABLE -> LockerStatusDto.AVAILABLE
        DB_STATUS_OCCUPIED -> LockerStatusDto.OCCUPIED
        DB_STATUS_OUT_OF_SERVICE -> LockerStatusDto.MAINTENANCE
        else -> throw AppException(
            status = HttpStatusCode.InternalServerError,
            code = "INVALID_LOCKER_STATUS",
            messageFa = "وضعیت ذخیره‌شده کمد نامعتبر است.",
        )
    }

    private fun dbStatus(status: LockerStatusDto): String = when (status) {
        LockerStatusDto.AVAILABLE -> DB_STATUS_AVAILABLE
        LockerStatusDto.OCCUPIED -> DB_STATUS_OCCUPIED
        LockerStatusDto.MAINTENANCE -> DB_STATUS_OUT_OF_SERVICE
    }

    private fun ResultRow.toLocker(): Locker = Locker(
        id = this[LockersTable.id],
        lockerNumber = this[LockersTable.lockerNumber],
        zone = this[LockersTable.zone],
        status = LockerStatus.valueOf(this[LockersTable.status]),
        currentCheckInId = this[LockersTable.currentCheckInId],
        updatedAtMs = this[LockersTable.updatedAtMs],
    )

    companion object {
        private const val DB_STATUS_AVAILABLE = "AVAILABLE"
        private const val DB_STATUS_OCCUPIED = "OCCUPIED"
        private const val DB_STATUS_OUT_OF_SERVICE = "OUT_OF_SERVICE"
    }
}
