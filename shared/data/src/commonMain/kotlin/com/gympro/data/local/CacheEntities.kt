package com.gympro.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.model.CheckIn
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionStatus
import kotlinx.serialization.json.Json

@Entity(tableName = "members_cache")
data class MemberEntity(
    @PrimaryKey val id: String,
    val memberCode: String,
    val fullName: String,
    val mobile: String,
    val nationalCode: String?,
    val emergencyContactName: String?,
    val emergencyContactPhone: String?,
    val photoPath: String?,
    val notes: String,
    val walletBalanceToman: Long,
    val creditDebtLimitToman: Long,
    val isActive: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "membership_plans_cache")
data class MembershipPlanEntity(
    @PrimaryKey val id: String,
    val title: String,
    val planType: String,
    val durationDays: Int,
    val includedSessions: Int?,
    val maxFreezeDays: Int,
    val priceToman: Long,
    val isActive: Boolean,
    val sortOrder: Int,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "subscriptions_cache")
data class SubscriptionEntity(
    @PrimaryKey val id: String,
    val memberId: String,
    val planId: String,
    val planTitleSnapshot: String,
    val planType: String,
    val invoiceId: String?,
    val status: String,
    val startsAtMs: Long,
    val originalEndsAtMs: Long,
    val effectiveEndsAtMs: Long,
    val totalSessions: Int?,
    val remainingSessions: Int?,
    val maxFreezeDays: Int,
    val usedFreezeDays: Int,
    val createdByStaffId: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "lockers_cache")
data class LockerEntity(
    @PrimaryKey val id: String,
    val lockerNumber: String,
    val zone: String,
    val status: String,
    val currentCheckInId: String?,
    val updatedAtMs: Long,
)

@Entity(tableName = "active_check_ins_cache")
data class ActiveCheckInEntity(
    @PrimaryKey val id: String,
    val memberId: String,
    val subscriptionId: String,
    val lockerId: String?,
    val shiftId: String,
    val staffId: String,
    val idempotencyKey: String,
    val sessionDeducted: Boolean,
    val status: String,
    val checkedInAtMs: Long,
    val checkedOutAtMs: Long?,
    val notes: String,
    val memberName: String,
    val memberCode: String,
    val lockerNumber: String?,
    val remainingSessions: Int?,
    val effectiveEndsAtMs: Long,
)

@Entity(tableName = "current_shift_cache")
data class CurrentShiftEntity(
    @PrimaryKey val id: String,
    val title: String,
    val openedByStaffId: String,
    val closedByStaffId: String?,
    val status: String,
    val openedAtMs: Long,
    val closedAtMs: Long?,
    val openingCashToman: Long,
    val expectedCashToman: Long,
    val actualCountedCashToman: Long?,
    val discrepancyToman: Long,
    val notes: String,
    val liveExpectedCashToman: Long,
    val paymentBreakdownJson: String,
)

@Entity(tableName = "pending_mutations")
data class PendingMutationEntity(
    @PrimaryKey val idempotencyKey: String,
    val endpoint: String,
    val method: String,
    val payloadJson: String,
    val createdAtMs: Long,
    val retryCount: Int = 0,
    val lastError: String? = null,
)

fun Member.toEntity(): MemberEntity = MemberEntity(
    id = id,
    memberCode = memberCode,
    fullName = fullName,
    mobile = mobile,
    nationalCode = nationalCode,
    emergencyContactName = emergencyContactName,
    emergencyContactPhone = emergencyContactPhone,
    photoPath = photoPath,
    notes = notes,
    walletBalanceToman = walletBalanceToman,
    creditDebtLimitToman = creditDebtLimitToman,
    isActive = isActive,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun MemberEntity.toDomain(): Member = Member(
    id = id,
    memberCode = memberCode,
    fullName = fullName,
    mobile = mobile,
    nationalCode = nationalCode,
    emergencyContactName = emergencyContactName,
    emergencyContactPhone = emergencyContactPhone,
    photoPath = photoPath,
    notes = notes,
    walletBalanceToman = walletBalanceToman,
    creditDebtLimitToman = creditDebtLimitToman,
    isActive = isActive,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun MembershipPlan.toEntity(): MembershipPlanEntity = MembershipPlanEntity(
    id = id,
    title = title,
    planType = planType.name,
    durationDays = durationDays,
    includedSessions = includedSessions,
    maxFreezeDays = maxFreezeDays,
    priceToman = priceToman,
    isActive = isActive,
    sortOrder = sortOrder,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun MembershipPlanEntity.toDomain(): MembershipPlan = MembershipPlan(
    id = id,
    title = title,
    planType = PlanType.valueOf(planType),
    durationDays = durationDays,
    includedSessions = includedSessions,
    maxFreezeDays = maxFreezeDays,
    priceToman = priceToman,
    isActive = isActive,
    sortOrder = sortOrder,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun Subscription.toEntity(): SubscriptionEntity = SubscriptionEntity(
    id = id,
    memberId = memberId,
    planId = planId,
    planTitleSnapshot = planTitleSnapshot,
    planType = planType.name,
    invoiceId = invoiceId,
    status = status.name,
    startsAtMs = startsAtMs,
    originalEndsAtMs = originalEndsAtMs,
    effectiveEndsAtMs = effectiveEndsAtMs,
    totalSessions = totalSessions,
    remainingSessions = remainingSessions,
    maxFreezeDays = maxFreezeDays,
    usedFreezeDays = usedFreezeDays,
    createdByStaffId = createdByStaffId,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun SubscriptionEntity.toDomain(): Subscription = Subscription(
    id = id,
    memberId = memberId,
    planId = planId,
    planTitleSnapshot = planTitleSnapshot,
    planType = PlanType.valueOf(planType),
    invoiceId = invoiceId,
    status = SubscriptionStatus.valueOf(status),
    startsAtMs = startsAtMs,
    originalEndsAtMs = originalEndsAtMs,
    effectiveEndsAtMs = effectiveEndsAtMs,
    totalSessions = totalSessions,
    remainingSessions = remainingSessions,
    maxFreezeDays = maxFreezeDays,
    usedFreezeDays = usedFreezeDays,
    createdByStaffId = createdByStaffId,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun Locker.toEntity(): LockerEntity = LockerEntity(
    id = id,
    lockerNumber = lockerNumber,
    zone = zone,
    status = status.name,
    currentCheckInId = currentCheckInId,
    updatedAtMs = updatedAtMs,
)

fun LockerEntity.toDomain(): Locker = Locker(
    id = id,
    lockerNumber = lockerNumber,
    zone = zone,
    status = LockerStatus.valueOf(status),
    currentCheckInId = currentCheckInId,
    updatedAtMs = updatedAtMs,
)

fun ActiveCheckInDto.toEntity(): ActiveCheckInEntity = ActiveCheckInEntity(
    id = checkIn.id,
    memberId = checkIn.memberId,
    subscriptionId = checkIn.subscriptionId,
    lockerId = checkIn.lockerId,
    shiftId = checkIn.shiftId,
    staffId = checkIn.staffId,
    idempotencyKey = checkIn.idempotencyKey,
    sessionDeducted = checkIn.sessionDeducted,
    status = checkIn.status.name,
    checkedInAtMs = checkIn.checkedInAtMs,
    checkedOutAtMs = checkIn.checkedOutAtMs,
    notes = checkIn.notes,
    memberName = memberName,
    memberCode = memberCode,
    lockerNumber = lockerNumber,
    remainingSessions = remainingSessions,
    effectiveEndsAtMs = effectiveEndsAtMs,
)

fun ActiveCheckInEntity.toDomain(): ActiveCheckInDto = ActiveCheckInDto(
    checkIn = CheckIn(
        id = id,
        memberId = memberId,
        subscriptionId = subscriptionId,
        lockerId = lockerId,
        shiftId = shiftId,
        staffId = staffId,
        idempotencyKey = idempotencyKey,
        sessionDeducted = sessionDeducted,
        status = CheckInStatus.valueOf(status),
        checkedInAtMs = checkedInAtMs,
        checkedOutAtMs = checkedOutAtMs,
        notes = notes,
    ),
    memberName = memberName,
    memberCode = memberCode,
    lockerNumber = lockerNumber,
    remainingSessions = remainingSessions,
    effectiveEndsAtMs = effectiveEndsAtMs,
)

fun ShiftDetailDto.toEntity(json: Json): CurrentShiftEntity = CurrentShiftEntity(
    id = shift.id,
    title = shift.title,
    openedByStaffId = shift.openedByStaffId,
    closedByStaffId = shift.closedByStaffId,
    status = shift.status.name,
    openedAtMs = shift.openedAtMs,
    closedAtMs = shift.closedAtMs,
    openingCashToman = shift.openingCashToman,
    expectedCashToman = shift.expectedCashToman,
    actualCountedCashToman = shift.actualCountedCashToman,
    discrepancyToman = shift.discrepancyToman,
    notes = shift.notes,
    liveExpectedCashToman = liveExpectedCashToman,
    paymentBreakdownJson = json.encodeToString(paymentBreakdownToman),
)

fun CurrentShiftEntity.toDomain(json: Json): ShiftDetailDto {
    val breakdown: Map<PaymentChannel, Long> = runCatching {
        json.decodeFromString<Map<PaymentChannel, Long>>(paymentBreakdownJson)
    }.getOrDefault(emptyMap())

    return ShiftDetailDto(
        shift = Shift(
            id = id,
            title = title,
            openedByStaffId = openedByStaffId,
            closedByStaffId = closedByStaffId,
            status = ShiftStatus.valueOf(status),
            openedAtMs = openedAtMs,
            closedAtMs = closedAtMs,
            openingCashToman = openingCashToman,
            expectedCashToman = expectedCashToman,
            actualCountedCashToman = actualCountedCashToman,
            discrepancyToman = discrepancyToman,
            notes = notes,
        ),
        liveExpectedCashToman = liveExpectedCashToman,
        paymentBreakdownToman = breakdown,
    )
}
