package com.gympro.app.feature.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.calculator.WacInventoryCalculator
import com.gympro.domain.calculator.WacStockInResult
import com.gympro.domain.dto.AdjustInventoryRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.StockInRequest
import com.gympro.domain.dto.UpdateProductRequest
import com.gympro.domain.model.InventoryMovement
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.Product
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.PosRepository
import com.gympro.domain.repository.ProductRepository
import com.gympro.domain.validation.IranianInputValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PosTab(val labelFa: String) {
    REGISTER("فروش"),
    INVENTORY("انبار و موجودی"),
    INVOICES("فاکتورها"),
}

data class PosCartLine(
    val product: Product,
    val qty: Int,
) {
    val lineTotalToman: Long get() = qty.toLong() * product.salePriceToman
}

data class PosUiState(
    val activeTab: PosTab = PosTab.REGISTER,
    val products: List<Product> = emptyList(),
    val isLoadingProducts: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,

    // Register tab
    val catalogQuery: String = "",
    val selectedCategory: String? = null,
    val cartLines: List<PosCartLine> = emptyList(),
    val selectedMember: Member? = null,
    val discountInput: String = "0",
    val paymentRows: List<PaymentSplitDto> = emptyList(),
    val draftChannel: PaymentChannel = PaymentChannel.CASH,
    val draftAmountInput: String = "",
    val showMemberPicker: Boolean = false,
    val memberSearchQuery: String = "",
    val memberResults: List<MemberSummaryDto> = emptyList(),
    val isLoadingMembers: Boolean = false,

    // Inventory tab
    val inventoryQuery: String = "",
    val lowStockOnly: Boolean = false,
    val showInactiveProducts: Boolean = false,
    val showProductDialog: Boolean = false,
    val editingProduct: Product? = null,
    val formSku: String = "",
    val formName: String = "",
    val formCategory: String = "DRINK",
    val formSalePrice: String = "",
    val formInitialQty: String = "0",
    val formInitialCost: String = "0",
    val formMinAlert: String = "5",
    val formIsActive: Boolean = true,
    val formSkuError: String? = null,
    val formNameError: String? = null,
    val formSalePriceError: String? = null,

    val stockInTarget: Product? = null,
    val stockInQtyInput: String = "",
    val stockInCostInput: String = "",
    val stockInNoteInput: String = "",
    val stockInQtyError: String? = null,
    val stockInCostError: String? = null,

    val adjustTarget: Product? = null,
    val adjustType: InventoryMovementType = InventoryMovementType.ADJUSTMENT,
    val adjustDeltaInput: String = "",
    val adjustNoteInput: String = "",
    val adjustDeltaError: String? = null,
    val adjustNoteError: String? = null,

    val movementsTarget: Product? = null,
    val movements: List<InventoryMovement> = emptyList(),
    val isLoadingMovements: Boolean = false,

    // Invoices tab
    val invoices: List<Invoice> = emptyList(),
    val isLoadingInvoices: Boolean = false,
    val invoiceStatusFilter: InvoiceStatus? = null,
    val selectedInvoice: Invoice? = null,
    val voidTargetInvoice: Invoice? = null,
    val voidReasonInput: String = "",
    val voidReasonError: String? = null,
    val showVoidInvoiceConfirmStep: Boolean = false,
) {
    val subtotalToman: Long
        get() = cartLines.sumOf { it.lineTotalToman }

    val discountToman: Long
        get() = (discountInput.toLongOrNull() ?: 0L).coerceIn(0L, subtotalToman)

    val totalPayableToman: Long
        get() = (subtotalToman - discountToman).coerceAtLeast(0L)

    val paidToman: Long
        get() = paymentRows.sumOf { it.amountToman }

    val remainingToPayToman: Long
        get() = (totalPayableToman - paidToman).coerceAtLeast(0L)

    val totalCartItems: Int
        get() = cartLines.sumOf { it.qty }
}

class PosViewModel(
    private val productRepository: ProductRepository,
    private val posRepository: PosRepository,
    private val memberRepository: MemberRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosUiState())
    val uiState: StateFlow<PosUiState> = _uiState.asStateFlow()

    private var pendingCheckout: Pair<PosCheckoutRequest, String>? = null

    fun loadInitial(canSeeInventory: Boolean) {
        loadProducts(includeInactive = canSeeInventory && _uiState.value.showInactiveProducts)
        loadInvoices()
    }

    fun selectTab(tab: PosTab, canSeeInventory: Boolean) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null) }
        when (tab) {
            PosTab.REGISTER -> loadProducts(includeInactive = false)
            PosTab.INVENTORY -> if (canSeeInventory) loadProducts(includeInactive = _uiState.value.showInactiveProducts)
            PosTab.INVOICES -> loadInvoices()
        }
    }

    fun loadProducts(includeInactive: Boolean = _uiState.value.activeTab == PosTab.INVENTORY && _uiState.value.showInactiveProducts) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingProducts = true) }
            productRepository.listProducts(activeOnly = !includeInactive).fold(
                onSuccess = { items ->
                    _uiState.update { state ->
                        val updatedCart = state.cartLines.mapNotNull { line ->
                            val fresh = items.firstOrNull { it.id == line.product.id }
                            if (fresh == null || !fresh.isActive || fresh.stockQty <= 0) {
                                null
                            } else {
                                line.copy(product = fresh, qty = line.qty.coerceAtMost(fresh.stockQty))
                            }
                        }
                        state.copy(
                            products = items,
                            cartLines = updatedCart,
                            isLoadingProducts = false,
                        )
                    }
                    syncDraftAmountWithRemaining()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingProducts = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    // --- Register Tab ---

    fun onCatalogQueryChange(q: String) {
        _uiState.update { it.copy(catalogQuery = IranianInputValidator.normalizeDigits(q)) }
    }

    fun onSelectCategory(category: String?) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun addToCart(product: Product) {
        if (!product.isActive || product.stockQty <= 0) return
        _uiState.update { state ->
            val existing = state.cartLines.firstOrNull { it.product.id == product.id }
            val nextCart = if (existing == null) {
                state.cartLines + PosCartLine(product = product, qty = 1)
            } else if (existing.qty < product.stockQty) {
                state.cartLines.map {
                    if (it.product.id == product.id) it.copy(qty = it.qty + 1, product = product) else it
                }
            } else {
                return@update state.copy(
                    errorMessage = "حداکثر موجودی کالای «${product.name}» (${product.stockQty.formatFa()}) در سبد قرار دارد.",
                )
            }
            state.copy(cartLines = nextCart, errorMessage = null)
        }
        reconcilePaymentsAfterCartChange()
    }

    fun incrementCart(productId: String) {
        val product = _uiState.value.cartLines.firstOrNull { it.product.id == productId }?.product ?: return
        addToCart(product)
    }

    fun decrementCart(productId: String) {
        _uiState.update { state ->
            val nextCart = state.cartLines.mapNotNull { line ->
                if (line.product.id != productId) {
                    line
                } else if (line.qty > 1) {
                    line.copy(qty = line.qty - 1)
                } else {
                    null
                }
            }
            state.copy(cartLines = nextCart, errorMessage = null)
        }
        reconcilePaymentsAfterCartChange()
    }

    fun removeCartLine(productId: String) {
        _uiState.update { state ->
            state.copy(cartLines = state.cartLines.filterNot { it.product.id == productId })
        }
        reconcilePaymentsAfterCartChange()
    }

    fun clearCart() {
        _uiState.update {
            it.copy(
                cartLines = emptyList(),
                discountInput = "0",
                paymentRows = emptyList(),
                draftAmountInput = "",
            )
        }
    }

    fun onDiscountChange(value: String) {
        val sanitized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(discountInput = sanitized, errorMessage = null) }
        reconcilePaymentsAfterCartChange()
    }

    fun openMemberPicker() {
        _uiState.update { it.copy(showMemberPicker = true, memberSearchQuery = "") }
        searchMembersForPos("")
    }

    fun dismissMemberPicker() {
        _uiState.update { it.copy(showMemberPicker = false) }
    }

    fun onMemberSearchQueryChange(q: String) {
        val normalized = IranianInputValidator.normalizeDigits(q)
        _uiState.update { it.copy(memberSearchQuery = normalized) }
        searchMembersForPos(normalized)
    }

    private fun searchMembersForPos(query: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMembers = true) }
            memberRepository.searchMembers(query = query, page = 1, pageSize = 25).fold(
                onSuccess = { page ->
                    _uiState.update { it.copy(memberResults = page.items, isLoadingMembers = false) }
                },
                onFailure = {
                    _uiState.update { it.copy(isLoadingMembers = false) }
                },
            )
        }
    }

    fun selectMemberForPos(member: Member?) {
        _uiState.update { state ->
            val cleanedRows = if (member == null) {
                state.paymentRows.filterNot {
                    it.channel == PaymentChannel.WALLET_DEDUCT || it.channel == PaymentChannel.CREDIT_DEBT
                }
            } else {
                state.paymentRows
            }
            val cleanedChannel = if (member == null &&
                (state.draftChannel == PaymentChannel.WALLET_DEDUCT || state.draftChannel == PaymentChannel.CREDIT_DEBT)
            ) {
                PaymentChannel.CASH
            } else {
                state.draftChannel
            }
            state.copy(
                selectedMember = member,
                showMemberPicker = false,
                paymentRows = cleanedRows,
                draftChannel = cleanedChannel,
            )
        }
        syncDraftAmountWithRemaining()
    }

    fun onSelectDraftChannel(channel: PaymentChannel) {
        _uiState.update { it.copy(draftChannel = channel, errorMessage = null) }
    }

    fun onDraftAmountChange(value: String) {
        val sanitized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(draftAmountInput = sanitized, errorMessage = null) }
    }

    fun addPaymentRow() {
        val state = _uiState.value
        val amount = state.draftAmountInput.toLongOrNull() ?: 0L
        if (amount <= 0L) {
            _uiState.update { it.copy(errorMessage = "مبلغ پرداخت باید بیشتر از صفر باشد.") }
            return
        }
        if (amount > state.remainingToPayToman) {
            _uiState.update { it.copy(errorMessage = "مبلغ وارد شده از باقیمانده فاکتور (${state.remainingToPayToman.formatToman()}) بیشتر است.") }
            return
        }
        if ((state.draftChannel == PaymentChannel.WALLET_DEDUCT || state.draftChannel == PaymentChannel.CREDIT_DEBT) &&
            state.selectedMember == null
        ) {
            _uiState.update { it.copy(errorMessage = "برای پرداخت با کیف پول یا نسیه ابتدا عضو را انتخاب کنید.") }
            return
        }
        val member = state.selectedMember
        if (member != null && state.draftChannel == PaymentChannel.WALLET_DEDUCT) {
            val existingWallet = state.paymentRows
                .filter { it.channel == PaymentChannel.WALLET_DEDUCT }
                .sumOf { it.amountToman }
            if (existingWallet + amount > member.walletBalanceToman) {
                _uiState.update {
                    it.copy(errorMessage = "موجودی کیف پول (${member.walletBalanceToman.formatToman()}) کافی نیست.")
                }
                return
            }
        }
        if (member != null && state.draftChannel == PaymentChannel.CREDIT_DEBT) {
            val existingCredit = state.paymentRows
                .filter { it.channel == PaymentChannel.CREDIT_DEBT }
                .sumOf { it.amountToman }
            if (member.debtBalanceToman + existingCredit + amount > member.creditDebtLimitToman) {
                val available = (member.creditDebtLimitToman - member.debtBalanceToman).coerceAtLeast(0L)
                _uiState.update {
                    it.copy(
                        errorMessage = "سقف اعتبار نسیه کافی نیست. اعتبار باقیمانده: ${available.formatToman()}",
                    )
                }
                return
            }
        }

        _uiState.update { curr ->
            val existingIdx = curr.paymentRows.indexOfFirst { it.channel == curr.draftChannel }
            val nextRows = if (existingIdx >= 0) {
                curr.paymentRows.mapIndexed { idx, row ->
                    if (idx == existingIdx) row.copy(amountToman = row.amountToman + amount) else row
                }
            } else {
                curr.paymentRows + PaymentSplitDto(channel = curr.draftChannel, amountToman = amount)
            }
            curr.copy(paymentRows = nextRows, errorMessage = null)
        }
        syncDraftAmountWithRemaining()
    }

    fun removePaymentRow(index: Int) {
        _uiState.update { state ->
            state.copy(paymentRows = state.paymentRows.filterIndexed { i, _ -> i != index })
        }
        syncDraftAmountWithRemaining()
    }

    fun fillRemainingAndCheckout(onShiftUpdated: () -> Unit) {
        val state = _uiState.value
        if (state.isSubmitting) return
        if (state.cartLines.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "سبد خرید خالی است.") }
            return
        }
        if (state.remainingToPayToman > 0L) {
            val amount = state.remainingToPayToman
            if ((state.draftChannel == PaymentChannel.WALLET_DEDUCT || state.draftChannel == PaymentChannel.CREDIT_DEBT) &&
                state.selectedMember == null
            ) {
                _uiState.update { it.copy(errorMessage = "برای پرداخت با کیف پول یا نسیه ابتدا عضو را انتخاب کنید.") }
                return
            }
            val member = state.selectedMember
            if (member != null && state.draftChannel == PaymentChannel.WALLET_DEDUCT) {
                val existingWallet = state.paymentRows
                    .filter { it.channel == PaymentChannel.WALLET_DEDUCT }
                    .sumOf { it.amountToman }
                if (existingWallet + amount > member.walletBalanceToman) {
                    _uiState.update {
                        it.copy(errorMessage = "موجودی کیف پول (${member.walletBalanceToman.formatToman()}) کافی نیست.")
                    }
                    return
                }
            }
            if (member != null && state.draftChannel == PaymentChannel.CREDIT_DEBT) {
                val existingCredit = state.paymentRows
                    .filter { it.channel == PaymentChannel.CREDIT_DEBT }
                    .sumOf { it.amountToman }
                if (member.debtBalanceToman + existingCredit + amount > member.creditDebtLimitToman) {
                    val available = (member.creditDebtLimitToman - member.debtBalanceToman).coerceAtLeast(0L)
                    _uiState.update {
                        it.copy(
                            errorMessage = "سقف اعتبار نسیه کافی نیست. اعتبار باقیمانده: ${available.formatToman()}",
                        )
                    }
                    return
                }
            }
            _uiState.update { curr ->
                val existingIdx = curr.paymentRows.indexOfFirst { it.channel == curr.draftChannel }
                val nextRows = if (existingIdx >= 0) {
                    curr.paymentRows.mapIndexed { idx, row ->
                        if (idx == existingIdx) row.copy(amountToman = row.amountToman + amount) else row
                    }
                } else {
                    curr.paymentRows + PaymentSplitDto(channel = curr.draftChannel, amountToman = amount)
                }
                curr.copy(paymentRows = nextRows, draftAmountInput = "0")
            }
        }
        submitCheckout(onShiftUpdated)
    }

    fun submitCheckout(onShiftUpdated: () -> Unit) {
        val state = _uiState.value
        if (state.isSubmitting) return
        if (state.cartLines.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "سبد خرید خالی است.") }
            return
        }
        if (state.paidToman != state.totalPayableToman) {
            _uiState.update { it.copy(errorMessage = "مجموع مبالغ پرداختی باید با مبلغ قابل پرداخت برابر باشد.") }
            return
        }

        val request = PosCheckoutRequest(
            memberId = state.selectedMember?.id,
            items = state.cartLines.map { PosCheckoutItemRequest(productId = it.product.id, qty = it.qty) },
            discountToman = state.discountToman,
            payments = state.paymentRows,
        )

        val key = pendingCheckout?.takeIf { it.first == request }?.second
            ?: IdempotencyKeyGenerator.newUuidV4()
        pendingCheckout = request to key
        _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
        viewModelScope.launch {
            posRepository.checkout(
                request = request,
                idempotencyKey = key,
            ).fold(
                onSuccess = { invoice ->
                    pendingCheckout = null
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            cartLines = emptyList(),
                            selectedMember = null,
                            discountInput = "0",
                            paymentRows = emptyList(),
                            draftAmountInput = "",
                            successMessage = "فاکتور ${invoice.invoiceNumber} به مبلغ ${invoice.totalPayableToman.formatToman()} ثبت شد.",
                        )
                    }
                    loadProducts(includeInactive = false)
                    loadInvoices()
                    onShiftUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    private fun reconcilePaymentsAfterCartChange() {
        _uiState.update { state ->
            if (state.paidToman > state.totalPayableToman) {
                state.copy(paymentRows = emptyList())
            } else {
                state
            }
        }
        syncDraftAmountWithRemaining()
    }

    private fun syncDraftAmountWithRemaining() {
        _uiState.update { state ->
            val rem = state.remainingToPayToman
            state.copy(draftAmountInput = if (rem > 0L) rem.toString() else "")
        }
    }

    // --- Inventory Tab ---

    fun onInventoryQueryChange(q: String) {
        _uiState.update { it.copy(inventoryQuery = IranianInputValidator.normalizeDigits(q)) }
    }

    fun onToggleLowStockOnly() {
        _uiState.update { it.copy(lowStockOnly = !it.lowStockOnly) }
    }

    fun onToggleShowInactive() {
        val next = !_uiState.value.showInactiveProducts
        _uiState.update { it.copy(showInactiveProducts = next) }
        loadProducts(includeInactive = next)
    }

    fun openCreateProductDialog() {
        _uiState.update {
            it.copy(
                showProductDialog = true,
                editingProduct = null,
                formSku = "",
                formName = "",
                formCategory = "DRINK",
                formSalePrice = "",
                formInitialQty = "0",
                formInitialCost = "0",
                formMinAlert = "5",
                formIsActive = true,
                formSkuError = null,
                formNameError = null,
                formSalePriceError = null,
                errorMessage = null,
            )
        }
    }

    fun openEditProductDialog(product: Product) {
        _uiState.update {
            it.copy(
                showProductDialog = true,
                editingProduct = product,
                formSku = product.sku,
                formName = product.name,
                formCategory = product.category,
                formSalePrice = product.salePriceToman.toString(),
                formInitialQty = product.stockQty.toString(),
                formInitialCost = (product.wacCostToman ?: 0L).toString(),
                formMinAlert = product.minStockAlert.toString(),
                formIsActive = product.isActive,
                formSkuError = null,
                formNameError = null,
                formSalePriceError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissProductDialog() {
        _uiState.update {
            it.copy(
                showProductDialog = false,
                editingProduct = null,
                formSkuError = null,
                formNameError = null,
                formSalePriceError = null,
            )
        }
    }

    fun updateProductForm(
        sku: String? = null,
        name: String? = null,
        category: String? = null,
        salePrice: String? = null,
        initialQty: String? = null,
        initialCost: String? = null,
        minAlert: String? = null,
        isActive: Boolean? = null,
    ) {
        _uiState.update { s ->
            s.copy(
                formSku = sku?.let { IranianInputValidator.normalizeDigits(it) } ?: s.formSku,
                formName = name ?: s.formName,
                formCategory = category ?: s.formCategory,
                formSalePrice = salePrice?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: s.formSalePrice,
                formInitialQty = initialQty?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: s.formInitialQty,
                formInitialCost = initialCost?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: s.formInitialCost,
                formMinAlert = minAlert?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: s.formMinAlert,
                formIsActive = isActive ?: s.formIsActive,
                formSkuError = if (sku != null) null else s.formSkuError,
                formNameError = if (name != null) null else s.formNameError,
                formSalePriceError = if (salePrice != null) null else s.formSalePriceError,
            )
        }
    }

    fun saveProduct() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val editing = state.editingProduct
        val sku = state.formSku.trim()
        val name = state.formName.trim()
        val salePrice = state.formSalePrice.toLongOrNull()
        val minAlert = state.formMinAlert.toIntOrNull() ?: 5

        val skuErr = if (editing == null && sku.isEmpty()) "کد کالا (SKU) الزامی است." else null
        val nameErr = if (name.isEmpty()) "نام کالا الزامی است." else null
        val priceErr = if (salePrice == null || salePrice < 0L) "قیمت فروش معتبر وارد کنید." else null

        if (skuErr != null || nameErr != null || priceErr != null) {
            _uiState.update {
                it.copy(
                    formSkuError = skuErr,
                    formNameError = nameErr,
                    formSalePriceError = priceErr,
                )
            }
            return
        }
        val validSalePrice = salePrice ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val result = if (editing == null) {
                val initQty = state.formInitialQty.toIntOrNull() ?: 0
                val initCost = state.formInitialCost.toLongOrNull() ?: 0L
                productRepository.createProduct(
                    request = CreateProductRequest(
                        sku = sku,
                        name = name,
                        category = state.formCategory,
                        salePriceToman = validSalePrice,
                        initialStockQty = initQty,
                        initialUnitCostToman = initCost,
                        minStockAlert = minAlert,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
            } else {
                productRepository.updateProduct(
                    productId = editing.id,
                    request = UpdateProductRequest(
                        name = name,
                        category = state.formCategory,
                        salePriceToman = validSalePrice,
                        minStockAlert = minAlert,
                        isActive = state.formIsActive,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
            }

            result.fold(
                onSuccess = { saved ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            showProductDialog = false,
                            editingProduct = null,
                            formSkuError = null,
                            formNameError = null,
                            formSalePriceError = null,
                            successMessage = "کالای «${saved.name}» ذخیره شد.",
                        )
                    }
                    loadProducts(includeInactive = _uiState.value.showInactiveProducts)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun openStockInDialog(product: Product) {
        _uiState.update {
            it.copy(
                stockInTarget = product,
                stockInQtyInput = "",
                stockInCostInput = if ((product.lastCostToman ?: 0L) > 0L) product.lastCostToman.toString() else "",
                stockInNoteInput = "",
                stockInQtyError = null,
                stockInCostError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissStockInDialog() {
        _uiState.update {
            it.copy(
                stockInTarget = null,
                stockInQtyError = null,
                stockInCostError = null,
            )
        }
    }

    fun updateStockInForm(qty: String? = null, cost: String? = null, note: String? = null) {
        _uiState.update { s ->
            s.copy(
                stockInQtyInput = qty?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: s.stockInQtyInput,
                stockInCostInput = cost?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: s.stockInCostInput,
                stockInNoteInput = note ?: s.stockInNoteInput,
                stockInQtyError = if (qty != null) null else s.stockInQtyError,
                stockInCostError = if (cost != null) null else s.stockInCostError,
            )
        }
    }

    fun previewStockInWac(): WacStockInResult? {
        val state = _uiState.value
        val p = state.stockInTarget ?: return null
        val qty = state.stockInQtyInput.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val cost = state.stockInCostInput.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        return WacInventoryCalculator.calculateStockIn(
            currentStock = p.stockQty,
            currentWacToman = p.wacCostToman ?: 0L,
            qtyAdded = qty,
            unitPurchaseCostToman = cost,
        )
    }

    fun submitStockIn() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val product = state.stockInTarget ?: return
        val qty = state.stockInQtyInput.toIntOrNull()
        val cost = state.stockInCostInput.toLongOrNull()

        val qtyErr = if (qty == null || qty <= 0) "تعداد ورودی باید بزرگ‌تر از صفر باشد." else null
        val costErr = if (cost == null || cost < 0L) "فی خرید معتبر وارد کنید." else null

        if (qtyErr != null || costErr != null) {
            _uiState.update { it.copy(stockInQtyError = qtyErr, stockInCostError = costErr) }
            return
        }
        val validQty = qty ?: return
        val validCost = cost ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            productRepository.stockIn(
                productId = product.id,
                request = StockInRequest(
                    qtyAdded = validQty,
                    unitPurchaseCostToman = validCost,
                    note = state.stockInNoteInput.trim(),
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            stockInTarget = null,
                            stockInQtyError = null,
                            stockInCostError = null,
                            successMessage = "موجودی ${updated.name} به ${updated.stockQty.formatFa()} افزایش یافت.",
                        )
                    }
                    loadProducts(includeInactive = _uiState.value.showInactiveProducts)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun openAdjustDialog(product: Product) {
        _uiState.update {
            it.copy(
                adjustTarget = product,
                adjustType = InventoryMovementType.ADJUSTMENT,
                adjustDeltaInput = "",
                adjustNoteInput = "",
                adjustDeltaError = null,
                adjustNoteError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissAdjustDialog() {
        _uiState.update {
            it.copy(
                adjustTarget = null,
                adjustDeltaError = null,
                adjustNoteError = null,
            )
        }
    }

    fun updateAdjustForm(
        type: InventoryMovementType? = null,
        delta: String? = null,
        note: String? = null,
    ) {
        _uiState.update { s ->
            val sanitizedDelta = delta?.let { raw ->
                IranianInputValidator.normalizeDigits(raw).filterIndexed { idx, ch ->
                    ch.isDigit() || (idx == 0 && (ch == '-' || ch == '+'))
                }
            } ?: s.adjustDeltaInput
            s.copy(
                adjustType = type ?: s.adjustType,
                adjustDeltaInput = sanitizedDelta,
                adjustNoteInput = note ?: s.adjustNoteInput,
                adjustDeltaError = if (delta != null) null else s.adjustDeltaError,
                adjustNoteError = if (note != null) null else s.adjustNoteError,
            )
        }
    }

    fun submitAdjust() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val product = state.adjustTarget ?: return
        val rawDelta = state.adjustDeltaInput.toIntOrNull()
        val note = state.adjustNoteInput.trim()

        val deltaErr = if (rawDelta == null || rawDelta == 0) "مقدار تغییر غیرصفر وارد کنید." else null
        val noteErr = if (note.isEmpty()) "ذکر علت تعدیل الزامی است." else null

        if (deltaErr != null || noteErr != null) {
            _uiState.update { it.copy(adjustDeltaError = deltaErr, adjustNoteError = noteErr) }
            return
        }
        val validRawDelta = rawDelta ?: return
        val effectiveDelta = if (state.adjustType == InventoryMovementType.WASTE && validRawDelta > 0) -validRawDelta else validRawDelta

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            productRepository.adjustInventory(
                productId = product.id,
                request = AdjustInventoryRequest(
                    qtyDelta = effectiveDelta,
                    movementType = state.adjustType,
                    note = note,
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            adjustTarget = null,
                            adjustDeltaError = null,
                            adjustNoteError = null,
                            successMessage = "موجودی ${updated.name} به ${updated.stockQty.formatFa()} اصلاح شد.",
                        )
                    }
                    loadProducts(includeInactive = _uiState.value.showInactiveProducts)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun openMovementsDialog(product: Product) {
        _uiState.update {
            it.copy(
                movementsTarget = product,
                movements = emptyList(),
                isLoadingMovements = true,
            )
        }
        viewModelScope.launch {
            productRepository.listMovements(productId = product.id, page = 1, pageSize = 30).fold(
                onSuccess = { page ->
                    _uiState.update { it.copy(movements = page.items, isLoadingMovements = false) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingMovements = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun dismissMovementsDialog() {
        _uiState.update { it.copy(movementsTarget = null, movements = emptyList()) }
    }

    // --- Invoices Tab ---

    fun onInvoiceStatusFilterChange(status: InvoiceStatus?) {
        _uiState.update { it.copy(invoiceStatusFilter = status) }
        loadInvoices()
    }

    fun loadInvoices() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingInvoices = true) }
            posRepository.listInvoices(
                status = _uiState.value.invoiceStatusFilter,
                page = 1,
                pageSize = 50,
            ).fold(
                onSuccess = { page ->
                    _uiState.update { it.copy(invoices = page.items, isLoadingInvoices = false) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingInvoices = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openInvoiceDetail(invoice: Invoice) {
        _uiState.update { it.copy(selectedInvoice = invoice) }
        viewModelScope.launch {
            posRepository.getInvoiceDetail(invoice.id).onSuccess { fresh ->
                _uiState.update { state ->
                    if (state.selectedInvoice?.id == invoice.id) {
                        state.copy(selectedInvoice = fresh)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun dismissInvoiceDetail() {
        _uiState.update { it.copy(selectedInvoice = null) }
    }

    fun openVoidInvoiceDialog(invoice: Invoice) {
        _uiState.update {
            it.copy(
                voidTargetInvoice = invoice,
                voidReasonInput = "",
                voidReasonError = null,
                showVoidInvoiceConfirmStep = false,
                errorMessage = null,
            )
        }
    }

    fun dismissVoidInvoiceDialog() {
        _uiState.update {
            it.copy(
                voidTargetInvoice = null,
                voidReasonInput = "",
                voidReasonError = null,
                showVoidInvoiceConfirmStep = false,
            )
        }
    }

    fun onVoidReasonChange(reason: String) {
        _uiState.update { it.copy(voidReasonInput = reason, voidReasonError = null) }
    }

    fun requestVoidInvoiceConfirmation() {
        val reason = _uiState.value.voidReasonInput.trim()
        if (reason.isEmpty()) {
            _uiState.update { it.copy(voidReasonError = "ذکر دلیل ابطال فاکتور الزامی است.") }
            return
        }
        _uiState.update { it.copy(voidReasonError = null, showVoidInvoiceConfirmStep = true) }
    }

    fun dismissVoidInvoiceConfirmation() {
        _uiState.update { it.copy(showVoidInvoiceConfirmStep = false) }
    }

    fun confirmVoidInvoice(onShiftUpdated: () -> Unit) {
        val state = _uiState.value
        if (state.isSubmitting) return
        val target = state.voidTargetInvoice ?: return
        val reason = state.voidReasonInput.trim()
        if (reason.isEmpty()) {
            _uiState.update {
                it.copy(
                    voidReasonError = "ذکر دلیل ابطال فاکتور الزامی است.",
                    showVoidInvoiceConfirmStep = false,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            posRepository.voidInvoice(
                invoiceId = target.id,
                reason = reason,
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { voided ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            voidTargetInvoice = null,
                            voidReasonInput = "",
                            voidReasonError = null,
                            showVoidInvoiceConfirmStep = false,
                            selectedInvoice = voided,
                            successMessage = "فاکتور ${voided.invoiceNumber} با موفقیت ابطال شد و موجودی/تراکنش‌ها برگشت خورد.",
                        )
                    }
                    loadInvoices()
                    loadProducts(includeInactive = _uiState.value.showInactiveProducts)
                    onShiftUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            showVoidInvoiceConfirmStep = false,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }
}
