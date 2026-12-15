package com.gympro.app.ui.format

import com.gympro.data.remote.ApiException
import com.gympro.data.remote.SocketConnectionState
import com.gympro.domain.calendar.JalaliCalendar
import com.gympro.domain.dto.ChurnRiskReason
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.DebtLedgerEntryType
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.SmsProviderType
import com.gympro.domain.model.SmsSendStatus
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.model.WalletLedgerEntryType
import kotlin.math.abs

private const val MS_PER_DAY = 86_400_000L

private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')

private val JALALI_MONTH_NAMES = arrayOf(
    "فروردین",
    "اردیبهشت",
    "خرداد",
    "تیر",
    "مرداد",
    "شهریور",
    "مهر",
    "آبان",
    "آذر",
    "دی",
    "بهمن",
    "اسفند",
)

fun String.toPersianDigits(): String {
    if (isEmpty()) return this
    return buildString(length) {
        for (ch in this@toPersianDigits) {
            when (ch) {
                in '0'..'9' -> append(PERSIAN_DIGITS[ch - '0'])
                in '٠'..'٩' -> append(PERSIAN_DIGITS[ch - '٠'])
                else -> append(ch)
            }
        }
    }
}

fun Int.formatFa(): String = toLong().formatWithSeparators()

fun Long.formatFa(): String = formatWithSeparators()

fun Long.formatWithSeparators(): String {
    val negative = this < 0L
    val digits = abs(this).toString()
    val grouped = buildString {
        var count = 0
        for (i in digits.length - 1 downTo 0) {
            append(digits[i])
            count++
            if (count % 3 == 0 && i != 0) {
                append(',')
            }
        }
    }.reversed().toPersianDigits()
    return if (negative) "-$grouped" else grouped
}

fun Long.formatToman(): String = "${formatWithSeparators()} تومان"

fun Long.formatJalaliDate(): String =
    JalaliCalendar.toJalali(this).date.formatIsoLike().toPersianDigits()

fun Long.formatJalaliDateTime(): String =
    JalaliCalendar.toJalali(this).formatDateTime().toPersianDigits()

fun Long.formatJalaliShortDayLabel(): String {
    val date = JalaliCalendar.toJalali(this).date
    val monthName = JALALI_MONTH_NAMES.getOrNull(date.month - 1) ?: date.month.toString()
    return "${date.day.toString().toPersianDigits()} $monthName"
}

fun Subscription.isExpiringSoon(nowMs: Long): Boolean {
    if (status != SubscriptionStatus.ACTIVE) return false
    val daysWindowMs = 3L * MS_PER_DAY
    val nearEnd = (effectiveEndsAtMs - nowMs) <= daysWindowMs
    val lowSessions = remainingSessions?.let { it <= 2 } ?: false
    return nearEnd || lowSessions
}

fun subscriptionBadgeLabelFa(sub: Subscription, nowMs: Long): String =
    if (sub.isExpiringSoon(nowMs)) "رو به اتمام" else sub.status.labelFa()

fun StaffRole.labelFa(): String = when (this) {
    StaffRole.OWNER -> "مالک / مدیر کل"
    StaffRole.MANAGER -> "مدیر باشگاه"
    StaffRole.RECEPTIONIST -> "پذیرش"
}

fun PlanType.labelFa(): String = when (this) {
    PlanType.UNLIMITED_TIME -> "نامحدود زمانی"
    PlanType.SESSION_PACK -> "پکیج جلسه‌ای"
    PlanType.VIP_COACHING_ADDON -> "مربیگری VIP"
}

fun SubscriptionStatus.labelFa(): String = when (this) {
    SubscriptionStatus.ACTIVE -> "فعال"
    SubscriptionStatus.FROZEN -> "فریز"
    SubscriptionStatus.EXPIRED -> "منقضی"
    SubscriptionStatus.DEPLETED -> "اتمام جلسات"
    SubscriptionStatus.CANCELED -> "لغو شده"
}

fun LockerStatus.labelFa(): String = when (this) {
    LockerStatus.AVAILABLE -> "آزاد"
    LockerStatus.OCCUPIED -> "اشغال شده"
    LockerStatus.OUT_OF_SERVICE -> "خارج از سرویس"
}

fun PaymentChannel.labelFa(): String = when (this) {
    PaymentChannel.CASH -> "نقد"
    PaymentChannel.POS_CARD -> "کارتخوان"
    PaymentChannel.BANK_TRANSFER -> "کارت به کارت"
    PaymentChannel.WALLET_DEDUCT -> "کیف پول"
    PaymentChannel.CREDIT_DEBT -> "نسیه / اعتبار"
}

fun InvoiceStatus.labelFa(): String = when (this) {
    InvoiceStatus.PAID -> "پرداخت‌شده"
    InvoiceStatus.VOIDED -> "ابطال‌شده"
}

fun InvoiceType.labelFa(): String = when (this) {
    InvoiceType.SUBSCRIPTION -> "فروش اشتراک"
    InvoiceType.POS -> "فروش بوفه"
    InvoiceType.MIXED -> "ترکیبی"
    InvoiceType.WALLET_TOPUP -> "شارژ کیف پول"
}

fun InventoryMovementType.labelFa(): String = when (this) {
    InventoryMovementType.PURCHASE_IN -> "ورود خرید"
    InventoryMovementType.SALE_OUT -> "فروش"
    InventoryMovementType.VOID_RETURN -> "برگشت ابطال"
    InventoryMovementType.ADJUSTMENT -> "تعدیل انبار"
    InventoryMovementType.WASTE -> "ضایعات"
}

fun WalletLedgerEntryType.labelFa(): String = when (this) {
    WalletLedgerEntryType.TOPUP -> "شارژ"
    WalletLedgerEntryType.BONUS -> "اعتبار هدیه"
    WalletLedgerEntryType.PAYMENT -> "پرداخت خرید"
    WalletLedgerEntryType.CREDIT_DEBT -> "ثبت نسیه"
    WalletLedgerEntryType.REFUND -> "برگشت وجه"
}

fun productCategoryLabelFa(category: String): String = when (category.trim().uppercase()) {
    "DRINK" -> "نوشیدنی"
    "SUPPLEMENT" -> "مکمل"
    "SNACK" -> "میان‌وعده"
    "ACCESSORY" -> "لوازم ورزشی"
    "GENERAL" -> "عمومی"
    else -> category
}

fun ExpenseCategory.labelFa(): String = when (this) {
    ExpenseCategory.RENT_UTILITIES -> "اجاره و قبوض"
    ExpenseCategory.SUPPLIES_RESTOCK -> "خرید اقلام مصرفی"
    ExpenseCategory.EQUIPMENT_MAINTENANCE -> "تعمیر و نگهداری تجهیزات"
    ExpenseCategory.COACH_PAYOUT -> "تسویه مربی"
    ExpenseCategory.STAFF_SALARY -> "حقوق پرسنل"
    ExpenseCategory.OTHER -> "سایر هزینه‌ها"
}

fun ExpensePaidFrom.labelFa(): String = when (this) {
    ExpensePaidFrom.CASH_DRAWER -> "صندوق نقدی"
    ExpensePaidFrom.BANK_ACCOUNT -> "حساب بانکی"
}

fun AuditSeverity.labelFa(): String = when (this) {
    AuditSeverity.INFO -> "اطلاع"
    AuditSeverity.WARNING -> "هشدار"
    AuditSeverity.CRITICAL -> "بحرانی"
}

fun CashLedgerEntryType.labelFa(): String = when (this) {
    CashLedgerEntryType.OPENING_FLOAT -> "تنخواه اولیه"
    CashLedgerEntryType.SUBSCRIPTION_CASH_IN -> "فروش نقدی اشتراک"
    CashLedgerEntryType.POS_CASH_IN -> "فروش نقدی بوفه"
    CashLedgerEntryType.WALLET_TOPUP_CASH_IN -> "شارژ نقدی کیف پول"
    CashLedgerEntryType.DEBT_SETTLEMENT_CASH_IN -> "تسویه نقدی بدهی"
    CashLedgerEntryType.CASH_EXPENSE_OUT -> "پرداخت هزینه نقدی"
    CashLedgerEntryType.VOID_CASH_REFUND_OUT -> "استرداد نقدی ابطال"
}

fun DebtLedgerEntryType.labelFa(): String = when (this) {
    DebtLedgerEntryType.CHARGE_CREDIT -> "ثبت نسیه"
    DebtLedgerEntryType.SETTLE_PAYMENT -> "تسویه بدهی"
    DebtLedgerEntryType.VOID_REVERSAL -> "برگشت ابطال فاکتور"
}

fun ShiftStatus.labelFa(): String = when (this) {
    ShiftStatus.OPEN -> "باز"
    ShiftStatus.CLOSED -> "بسته شده"
}

fun SocketConnectionState.labelFa(): String = when (this) {
    SocketConnectionState.CONNECTED -> "آنلاین (زنده)"
    SocketConnectionState.CONNECTING -> "در حال اتصال..."
    SocketConnectionState.RECONNECTING -> "اتصال مجدد..."
    SocketConnectionState.DISCONNECTED -> "قطع"
}

fun ChurnRiskReason.labelFa(): String = when (this) {
    ChurnRiskReason.INACTIVE_10_DAYS -> "عدم حضور ۱۰+ روز"
    ChurnRiskReason.EXPIRING_NO_RENEWAL -> "انقضای نزدیک بدون تمدید"
}

fun SmsProviderType.labelFa(): String = when (this) {
    SmsProviderType.MOCK -> "آزمایشی (آفلاین / Mock)"
    SmsProviderType.KAVENEGAR -> "کاوه‌نگار"
    SmsProviderType.MELIPAYAMAK -> "ملی‌پیامک"
    SmsProviderType.FARAZSMS -> "فرازاس‌ام‌اس"
}

fun SmsTemplateType.labelFa(): String = when (this) {
    SmsTemplateType.WELCOME -> "خوشامدگویی"
    SmsTemplateType.PAYMENT_RECEIPT -> "رسید پرداخت"
    SmsTemplateType.EXPIRY_REMINDER -> "یادآوری تمدید / بازگشت"
    SmsTemplateType.DEBT_SETTLEMENT -> "رسید تسویه بدهی"
    SmsTemplateType.CUSTOM -> "پیام سفارشی"
}

fun SmsSendStatus.labelFa(): String = when (this) {
    SmsSendStatus.SENT -> "ارسال‌شده"
    SmsSendStatus.MOCK_SENT -> "ثبت‌شده (آفلاین)"
    SmsSendStatus.FAILED -> "ناموفق"
}

fun Throwable.toUserMessageFa(): String = when (this) {
    is ApiException -> messageFa
    else -> message?.takeIf { it.isNotBlank() } ?: "خطای غیرمنتظره رخ داد."
}
