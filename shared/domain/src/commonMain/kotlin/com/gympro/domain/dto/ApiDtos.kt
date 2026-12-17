package com.gympro.domain.dto

import com.gympro.domain.model.CheckIn
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Shift
import com.gympro.domain.model.SmsLog
import com.gympro.domain.model.SmsProviderType
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionFreeze
import com.gympro.domain.model.WalletLedgerEntry
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
data class ApiErrorDetail(
    val code: String,
    val messageFa: String,
    val details: Map<String, String> = emptyMap(),
)

@Serializable
data class ApiErrorResponse(
    val error: ApiErrorDetail,
)

@Serializable
data class PagedResponse<T>(
    val items: List<T>,
    val page: Int,
    val pageSize: Int,
    val totalCount: Long,
)

@Serializable
data class ItemsResponse<T>(
    val items: List<T>,
)

@Serializable
data class StaffSummaryDto(
    val id: String,
    val fullName: String,
    val username: String,
    val mobile: String,
    val role: StaffRole,
    val allowPinSwitch: Boolean,
    val isActive: Boolean,
    val mustChangePassword: Boolean = false,
)

@Serializable
data class CreateStaffRequest(
    val fullName: String,
    val username: String,
    val mobile: String,
    val role: StaffRole,
    val password: String,
    val pin: String? = null,
    val allowPinSwitch: Boolean = true,
)

@Serializable
data class UpdateStaffRequest(
    val role: StaffRole? = null,
    val isActive: Boolean? = null,
    val pin: String? = null,
    val password: String? = null,
    val allowPinSwitch: Boolean? = null,
)

@Serializable
data class LoginRequest(
    val identifier: String,
    val password: String,
    val deviceId: String,
    val deviceName: String,
)

@Serializable
data class RefreshTokenRequest(
    val refreshToken: String,
    val deviceId: String,
)

@Serializable
data class PinSwitchRequest(
    val targetStaffId: String,
    val pin: String,
    val deviceId: String,
)

@Serializable
data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val staff: StaffSummaryDto,
)

@Serializable
data class RefreshResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
)

@Serializable
data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
)

@Serializable
data class SystemInfoDto(
    val version: String,
    val buildTimestamp: String,
    val demoMode: Boolean,
)

@Serializable
data class OpenShiftRequest(
    val title: String,
    val openingCashToman: Long,
)

@Serializable
data class ShiftDetailDto(
    val shift: Shift,
    val liveExpectedCashToman: Long,
    val paymentBreakdownToman: Map<PaymentChannel, Long> = emptyMap(),
)

@Serializable
data class CreateMemberRequest(
    val fullName: String,
    val mobile: String,
    val nationalCode: String? = null,
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val notes: String = "",
    val creditDebtLimitToman: Long = 0L,
)

@Serializable
data class UpdateMemberRequest(
    val fullName: String? = null,
    val mobile: String? = null,
    val nationalCode: String? = null,
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val notes: String? = null,
    val creditDebtLimitToman: Long? = null,
    val isActive: Boolean? = null,
)

@Serializable
data class MemberSummaryDto(
    val member: Member,
    val activeSubscription: Subscription? = null,
)

@Serializable
data class MemberDetailDto(
    val member: Member,
    val subscriptions: List<Subscription>,
    val recentCheckIns: List<CheckIn>,
)

@Serializable
data class CreatePlanRequest(
    val title: String,
    val planType: PlanType,
    val durationDays: Int,
    val includedSessions: Int? = null,
    val maxFreezeDays: Int = 0,
    val priceToman: Long,
    val sortOrder: Int = 0,
)

@Serializable
data class UpdatePlanRequest(
    val title: String? = null,
    val durationDays: Int? = null,
    val includedSessions: Int? = null,
    val maxFreezeDays: Int? = null,
    val priceToman: Long? = null,
    val isActive: Boolean? = null,
    val sortOrder: Int? = null,
)

@Serializable
data class PaymentSplitDto(
    val channel: PaymentChannel,
    val amountToman: Long,
)

@Serializable
data class CreateSubscriptionRequest(
    val memberId: String,
    val planId: String,
    val startsAtMs: Long? = null,
    val discountToman: Long = 0L,
    val payments: List<PaymentSplitDto>,
)

@Serializable
data class CreateSubscriptionResponse(
    val subscription: Subscription,
    val invoice: Invoice,
)

@Serializable
data class FreezeSubscriptionRequest(
    val days: Int,
    val reason: String = "",
)

@Serializable
data class SubscriptionWithFreezeDto(
    val subscription: Subscription,
    val activeFreeze: SubscriptionFreeze? = null,
)

@Serializable
data class CreateCheckInRequest(
    val memberId: String,
    val subscriptionId: String? = null,
    val lockerId: String? = null,
    val notes: String = "",
)

@Serializable
data class VoidCheckInRequest(
    val reason: String,
)

@Serializable
data class CheckInResultDto(
    val checkIn: CheckIn,
    val subscription: Subscription,
    val locker: Locker? = null,
    val memberName: String,
    val hasPhoto: Boolean = false,
)

@Serializable
data class ActiveCheckInDto(
    val checkIn: CheckIn,
    val memberName: String,
    val memberCode: String,
    val lockerNumber: String? = null,
    val remainingSessions: Int? = null,
    val effectiveEndsAtMs: Long,
    val hasPhoto: Boolean = false,
)

@Serializable
data class CreateLockerRequest(
    val lockerNumber: String,
    val zone: String = "GENERAL",
)

@Serializable
data class UpdateLockerRequest(
    val status: LockerStatus,
)

// --- Slice 2: Products, Inventory, Wallet & POS ---

@Serializable
data class CreateProductRequest(
    val sku: String,
    val name: String,
    val category: String,
    val salePriceToman: Long,
    val initialStockQty: Int = 0,
    val initialUnitCostToman: Long = 0L,
    val minStockAlert: Int = 5,
)

@Serializable
data class UpdateProductRequest(
    val name: String? = null,
    val category: String? = null,
    val salePriceToman: Long? = null,
    val minStockAlert: Int? = null,
    val isActive: Boolean? = null,
)

@Serializable
data class StockInRequest(
    val qtyAdded: Int,
    val unitPurchaseCostToman: Long,
    val note: String = "",
)

@Serializable
data class AdjustInventoryRequest(
    val qtyDelta: Int,
    val movementType: InventoryMovementType,
    val note: String,
)

@Serializable
data class WalletTopUpRequest(
    val amountToman: Long,
    val bonusToman: Long = 0L,
    val paymentChannel: PaymentChannel = PaymentChannel.CASH,
    val note: String = "",
)

@Serializable
data class WalletTopUpResponse(
    val invoice: Invoice,
    val newBalanceToman: Long,
    val walletEntries: List<WalletLedgerEntry> = emptyList(),
)

@Serializable
data class PosCheckoutItemRequest(
    val productId: String,
    val qty: Int,
)

@Serializable
data class PosCheckoutRequest(
    val memberId: String? = null,
    val items: List<PosCheckoutItemRequest>,
    val discountToman: Long = 0L,
    val payments: List<PaymentSplitDto>,
)

@Serializable
data class VoidInvoiceRequest(
    val reason: String,
)

// --- Slice 3: Expenses, Shift Close, Live Dashboard, Audit & Backup ---

@Serializable
data class CreateExpenseRequest(
    val title: String,
    val category: ExpenseCategory,
    val amountToman: Long,
    val paidFrom: ExpensePaidFrom,
)

@Serializable
data class CloseShiftRequest(
    val actualCountedCashToman: Long,
    val actualCardToman: Long? = null,
    val notes: String = "",
)

// --- v1.2.0 Financial Upgrades: Debt Settlement & Financial Reports ---

object DebtSettlementChannelSerializer : KSerializer<PaymentChannel> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("DebtSettlementChannel", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: PaymentChannel) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): PaymentChannel {
        return when (val raw = decoder.decodeString().trim().uppercase()) {
            "CASH" -> PaymentChannel.CASH
            "POS_CARD" -> PaymentChannel.POS_CARD
            "BANK_TRANSFER" -> PaymentChannel.BANK_TRANSFER
            "WALLET", "WALLET_DEDUCT" -> PaymentChannel.WALLET_DEDUCT
            "CREDIT_DEBT" -> PaymentChannel.CREDIT_DEBT
            else -> throw SerializationException("Unsupported debt settlement channel: $raw")
        }
    }
}

@Serializable
data class DebtSettlementRequest(
    val amountToman: Long,
    @Serializable(with = DebtSettlementChannelSerializer::class)
    val channel: PaymentChannel = PaymentChannel.CASH,
    val note: String = "",
)

@Serializable
data class DebtSettlementResponse(
    val member: Member,
    val debtEntry: DebtLedgerEntry,
)

@Serializable
data class FinancialSummaryReportDto(
    val fromMs: Long,
    val toMs: Long,
    val fromShamsi: String,
    val toShamsi: String,
    val totalGrossRevenueToman: Long,
    val subscriptionRevenueToman: Long,
    val posRevenueToman: Long,
    val posCogsToman: Long,
    val posGrossProfitToman: Long,
    val walletTopUpToman: Long,
    val debtChargedToman: Long,
    val debtSettledToman: Long,
    val settledCreditRefundedToWalletToman: Long = 0L,
    val totalExpensesToman: Long,
    val netOperatingProfitToman: Long,
    val paidInvoiceCount: Int,
    val voidedInvoiceCount: Int,
    val revenueByChannel: Map<PaymentChannel, Long> = emptyMap(),
    val expensesByCategory: Map<ExpenseCategory, Long> = emptyMap(),
    val generatedAtMs: Long,
    val totalOutstandingDebtToman: Long = 0L,
)

@Serializable
data class ShiftSummaryDto(
    val shift: Shift,
    val liveExpectedCashToman: Long,
    val expenseCount: Int,
    val totalExpensesToman: Long,
)

@Serializable
data class LiveMetricsSnapshotDto(
    val activeCheckInsCount: Int,
    val occupiedLockersCount: Int,
    val totalLockersCount: Int,
    val openShiftId: String?,
    val liveShiftCashToman: Long,
    val liveShiftRevenueToman: Long,
    val lowStockCount: Int,
    val expiringSubsCount: Int,
)

@Serializable
data class LiveEventDto(
    val eventId: String,
    val type: String,
    val timestampMs: Long,
    val payloadJson: String,
)

@Serializable
data class ExpiringSubscriptionDto(
    val subscriptionId: String,
    val memberId: String,
    val memberName: String,
    val memberMobile: String,
    val planTitle: String,
    val effectiveEndsAtMs: Long,
    val remainingSessions: Int? = null,
    val daysRemaining: Int,
)

@Serializable
data class LowStockProductDto(
    val productId: String,
    val sku: String,
    val name: String,
    val category: String,
    val stockQty: Int,
    val minStockAlert: Int,
)

@Serializable
data class DailyTrendPointDto(
    val dateEpochMs: Long,
    val revenueToman: Long,
    val checkInsCount: Int,
)

@Serializable
enum class ChurnRiskReason {
    INACTIVE_10_DAYS,
    EXPIRING_NO_RENEWAL,
}

@Serializable
data class AtRiskMemberDto(
    val memberId: String,
    val memberName: String,
    val memberMobile: String,
    val reason: ChurnRiskReason,
    val daysSinceLastCheckIn: Int? = null,
    val daysUntilExpiry: Int? = null,
    val lastReminderSentAtMs: Long? = null,
)

@Serializable
data class OwnerDashboardDto(
    val snapshot: LiveMetricsSnapshotDto,
    val activeShift: ShiftDetailDto? = null,
    val todayRevenueToman: Long,
    val todaySubscriptionRevenueToman: Long,
    val todayPosRevenueToman: Long,
    val todayPosGrossProfitToman: Long,
    val todayWalletTopUpToman: Long,
    val todayExpensesToman: Long,
    val revenueByChannel: Map<PaymentChannel, Long> = emptyMap(),
    val expiringSubscriptions: List<ExpiringSubscriptionDto> = emptyList(),
    val lowStockProducts: List<LowStockProductDto> = emptyList(),
    val recentShiftAlerts: List<String> = emptyList(),
    val weeklyTrend: List<DailyTrendPointDto> = emptyList(),
    val atRiskMembers: List<AtRiskMemberDto> = emptyList(),
    val generatedAtMs: Long,
)

@Serializable
data class SendReminderRequest(
    val memberId: String,
    val templateType: SmsTemplateType = SmsTemplateType.EXPIRY_REMINDER,
    val customMessage: String? = null,
)

@Serializable
data class SmsLogsPageDto(
    val items: List<SmsLog>,
    val page: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalCostToman: Long,
    val sentCount: Long,
    val activeProvider: SmsProviderType,
)

@Serializable
data class UploadMemberPhotoRequest(
    val base64Data: String,
    val contentType: String = "image/jpeg",
)

@Serializable
data class AuditVerifyResponse(
    val valid: Boolean,
    val totalRecords: Long,
    val brokenAtSequence: Long? = null,
    val message: String = "",
)

@Serializable
data class BackupResponse(
    val filename: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val encrypted: Boolean = false,
)

@Serializable
data class BackupVerifyResponse(
    val valid: Boolean,
    val filename: String = "",
    val encrypted: Boolean = false,
    val sizeBytes: Long = 0L,
    val integrityCheck: String = "",
    val auditChainValid: Boolean = false,
    val verifiedAtMs: Long = 0L,
    val messageFa: String,
)

@Serializable
data class SystemHealthDto(
    val version: String,
    val uptimeSeconds: Long,
    val dbStatus: String,
    val dbSizeBytes: Long,
    val dbDiskFreeBytes: Long,
    val backupDiskFreeBytes: Long,
    val lowDiskWarning: Boolean,
    val lastBackupAtMs: Long? = null,
    val lastBackupEncrypted: Boolean = false,
    val backupStatus: String,
    val activeWebSocketClients: Int,
)
