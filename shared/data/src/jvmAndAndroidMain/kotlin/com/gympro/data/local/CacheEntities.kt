package com.gympro.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.model.CheckIn
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.Expense
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceItem
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.Payment
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Product
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionStatus
import kotlinx.serialization.json.Json

@Entity(tableName = "cache_scope")
data class CacheScopeEntity(@PrimaryKey val id: Int = 1, val storageScope: String)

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
    val hasPhoto: Boolean = false,
    val notes: String,
    val walletBalanceToman: Long,
    val debtBalanceToman: Long,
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
    val hasPhoto: Boolean = false,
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
    val expectedCardToman: Long,
    val actualCardToman: Long?,
    val cardDiscrepancyToman: Long,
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

@Entity(tableName = "products_cache")
data class ProductEntity(
    @PrimaryKey val id: String,
    val sku: String,
    val name: String,
    val category: String,
    val salePriceToman: Long,
    val lastCostToman: Long?,
    val wacCostToman: Long?,
    val stockQty: Int,
    val minStockAlert: Int,
    val isActive: Boolean,
    val updatedAtMs: Long,
)

@Entity(tableName = "invoices_cache")
data class InvoiceSummaryEntity(
    @PrimaryKey val id: String,
    val invoiceNumber: String,
    val invoiceType: String,
    val memberId: String?,
    val shiftId: String,
    val staffId: String,
    val subtotalToman: Long,
    val discountToman: Long,
    val totalPayableToman: Long,
    val totalCogsToman: Long,
    val status: String,
    val voidReason: String?,
    val voidedByStaffId: String?,
    val voidedAtMs: Long?,
    val createdAtMs: Long,
    val itemsJson: String,
    val paymentsJson: String,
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
    hasPhoto = hasPhoto,
    notes = notes,
    walletBalanceToman = walletBalanceToman,
    debtBalanceToman = debtBalanceToman,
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
    hasPhoto = hasPhoto,
    notes = notes,
    walletBalanceToman = walletBalanceToman,
    debtBalanceToman = debtBalanceToman,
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
    hasPhoto = hasPhoto,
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
    hasPhoto = hasPhoto,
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
    expectedCardToman = shift.expectedCardToman,
    actualCardToman = shift.actualCardToman,
    cardDiscrepancyToman = shift.cardDiscrepancyToman,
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
            expectedCardToman = expectedCardToman,
            actualCardToman = actualCardToman,
            cardDiscrepancyToman = cardDiscrepancyToman,
            notes = notes,
        ),
        liveExpectedCashToman = liveExpectedCashToman,
        paymentBreakdownToman = breakdown,
    )
}

fun Product.toEntity(): ProductEntity = ProductEntity(
    id = id,
    sku = sku,
    name = name,
    category = category,
    salePriceToman = salePriceToman,
    lastCostToman = lastCostToman,
    wacCostToman = wacCostToman,
    stockQty = stockQty,
    minStockAlert = minStockAlert,
    isActive = isActive,
    updatedAtMs = updatedAtMs,
)

fun ProductEntity.toDomain(): Product = Product(
    id = id,
    sku = sku,
    name = name,
    category = category,
    salePriceToman = salePriceToman,
    lastCostToman = lastCostToman,
    wacCostToman = wacCostToman,
    stockQty = stockQty,
    minStockAlert = minStockAlert,
    isActive = isActive,
    updatedAtMs = updatedAtMs,
)

fun Invoice.toEntity(json: Json): InvoiceSummaryEntity = InvoiceSummaryEntity(
    id = id,
    invoiceNumber = invoiceNumber,
    invoiceType = invoiceType.name,
    memberId = memberId,
    shiftId = shiftId,
    staffId = staffId,
    subtotalToman = subtotalToman,
    discountToman = discountToman,
    totalPayableToman = totalPayableToman,
    totalCogsToman = totalCogsToman,
    status = status.name,
    voidReason = voidReason,
    voidedByStaffId = voidedByStaffId,
    voidedAtMs = voidedAtMs,
    createdAtMs = createdAtMs,
    itemsJson = json.encodeToString(items),
    paymentsJson = json.encodeToString(payments),
)

fun InvoiceSummaryEntity.toDomain(json: Json): Invoice {
    val parsedItems = runCatching { json.decodeFromString<List<InvoiceItem>>(itemsJson) }.getOrDefault(emptyList())
    val parsedPayments = runCatching { json.decodeFromString<List<Payment>>(paymentsJson) }.getOrDefault(emptyList())
    return Invoice(
        id = id,
        invoiceNumber = invoiceNumber,
        invoiceType = InvoiceType.valueOf(invoiceType),
        memberId = memberId,
        shiftId = shiftId,
        staffId = staffId,
        subtotalToman = subtotalToman,
        discountToman = discountToman,
        totalPayableToman = totalPayableToman,
        totalCogsToman = totalCogsToman,
        status = InvoiceStatus.valueOf(status),
        voidReason = voidReason,
        voidedByStaffId = voidedByStaffId,
        voidedAtMs = voidedAtMs,
        createdAtMs = createdAtMs,
        items = parsedItems,
        payments = parsedPayments,
    )
}

@Entity(tableName = "expenses_cache")
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val shiftId: String,
    val title: String,
    val category: String,
    val amountToman: Long,
    val paidFrom: String,
    val staffId: String,
    val createdAtMs: Long,
)

@Entity(tableName = "shifts_history_cache")
data class ShiftHistoryEntity(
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
    val expectedCardToman: Long,
    val actualCardToman: Long?,
    val cardDiscrepancyToman: Long,
    val notes: String,
    val liveExpectedCashToman: Long,
    val expenseCount: Int,
    val totalExpensesToman: Long,
)

@Entity(tableName = "dashboard_snapshot_cache")
data class DashboardSnapshotEntity(
    @PrimaryKey val id: String = "latest",
    val payloadJson: String,
    val updatedAtMs: Long,
)

fun Expense.toEntity(): ExpenseEntity = ExpenseEntity(
    id = id,
    shiftId = shiftId,
    title = title,
    category = category.name,
    amountToman = amountToman,
    paidFrom = paidFrom.name,
    staffId = staffId,
    createdAtMs = createdAtMs,
)

fun ExpenseEntity.toDomain(): Expense = Expense(
    id = id,
    shiftId = shiftId,
    title = title,
    category = ExpenseCategory.valueOf(category),
    amountToman = amountToman,
    paidFrom = ExpensePaidFrom.valueOf(paidFrom),
    staffId = staffId,
    createdAtMs = createdAtMs,
)

fun ShiftSummaryDto.toEntity(): ShiftHistoryEntity = ShiftHistoryEntity(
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
    expectedCardToman = shift.expectedCardToman,
    actualCardToman = shift.actualCardToman,
    cardDiscrepancyToman = shift.cardDiscrepancyToman,
    notes = shift.notes,
    liveExpectedCashToman = liveExpectedCashToman,
    expenseCount = expenseCount,
    totalExpensesToman = totalExpensesToman,
)

fun ShiftHistoryEntity.toDomain(): ShiftSummaryDto = ShiftSummaryDto(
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
        expectedCardToman = expectedCardToman,
        actualCardToman = actualCardToman,
        cardDiscrepancyToman = cardDiscrepancyToman,
        notes = notes,
    ),
    liveExpectedCashToman = liveExpectedCashToman,
    expenseCount = expenseCount,
    totalExpensesToman = totalExpensesToman,
)

fun OwnerDashboardDto.toEntity(json: Json): DashboardSnapshotEntity = DashboardSnapshotEntity(
    id = "latest",
    payloadJson = json.encodeToString(this),
    updatedAtMs = generatedAtMs,
)

fun DashboardSnapshotEntity.toDomain(json: Json): OwnerDashboardDto? =
    runCatching { json.decodeFromString<OwnerDashboardDto>(payloadJson) }.getOrNull()
