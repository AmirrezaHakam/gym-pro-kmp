package com.gympro.server.service

import com.gympro.domain.calculator.FreezeQuotaCalculator
import com.gympro.domain.calculator.FreezeValidationResult
import com.gympro.domain.calculator.SubscriptionValidityCalculator
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.DebtLedgerEntryType
import com.gympro.domain.model.FreezeStatus
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceItem
import com.gympro.domain.model.InvoiceItemType
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.Payment
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.SubscriptionFreeze
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.SubscriptionWithFreezeDto
import com.gympro.server.db.DebtLedgerTable
import com.gympro.server.db.InvoiceItemsTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.MembershipPlansTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.SubscriptionFreezesTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.db.WalletLedgerTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.MemberAndPlanService.Companion.toMember
import com.gympro.server.service.MemberAndPlanService.Companion.toPlan
import com.gympro.server.service.MemberAndPlanService.Companion.toSubscription
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

private const val MS_PER_DAY: Long = 86_400_000L

class SubscriptionService(
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {
    fun createSubscriptionInTx(
        staffId: String,
        request: CreateSubscriptionRequest,
    ): CreateSubscriptionResponse {
        val nowMs = System.currentTimeMillis()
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

        val plan = MembershipPlansTable.selectAll()
            .where { MembershipPlansTable.id eq request.planId }
            .limit(1)
            .firstOrNull()
            ?.toPlan()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PLAN_NOT_FOUND",
                messageFa = "پلن اشتراک یافت نشد.",
            )

        if (!plan.isActive) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "PLAN_INACTIVE",
                messageFa = "این پلن اشتراک غیرفعال است.",
            )
        }

        val existingOpenSubs = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.memberId eq member.id }
            .map { it.toSubscription() }
            .filter { sub ->
                (sub.status == SubscriptionStatus.ACTIVE || sub.status == SubscriptionStatus.FROZEN) &&
                    sub.effectiveEndsAtMs > nowMs &&
                    (sub.remainingSessions == null || sub.remainingSessions!! > 0)
            }

        val resolvedStartsAtMs = if (existingOpenSubs.isNotEmpty()) {
            val maxExistingEndMs = existingOpenSubs.maxOf { it.effectiveEndsAtMs }
            if (request.startsAtMs != null && request.startsAtMs!! < maxExistingEndMs) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "OVERLAPPING_SUBSCRIPTION",
                    messageFa = "عضو دارای اشتراک فعال است و تاریخ شروع جدید با اعتبار فعلی تداخل دارد.",
                    details = mapOf("existingEffectiveEndsAtMs" to maxExistingEndMs.toString()),
                )
            }
            request.startsAtMs ?: maxExistingEndMs
        } else {
            request.startsAtMs ?: nowMs
        }

        val subtotal = plan.priceToman
        val discount = request.discountToman
        if (discount < 0L || discount > subtotal) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "INVALID_DISCOUNT",
                messageFa = "مبلغ تخفیف نامعتبر است.",
            )
        }
        val totalPayable = subtotal - discount
        if (request.payments.any { it.amountToman <= 0L }) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "INVALID_PAYMENT_AMOUNT",
                messageFa = "مبلغ هر ردیف پرداخت باید بیشتر از صفر باشد.",
            )
        }
        val paymentSum = request.payments.sumOf { it.amountToman }
        if (paymentSum != totalPayable) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "PAYMENT_SUM_MISMATCH",
                messageFa = "مجموع مبالغ پرداختی با مبلغ قابل پرداخت برابر نیست.",
            )
        }

        // Validate wallet & credit debt limits
        val walletOut = request.payments
            .filter { it.channel == PaymentChannel.WALLET_DEDUCT }
            .sumOf { it.amountToman }
        val debtAdded = request.payments
            .filter { it.channel == PaymentChannel.CREDIT_DEBT }
            .sumOf { it.amountToman }

        if (walletOut > 0L && member.walletBalanceToman < walletOut) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "INSUFFICIENT_WALLET_BALANCE",
                messageFa = "موجودی کیف پول عضو کافی نیست.",
            )
        }
        if (debtAdded > 0L) {
            val projectedDebt = member.debtBalanceToman + debtAdded
            if (projectedDebt > member.creditDebtLimitToman) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "CREDIT_LIMIT_EXCEEDED",
                    messageFa = "مبلغ نسیه از سقف اعتبار مجاز عضو (${member.creditDebtLimitToman} تومان) بیشتر می‌شود.",
                    details = mapOf(
                        "creditDebtLimitToman" to member.creditDebtLimitToman.toString(),
                        "currentDebtToman" to member.debtBalanceToman.toString(),
                        "projectedDebtToman" to projectedDebt.toString(),
                    ),
                )
            }
        }

        // Create invoice
        val invoiceId = UUID.randomUUID().toString()
        val invoiceCount = InvoicesTable.selectAll().count() + 1L
        val invoiceNumber = "INV-${invoiceCount.toString().padStart(6, '0')}"

        InvoicesTable.insert {
            it[id] = invoiceId
            it[InvoicesTable.invoiceNumber] = invoiceNumber
            it[invoiceType] = InvoiceType.SUBSCRIPTION.name
            it[memberId] = member.id
            it[InvoicesTable.shiftId] = shiftId
            it[InvoicesTable.staffId] = staffId
            it[subtotalToman] = subtotal
            it[discountToman] = discount
            it[totalPayableToman] = totalPayable
            it[totalCogsToman] = 0L
            it[status] = InvoiceStatus.PAID.name
            it[voidReason] = null
            it[voidedByStaffId] = null
            it[voidedAtMs] = null
            it[createdAtMs] = nowMs
        }

        val itemId = UUID.randomUUID().toString()
        InvoiceItemsTable.insert {
            it[id] = itemId
            it[InvoiceItemsTable.invoiceId] = invoiceId
            it[itemType] = InvoiceItemType.PLAN.name
            it[referenceId] = plan.id
            it[description] = plan.title
            it[qty] = 1
            it[unitPriceToman] = plan.priceToman
            it[unitCostWacToman] = 0L
            it[lineTotalToman] = plan.priceToman
        }

        val paymentModels = request.payments.map { split ->
            val pId = UUID.randomUUID().toString()
            PaymentsTable.insert {
                it[id] = pId
                it[PaymentsTable.invoiceId] = invoiceId
                it[channel] = split.channel.name
                it[amountToman] = split.amountToman
                it[isReversal] = 0
                it[createdAtMs] = nowMs
            }

            if (split.channel == PaymentChannel.CASH) {
                CashLedgerService.appendInTx(
                    shiftId = shiftId,
                    entryType = CashLedgerEntryType.SUBSCRIPTION_CASH_IN,
                    signedAmountToman = split.amountToman,
                    referenceType = "INVOICE",
                    referenceId = invoiceId,
                    note = "فروش اشتراک ${plan.title} به ${member.fullName}",
                    staffId = staffId,
                    createdAtMs = nowMs,
                )
            }

            Payment(
                id = pId,
                invoiceId = invoiceId,
                channel = split.channel,
                amountToman = split.amountToman,
                isReversal = false,
                createdAtMs = nowMs,
            )
        }

        if (request.payments.any { it.channel == PaymentChannel.POS_CARD }) {
            ShiftService.syncShiftExpectedCardInTx(shiftId)
        }

        // Update wallet ledger for WALLET_DEDUCT and debt ledger for CREDIT_DEBT
        val newWalletBalance = member.walletBalanceToman - walletOut
        val newDebtBalance = member.debtBalanceToman + debtAdded
        if (walletOut > 0L) {
            WalletLedgerTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[memberId] = member.id
                it[entryType] = WalletLedgerEntryType.PAYMENT.name
                it[signedAmountToman] = -walletOut
                it[resultingBalanceToman] = newWalletBalance
                it[referenceInvoiceId] = invoiceId
                it[note] = "پرداخت از کیف پول بابت ${plan.title}"
                it[WalletLedgerTable.staffId] = staffId
                it[createdAtMs] = nowMs
            }
        }
        if (debtAdded > 0L) {
            DebtLedgerTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[memberId] = member.id
                it[entryType] = DebtLedgerEntryType.CHARGE_CREDIT.name
                it[signedAmountToman] = debtAdded
                it[resultingDebtToman] = newDebtBalance
                it[paymentChannel] = null
                it[referenceInvoiceId] = invoiceId
                it[DebtLedgerTable.shiftId] = shiftId
                it[note] = "ثبت نسیه بابت ${plan.title}"
                it[DebtLedgerTable.staffId] = staffId
                it[createdAtMs] = nowMs
            }
        }
        if (walletOut > 0L || debtAdded > 0L) {
            MembersTable.update({ MembersTable.id eq member.id }) {
                if (walletOut > 0L) it[walletBalanceToman] = newWalletBalance
                if (debtAdded > 0L) it[debtBalanceToman] = newDebtBalance
                it[updatedAtMs] = nowMs
            }
        }

        // Create subscription
        val startsAtMs = resolvedStartsAtMs
        val endsAtMs = SubscriptionValidityCalculator.computeInitialEndsAtMs(startsAtMs, plan.durationDays)
        val subscriptionId = UUID.randomUUID().toString()

        SubscriptionsTable.insert {
            it[id] = subscriptionId
            it[memberId] = member.id
            it[planId] = plan.id
            it[planTitleSnapshot] = plan.title
            it[planType] = plan.planType.name
            it[SubscriptionsTable.invoiceId] = invoiceId
            it[status] = SubscriptionStatus.ACTIVE.name
            it[SubscriptionsTable.startsAtMs] = startsAtMs
            it[originalEndsAtMs] = endsAtMs
            it[effectiveEndsAtMs] = endsAtMs
            it[totalSessions] = plan.includedSessions
            it[remainingSessions] = plan.includedSessions
            it[maxFreezeDays] = plan.maxFreezeDays
            it[usedFreezeDays] = 0
            it[createdByStaffId] = staffId
            it[createdAtMs] = nowMs
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "SUBSCRIPTION_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "SUBSCRIPTION",
            entityId = subscriptionId,
            description = "فروش اشتراک ${plan.title} به ${member.fullName} (فاکتور $invoiceNumber)",
            metadataJson = """{"memberId":"${member.id}","invoiceId":"$invoiceId","totalPayableToman":$totalPayable}""",
            timestampMs = nowMs,
        )

        val subscription = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.id eq subscriptionId }
            .single()
            .toSubscription()

        val invoice = Invoice(
            id = invoiceId,
            invoiceNumber = invoiceNumber,
            invoiceType = InvoiceType.SUBSCRIPTION,
            memberId = member.id,
            shiftId = shiftId,
            staffId = staffId,
            subtotalToman = subtotal,
            discountToman = discount,
            totalPayableToman = totalPayable,
            totalCogsToman = 0L,
            status = InvoiceStatus.PAID,
            createdAtMs = nowMs,
            items = listOf(
                InvoiceItem(
                    id = itemId,
                    invoiceId = invoiceId,
                    itemType = InvoiceItemType.PLAN,
                    referenceId = plan.id,
                    description = plan.title,
                    qty = 1,
                    unitPriceToman = plan.priceToman,
                    unitCostWacToman = 0L,
                    lineTotalToman = plan.priceToman,
                )
            ),
            payments = paymentModels,
        )

        broadcaster?.emitInvoiceCreated(
            invoiceId = invoiceId,
            invoiceNumber = invoiceNumber,
            invoiceType = InvoiceType.SUBSCRIPTION.name,
            totalPayableToman = totalPayable,
            nowMs = nowMs,
        )
        broadcaster?.emitSnapshotInTx(nowMs)

        return CreateSubscriptionResponse(subscription = subscription, invoice = invoice)
    }

    fun freezeSubscriptionInTx(
        staffId: String,
        subscriptionId: String,
        request: FreezeSubscriptionRequest,
        nowMs: Long = System.currentTimeMillis(),
    ): SubscriptionWithFreezeDto {
        val sub = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.id eq subscriptionId }
            .limit(1)
            .firstOrNull()
            ?.toSubscription()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "SUBSCRIPTION_NOT_FOUND",
                messageFa = "اشتراک مورد نظر یافت نشد.",
            )

        when (val validation = FreezeQuotaCalculator.validateFreezeRequest(sub, request.days)) {
            is FreezeValidationResult.Valid -> Unit
            is FreezeValidationResult.Invalid -> throw AppException(
                status = HttpStatusCode.Conflict,
                code = validation.errorCode,
                messageFa = validation.messageFa,
            )
        }

        val freezeId = UUID.randomUUID().toString()
        val scheduledEndMs = nowMs + request.days.toLong() * MS_PER_DAY

        SubscriptionFreezesTable.insert {
            it[id] = freezeId
            it[SubscriptionFreezesTable.subscriptionId] = sub.id
            it[memberId] = sub.memberId
            it[freezeStartMs] = nowMs
            it[SubscriptionFreezesTable.scheduledEndMs] = scheduledEndMs
            it[actualResumedMs] = null
            it[daysCredited] = 0
            it[reason] = request.reason.trim()
            it[status] = FreezeStatus.ACTIVE.name
            it[createdByStaffId] = staffId
            it[createdAtMs] = nowMs
        }

        SubscriptionsTable.update({ SubscriptionsTable.id eq sub.id }) {
            it[status] = SubscriptionStatus.FROZEN.name
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "SUBSCRIPTION_FROZEN",
            severity = AuditSeverity.INFO,
            entityType = "SUBSCRIPTION",
            entityId = sub.id,
            description = "فریز اشتراک به مدت ${request.days} روز",
            metadataJson = """{"days":${request.days}}""",
            timestampMs = nowMs,
        )

        val updatedSub = SubscriptionsTable.selectAll().where { SubscriptionsTable.id eq sub.id }.single().toSubscription()
        val freeze = SubscriptionFreezesTable.selectAll().where { SubscriptionFreezesTable.id eq freezeId }.single().toFreeze()
        return SubscriptionWithFreezeDto(subscription = updatedSub, activeFreeze = freeze)
    }

    fun unfreezeSubscriptionInTx(
        staffId: String,
        subscriptionId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): SubscriptionWithFreezeDto {
        val sub = SubscriptionsTable.selectAll()
            .where { SubscriptionsTable.id eq subscriptionId }
            .limit(1)
            .firstOrNull()
            ?.toSubscription()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "SUBSCRIPTION_NOT_FOUND",
                messageFa = "اشتراک مورد نظر یافت نشد.",
            )

        if (sub.status != SubscriptionStatus.FROZEN) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "SUBSCRIPTION_NOT_FROZEN",
                messageFa = "اشتراک در وضعیت فریز نیست.",
            )
        }

        val activeFreeze = SubscriptionFreezesTable.selectAll()
            .where {
                (SubscriptionFreezesTable.subscriptionId eq sub.id) and
                    (SubscriptionFreezesTable.status eq FreezeStatus.ACTIVE.name)
            }
            .orderBy(SubscriptionFreezesTable.createdAtMs, SortOrder.DESC)
            .limit(1)
            .firstOrNull()
            ?.toFreeze()
            ?: throw AppException(
                status = HttpStatusCode.Conflict,
                code = "ACTIVE_FREEZE_NOT_FOUND",
                messageFa = "رکورد فریز فعالی یافت نشد.",
            )

        val result = SubscriptionValidityCalculator.computeUnfreeze(sub, activeFreeze, nowMs)

        SubscriptionFreezesTable.update({ SubscriptionFreezesTable.id eq activeFreeze.id }) {
            it[actualResumedMs] = result.updatedFreeze.actualResumedMs
            it[daysCredited] = result.daysCredited
            it[status] = result.updatedFreeze.status.name
        }

        SubscriptionsTable.update({ SubscriptionsTable.id eq sub.id }) {
            it[effectiveEndsAtMs] = result.updatedSubscription.effectiveEndsAtMs
            it[usedFreezeDays] = result.updatedSubscription.usedFreezeDays
            it[status] = result.updatedSubscription.status.name
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "SUBSCRIPTION_UNFROZEN",
            severity = AuditSeverity.INFO,
            entityType = "SUBSCRIPTION",
            entityId = sub.id,
            description = "خروج از فریز و افزوده شدن ${result.daysCredited} روز به اعتبار اشتراک",
            metadataJson = """{"daysCredited":${result.daysCredited}}""",
            timestampMs = nowMs,
        )

        return SubscriptionWithFreezeDto(
            subscription = result.updatedSubscription,
            activeFreeze = result.updatedFreeze,
        )
    }

    private fun ResultRow.toFreeze(): SubscriptionFreeze = SubscriptionFreeze(
        id = this[SubscriptionFreezesTable.id],
        subscriptionId = this[SubscriptionFreezesTable.subscriptionId],
        memberId = this[SubscriptionFreezesTable.memberId],
        freezeStartMs = this[SubscriptionFreezesTable.freezeStartMs],
        scheduledEndMs = this[SubscriptionFreezesTable.scheduledEndMs],
        actualResumedMs = this[SubscriptionFreezesTable.actualResumedMs],
        daysCredited = this[SubscriptionFreezesTable.daysCredited],
        reason = this[SubscriptionFreezesTable.reason],
        status = FreezeStatus.valueOf(this[SubscriptionFreezesTable.status]),
        createdByStaffId = this[SubscriptionFreezesTable.createdByStaffId],
        createdAtMs = this[SubscriptionFreezesTable.createdAtMs],
    )
}
