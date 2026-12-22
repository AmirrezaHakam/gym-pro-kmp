package com.gympro.server.db

import org.jetbrains.exposed.v1.core.Table

object StaffUsersTable : Table("staff_users") {
    val id = text("id")
    val fullName = text("full_name")
    val username = text("username")
    val mobile = text("mobile")
    val role = text("role")
    val passwordHash = text("password_hash")
    val pinHash = text("pin_hash").nullable()
    val allowPinSwitch = integer("allow_pin_switch")
    val isActive = integer("is_active")
    val mustChangePassword = integer("must_change_password")
    val createdAtMs = long("created_at_ms")
    val updatedAtMs = long("updated_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object StaffRefreshTokensTable : Table("staff_refresh_tokens") {
    val id = text("id")
    val staffId = text("staff_id")
    val tokenHash = text("token_hash")
    val deviceId = text("device_id")
    val deviceName = text("device_name")
    val expiresAtMs = long("expires_at_ms")
    val revokedAtMs = long("revoked_at_ms").nullable()
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object MembersTable : Table("members") {
    val id = text("id")
    val memberCode = text("member_code")
    val fullName = text("full_name")
    val mobile = text("mobile")
    val nationalCode = text("national_code").nullable()
    val emergencyContactName = text("emergency_contact_name").nullable()
    val emergencyContactPhone = text("emergency_contact_phone").nullable()
    val photoPath = text("photo_path").nullable()
    val photoFilename = text("photo_filename").nullable()
    val notes = text("notes")
    val walletBalanceToman = long("wallet_balance_toman")
    val debtBalanceToman = long("debt_balance_toman")
    val creditDebtLimitToman = long("credit_debt_limit_toman")
    val isActive = integer("is_active")
    val createdAtMs = long("created_at_ms")
    val updatedAtMs = long("updated_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object MembershipPlansTable : Table("membership_plans") {
    val id = text("id")
    val title = text("title")
    val planType = text("plan_type")
    val durationDays = integer("duration_days")
    val includedSessions = integer("included_sessions").nullable()
    val maxFreezeDays = integer("max_freeze_days")
    val priceToman = long("price_toman")
    val isActive = integer("is_active")
    val sortOrder = integer("sort_order")
    val createdAtMs = long("created_at_ms")
    val updatedAtMs = long("updated_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object ShiftsTable : Table("shifts") {
    val id = text("id")
    val title = text("title")
    val openedByStaffId = text("opened_by_staff_id")
    val closedByStaffId = text("closed_by_staff_id").nullable()
    val status = text("status")
    val openedAtMs = long("opened_at_ms")
    val closedAtMs = long("closed_at_ms").nullable()
    val openingCashToman = long("opening_cash_toman")
    val expectedCashToman = long("expected_cash_toman")
    val actualCountedCashToman = long("actual_counted_cash_toman").nullable()
    val discrepancyToman = long("discrepancy_toman")
    val expectedCardToman = long("expected_card_toman")
    val actualCardToman = long("actual_card_toman").nullable()
    val cardDiscrepancyToman = long("card_discrepancy_toman")
    val notes = text("notes")
    override val primaryKey = PrimaryKey(id)
}

object InvoicesTable : Table("invoices") {
    val id = text("id")
    val invoiceNumber = text("invoice_number")
    val invoiceType = text("invoice_type")
    val memberId = text("member_id").nullable()
    val shiftId = text("shift_id")
    val staffId = text("staff_id")
    val subtotalToman = long("subtotal_toman")
    val discountToman = long("discount_toman")
    val totalPayableToman = long("total_payable_toman")
    val totalCogsToman = long("total_cogs_toman")
    val status = text("status")
    val voidReason = text("void_reason").nullable()
    val voidedByStaffId = text("voided_by_staff_id").nullable()
    val voidedAtMs = long("voided_at_ms").nullable()
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object InvoiceItemsTable : Table("invoice_items") {
    val id = text("id")
    val invoiceId = text("invoice_id")
    val itemType = text("item_type")
    val referenceId = text("reference_id")
    val description = text("description")
    val qty = integer("qty")
    val unitPriceToman = long("unit_price_toman")
    val unitCostWacToman = long("unit_cost_wac_toman")
    val lineTotalToman = long("line_total_toman")
    override val primaryKey = PrimaryKey(id)
}

object PaymentsTable : Table("payments") {
    val id = text("id")
    val invoiceId = text("invoice_id")
    val channel = text("channel")
    val amountToman = long("amount_toman")
    val isReversal = integer("is_reversal")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object SubscriptionsTable : Table("subscriptions") {
    val id = text("id")
    val memberId = text("member_id")
    val planId = text("plan_id")
    val planTitleSnapshot = text("plan_title_snapshot")
    val planType = text("plan_type")
    val invoiceId = text("invoice_id").nullable()
    val status = text("status")
    val startsAtMs = long("starts_at_ms")
    val originalEndsAtMs = long("original_ends_at_ms")
    val effectiveEndsAtMs = long("effective_ends_at_ms")
    val totalSessions = integer("total_sessions").nullable()
    val remainingSessions = integer("remaining_sessions").nullable()
    val maxFreezeDays = integer("max_freeze_days")
    val usedFreezeDays = integer("used_freeze_days")
    val createdByStaffId = text("created_by_staff_id")
    val createdAtMs = long("created_at_ms")
    val updatedAtMs = long("updated_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object SubscriptionFreezesTable : Table("subscription_freezes") {
    val id = text("id")
    val subscriptionId = text("subscription_id")
    val memberId = text("member_id")
    val freezeStartMs = long("freeze_start_ms")
    val scheduledEndMs = long("scheduled_end_ms")
    val actualResumedMs = long("actual_resumed_ms").nullable()
    val daysCredited = integer("days_credited")
    val reason = text("reason")
    val status = text("status")
    val createdByStaffId = text("created_by_staff_id")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object LockersTable : Table("lockers") {
    val id = text("id")
    val lockerNumber = text("locker_number")
    val zone = text("zone")
    val gender = text("gender")
    val status = text("status")
    val currentCheckInId = text("current_check_in_id").nullable()
    val currentMemberId = text("current_member_id").nullable()
    val assignedAt = text("assigned_at").nullable()
    val updatedAtMs = long("updated_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object CheckInsTable : Table("check_ins") {
    val id = text("id")
    val memberId = text("member_id")
    val subscriptionId = text("subscription_id")
    val lockerId = text("locker_id").nullable()
    val shiftId = text("shift_id")
    val staffId = text("staff_id")
    val idempotencyKey = text("idempotency_key")
    val sessionDeducted = integer("session_deducted")
    val status = text("status")
    val checkedInAtMs = long("checked_in_at_ms")
    val checkedOutAtMs = long("checked_out_at_ms").nullable()
    val notes = text("notes")
    val entryMethod = text("entry_method").nullable()
    val exitMethod = text("exit_method").nullable()
    val deviceId = text("device_id").nullable()
    override val primaryKey = PrimaryKey(id)
}

object WalletLedgerTable : Table("wallet_ledger") {
    val id = text("id")
    val memberId = text("member_id")
    val entryType = text("entry_type")
    val signedAmountToman = long("signed_amount_toman")
    val resultingBalanceToman = long("resulting_balance_toman")
    val referenceInvoiceId = text("reference_invoice_id").nullable()
    val note = text("note")
    val staffId = text("staff_id")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object CashLedgerTable : Table("cash_ledger") {
    val id = text("id")
    val shiftId = text("shift_id")
    val entryType = text("entry_type")
    val signedAmountToman = long("signed_amount_toman")
    val referenceType = text("reference_type")
    val referenceId = text("reference_id")
    val note = text("note")
    val staffId = text("staff_id")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object AuditLogsTable : Table("audit_logs") {
    val id = text("id")
    val sequenceNumber = long("sequence_number")
    val timestampMs = long("timestamp_ms")
    val staffId = text("staff_id")
    val staffName = text("staff_name")
    val actionType = text("action_type")
    val severity = text("severity")
    val entityType = text("entity_type")
    val entityId = text("entity_id")
    val description = text("description")
    val metadataJson = text("metadata_json")
    val previousHash = text("previous_hash")
    val currentHash = text("current_hash")
    override val primaryKey = PrimaryKey(id)
}

object IdempotencyKeysTable : Table("scoped_idempotency_keys") {
    val idempotencyKey = text("idempotency_key")
    val staffId = text("staff_id")
    val endpoint = text("endpoint")
    val requestHash = text("request_hash")
    val state = text("state")
    val responseStatus = integer("response_status").nullable()
    val responseBody = text("response_body").nullable()
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(staffId, endpoint, idempotencyKey)
}

object ProductsTable : Table("products") {
    val id = text("id")
    val sku = text("sku")
    val name = text("name")
    val category = text("category")
    val salePriceToman = long("sale_price_toman")
    val lastCostToman = long("last_cost_toman")
    val wacCostToman = long("wac_cost_toman")
    val stockQty = integer("stock_qty")
    val minStockAlert = integer("min_stock_alert")
    val isActive = integer("is_active")
    val updatedAtMs = long("updated_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object InventoryMovementsTable : Table("inventory_movements") {
    val id = text("id")
    val productId = text("product_id")
    val movementType = text("movement_type")
    val qtyDelta = integer("qty_delta")
    val unitCostToman = long("unit_cost_toman")
    val resultingStock = integer("resulting_stock")
    val resultingWac = long("resulting_wac")
    val referenceType = text("reference_type")
    val referenceId = text("reference_id")
    val note = text("note")
    val staffId = text("staff_id")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object ExpensesTable : Table("expenses") {
    val id = text("id")
    val shiftId = text("shift_id")
    val title = text("title")
    val category = text("category")
    val amountToman = long("amount_toman")
    val paidFrom = text("paid_from")
    val staffId = text("staff_id")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object DebtLedgerTable : Table("debt_ledger") {
    val id = text("id")
    val memberId = text("member_id")
    val entryType = text("entry_type")
    val signedAmountToman = long("signed_amount_toman")
    val resultingDebtToman = long("resulting_debt_toman")
    val paymentChannel = text("payment_channel").nullable()
    val referenceInvoiceId = text("reference_invoice_id").nullable()
    val shiftId = text("shift_id").nullable()
    val note = text("note")
    val staffId = text("staff_id")
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object SmsLogsTable : Table("sms_logs") {
    val id = text("id")
    val memberId = text("member_id").nullable()
    val recipientMobile = text("recipient_mobile")
    val templateType = text("template_type")
    val messageBody = text("message_body")
    val provider = text("provider")
    val status = text("status")
    val providerMessageId = text("provider_message_id").nullable()
    val costToman = long("cost_toman")
    val errorMessage = text("error_message").nullable()
    val sentByStaffId = text("sent_by_staff_id").nullable()
    val createdAtMs = long("created_at_ms")
    override val primaryKey = PrimaryKey(id)
}

object LockerAssignmentsTable : Table("locker_assignments") {
    val id = text("id")
    val lockerId = text("locker_id")
    val memberId = text("member_id")
    val attendanceId = text("attendance_id").nullable()
    val assignedAt = text("assigned_at")
    val releasedAt = text("released_at").nullable()
    val releaseReason = text("release_reason").nullable()
    override val primaryKey = PrimaryKey(id)
}

object BiometricCredentialsTable : Table("biometric_credentials") {
    val id = text("id")
    val memberId = text("member_id")
    val type = text("type")
    val provider = text("provider")
    val templateEncrypted = text("template_encrypted")
    val qualityScore = double("quality_score").nullable()
    val createdAt = text("created_at")
    val revokedAt = text("revoked_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

object BiometricConsentsTable : Table("biometric_consents") {
    val id = text("id")
    val memberId = text("member_id")
    val consentGiven = integer("consent_given")
    val signedAt = text("signed_at")
    val revokedAt = text("revoked_at").nullable()
    override val primaryKey = PrimaryKey(id)
}
