package com.gympro.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class StaffRole {
    OWNER,
    MANAGER,
    RECEPTIONIST,
}

@Serializable
data class StaffUser(
    val id: String,
    val fullName: String,
    val username: String,
    val mobile: String,
    val role: StaffRole,
    val allowPinSwitch: Boolean,
    val isActive: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Serializable
data class Member(
    val id: String,
    val memberCode: String,
    val fullName: String,
    val mobile: String,
    val nationalCode: String? = null,
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val photoPath: String? = null,
    val hasPhoto: Boolean = false,
    val notes: String = "",
    val walletBalanceToman: Long = 0L,
    val debtBalanceToman: Long = 0L,
    val creditDebtLimitToman: Long = 0L,
    val isActive: Boolean = true,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Serializable
enum class PlanType {
    UNLIMITED_TIME,
    SESSION_PACK,
    VIP_COACHING_ADDON,
}

@Serializable
data class MembershipPlan(
    val id: String,
    val title: String,
    val planType: PlanType,
    val durationDays: Int,
    val includedSessions: Int? = null,
    val maxFreezeDays: Int = 0,
    val priceToman: Long,
    val isActive: Boolean = true,
    val sortOrder: Int = 0,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Serializable
enum class SubscriptionStatus {
    ACTIVE,
    FROZEN,
    EXPIRED,
    DEPLETED,
    CANCELED,
}

@Serializable
data class Subscription(
    val id: String,
    val memberId: String,
    val planId: String,
    val planTitleSnapshot: String,
    val planType: PlanType,
    val invoiceId: String? = null,
    val status: SubscriptionStatus,
    val startsAtMs: Long,
    val originalEndsAtMs: Long,
    val effectiveEndsAtMs: Long,
    val totalSessions: Int? = null,
    val remainingSessions: Int? = null,
    val maxFreezeDays: Int = 0,
    val usedFreezeDays: Int = 0,
    val createdByStaffId: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Serializable
enum class FreezeStatus {
    ACTIVE,
    COMPLETED,
    CANCELED,
}

@Serializable
data class SubscriptionFreeze(
    val id: String,
    val subscriptionId: String,
    val memberId: String,
    val freezeStartMs: Long,
    val scheduledEndMs: Long,
    val actualResumedMs: Long? = null,
    val daysCredited: Int = 0,
    val reason: String = "",
    val status: FreezeStatus,
    val createdByStaffId: String,
    val createdAtMs: Long,
)

@Serializable
enum class LockerStatus {
    AVAILABLE,
    OCCUPIED,
    OUT_OF_SERVICE,
}

@Serializable
data class Locker(
    val id: String,
    val lockerNumber: String,
    val zone: String = "GENERAL",
    val status: LockerStatus,
    val currentCheckInId: String? = null,
    val updatedAtMs: Long,
)

@Serializable
enum class CheckInStatus {
    CHECKED_IN,
    CHECKED_OUT,
    VOIDED,
}

@Serializable
data class CheckIn(
    val id: String,
    val memberId: String,
    val subscriptionId: String,
    val lockerId: String? = null,
    val shiftId: String,
    val staffId: String,
    val idempotencyKey: String,
    val sessionDeducted: Boolean,
    val status: CheckInStatus,
    val checkedInAtMs: Long,
    val checkedOutAtMs: Long? = null,
    val notes: String = "",
)

@Serializable
data class Product(
    val id: String,
    val sku: String,
    val name: String,
    val category: String,
    val salePriceToman: Long,
    val lastCostToman: Long? = null,
    val wacCostToman: Long? = null,
    val stockQty: Int = 0,
    val minStockAlert: Int = 5,
    val isActive: Boolean = true,
    val updatedAtMs: Long,
)

@Serializable
enum class InventoryMovementType {
    PURCHASE_IN,
    SALE_OUT,
    VOID_RETURN,
    ADJUSTMENT,
    WASTE,
}

@Serializable
data class InventoryMovement(
    val id: String,
    val productId: String,
    val movementType: InventoryMovementType,
    val qtyDelta: Int,
    val unitCostToman: Long,
    val resultingStock: Int,
    val resultingWac: Long,
    val referenceType: String,
    val referenceId: String,
    val note: String = "",
    val staffId: String,
    val createdAtMs: Long,
)

@Serializable
enum class InvoiceType {
    SUBSCRIPTION,
    POS,
    MIXED,
    WALLET_TOPUP,
}

@Serializable
enum class InvoiceStatus {
    PAID,
    VOIDED,
}

@Serializable
enum class InvoiceItemType {
    PLAN,
    PRODUCT,
    WALLET_TOPUP,
}

@Serializable
enum class PaymentChannel {
    CASH,
    POS_CARD,
    BANK_TRANSFER,
    WALLET_DEDUCT,
    CREDIT_DEBT,
}

@Serializable
data class InvoiceItem(
    val id: String,
    val invoiceId: String,
    val itemType: InvoiceItemType,
    val referenceId: String,
    val description: String,
    val qty: Int,
    val unitPriceToman: Long,
    val unitCostWacToman: Long = 0L,
    val lineTotalToman: Long,
)

@Serializable
data class Payment(
    val id: String,
    val invoiceId: String,
    val channel: PaymentChannel,
    val amountToman: Long,
    val isReversal: Boolean = false,
    val createdAtMs: Long,
)

@Serializable
data class Invoice(
    val id: String,
    val invoiceNumber: String,
    val invoiceType: InvoiceType,
    val memberId: String? = null,
    val shiftId: String,
    val staffId: String,
    val subtotalToman: Long,
    val discountToman: Long = 0L,
    val totalPayableToman: Long,
    val totalCogsToman: Long = 0L,
    val status: InvoiceStatus,
    val voidReason: String? = null,
    val voidedByStaffId: String? = null,
    val voidedAtMs: Long? = null,
    val createdAtMs: Long,
    val items: List<InvoiceItem> = emptyList(),
    val payments: List<Payment> = emptyList(),
)

@Serializable
enum class ShiftStatus {
    OPEN,
    CLOSED,
}

@Serializable
data class Shift(
    val id: String,
    val title: String,
    val openedByStaffId: String,
    val closedByStaffId: String? = null,
    val status: ShiftStatus,
    val openedAtMs: Long,
    val closedAtMs: Long? = null,
    val openingCashToman: Long,
    val expectedCashToman: Long = 0L,
    val actualCountedCashToman: Long? = null,
    val discrepancyToman: Long = 0L,
    val expectedCardToman: Long = 0L,
    val actualCardToman: Long? = null,
    val cardDiscrepancyToman: Long = 0L,
    val notes: String = "",
)

@Serializable
enum class CashLedgerEntryType {
    OPENING_FLOAT,
    SUBSCRIPTION_CASH_IN,
    POS_CASH_IN,
    WALLET_TOPUP_CASH_IN,
    DEBT_SETTLEMENT_CASH_IN,
    CASH_EXPENSE_OUT,
    VOID_CASH_REFUND_OUT,
}

@Serializable
data class CashLedgerEntry(
    val id: String,
    val shiftId: String,
    val entryType: CashLedgerEntryType,
    val signedAmountToman: Long,
    val referenceType: String,
    val referenceId: String,
    val note: String = "",
    val staffId: String,
    val createdAtMs: Long,
)

@Serializable
enum class ExpenseCategory {
    RENT_UTILITIES,
    SUPPLIES_RESTOCK,
    EQUIPMENT_MAINTENANCE,
    COACH_PAYOUT,
    STAFF_SALARY,
    OTHER,
}

@Serializable
enum class ExpensePaidFrom {
    CASH_DRAWER,
    BANK_ACCOUNT,
}

@Serializable
data class Expense(
    val id: String,
    val shiftId: String,
    val title: String,
    val category: ExpenseCategory,
    val amountToman: Long,
    val paidFrom: ExpensePaidFrom,
    val staffId: String,
    val createdAtMs: Long,
)

@Serializable
enum class WalletLedgerEntryType {
    TOPUP,
    BONUS,
    PAYMENT,
    CREDIT_DEBT,
    REFUND,
}

@Serializable
data class WalletLedgerEntry(
    val id: String,
    val memberId: String,
    val entryType: WalletLedgerEntryType,
    val signedAmountToman: Long,
    val resultingBalanceToman: Long,
    val referenceInvoiceId: String? = null,
    val note: String = "",
    val staffId: String,
    val createdAtMs: Long,
)

@Serializable
enum class DebtLedgerEntryType {
    CHARGE_CREDIT,
    SETTLE_PAYMENT,
    VOID_REVERSAL,
}

@Serializable
data class DebtLedgerEntry(
    val id: String,
    val memberId: String,
    val entryType: DebtLedgerEntryType,
    val signedAmountToman: Long,
    val resultingDebtToman: Long,
    val paymentChannel: PaymentChannel? = null,
    val referenceInvoiceId: String? = null,
    val shiftId: String? = null,
    val note: String = "",
    val staffId: String,
    val createdAtMs: Long,
)

@Serializable
enum class AuditSeverity {
    INFO,
    WARNING,
    CRITICAL,
}

@Serializable
data class AuditLog(
    val id: String,
    val sequenceNumber: Long,
    val timestampMs: Long,
    val staffId: String,
    val staffName: String,
    val actionType: String,
    val severity: AuditSeverity,
    val entityType: String,
    val entityId: String,
    val description: String,
    val metadataJson: String,
    val previousHash: String,
    val currentHash: String,
)

@Serializable
enum class SmsTemplateType {
    WELCOME,
    PAYMENT_RECEIPT,
    EXPIRY_REMINDER,
    DEBT_SETTLEMENT,
    CUSTOM,
}

@Serializable
enum class SmsProviderType {
    MOCK,
    KAVENEGAR,
    MELIPAYAMAK,
    FARAZSMS,
}

@Serializable
enum class SmsSendStatus {
    SENT,
    MOCK_SENT,
    FAILED,
}

@Serializable
data class SmsLog(
    val id: String,
    val memberId: String? = null,
    val recipientMobile: String,
    val templateType: SmsTemplateType,
    val messageBody: String,
    val provider: SmsProviderType,
    val status: SmsSendStatus,
    val providerMessageId: String? = null,
    val costToman: Long = 0L,
    val errorMessage: String? = null,
    val sentByStaffId: String? = null,
    val createdAtMs: Long,
)
