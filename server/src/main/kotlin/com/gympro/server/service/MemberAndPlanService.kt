package com.gympro.server.service

import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CheckIn
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.validation.IranianInputValidator
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.MembershipPlansTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class MemberAndPlanService(private val database: Database) {
    fun searchMembers(
        query: String,
        status: String,
        hasDebt: Boolean?,
        page: Int,
        pageSize: Int,
    ): PagedResponse<MemberSummaryDto> = transaction(database) {
        val qLower = query.trim().lowercase()
        val allMembers = MembersTable.selectAll()
            .orderBy(MembersTable.createdAtMs, SortOrder.DESC)
            .map { it.toMember() }
            .filter { m ->
                val matchesQ = qLower.isEmpty() ||
                    m.fullName.lowercase().contains(qLower) ||
                    m.mobile.contains(qLower) ||
                    m.memberCode.lowercase().contains(qLower)
                val matchesStatus = when (status.uppercase()) {
                    "ACTIVE" -> m.isActive
                    else -> true
                }
                val matchesDebt = when (hasDebt) {
                    true -> m.debtBalanceToman > 0L
                    false -> m.debtBalanceToman == 0L
                    null -> true
                }
                matchesQ && matchesStatus && matchesDebt
            }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val from = ((safePage - 1) * safeSize).coerceAtMost(allMembers.size)
        val to = (from + safeSize).coerceAtMost(allMembers.size)
        val pageMembers = allMembers.subList(from, to)

        val summaries = pageMembers.map { m ->
            val activeSub = SubscriptionsTable.selectAll()
                .where { SubscriptionsTable.memberId eq m.id }
                .orderBy(SubscriptionsTable.createdAtMs, SortOrder.DESC)
                .map { it.toSubscription() }
                .firstOrNull { it.status == SubscriptionStatus.ACTIVE || it.status == SubscriptionStatus.FROZEN }
            MemberSummaryDto(member = m, activeSubscription = activeSub)
        }

        PagedResponse(
            items = summaries,
            page = safePage,
            pageSize = safeSize,
            totalCount = allMembers.size.toLong(),
        )
    }

    fun getMemberDetail(memberId: String): MemberDetailDto = transaction(database) {
        val memberRow = MembersTable.selectAll()
            .where { MembersTable.id eq memberId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "MEMBER_NOT_FOUND",
                messageFa = "عضو مورد نظر یافت نشد.",
            )

        val subs = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.memberId eq memberId }
            .orderBy(SubscriptionsTable.createdAtMs, SortOrder.DESC)
            .map { it.toSubscription() }

        val checkIns = CheckInsTable.selectAll()
            .where { CheckInsTable.memberId eq memberId }
            .orderBy(CheckInsTable.checkedInAtMs, SortOrder.DESC)
            .limit(25)
            .map { it.toCheckIn() }

        MemberDetailDto(
            member = memberRow.toMember(),
            subscriptions = subs,
            recentCheckIns = checkIns,
        )
    }

    fun createMemberInTx(staffId: String, request: CreateMemberRequest): MemberDetailDto {
        val fullName = request.fullName.trim()
        if (fullName.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_MEMBER_DATA",
                messageFa = "نام عضو الزامی است.",
            )
        }
        val mobile = IranianInputValidator.normalizeMobileOrNull(request.mobile)
            ?: throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_MOBILE",
                messageFa = "شماره موبایل معتبر نیست (فرمت صحیح: 09123456789).",
            )
        val normalizedEmergencyPhone = request.emergencyContactPhone
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { raw ->
                IranianInputValidator.normalizeMobileOrNull(raw)
                    ?: throw AppException(
                        status = HttpStatusCode.BadRequest,
                        code = "INVALID_MOBILE",
                        messageFa = "شماره تماس اضطراری معتبر نیست (فرمت صحیح: 09123456789).",
                    )
            }
        if (request.creditDebtLimitToman < 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_DEBT_LIMIT",
                messageFa = "سقف اعتبار بدهی نمی‌تواند منفی باشد.",
            )
        }

        val duplicateMobile = MembersTable.selectAll()
            .where { MembersTable.mobile eq mobile }
            .limit(1)
            .any()
        if (duplicateMobile) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "MEMBER_MOBILE_EXISTS",
                messageFa = "عضوی با این شماره موبایل قبلاً ثبت شده است.",
            )
        }

        val existingCount = MembersTable.selectAll().count()
        val memberCode = "GYM-${1001L + existingCount}"
        val nowMs = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        MembersTable.insert {
            it[MembersTable.id] = id
            it[MembersTable.memberCode] = memberCode
            it[MembersTable.fullName] = fullName
            it[MembersTable.mobile] = mobile
            it[nationalCode] = request.nationalCode?.trim()
            it[emergencyContactName] = request.emergencyContactName?.trim()
            it[emergencyContactPhone] = normalizedEmergencyPhone
            it[photoPath] = null
            it[photoFilename] = null
            it[notes] = request.notes.trim()
            it[walletBalanceToman] = 0L
            it[debtBalanceToman] = 0L
            it[creditDebtLimitToman] = request.creditDebtLimitToman
            it[isActive] = 1
            it[createdAtMs] = nowMs
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "MEMBER_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "MEMBER",
            entityId = id,
            description = "ثبت عضو جدید: $fullName ($memberCode)",
            timestampMs = nowMs,
        )

        val member = MembersTable.selectAll().where { MembersTable.id eq id }.single().toMember()
        return MemberDetailDto(member = member, subscriptions = emptyList(), recentCheckIns = emptyList())
    }

    fun updateMemberInTx(
        staffId: String,
        actorRole: StaffRole,
        memberId: String,
        request: UpdateMemberRequest,
    ): MemberDetailDto {
        if ((request.creditDebtLimitToman != null || request.isActive != null) &&
            actorRole == StaffRole.RECEPTIONIST
        ) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "RBAC_DENIED",
                messageFa = "تغییر سقف اعتبار یا وضعیت فعال عضو فقط توسط مدیر مجاز است.",
            )
        }

        val current = MembersTable.selectAll()
            .where { MembersTable.id eq memberId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "MEMBER_NOT_FOUND",
                messageFa = "عضو مورد نظر یافت نشد.",
            )

        val newDebtLimit = request.creditDebtLimitToman
        if (newDebtLimit != null && newDebtLimit < 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_DEBT_LIMIT",
                messageFa = "سقف اعتبار بدهی نمی‌تواند منفی باشد.",
            )
        }

        val normalizedMobile = request.mobile?.let { raw ->
            val valid = IranianInputValidator.normalizeMobileOrNull(raw)
                ?: throw AppException(
                    status = HttpStatusCode.BadRequest,
                    code = "INVALID_MOBILE",
                    messageFa = "شماره موبایل معتبر نیست (فرمت صحیح: 09123456789).",
                )
            val duplicate = MembersTable.selectAll()
                .where { (MembersTable.mobile eq valid) and (MembersTable.id neq memberId) }
                .limit(1)
                .any()
            if (duplicate) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "MEMBER_MOBILE_EXISTS",
                    messageFa = "عضوی با این شماره موبایل قبلاً ثبت شده است.",
                )
            }
            valid
        }

        val normalizedEmergencyPhone = request.emergencyContactPhone?.let { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                ""
            } else {
                IranianInputValidator.normalizeMobileOrNull(trimmed)
                    ?: throw AppException(
                        status = HttpStatusCode.BadRequest,
                        code = "INVALID_MOBILE",
                        messageFa = "شماره تماس اضطراری معتبر نیست (فرمت صحیح: 09123456789).",
                    )
            }
        }

        val nowMs = System.currentTimeMillis()
        MembersTable.update({ MembersTable.id eq memberId }) {
            request.fullName?.let { v -> it[fullName] = v.trim() }
            normalizedMobile?.let { v -> it[mobile] = v }
            request.nationalCode?.let { v -> it[nationalCode] = v.trim() }
            request.emergencyContactName?.let { v -> it[emergencyContactName] = v.trim() }
            normalizedEmergencyPhone?.let { v -> it[emergencyContactPhone] = v.ifEmpty { null } }
            request.notes?.let { v -> it[notes] = v.trim() }
            request.creditDebtLimitToman?.let { v -> it[creditDebtLimitToman] = v }
            request.isActive?.let { v -> it[isActive] = if (v) 1 else 0 }
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "MEMBER_UPDATED",
            severity = AuditSeverity.INFO,
            entityType = "MEMBER",
            entityId = memberId,
            description = "به‌روزرسانی اطلاعات عضو ${current[MembersTable.fullName]}",
            timestampMs = nowMs,
        )

        val updatedMember = MembersTable.selectAll().where { MembersTable.id eq memberId }.single().toMember()
        val subs = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.memberId eq memberId }
            .orderBy(SubscriptionsTable.createdAtMs, SortOrder.DESC)
            .map { it.toSubscription() }
        val checkIns = CheckInsTable.selectAll()
            .where { CheckInsTable.memberId eq memberId }
            .orderBy(CheckInsTable.checkedInAtMs, SortOrder.DESC)
            .limit(25)
            .map { it.toCheckIn() }

        return MemberDetailDto(member = updatedMember, subscriptions = subs, recentCheckIns = checkIns)
    }

    fun listPlans(activeOnly: Boolean): List<MembershipPlan> = transaction(database) {
        val query = if (activeOnly) {
            MembershipPlansTable.selectAll().where { MembershipPlansTable.isActive eq 1 }
        } else {
            MembershipPlansTable.selectAll()
        }
        query.orderBy(MembershipPlansTable.sortOrder, SortOrder.ASC).map { it.toPlan() }
    }

    fun createPlanInTx(staffId: String, request: CreatePlanRequest): MembershipPlan {
        if (request.durationDays <= 0 || request.priceToman < 0L || request.maxFreezeDays < 0) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_PLAN_DATA",
                messageFa = "اطلاعات پلن اشتراک نامعتبر است.",
            )
        }
        if (request.planType == PlanType.SESSION_PACK && (request.includedSessions == null || request.includedSessions!! <= 0)) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_SESSION_COUNT",
                messageFa = "تعداد جلسات پکیج باید بیشتر از صفر باشد.",
            )
        }

        val nowMs = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        MembershipPlansTable.insert {
            it[MembershipPlansTable.id] = id
            it[title] = request.title.trim()
            it[planType] = request.planType.name
            it[durationDays] = request.durationDays
            it[includedSessions] = request.includedSessions
            it[maxFreezeDays] = request.maxFreezeDays
            it[priceToman] = request.priceToman
            it[isActive] = 1
            it[sortOrder] = request.sortOrder
            it[createdAtMs] = nowMs
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "PLAN_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "PLAN",
            entityId = id,
            description = "ایجاد پلن ${request.title}",
            timestampMs = nowMs,
        )

        return MembershipPlansTable.selectAll().where { MembershipPlansTable.id eq id }.single().toPlan()
    }

    fun updatePlanInTx(staffId: String, planId: String, request: UpdatePlanRequest): MembershipPlan {
        val existing = MembershipPlansTable.selectAll()
            .where { MembershipPlansTable.id eq planId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PLAN_NOT_FOUND",
                messageFa = "پلن مورد نظر یافت نشد.",
            )

        val nowMs = System.currentTimeMillis()
        MembershipPlansTable.update({ MembershipPlansTable.id eq planId }) {
            request.title?.let { v -> it[title] = v.trim() }
            request.durationDays?.let { v -> it[durationDays] = v }
            request.includedSessions?.let { v -> it[includedSessions] = v }
            request.maxFreezeDays?.let { v -> it[maxFreezeDays] = v }
            request.priceToman?.let { v -> it[priceToman] = v }
            request.isActive?.let { v -> it[isActive] = if (v) 1 else 0 }
            request.sortOrder?.let { v -> it[sortOrder] = v }
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "PLAN_UPDATED",
            severity = AuditSeverity.INFO,
            entityType = "PLAN",
            entityId = planId,
            description = "ویرایش پلن ${existing[MembershipPlansTable.title]}",
            timestampMs = nowMs,
        )

        return MembershipPlansTable.selectAll().where { MembershipPlansTable.id eq planId }.single().toPlan()
    }

    companion object {
        fun ResultRow.toMember(): Member = Member(
            id = this[MembersTable.id],
            memberCode = this[MembersTable.memberCode],
            fullName = this[MembersTable.fullName],
            mobile = this[MembersTable.mobile],
            nationalCode = this[MembersTable.nationalCode],
            emergencyContactName = this[MembersTable.emergencyContactName],
            emergencyContactPhone = this[MembersTable.emergencyContactPhone],
            photoPath = this[MembersTable.photoPath],
            hasPhoto = !this[MembersTable.photoFilename].isNullOrBlank(),
            notes = this[MembersTable.notes],
            walletBalanceToman = this[MembersTable.walletBalanceToman],
            debtBalanceToman = this[MembersTable.debtBalanceToman],
            creditDebtLimitToman = this[MembersTable.creditDebtLimitToman],
            isActive = this[MembersTable.isActive] == 1,
            createdAtMs = this[MembersTable.createdAtMs],
            updatedAtMs = this[MembersTable.updatedAtMs],
        )

        fun ResultRow.toPlan(): MembershipPlan = MembershipPlan(
            id = this[MembershipPlansTable.id],
            title = this[MembershipPlansTable.title],
            planType = PlanType.valueOf(this[MembershipPlansTable.planType]),
            durationDays = this[MembershipPlansTable.durationDays],
            includedSessions = this[MembershipPlansTable.includedSessions],
            maxFreezeDays = this[MembershipPlansTable.maxFreezeDays],
            priceToman = this[MembershipPlansTable.priceToman],
            isActive = this[MembershipPlansTable.isActive] == 1,
            sortOrder = this[MembershipPlansTable.sortOrder],
            createdAtMs = this[MembershipPlansTable.createdAtMs],
            updatedAtMs = this[MembershipPlansTable.updatedAtMs],
        )

        fun ResultRow.toSubscription(): Subscription = Subscription(
            id = this[SubscriptionsTable.id],
            memberId = this[SubscriptionsTable.memberId],
            planId = this[SubscriptionsTable.planId],
            planTitleSnapshot = this[SubscriptionsTable.planTitleSnapshot],
            planType = PlanType.valueOf(this[SubscriptionsTable.planType]),
            invoiceId = this[SubscriptionsTable.invoiceId],
            status = SubscriptionStatus.valueOf(this[SubscriptionsTable.status]),
            startsAtMs = this[SubscriptionsTable.startsAtMs],
            originalEndsAtMs = this[SubscriptionsTable.originalEndsAtMs],
            effectiveEndsAtMs = this[SubscriptionsTable.effectiveEndsAtMs],
            totalSessions = this[SubscriptionsTable.totalSessions],
            remainingSessions = this[SubscriptionsTable.remainingSessions],
            maxFreezeDays = this[SubscriptionsTable.maxFreezeDays],
            usedFreezeDays = this[SubscriptionsTable.usedFreezeDays],
            createdByStaffId = this[SubscriptionsTable.createdByStaffId],
            createdAtMs = this[SubscriptionsTable.createdAtMs],
            updatedAtMs = this[SubscriptionsTable.updatedAtMs],
        )

        fun ResultRow.toCheckIn(): CheckIn = CheckIn(
            id = this[CheckInsTable.id],
            memberId = this[CheckInsTable.memberId],
            subscriptionId = this[CheckInsTable.subscriptionId],
            lockerId = this[CheckInsTable.lockerId],
            shiftId = this[CheckInsTable.shiftId],
            staffId = this[CheckInsTable.staffId],
            idempotencyKey = this[CheckInsTable.idempotencyKey],
            sessionDeducted = this[CheckInsTable.sessionDeducted] == 1,
            status = CheckInStatus.valueOf(this[CheckInsTable.status]),
            checkedInAtMs = this[CheckInsTable.checkedInAtMs],
            checkedOutAtMs = this[CheckInsTable.checkedOutAtMs],
            notes = this[CheckInsTable.notes],
        )
    }
}
