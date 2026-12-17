package com.gympro.server.service

import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.VoidInvoiceRequest
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.DebtLedgerEntryType
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceItem
import com.gympro.domain.model.InvoiceItemType
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.InvoiceType
import com.gympro.domain.model.Member
import com.gympro.domain.model.Payment
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.Product
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.DebtLedgerTable
import com.gympro.server.db.InventoryMovementsTable
import com.gympro.server.db.InvoiceItemsTable
import com.gympro.server.db.InvoicesTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.PaymentsTable
import com.gympro.server.db.ProductsTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.db.WalletLedgerTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.MemberAndPlanService.Companion.toMember
import com.gympro.server.service.ProductAndInventoryService.Companion.toProduct
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.LongColumnType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class PosAndInvoiceService(
    private val database: Database,
    private val broadcaster: LiveMetricsBroadcaster? = null,
) {

    fun checkoutInTx(staffId: String, request: PosCheckoutRequest): Invoice {
        val nowMs = System.currentTimeMillis()
        val shiftId = ShiftService.requireOpenShiftIdInTx()

        if (request.items.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "EMPTY_CART",
                messageFa = "سبد خرید نمی‌تواند خالی باشد.",
            )
        }
        if (request.items.any { it.qty <= 0 }) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_QUANTITY",
                messageFa = "تعداد هر کالا باید بیشتر از صفر باشد.",
            )
        }

        // Aggregate quantities per productId so split lines cannot bypass stock validation
        val aggregatedQuantities = linkedMapOf<String, Int>()
        for (line in request.items) {
            aggregatedQuantities[line.productId] = (aggregatedQuantities[line.productId] ?: 0) + line.qty
        }

        val resolvedLines = mutableListOf<Pair<Product, Int>>()
        var subtotalToman = 0L
        var totalCogsToman = 0L

        for ((productId, qty) in aggregatedQuantities) {
            val product = ProductsTable.selectAll()
                .where { ProductsTable.id eq productId }
                .limit(1)
                .firstOrNull()
                ?.toProduct()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "PRODUCT_NOT_FOUND",
                    messageFa = "کالای مورد نظر یافت نشد.",
                    details = mapOf("productId" to productId),
                )

            if (!product.isActive) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "PRODUCT_INACTIVE",
                    messageFa = "کالای ${product.name} غیرفعال است.",
                    details = mapOf("productId" to productId),
                )
            }

            if (product.stockQty < qty) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "INSUFFICIENT_STOCK",
                    messageFa = "موجودی کالای ${product.name} کافی نیست (موجودی: ${product.stockQty}، درخواستی: $qty).",
                    details = mapOf(
                        "productId" to productId,
                        "availableStock" to product.stockQty.toString(),
                        "requestedQty" to qty.toString(),
                    ),
                )
            }

            resolvedLines += product to qty
            subtotalToman += qty.toLong() * product.salePriceToman
            totalCogsToman += qty.toLong() * (product.wacCostToman ?: 0L)
        }

        val discount = request.discountToman
        if (discount < 0L || discount > subtotalToman) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "INVALID_DISCOUNT",
                messageFa = "مبلغ تخفیف نامعتبر است.",
            )
        }
        val totalPayableToman = subtotalToman - discount

        if (request.payments.any { it.amountToman <= 0L }) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "INVALID_PAYMENT_AMOUNT",
                messageFa = "مبلغ هر ردیف پرداخت باید بیشتر از صفر باشد.",
            )
        }
        val paymentSum = request.payments.sumOf { it.amountToman }
        if (paymentSum != totalPayableToman) {
            throw AppException(
                status = HttpStatusCode.UnprocessableEntity,
                code = "PAYMENT_SUM_MISMATCH",
                messageFa = "مجموع مبالغ پرداختی ($paymentSum) با مبلغ قابل پرداخت ($totalPayableToman) برابر نیست.",
            )
        }

        val member: Member? = request.memberId?.takeIf { it.isNotBlank() }?.let { mId ->
            val found = MembersTable.selectAll()
                .where { MembersTable.id eq mId }
                .limit(1)
                .firstOrNull()
                ?.toMember()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "MEMBER_NOT_FOUND",
                    messageFa = "عضو انتخاب‌شده یافت نشد.",
                )
            if (!found.isActive) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "MEMBER_INACTIVE",
                    messageFa = "حساب عضو غیرفعال است.",
                )
            }
            found
        }

        val walletOut = request.payments
            .filter { it.channel == PaymentChannel.WALLET_DEDUCT }
            .sumOf { it.amountToman }
        val debtAdded = request.payments
            .filter { it.channel == PaymentChannel.CREDIT_DEBT }
            .sumOf { it.amountToman }

        if (walletOut > 0L || debtAdded > 0L) {
            if (member == null) {
                throw AppException(
                    status = HttpStatusCode.BadRequest,
                    code = "MEMBER_REQUIRED_FOR_WALLET",
                    messageFa = "برای پرداخت با کیف پول یا نسیه، انتخاب عضو الزامی است.",
                )
            }
            if (walletOut > 0L && member.walletBalanceToman < walletOut) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "INSUFFICIENT_WALLET_BALANCE",
                    messageFa = "موجودی کیف پول عضو کافی نیست.",
                    details = mapOf(
                        "walletBalanceToman" to member.walletBalanceToman.toString(),
                        "requestedWalletToman" to walletOut.toString(),
                    ),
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
        }

        val invoiceId = UUID.randomUUID().toString()
        val invoiceCount = InvoicesTable.selectAll().count() + 1L
        val invoiceNumber = "INV-${invoiceCount.toString().padStart(6, '0')}"

        InvoicesTable.insert {
            it[id] = invoiceId
            it[InvoicesTable.invoiceNumber] = invoiceNumber
            it[invoiceType] = InvoiceType.POS.name
            it[memberId] = member?.id
            it[InvoicesTable.shiftId] = shiftId
            it[InvoicesTable.staffId] = staffId
            it[InvoicesTable.subtotalToman] = subtotalToman
            it[discountToman] = discount
            it[InvoicesTable.totalPayableToman] = totalPayableToman
            it[InvoicesTable.totalCogsToman] = totalCogsToman
            it[status] = InvoiceStatus.PAID.name
            it[voidReason] = null
            it[voidedByStaffId] = null
            it[voidedAtMs] = null
            it[createdAtMs] = nowMs
        }

        val invoiceItems = resolvedLines.map { (product, qty) ->
            val newStock = product.stockQty - qty
            val productWac = product.wacCostToman ?: 0L
            ProductsTable.update({ ProductsTable.id eq product.id }) {
                it[stockQty] = newStock
                it[updatedAtMs] = nowMs
            }

            InventoryMovementsTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[productId] = product.id
                it[movementType] = InventoryMovementType.SALE_OUT.name
                it[qtyDelta] = -qty
                it[unitCostToman] = productWac
                it[resultingStock] = newStock
                it[resultingWac] = productWac
                it[referenceType] = "INVOICE"
                it[referenceId] = invoiceId
                it[note] = "فروش بوفه ($invoiceNumber)"
                it[InventoryMovementsTable.staffId] = staffId
                it[createdAtMs] = nowMs
            }

            val lineTotal = qty.toLong() * product.salePriceToman
            val itemId = UUID.randomUUID().toString()
            InvoiceItemsTable.insert {
                it[id] = itemId
                it[InvoiceItemsTable.invoiceId] = invoiceId
                it[itemType] = InvoiceItemType.PRODUCT.name
                it[referenceId] = product.id
                it[description] = product.name
                it[InvoiceItemsTable.qty] = qty
                it[unitPriceToman] = product.salePriceToman
                it[unitCostWacToman] = productWac
                it[lineTotalToman] = lineTotal
            }

            InvoiceItem(
                id = itemId,
                invoiceId = invoiceId,
                itemType = InvoiceItemType.PRODUCT,
                referenceId = product.id,
                description = product.name,
                qty = qty,
                unitPriceToman = product.salePriceToman,
                unitCostWacToman = productWac,
                lineTotalToman = lineTotal,
            )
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
                    entryType = CashLedgerEntryType.POS_CASH_IN,
                    signedAmountToman = split.amountToman,
                    referenceType = "INVOICE",
                    referenceId = invoiceId,
                    note = "فروش بوفه و مکمل ($invoiceNumber)",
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

        if (member != null && (walletOut > 0L || debtAdded > 0L)) {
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
                    it[note] = "خرید بوفه از کیف پول ($invoiceNumber)"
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
                    it[note] = "خرید نسیه بوفه ($invoiceNumber)"
                    it[DebtLedgerTable.staffId] = staffId
                    it[createdAtMs] = nowMs + 1L
                }
            }
            MembersTable.update({ MembersTable.id eq member.id }) {
                if (walletOut > 0L) it[walletBalanceToman] = newWalletBalance
                if (debtAdded > 0L) it[debtBalanceToman] = newDebtBalance
                it[updatedAtMs] = nowMs
            }
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "POS_CHECKOUT",
            severity = AuditSeverity.INFO,
            entityType = "INVOICE",
            entityId = invoiceId,
            description = "صدور فاکتور بوفه $invoiceNumber به مبلغ $totalPayableToman تومان",
            metadataJson = """{"invoiceNumber":"$invoiceNumber","totalPayableToman":$totalPayableToman,"totalCogsToman":$totalCogsToman,"itemCount":${invoiceItems.size}}""",
            timestampMs = nowMs,
        )

        resolvedLines.forEach { (product, qty) ->
            val remaining = product.stockQty - qty
            if (remaining <= product.minStockAlert) {
                broadcaster?.emitAlert(
                    severity = "WARNING",
                    code = "LOW_STOCK",
                    messageFa = "هشدار کمبود موجودی «${product.name}» (موجودی فعلی: $remaining)",
                    nowMs = nowMs,
                )
            }
        }
        broadcaster?.emitInvoiceCreated(
            invoiceId = invoiceId,
            invoiceNumber = invoiceNumber,
            invoiceType = InvoiceType.POS.name,
            totalPayableToman = totalPayableToman,
            nowMs = nowMs,
        )
        broadcaster?.emitSnapshotInTx(nowMs)

        return Invoice(
            id = invoiceId,
            invoiceNumber = invoiceNumber,
            invoiceType = InvoiceType.POS,
            memberId = member?.id,
            shiftId = shiftId,
            staffId = staffId,
            subtotalToman = subtotalToman,
            discountToman = discount,
            totalPayableToman = totalPayableToman,
            totalCogsToman = totalCogsToman,
            status = InvoiceStatus.PAID,
            createdAtMs = nowMs,
            items = invoiceItems,
            payments = paymentModels,
        )
    }

    fun listInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
        actorRole: StaffRole,
        page: Int,
        pageSize: Int,
    ): PagedResponse<Invoice> = transaction(database) {
        val requestedShiftId = shiftId?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveShiftId = if (actorRole == StaffRole.RECEPTIONIST) {
            val openShiftId = ShiftsTable.selectAll()
                .where { ShiftsTable.status eq ShiftStatus.OPEN.name }
                .orderBy(ShiftsTable.openedAtMs, SortOrder.DESC)
                .limit(1)
                .firstOrNull()
                ?.get(ShiftsTable.id)
            if (requestedShiftId != null && requestedShiftId != openShiftId) {
                throw AppException(
                    status = HttpStatusCode.Forbidden,
                    code = "RBAC_DENIED",
                    messageFa = "دسترسی به فاکتورهای شیفت‌های بسته فقط برای مدیر مجاز است.",
                )
            }
            openShiftId ?: return@transaction PagedResponse(
                items = emptyList(),
                page = page.coerceAtLeast(1),
                pageSize = pageSize.coerceIn(1, 100),
                totalCount = 0L,
            )
        } else {
            requestedShiftId
        }

        val allRows = InvoicesTable.selectAll()
            .orderBy(InvoicesTable.createdAtMs, SortOrder.DESC)
            .filter { row ->
                val matchesShift = effectiveShiftId == null || row[InvoicesTable.shiftId] == effectiveShiftId
                val matchesMember = memberId.isNullOrBlank() || row[InvoicesTable.memberId] == memberId
                val matchesStatus = status == null || row[InvoicesTable.status] == status.name
                matchesShift && matchesMember && matchesStatus
            }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val from = ((safePage - 1) * safeSize).coerceAtMost(allRows.size)
        val to = (from + safeSize).coerceAtMost(allRows.size)
        val pageRows = allRows.subList(from, to)

        val invoiceIds = pageRows.map { it[InvoicesTable.id] }
        val itemsByInvoice = if (invoiceIds.isEmpty()) {
            emptyMap()
        } else {
            InvoiceItemsTable.selectAll()
                .where { InvoiceItemsTable.invoiceId inList invoiceIds }
                .map { it.toInvoiceItem() }
                .groupBy { it.invoiceId }
        }
        val paymentsByInvoice = if (invoiceIds.isEmpty()) {
            emptyMap()
        } else {
            PaymentsTable.selectAll()
                .where { PaymentsTable.invoiceId inList invoiceIds }
                .orderBy(PaymentsTable.createdAtMs, SortOrder.ASC)
                .map { it.toPayment() }
                .groupBy { it.invoiceId }
        }

        val invoices = pageRows.map { row ->
            val invId = row[InvoicesTable.id]
            row.toInvoice(
                items = itemsByInvoice[invId].orEmpty(),
                payments = paymentsByInvoice[invId].orEmpty(),
            )
        }

        PagedResponse(
            items = invoices,
            page = safePage,
            pageSize = safeSize,
            totalCount = allRows.size.toLong(),
        )
    }

    fun getInvoiceDetail(
        invoiceId: String,
        actorRole: StaffRole = StaffRole.OWNER,
    ): Invoice = transaction(database) {
        val invoice = loadInvoiceInTx(invoiceId)
        if (actorRole == StaffRole.RECEPTIONIST) {
            val shiftRow = ShiftsTable.selectAll()
                .where { ShiftsTable.id eq invoice.shiftId }
                .limit(1)
                .firstOrNull()
            if (shiftRow == null || shiftRow[ShiftsTable.status] != ShiftStatus.OPEN.name) {
                throw AppException(
                    status = HttpStatusCode.Forbidden,
                    code = "RBAC_DENIED",
                    messageFa = "دسترسی به فاکتورهای شیفت‌های بسته فقط برای مدیر مجاز است.",
                )
            }
        }
        invoice
    }

    fun voidInvoiceInTx(
        staffId: String,
        invoiceId: String,
        request: VoidInvoiceRequest,
    ): Invoice {
        val reason = request.reason.trim()
        if (reason.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "REASON_REQUIRED",
                messageFa = "ذکر دلیل ابطال فاکتور الزامی است.",
            )
        }

        val existing = loadInvoiceInTx(invoiceId)
        if (existing.status == InvoiceStatus.VOIDED) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "INVOICE_ALREADY_VOIDED",
                messageFa = "این فاکتور قبلاً ابطال شده است.",
            )
        }

        val nowMs = System.currentTimeMillis()

        // 1. Handle PLAN items: block void if any linked subscription already has non-voided check-ins
        val hasPlanItems = existing.items.any { it.itemType == InvoiceItemType.PLAN }
        if (hasPlanItems) {
            val linkedSubs = SubscriptionsTable.selectAll()
                .where { SubscriptionsTable.invoiceId eq invoiceId }
                .map { it[SubscriptionsTable.id] }
            if (linkedSubs.isNotEmpty()) {
                val usedCheckInExists = CheckInsTable.selectAll()
                    .where {
                        (CheckInsTable.subscriptionId inList linkedSubs) and
                            (CheckInsTable.status neq CheckInStatus.VOIDED.name)
                    }
                    .limit(1)
                    .any()
                if (usedCheckInExists) {
                    throw AppException(
                        status = HttpStatusCode.Conflict,
                        code = "SUBSCRIPTION_ALREADY_USED",
                        messageFa = "اشتراک مرتبط با این فاکتور دارای سابقه ورود ثبت‌شده است و قابل ابطال نیست.",
                    )
                }
                SubscriptionsTable.update({ SubscriptionsTable.invoiceId eq invoiceId }) {
                    it[status] = SubscriptionStatus.CANCELED.name
                    it[updatedAtMs] = nowMs
                }
            }
        }

        // 2. Restore stock for PRODUCT items
        for (item in existing.items.filter { it.itemType == InvoiceItemType.PRODUCT }) {
            val product = ProductsTable.selectAll()
                .where { ProductsTable.id eq item.referenceId }
                .limit(1)
                .firstOrNull()
                ?.toProduct()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "PRODUCT_NOT_FOUND",
                    messageFa = "کالای مرتبط با فاکتور یافت نشد.",
                )

            val restoredStock = product.stockQty + item.qty
            ProductsTable.update({ ProductsTable.id eq product.id }) {
                it[stockQty] = restoredStock
                it[updatedAtMs] = nowMs
            }

            InventoryMovementsTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[productId] = product.id
                it[movementType] = InventoryMovementType.VOID_RETURN.name
                it[qtyDelta] = item.qty
                it[unitCostToman] = item.unitCostWacToman
                it[resultingStock] = restoredStock
                it[resultingWac] = product.wacCostToman ?: 0L
                it[referenceType] = "INVOICE"
                it[referenceId] = invoiceId
                it[note] = "برگشت به انبار بابت ابطال ${existing.invoiceNumber}: $reason"
                it[InventoryMovementsTable.staffId] = staffId
                it[createdAtMs] = nowMs
            }
        }

        // 3. Reverse payments & cash/wallet ledgers
        val originalPayments = existing.payments.filter { !it.isReversal }
        val hasCashPayment = originalPayments.any { it.channel == PaymentChannel.CASH }
        val currentOpenShiftId = if (hasCashPayment) ShiftService.requireOpenShiftIdInTx() else null

        var walletDeltaToRestoreToman = 0L
        var creditChargeToman = 0L
        for (p in originalPayments) {
            PaymentsTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[PaymentsTable.invoiceId] = invoiceId
                it[channel] = p.channel.name
                it[amountToman] = p.amountToman
                it[isReversal] = 1
                it[createdAtMs] = nowMs
            }

            if (p.channel == PaymentChannel.CASH && currentOpenShiftId != null) {
                CashLedgerService.appendInTx(
                    shiftId = currentOpenShiftId,
                    entryType = CashLedgerEntryType.VOID_CASH_REFUND_OUT,
                    signedAmountToman = -p.amountToman,
                    referenceType = "INVOICE",
                    referenceId = invoiceId,
                    note = "عودت نقدی ابطال فاکتور ${existing.invoiceNumber}: $reason",
                    staffId = staffId,
                    createdAtMs = nowMs,
                )
            }

            if (p.channel == PaymentChannel.WALLET_DEDUCT) {
                walletDeltaToRestoreToman += p.amountToman
            }
            if (p.channel == PaymentChannel.CREDIT_DEBT) {
                creditChargeToman += p.amountToman
            }
        }

        // If this was a WALLET_TOPUP invoice, reverse credited TOPUP/BONUS entries
        if (existing.invoiceType == InvoiceType.WALLET_TOPUP && existing.memberId != null) {
            val creditedAmountToman = WalletLedgerTable.selectAll()
                .where { WalletLedgerTable.referenceInvoiceId eq invoiceId }
                .sumOf { it[WalletLedgerTable.signedAmountToman] }
            walletDeltaToRestoreToman -= creditedAmountToman
        }

        var unpaidDebtReversedToman = 0L
        var settledCreditRefundedToWalletToman = 0L
        val targetMemberId = existing.memberId
        if ((walletDeltaToRestoreToman != 0L || creditChargeToman > 0L) && targetMemberId != null) {
            val member = MembersTable.selectAll()
                .where { MembersTable.id eq targetMemberId }
                .single()
                .toMember()
            if (creditChargeToman > 0L) {
                val credit = allocateCreditVoidInTx(member, invoiceId, creditChargeToman)
                unpaidDebtReversedToman = credit.unpaidToman
                settledCreditRefundedToWalletToman = credit.settledToman
            }

            val walletAfterDirectReversalToman = Math.addExact(
                member.walletBalanceToman, walletDeltaToRestoreToman,
            ).coerceAtLeast(0L)
            val walletRefunds = listOf(
                (walletAfterDirectReversalToman - member.walletBalanceToman) to
                    "برگشت تراکنش کیف پول بابت ابطال ${existing.invoiceNumber}: $reason",
                settledCreditRefundedToWalletToman to
                    "${SETTLED_CREDIT_VOID_REFUND_NOTE_PREFIX} ${existing.invoiceNumber}",
            ).filter { (amountToman, _) -> amountToman != 0L }

            var walletBalanceToman = member.walletBalanceToman
            for ((index, refund) in walletRefunds.withIndex()) {
                val (amountToman, note) = refund
                walletBalanceToman = Math.addExact(walletBalanceToman, amountToman)
                WalletLedgerTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[memberId] = member.id
                    it[entryType] = WalletLedgerEntryType.REFUND.name
                    it[signedAmountToman] = amountToman
                    it[resultingBalanceToman] = walletBalanceToman
                    it[referenceInvoiceId] = invoiceId
                    it[WalletLedgerTable.note] = note
                    it[WalletLedgerTable.staffId] = staffId
                    it[createdAtMs] = nowMs + index
                }
            }

            val newDebtBalanceToman = member.debtBalanceToman - unpaidDebtReversedToman
            if (unpaidDebtReversedToman > 0L) {
                DebtLedgerTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[memberId] = member.id
                    it[entryType] = DebtLedgerEntryType.VOID_REVERSAL.name
                    it[signedAmountToman] = -unpaidDebtReversedToman
                    it[resultingDebtToman] = newDebtBalanceToman
                    it[paymentChannel] = null
                    it[referenceInvoiceId] = invoiceId
                    it[DebtLedgerTable.shiftId] = existing.shiftId
                    it[note] = "برگشت نسیه بابت ابطال ${existing.invoiceNumber}: $reason"
                    it[DebtLedgerTable.staffId] = staffId
                    it[createdAtMs] = nowMs
                }
            }

            MembersTable.update({ MembersTable.id eq member.id }) {
                if (walletRefunds.isNotEmpty()) it[MembersTable.walletBalanceToman] = walletBalanceToman
                if (unpaidDebtReversedToman > 0L) it[debtBalanceToman] = newDebtBalanceToman
                it[updatedAtMs] = nowMs
            }
        }

        InvoicesTable.update({ InvoicesTable.id eq invoiceId }) {
            it[status] = InvoiceStatus.VOIDED.name
            it[voidReason] = reason
            it[voidedByStaffId] = staffId
            it[voidedAtMs] = nowMs
        }

        if (originalPayments.any { it.channel == PaymentChannel.POS_CARD }) {
            val invoiceShiftStatus = ShiftsTable.selectAll()
                .where { ShiftsTable.id eq existing.shiftId }
                .limit(1)
                .firstOrNull()
                ?.get(ShiftsTable.status)
            if (invoiceShiftStatus == ShiftStatus.OPEN.name) {
                ShiftService.syncShiftExpectedCardInTx(existing.shiftId)
            }
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "INVOICE_VOIDED",
            severity = AuditSeverity.WARNING,
            entityType = "INVOICE",
            entityId = invoiceId,
            description = buildString {
                append("ابطال فاکتور ${existing.invoiceNumber} به دلیل: $reason")
                if (creditChargeToman > 0L) {
                    append("؛ برگشت بدهی پرداخت‌نشده: $unpaidDebtReversedToman تومان")
                    append("؛ بازگشت مبلغ تسویه‌شده به کیف پول: $settledCreditRefundedToWalletToman تومان")
                }
            },
            metadataJson = buildJsonObject {
                put("invoiceNumber", existing.invoiceNumber)
                put("totalPayableToman", existing.totalPayableToman)
                put("reason", reason)
                put("unpaidDebtReversedToman", unpaidDebtReversedToman)
                put("settledCreditRefundedToWalletToman", settledCreditRefundedToWalletToman)
            }.toString(),
            timestampMs = nowMs,
        )

        broadcaster?.emitInvoiceVoided(
            invoiceId = invoiceId,
            invoiceNumber = existing.invoiceNumber,
            invoiceType = existing.invoiceType.name,
            totalPayableToman = existing.totalPayableToman,
            voidedBy = staffId,
            nowMs = nowMs,
        )
        broadcaster?.emitSnapshotInTx(nowMs)

        return loadInvoiceInTx(invoiceId)
    }

    private data class CreditVoidAmounts(val unpaidToman: Long, val settledToman: Long)

    private fun allocateCreditVoidInTx(member: Member, invoiceId: String, creditChargeToman: Long): CreditVoidAmounts {
        val unpaidByInvoice = linkedMapOf<String, Long>()
        var currentMemberDebtToman = 0L
        var chargedOnInvoiceToman = 0L
        var settledOnInvoiceToman = 0L

        fun allocateFifo(amountToman: Long, isSettlement: Boolean) {
            var remainingToman = amountToman
            val charges = unpaidByInvoice.entries.iterator()
            while (remainingToman > 0L && charges.hasNext()) {
                val charge = charges.next()
                val appliedToman = minOf(remainingToman, charge.value)
                if (isSettlement && charge.key == invoiceId) settledOnInvoiceToman += appliedToman
                remainingToman -= appliedToman
                val unpaidToman = charge.value - appliedToman
                if (unpaidToman == 0L) charges.remove() else charge.setValue(unpaidToman)
            }
            if (remainingToman != 0L) debtLedgerMismatch()
        }

        // SQLite rowid follows insertion order even when entries have equal or offset timestamps.
        val ledgerRowId = Column(DebtLedgerTable, "rowid", LongColumnType())
        val entries = DebtLedgerTable.selectAll()
            .where { DebtLedgerTable.memberId eq member.id }
            .orderBy(ledgerRowId, SortOrder.ASC)
        for (entry in entries) {
            val amountToman = entry[DebtLedgerTable.signedAmountToman]
            val reference = entry[DebtLedgerTable.referenceInvoiceId]
            currentMemberDebtToman = Math.addExact(currentMemberDebtToman, amountToman)
            when (entry[DebtLedgerTable.entryType]) {
                DebtLedgerEntryType.CHARGE_CREDIT.name -> {
                    if (reference == null || amountToman <= 0L) debtLedgerMismatch()
                    unpaidByInvoice[reference] = unpaidByInvoice.getOrDefault(reference, 0L) + amountToman
                    if (reference == invoiceId) chargedOnInvoiceToman += amountToman
                }
                DebtLedgerEntryType.SETTLE_PAYMENT.name -> {
                    if (amountToman >= 0L || currentMemberDebtToman < 0L) debtLedgerMismatch()
                    allocateFifo(-amountToman, isSettlement = true)
                }
                DebtLedgerEntryType.VOID_REVERSAL.name -> {
                    if (reference == null || amountToman > 0L || currentMemberDebtToman < 0L) debtLedgerMismatch()
                    val reverseToman = -amountToman
                    val unpaidToman = unpaidByInvoice.getOrDefault(reference, 0L)
                    val appliedToman = minOf(reverseToman, unpaidToman)
                    if (appliedToman == unpaidToman) unpaidByInvoice.remove(reference)
                    else unpaidByInvoice[reference] = unpaidToman - appliedToman

                    // Older voids could consume other unpaid charges. Keep those reductions
                    // in the balance without treating them as money paid by the member.
                    allocateFifo(reverseToman - appliedToman, isSettlement = false)
                }
                else -> debtLedgerMismatch()
            }
        }

        val unpaidOnInvoiceToman = unpaidByInvoice.getOrDefault(invoiceId, 0L)
        if (currentMemberDebtToman != member.debtBalanceToman || chargedOnInvoiceToman != creditChargeToman ||
            unpaidOnInvoiceToman + settledOnInvoiceToman > creditChargeToman
        ) {
            debtLedgerMismatch()
        }
        return CreditVoidAmounts(unpaidOnInvoiceToman, settledOnInvoiceToman)
    }

    private fun debtLedgerMismatch(): Nothing = throw AppException(
        status = HttpStatusCode.Conflict,
        code = "DEBT_LEDGER_MISMATCH",
        messageFa = "مانده بدهی عضو با سوابق دفتر بدهی سازگار نیست و فاکتور ابطال نشد.",
    )

    private fun loadInvoiceInTx(invoiceId: String): Invoice {
        val row = InvoicesTable.selectAll()
            .where { InvoicesTable.id eq invoiceId }
            .limit(1)
            .firstOrNull()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "INVOICE_NOT_FOUND",
                messageFa = "فاکتور مورد نظر یافت نشد.",
            )

        val items = InvoiceItemsTable.selectAll()
            .where { InvoiceItemsTable.invoiceId eq invoiceId }
            .map { it.toInvoiceItem() }
        val payments = PaymentsTable.selectAll()
            .where { PaymentsTable.invoiceId eq invoiceId }
            .orderBy(PaymentsTable.createdAtMs, SortOrder.ASC)
            .map { it.toPayment() }

        return row.toInvoice(items = items, payments = payments)
    }

    companion object {
        const val SETTLED_CREDIT_VOID_REFUND_NOTE_PREFIX =
            "بازگشت مبلغ تسویه‌شده بابت ابطال فاکتور نسیه"

        fun ResultRow.toInvoiceItem(): InvoiceItem = InvoiceItem(
            id = this[InvoiceItemsTable.id],
            invoiceId = this[InvoiceItemsTable.invoiceId],
            itemType = InvoiceItemType.valueOf(this[InvoiceItemsTable.itemType]),
            referenceId = this[InvoiceItemsTable.referenceId],
            description = this[InvoiceItemsTable.description],
            qty = this[InvoiceItemsTable.qty],
            unitPriceToman = this[InvoiceItemsTable.unitPriceToman],
            unitCostWacToman = this[InvoiceItemsTable.unitCostWacToman],
            lineTotalToman = this[InvoiceItemsTable.lineTotalToman],
        )

        fun ResultRow.toPayment(): Payment = Payment(
            id = this[PaymentsTable.id],
            invoiceId = this[PaymentsTable.invoiceId],
            channel = PaymentChannel.valueOf(this[PaymentsTable.channel]),
            amountToman = this[PaymentsTable.amountToman],
            isReversal = this[PaymentsTable.isReversal] == 1,
            createdAtMs = this[PaymentsTable.createdAtMs],
        )

        fun ResultRow.toInvoice(
            items: List<InvoiceItem> = emptyList(),
            payments: List<Payment> = emptyList(),
        ): Invoice = Invoice(
            id = this[InvoicesTable.id],
            invoiceNumber = this[InvoicesTable.invoiceNumber],
            invoiceType = InvoiceType.valueOf(this[InvoicesTable.invoiceType]),
            memberId = this[InvoicesTable.memberId],
            shiftId = this[InvoicesTable.shiftId],
            staffId = this[InvoicesTable.staffId],
            subtotalToman = this[InvoicesTable.subtotalToman],
            discountToman = this[InvoicesTable.discountToman],
            totalPayableToman = this[InvoicesTable.totalPayableToman],
            totalCogsToman = this[InvoicesTable.totalCogsToman],
            status = InvoiceStatus.valueOf(this[InvoicesTable.status]),
            voidReason = this[InvoicesTable.voidReason],
            voidedByStaffId = this[InvoicesTable.voidedByStaffId],
            voidedAtMs = this[InvoicesTable.voidedAtMs],
            createdAtMs = this[InvoicesTable.createdAtMs],
            items = items,
            payments = payments,
        )
    }
}
