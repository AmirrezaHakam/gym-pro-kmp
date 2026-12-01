package com.gympro.server.service

import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.dto.WalletTopUpResponse
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceItem
import com.gympro.domain.model.InvoiceItemType
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.Payment
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.InvoiceItemsTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.WalletLedgerTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.MemberAndPlanService.Companion.toMember
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class WalletService(
    private val database: Database,
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {

    fun topUpWalletInTx(
        staffId: String,
        actorRole: StaffRole,
        memberId: String,
        request: WalletTopUpRequest,
    ): WalletTopUpResponse {
        if (request.amountToman <= 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_AMOUNT",
                messageFa = "مبلغ شارژ کیف پول باید بیشتر از صفر باشد.",
            )
        }
        if (request.bonusToman < 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_BONUS",
                messageFa = "مبلغ هدیه شارژ نمی‌تواند منفی باشد.",
            )
        }
        if (request.bonusToman > 0L && !RbacPolicy.hasPermission(actorRole, Permission.APPROVE_CREDIT_OR_BONUS)) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "RBAC_DENIED",
                messageFa = "اعطای اعتبار هدیه فقط برای مدیر یا مالک مجاز است.",
            )
        }
        if (request.paymentChannel !in setOf(
                PaymentChannel.CASH,
                PaymentChannel.POS_CARD,
                PaymentChannel.BANK_TRANSFER,
            )
        ) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_PAYMENT_CHANNEL",
                messageFa = "روش پرداخت برای شارژ کیف پول باید نقد، کارتخوان یا کارت به کارت باشد.",
            )
        }

        val shiftId = ShiftService.requireOpenShiftIdInTx()
        val member = MembersTable.selectAll()
            .where { MembersTable.id eq memberId }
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

        val nowMs = System.currentTimeMillis()
        val invoiceId = UUID.randomUUID().toString()
        val invoiceCount = InvoicesTable.selectAll().count() + 1L
        val invoiceNumber = "INV-${invoiceCount.toString().padStart(6, '0')}"

        InvoicesTable.insert {
            it[id] = invoiceId
            it[InvoicesTable.invoiceNumber] = invoiceNumber
            it[invoiceType] = InvoiceType.WALLET_TOPUP.name
            it[InvoicesTable.memberId] = member.id
            it[InvoicesTable.shiftId] = shiftId
            it[InvoicesTable.staffId] = staffId
            it[subtotalToman] = request.amountToman
            it[discountToman] = 0L
            it[totalPayableToman] = request.amountToman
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
            it[itemType] = InvoiceItemType.WALLET_TOPUP.name
            it[referenceId] = member.id
            it[description] = "شارژ کیف پول ${member.fullName}"
            it[qty] = 1
            it[unitPriceToman] = request.amountToman
            it[unitCostWacToman] = 0L
            it[lineTotalToman] = request.amountToman
        }

        val paymentId = UUID.randomUUID().toString()
        PaymentsTable.insert {
            it[id] = paymentId
            it[PaymentsTable.invoiceId] = invoiceId
            it[channel] = request.paymentChannel.name
            it[amountToman] = request.amountToman
            it[isReversal] = 0
            it[createdAtMs] = nowMs
        }

        if (request.paymentChannel == PaymentChannel.CASH) {
            CashLedgerTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[CashLedgerTable.shiftId] = shiftId
                it[entryType] = CashLedgerEntryType.WALLET_TOPUP_CASH_IN.name
                it[signedAmountToman] = request.amountToman
                it[referenceType] = "INVOICE"
                it[referenceId] = invoiceId
                it[note] = "شارژ نقدی کیف پول ${member.fullName}"
                it[CashLedgerTable.staffId] = staffId
                it[createdAtMs] = nowMs
            }
        }

        val entries = mutableListOf<WalletLedgerEntry>()
        var runningBalance = member.walletBalanceToman + request.amountToman
        val topupEntryId = UUID.randomUUID().toString()
        val topupNote = request.note.trim().ifEmpty { "شارژ کیف پول ($invoiceNumber)" }
        WalletLedgerTable.insert {
            it[id] = topupEntryId
            it[WalletLedgerTable.memberId] = member.id
            it[entryType] = WalletLedgerEntryType.TOPUP.name
            it[signedAmountToman] = request.amountToman
            it[resultingBalanceToman] = runningBalance
            it[referenceInvoiceId] = invoiceId
            it[note] = topupNote
            it[WalletLedgerTable.staffId] = staffId
            it[createdAtMs] = nowMs
        }
        entries += WalletLedgerEntry(
            id = topupEntryId,
            memberId = member.id,
            entryType = WalletLedgerEntryType.TOPUP,
            signedAmountToman = request.amountToman,
            resultingBalanceToman = runningBalance,
            referenceInvoiceId = invoiceId,
            note = topupNote,
            staffId = staffId,
            createdAtMs = nowMs,
        )

        if (request.bonusToman > 0L) {
            runningBalance += request.bonusToman
            val bonusEntryId = UUID.randomUUID().toString()
            val bonusNote = "هدیه شارژ کیف پول ($invoiceNumber)"
            WalletLedgerTable.insert {
                it[id] = bonusEntryId
                it[WalletLedgerTable.memberId] = member.id
                it[entryType] = WalletLedgerEntryType.BONUS.name
                it[signedAmountToman] = request.bonusToman
                it[resultingBalanceToman] = runningBalance
                it[referenceInvoiceId] = invoiceId
                it[note] = bonusNote
                it[WalletLedgerTable.staffId] = staffId
                it[createdAtMs] = nowMs + 1L
            }
            entries += WalletLedgerEntry(
                id = bonusEntryId,
                memberId = member.id,
                entryType = WalletLedgerEntryType.BONUS,
                signedAmountToman = request.bonusToman,
                resultingBalanceToman = runningBalance,
                referenceInvoiceId = invoiceId,
                note = bonusNote,
                staffId = staffId,
                createdAtMs = nowMs + 1L,
            )
        }

        MembersTable.update({ MembersTable.id eq member.id }) {
            it[walletBalanceToman] = runningBalance
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "WALLET_TOPPED_UP",
            severity = AuditSeverity.INFO,
            entityType = "MEMBER",
            entityId = member.id,
            description = "شارژ کیف پول ${member.fullName} به مبلغ ${request.amountToman} تومان (موجودی جدید: $runningBalance)",
            metadataJson = """{"invoiceId":"$invoiceId","amountToman":${request.amountToman},"bonusToman":${request.bonusToman},"newBalanceToman":$runningBalance}""",
            timestampMs = nowMs,
        )

        val invoice = Invoice(
            id = invoiceId,
            invoiceNumber = invoiceNumber,
            invoiceType = InvoiceType.WALLET_TOPUP,
            memberId = member.id,
            shiftId = shiftId,
            staffId = staffId,
            subtotalToman = request.amountToman,
            discountToman = 0L,
            totalPayableToman = request.amountToman,
            totalCogsToman = 0L,
            status = InvoiceStatus.PAID,
            createdAtMs = nowMs,
            items = listOf(
                InvoiceItem(
                    id = itemId,
                    invoiceId = invoiceId,
                    itemType = InvoiceItemType.WALLET_TOPUP,
                    referenceId = member.id,
                    description = "شارژ کیف پول ${member.fullName}",
                    qty = 1,
                    unitPriceToman = request.amountToman,
                    unitCostWacToman = 0L,
                    lineTotalToman = request.amountToman,
                )
            ),
            payments = listOf(
                Payment(
                    id = paymentId,
                    invoiceId = invoiceId,
                    channel = request.paymentChannel,
                    amountToman = request.amountToman,
                    isReversal = false,
                    createdAtMs = nowMs,
                )
            ),
        )

        broadcaster?.emitInvoiceCreated(
            invoiceId = invoiceId,
            invoiceNumber = invoiceNumber,
            invoiceType = InvoiceType.WALLET_TOPUP.name,
            totalPayableToman = request.amountToman,
            nowMs = nowMs,
        )
        broadcaster?.emitSnapshotInTx(nowMs)

        return WalletTopUpResponse(
            invoice = invoice,
            newBalanceToman = runningBalance,
            walletEntries = entries,
        )
    }

    fun getWalletLedger(
        memberId: String,
        page: Int,
        pageSize: Int,
    ): PagedResponse<WalletLedgerEntry> = transaction(database) {
        val exists = MembersTable.selectAll()
            .where { MembersTable.id eq memberId }
            .limit(1)
            .any()
        if (!exists) {
            throw AppException(
                status = HttpStatusCode.NotFound,
                code = "MEMBER_NOT_FOUND",
                messageFa = "عضو مورد نظر یافت نشد.",
            )
        }

        val all = WalletLedgerTable.selectAll()
            .where { WalletLedgerTable.memberId eq memberId }
            .orderBy(WalletLedgerTable.createdAtMs, SortOrder.DESC)
            .map { it.toWalletLedgerEntry() }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val from = ((safePage - 1) * safeSize).coerceAtMost(all.size)
        val to = (from + safeSize).coerceAtMost(all.size)

        PagedResponse(
            items = all.subList(from, to),
            page = safePage,
            pageSize = safeSize,
            totalCount = all.size.toLong(),
        )
    }

    companion object {
        fun ResultRow.toWalletLedgerEntry(): WalletLedgerEntry = WalletLedgerEntry(
            id = this[WalletLedgerTable.id],
            memberId = this[WalletLedgerTable.memberId],
            entryType = WalletLedgerEntryType.valueOf(this[WalletLedgerTable.entryType]),
            signedAmountToman = this[WalletLedgerTable.signedAmountToman],
            resultingBalanceToman = this[WalletLedgerTable.resultingBalanceToman],
            referenceInvoiceId = this[WalletLedgerTable.referenceInvoiceId],
            note = this[WalletLedgerTable.note],
            staffId = this[WalletLedgerTable.staffId],
            createdAtMs = this[WalletLedgerTable.createdAtMs],
        )
    }
}
