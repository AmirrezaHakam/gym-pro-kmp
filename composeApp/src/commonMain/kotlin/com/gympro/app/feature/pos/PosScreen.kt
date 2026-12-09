package com.gympro.app.feature.pos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.format.productCategoryLabelFa
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.Product
import com.gympro.domain.model.StaffRole
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    viewModel: PosViewModel,
    actorRole: StaffRole,
    expanded: Boolean,
    onShiftRefreshNeeded: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canManageInventory = RbacPolicy.hasPermission(actorRole, Permission.MANAGE_PRODUCTS) ||
        RbacPolicy.hasPermission(actorRole, Permission.ADJUST_INVENTORY)
    val canVoidInvoice = RbacPolicy.hasPermission(actorRole, Permission.VOID_INVOICE)

    val visibleTabs = remember(canManageInventory) {
        if (canManageInventory) {
            listOf(PosTab.REGISTER, PosTab.INVENTORY, PosTab.INVOICES)
        } else {
            listOf(PosTab.REGISTER, PosTab.INVOICES)
        }
    }
    val activeTab = if (state.activeTab in visibleTabs) state.activeTab else PosTab.REGISTER

    var showMobileCartSheet by remember { mutableStateOf(false) }

    LaunchedEffect(canManageInventory) {
        viewModel.loadInitial(canManageInventory)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = visibleTabs.indexOf(activeTab).coerceAtLeast(0),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            visibleTabs.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { viewModel.selectTab(tab, canManageInventory) },
                    text = { Text(tab.labelFa) },
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.errorMessage?.let {
                InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearMessages)
            }
            state.successMessage?.let {
                InlineMessageBanner(message = it, isError = false, onDismiss = viewModel::clearMessages)
            }

            when (activeTab) {
                PosTab.REGISTER -> {
                    if (expanded) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            PosCatalogPane(
                                state = state,
                                onQueryChange = viewModel::onCatalogQueryChange,
                                onSelectCategory = viewModel::onSelectCategory,
                                onAddProduct = viewModel::addToCart,
                                onRefresh = { viewModel.loadProducts(includeInactive = false) },
                                modifier = Modifier.weight(0.58f).fillMaxHeight(),
                            )
                            PosCartCheckoutCard(
                                state = state,
                                onIncrement = viewModel::incrementCart,
                                onDecrement = viewModel::decrementCart,
                                onRemoveLine = viewModel::removeCartLine,
                                onClearCart = viewModel::clearCart,
                                onOpenMemberPicker = viewModel::openMemberPicker,
                                onClearMember = { viewModel.selectMemberForPos(null) },
                                onDiscountChange = viewModel::onDiscountChange,
                                onSelectChannel = viewModel::onSelectDraftChannel,
                                onDraftAmountChange = viewModel::onDraftAmountChange,
                                onAddPaymentRow = viewModel::addPaymentRow,
                                onRemovePaymentRow = viewModel::removePaymentRow,
                                onQuickPayAll = { viewModel.fillRemainingAndCheckout(onShiftRefreshNeeded) },
                                onSubmitCheckout = { viewModel.submitCheckout(onShiftRefreshNeeded) },
                                modifier = Modifier.weight(0.42f).fillMaxHeight(),
                            )
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            PosCatalogPane(
                                state = state,
                                onQueryChange = viewModel::onCatalogQueryChange,
                                onSelectCategory = viewModel::onSelectCategory,
                                onAddProduct = viewModel::addToCart,
                                onRefresh = { viewModel.loadProducts(includeInactive = false) },
                                bottomPaddingDp = if (state.cartLines.isNotEmpty()) 80 else 0,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (state.cartLines.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    shadowElevation = 6.dp,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showMobileCartSheet = true }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Default.ShoppingCart, contentDescription = null)
                                            Text(
                                                text = "سبد خرید (${state.totalCartItems} عدد)",
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        Text(
                                            text = "${state.totalPayableToman.formatToman()} • پرداخت",
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }

                        if (showMobileCartSheet) {
                            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                            ModalBottomSheet(
                                onDismissRequest = { showMobileCartSheet = false },
                                sheetState = sheetState,
                            ) {
                                PosCartCheckoutCard(
                                    state = state,
                                    onIncrement = viewModel::incrementCart,
                                    onDecrement = viewModel::decrementCart,
                                    onRemoveLine = viewModel::removeCartLine,
                                    onClearCart = {
                                        viewModel.clearCart()
                                        showMobileCartSheet = false
                                    },
                                    onOpenMemberPicker = viewModel::openMemberPicker,
                                    onClearMember = { viewModel.selectMemberForPos(null) },
                                    onDiscountChange = viewModel::onDiscountChange,
                                    onSelectChannel = viewModel::onSelectDraftChannel,
                                    onDraftAmountChange = viewModel::onDraftAmountChange,
                                    onAddPaymentRow = viewModel::addPaymentRow,
                                    onRemovePaymentRow = viewModel::removePaymentRow,
                                    onQuickPayAll = {
                                        viewModel.fillRemainingAndCheckout {
                                            showMobileCartSheet = false
                                            onShiftRefreshNeeded()
                                        }
                                    },
                                    onSubmitCheckout = {
                                        viewModel.submitCheckout {
                                            showMobileCartSheet = false
                                            onShiftRefreshNeeded()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }

                PosTab.INVENTORY -> {
                    InventoryManagementPane(
                        state = state,
                        onQueryChange = viewModel::onInventoryQueryChange,
                        onToggleLowStock = viewModel::onToggleLowStockOnly,
                        onToggleShowInactive = viewModel::onToggleShowInactive,
                        onAddProduct = viewModel::openCreateProductDialog,
                        onEditProduct = viewModel::openEditProductDialog,
                        onStockIn = viewModel::openStockInDialog,
                        onAdjust = viewModel::openAdjustDialog,
                        onShowMovements = viewModel::openMovementsDialog,
                    )
                }

                PosTab.INVOICES -> {
                    InvoicesPane(
                        state = state,
                        onFilterStatus = viewModel::onInvoiceStatusFilterChange,
                        onRefresh = viewModel::loadInvoices,
                        onSelectInvoice = viewModel::openInvoiceDetail,
                    )
                }
            }
        }
    }

    // --- Dialogs ---

    if (state.showMemberPicker) {
        PosMemberPickerDialog(
            state = state,
            onQueryChange = viewModel::onMemberSearchQueryChange,
            onSelect = viewModel::selectMemberForPos,
            onDismiss = viewModel::dismissMemberPicker,
        )
    }

    if (state.showProductDialog) {
        ProductEditorDialog(
            state = state,
            onFormChange = viewModel::updateProductForm,
            onDismiss = viewModel::dismissProductDialog,
            onSave = viewModel::saveProduct,
        )
    }

    state.stockInTarget?.let { product ->
        StockInDialog(
            product = product,
            qtyInput = state.stockInQtyInput,
            costInput = state.stockInCostInput,
            noteInput = state.stockInNoteInput,
            wacPreview = viewModel.previewStockInWac(),
            isSubmitting = state.isSubmitting,
            onFormChange = viewModel::updateStockInForm,
            onDismiss = viewModel::dismissStockInDialog,
            onConfirm = viewModel::submitStockIn,
        )
    }

    state.adjustTarget?.let { product ->
        AdjustInventoryDialog(
            product = product,
            type = state.adjustType,
            deltaInput = state.adjustDeltaInput,
            noteInput = state.adjustNoteInput,
            isSubmitting = state.isSubmitting,
            onFormChange = viewModel::updateAdjustForm,
            onDismiss = viewModel::dismissAdjustDialog,
            onConfirm = viewModel::submitAdjust,
        )
    }

    state.movementsTarget?.let { product ->
        ProductMovementsDialog(
            product = product,
            movements = state.movements,
            isLoading = state.isLoadingMovements,
            onDismiss = viewModel::dismissMovementsDialog,
        )
    }

    state.selectedInvoice?.let { invoice ->
        InvoiceDetailDialog(
            invoice = invoice,
            canVoid = canVoidInvoice && invoice.status == InvoiceStatus.PAID,
            onVoidClick = { viewModel.openVoidInvoiceDialog(invoice) },
            onDismiss = viewModel::dismissInvoiceDetail,
        )
    }

    state.voidTargetInvoice?.let { invoice ->
        VoidInvoiceDialog(
            invoice = invoice,
            reason = state.voidReasonInput,
            isSubmitting = state.isSubmitting,
            onReasonChange = viewModel::onVoidReasonChange,
            onDismiss = viewModel::dismissVoidInvoiceDialog,
            onConfirm = { viewModel.confirmVoidInvoice(onShiftRefreshNeeded) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PosCatalogPane(
    state: PosUiState,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (String?) -> Unit,
    onAddProduct: (Product) -> Unit,
    onRefresh: () -> Unit,
    bottomPaddingDp: Int = 0,
    modifier: Modifier = Modifier,
) {
    val activeProducts = state.products.filter { it.isActive }
    val categories = activeProducts.map { it.category }.distinct().sorted()
    val queryLower = state.catalogQuery.trim().lowercase()
    val filtered = activeProducts.filter { p ->
        val matchesCat = state.selectedCategory == null || p.category.equals(state.selectedCategory, ignoreCase = true)
        val matchesQuery = queryLower.isEmpty() ||
            p.name.lowercase().contains(queryLower) ||
            p.sku.lowercase().contains(queryLower)
        matchesCat && matchesQuery
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("فروشگاه بوفه و مکمل", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی کالاها")
                }
            }

            OutlinedTextField(
                value = state.catalogQuery,
                onValueChange = onQueryChange,
                placeholder = { Text("جستجوی کالا یا کد (SKU)...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = state.selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    label = { Text("همه") },
                )
                categories.forEach { cat ->
                    FilterChip(
                        selected = state.selectedCategory.equals(cat, ignoreCase = true),
                        onClick = { onSelectCategory(cat) },
                        label = { Text(productCategoryLabelFa(cat)) },
                    )
                }
            }

            if (state.isLoadingProducts && state.products.isEmpty()) {
                LoadingStateView()
            } else if (filtered.isEmpty()) {
                EmptyStateView(title = "کالایی یافت نشد")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 175.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = bottomPaddingDp.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filtered, key = { it.id }) { product ->
                        val outOfStock = product.stockQty <= 0
                        val inCartQty = state.cartLines.firstOrNull { it.product.id == product.id }?.qty ?: 0
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (outOfStock) 0.55f else 1f)
                                .clickable(enabled = !outOfStock) { onAddProduct(product) },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = productCategoryLabelFa(product.category),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (outOfStock) {
                                        StatusBadge("ناموجود", GymColors.RedBg, GymColors.RedFg)
                                    } else {
                                        StatusBadge(
                                            text = "موجودی: ${product.stockQty}",
                                            backgroundColor = if (product.stockQty <= product.minStockAlert) GymColors.AmberBg else GymColors.EmeraldBg,
                                            contentColor = if (product.stockQty <= product.minStockAlert) GymColors.AmberFg else GymColors.EmeraldFg,
                                        )
                                    }
                                }
                                Text(
                                    text = product.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = product.sku,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = product.salePriceToman.formatToman(),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (inCartQty > 0) {
                                        StatusBadge(
                                            text = "سبد: $inCartQty",
                                            backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PosCartCheckoutCard(
    state: PosUiState,
    onIncrement: (String) -> Unit,
    onDecrement: (String) -> Unit,
    onRemoveLine: (String) -> Unit,
    onClearCart: () -> Unit,
    onOpenMemberPicker: () -> Unit,
    onClearMember: () -> Unit,
    onDiscountChange: (String) -> Unit,
    onSelectChannel: (PaymentChannel) -> Unit,
    onDraftAmountChange: (String) -> Unit,
    onAddPaymentRow: () -> Unit,
    onRemovePaymentRow: (Int) -> Unit,
    onQuickPayAll: () -> Unit,
    onSubmitCheckout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val member = state.selectedMember
    val availableChannels = remember(member) {
        if (member != null) {
            listOf(
                PaymentChannel.CASH,
                PaymentChannel.POS_CARD,
                PaymentChannel.BANK_TRANSFER,
                PaymentChannel.WALLET_DEDUCT,
                PaymentChannel.CREDIT_DEBT,
            )
        } else {
            listOf(
                PaymentChannel.CASH,
                PaymentChannel.POS_CARD,
                PaymentChannel.BANK_TRANSFER,
            )
        }
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("سبد خرید و تسویه (${state.totalCartItems})", style = MaterialTheme.typography.titleMedium)
                if (state.cartLines.isNotEmpty()) {
                    TextButton(onClick = onClearCart) {
                        Text("خالی کردن")
                    }
                }
            }

            // Optional member selector
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenMemberPicker)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                        if (member == null) {
                            Text("مشتری آزاد (انتخاب عضو اختیاری)", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Column {
                                Text(member.fullName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "کیف پول: ${member.walletBalanceToman.formatToman()} • بدهی: ${member.debtBalanceToman.formatToman()} / سقف ${member.creditDebtLimitToman.formatToman()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (member.debtBalanceToman > 0L) GymColors.RedFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (member != null) {
                        IconButton(onClick = onClearMember, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "حذف عضو", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (state.cartLines.isEmpty()) {
                EmptyStateView(
                    title = "سبد خرید خالی است",
                    subtitle = "برای افزودن به سبد، روی هر کالا از فهرست کلیک کنید.",
                )
            } else {
                state.cartLines.forEach { line ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(line.product.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${line.product.salePriceToman.formatToman()} × ${line.qty} = ${line.lineTotalToman.formatToman()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onDecrement(line.product.id) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "کم کردن")
                                }
                                Text(
                                    text = line.qty.toString(),
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp),
                                )
                                IconButton(
                                    onClick = { onIncrement(line.product.id) },
                                    enabled = line.qty < line.product.stockQty,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "افزودن")
                                }
                                IconButton(
                                    onClick = { onRemoveLine(line.product.id) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "حذف",
                                        tint = GymColors.RedFg,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = state.discountInput,
                    onValueChange = onDiscountChange,
                    label = { Text("تخفیف فاکتور (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("جمع کل:", style = MaterialTheme.typography.bodyMedium)
                    Text(state.subtotalToman.formatToman(), style = MaterialTheme.typography.bodyMedium)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("مبلغ قابل پرداخت:", style = MaterialTheme.typography.titleMedium)
                    Text(
                        state.totalPayableToman.formatToman(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                HorizontalDivider()
                Text("پرداخت ترکیبی", style = MaterialTheme.typography.labelLarge)

                if (state.paymentRows.isNotEmpty()) {
                    state.paymentRows.forEachIndexed { idx, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${row.channel.labelFa()}: ${row.amountToman.formatToman()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                            )
                            IconButton(
                                onClick = { onRemovePaymentRow(idx) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "حذف پرداخت", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    availableChannels.forEach { ch ->
                        FilterChip(
                            selected = state.draftChannel == ch,
                            onClick = { onSelectChannel(ch) },
                            label = { Text(ch.labelFa()) },
                        )
                    }
                }

                if (state.remainingToPayToman > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = state.draftAmountInput,
                            onValueChange = onDraftAmountChange,
                            label = { Text("مبلغ این روش (تومان)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = onAddPaymentRow, shape = RoundedCornerShape(8.dp)) {
                            Text("افزودن")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("باقیمانده:", style = MaterialTheme.typography.bodySmall)
                    StatusBadge(
                        text = if (state.remainingToPayToman == 0L) "تسویه کامل" else state.remainingToPayToman.formatToman(),
                        backgroundColor = if (state.remainingToPayToman == 0L) GymColors.EmeraldBg else GymColors.AmberBg,
                        contentColor = if (state.remainingToPayToman == 0L) GymColors.EmeraldFg else GymColors.AmberFg,
                    )
                }

                if (state.remainingToPayToman > 0L) {
                    Button(
                        onClick = onQuickPayAll,
                        enabled = !state.isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("تسویه باقیمانده با ${state.draftChannel.labelFa()} و ثبت نهایی")
                    }
                } else {
                    Button(
                        onClick = onSubmitCheckout,
                        enabled = !state.isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("ثبت و صدور فاکتور")
                    }
                }
            }
        }
    }
}

@Composable
private fun InventoryManagementPane(
    state: PosUiState,
    onQueryChange: (String) -> Unit,
    onToggleLowStock: () -> Unit,
    onToggleShowInactive: () -> Unit,
    onAddProduct: () -> Unit,
    onEditProduct: (Product) -> Unit,
    onStockIn: (Product) -> Unit,
    onAdjust: (Product) -> Unit,
    onShowMovements: (Product) -> Unit,
) {
    val qLower = state.inventoryQuery.trim().lowercase()
    val filtered = state.products.filter { p ->
        val matchesLow = !state.lowStockOnly || p.stockQty <= p.minStockAlert
        val matchesQuery = qLower.isEmpty() ||
            p.name.lowercase().contains(qLower) ||
            p.sku.lowercase().contains(qLower) ||
            p.category.lowercase().contains(qLower)
        matchesLow && matchesQuery
    }

    Card(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("مدیریت کالا و انبار (WAC)", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onAddProduct, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("کالای جدید")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.inventoryQuery,
                    onValueChange = onQueryChange,
                    placeholder = { Text("جستجوی کالا یا کد...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = state.lowStockOnly,
                    onClick = onToggleLowStock,
                    label = { Text("کم‌موجود") },
                )
                FilterChip(
                    selected = state.showInactiveProducts,
                    onClick = onToggleShowInactive,
                    label = { Text("غیرفعال‌ها") },
                )
            }

            if (state.isLoadingProducts && state.products.isEmpty()) {
                LoadingStateView()
            } else if (filtered.isEmpty()) {
                EmptyStateView(
                    title = "کالایی در انبار ثبت نشده یا با فیلتر مطابقت ندارد",
                    actionLabel = "افزودن کالا",
                    onAction = onAddProduct,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(filtered, key = { it.id }) { product ->
                        val isLow = product.stockQty <= product.minStockAlert
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(product.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${product.sku} • ${productCategoryLabelFa(product.category)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!product.isActive) {
                                            StatusBadge("غیرفعال", GymColors.RedBg, GymColors.RedFg)
                                        }
                                        StatusBadge(
                                            text = if (isLow) "موجودی کم: ${product.stockQty}" else "موجودی: ${product.stockQty}",
                                            backgroundColor = if (isLow) GymColors.AmberBg else GymColors.EmeraldBg,
                                            contentColor = if (isLow) GymColors.AmberFg else GymColors.EmeraldFg,
                                        )
                                    }
                                }

                                val priceSummary = buildString {
                                    append("قیمت فروش: ${product.salePriceToman.formatToman()}")
                                    product.wacCostToman?.let { wac ->
                                        append("  •  میانگین موزون (WAC): ${wac.formatToman()}")
                                    }
                                    product.lastCostToman?.let { last ->
                                        append("  •  آخرین خرید: ${last.formatToman()}")
                                    }
                                }
                                Text(
                                    priceSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                )

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Button(onClick = { onStockIn(product) }, shape = RoundedCornerShape(8.dp)) {
                                        Icon(Icons.Default.AddShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("ورود کالا")
                                    }
                                    OutlinedButton(onClick = { onAdjust(product) }, shape = RoundedCornerShape(8.dp)) {
                                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("تعدیل/ضایعات")
                                    }
                                    IconButton(onClick = { onShowMovements(product) }) {
                                        Icon(Icons.Default.History, contentDescription = "گردش کالا")
                                    }
                                    IconButton(onClick = { onEditProduct(product) }) {
                                        Icon(Icons.Default.Edit, contentDescription = "ویرایش کالا")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InvoicesPane(
    state: PosUiState,
    onFilterStatus: (InvoiceStatus?) -> Unit,
    onRefresh: () -> Unit,
    onSelectInvoice: (Invoice) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("فهرست فاکتورها (${state.invoices.size})", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی فاکتورها")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.invoiceStatusFilter == null,
                    onClick = { onFilterStatus(null) },
                    label = { Text("همه") },
                )
                FilterChip(
                    selected = state.invoiceStatusFilter == InvoiceStatus.PAID,
                    onClick = { onFilterStatus(InvoiceStatus.PAID) },
                    label = { Text("پرداخت‌شده") },
                )
                FilterChip(
                    selected = state.invoiceStatusFilter == InvoiceStatus.VOIDED,
                    onClick = { onFilterStatus(InvoiceStatus.VOIDED) },
                    label = { Text("ابطال‌شده") },
                )
            }

            if (state.isLoadingInvoices && state.invoices.isEmpty()) {
                LoadingStateView()
            } else if (state.invoices.isEmpty()) {
                EmptyStateView(title = "هنوز فاکتوری ثبت نشده است")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.invoices, key = { it.id }) { inv ->
                        val isVoided = inv.status == InvoiceStatus.VOIDED
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onSelectInvoice(inv) },
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${inv.invoiceNumber} • ${inv.invoiceType.labelFa()}",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        "${inv.createdAtMs.formatJalaliDateTime()} • ${inv.items.size} ردیف",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        inv.totalPayableToman.formatToman(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    StatusBadge(
                                        text = inv.status.labelFa(),
                                        backgroundColor = if (isVoided) GymColors.RedBg else GymColors.EmeraldBg,
                                        contentColor = if (isVoided) GymColors.RedFg else GymColors.EmeraldFg,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PosMemberPickerDialog(
    state: PosUiState,
    onQueryChange: (String) -> Unit,
    onSelect: (com.gympro.domain.model.Member?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("انتخاب عضو برای فاکتور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.memberSearchQuery,
                    onValueChange = onQueryChange,
                    placeholder = { Text("جستجو با نام، موبایل یا کد...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.isLoadingMembers) {
                    Text("در حال جستجو...", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(
                        modifier = Modifier.height(240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(state.memberResults, key = { it.member.id }) { summary ->
                            val m = summary.member
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth().clickable { onSelect(m) },
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(m.fullName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${m.memberCode} • کیف پول: ${m.walletBalanceToman.formatToman()} • بدهی: ${m.debtBalanceToman.formatToman()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (m.debtBalanceToman > 0L) GymColors.RedFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(null) }) { Text("مشتری آزاد") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("بستن") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductEditorDialog(
    state: PosUiState,
    onFormChange: (
        sku: String?,
        name: String?,
        category: String?,
        salePrice: String?,
        initialQty: String?,
        initialCost: String?,
        minAlert: String?,
        isActive: Boolean?,
    ) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    val isEditing = state.editingProduct != null
    val categories = listOf("DRINK", "SUPPLEMENT", "SNACK", "ACCESSORY")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "ویرایش کالا" else "تعریف کالای جدید") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!isEditing) {
                    OutlinedTextField(
                        value = state.formSku,
                        onValueChange = { onFormChange(it, null, null, null, null, null, null, null) },
                        label = { Text("کد کالا (SKU)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = state.formName,
                    onValueChange = { onFormChange(null, it, null, null, null, null, null, null) },
                    label = { Text("نام کالا") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("دسته‌بندی:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = state.formCategory.equals(cat, ignoreCase = true),
                            onClick = { onFormChange(null, null, cat, null, null, null, null, null) },
                            label = { Text(productCategoryLabelFa(cat)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.formSalePrice,
                    onValueChange = { onFormChange(null, null, null, it, null, null, null, null) },
                    label = { Text("قیمت فروش (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!isEditing) {
                    OutlinedTextField(
                        value = state.formInitialQty,
                        onValueChange = { onFormChange(null, null, null, null, it, null, null, null) },
                        label = { Text("موجودی اولیه (عدد)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.formInitialCost,
                        onValueChange = { onFormChange(null, null, null, null, null, it, null, null) },
                        label = { Text("فی خرید اولیه (تومان)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = state.formMinAlert,
                    onValueChange = { onFormChange(null, null, null, null, null, null, it, null) },
                    label = { Text("حداقل هشدار موجودی") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isEditing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("کالا فعال باشد")
                        Switch(
                            checked = state.formIsActive,
                            onCheckedChange = { onFormChange(null, null, null, null, null, null, null, it) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onSave, enabled = !state.isSubmitting) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun StockInDialog(
    product: Product,
    qtyInput: String,
    costInput: String,
    noteInput: String,
    wacPreview: com.gympro.domain.calculator.WacStockInResult?,
    isSubmitting: Boolean,
    onFormChange: (qty: String?, cost: String?, note: String?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ورود کالا: ${product.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "موجودی فعلی: ${product.stockQty} عدد  •  WAC فعلی: ${product.wacCostToman?.formatToman() ?: "—"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = qtyInput,
                    onValueChange = { onFormChange(it, null, null) },
                    label = { Text("تعداد ورودی") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = costInput,
                    onValueChange = { onFormChange(null, it, null) },
                    label = { Text("فی خرید هر واحد (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { onFormChange(null, null, it) },
                    label = { Text("توضیحات / شماره فاکتور خرید") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                wacPreview?.let { preview ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = GymColors.EmeraldBg,
                        contentColor = GymColors.EmeraldFg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("پیش‌نمایش میانگین موزون (WAC):", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            Text(
                                "موجودی جدید: ${preview.newStockQty} عدد • WAC جدید: ${preview.newWacCostToman.formatToman()}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !isSubmitting && wacPreview != null) {
                Text("ثبت ورود کالا")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun AdjustInventoryDialog(
    product: Product,
    type: InventoryMovementType,
    deltaInput: String,
    noteInput: String,
    isSubmitting: Boolean,
    onFormChange: (type: InventoryMovementType?, delta: String?, note: String?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعدیل موجودی: ${product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("موجودی فعلی: ${product.stockQty} عدد", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == InventoryMovementType.ADJUSTMENT,
                        onClick = { onFormChange(InventoryMovementType.ADJUSTMENT, null, null) },
                        label = { Text("تعدیل شمارش (+/-)") },
                    )
                    FilterChip(
                        selected = type == InventoryMovementType.WASTE,
                        onClick = { onFormChange(InventoryMovementType.WASTE, null, null) },
                        label = { Text("ضایعات (-)") },
                    )
                }
                OutlinedTextField(
                    value = deltaInput,
                    onValueChange = { onFormChange(null, it, null) },
                    label = { Text(if (type == InventoryMovementType.WASTE) "تعداد ضایعات" else "تغییر تعداد (مثلاً -2 یا 3)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { onFormChange(null, null, it) },
                    label = { Text("علت تعدیل (الزامی)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !isSubmitting) {
                Text("ثبت تعدیل")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun ProductMovementsDialog(
    product: Product,
    movements: List<com.gympro.domain.model.InventoryMovement>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("گردش انبار: ${product.name}") },
        text = {
            if (isLoading) {
                Text("در حال دریافت...", style = MaterialTheme.typography.bodySmall)
            } else if (movements.isEmpty()) {
                Text("سابقه‌ای یافت نشد.", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(
                    modifier = Modifier.height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(movements, key = { it.id }) { m ->
                        val sign = if (m.qtyDelta >= 0) "+" else ""
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(m.movementType.labelFa(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "$sign${m.qtyDelta} (مانده: ${m.resultingStock})",
                                        fontWeight = FontWeight.Bold,
                                        color = if (m.qtyDelta >= 0) GymColors.EmeraldFg else GymColors.RedFg,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Text(
                                    "فی: ${m.unitCostToman.formatToman()} • WAC: ${m.resultingWac.formatToman()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (m.note.isNotBlank()) {
                                    Text(m.note, style = MaterialTheme.typography.labelSmall)
                                }
                                Text(
                                    m.createdAtMs.formatJalaliDateTime(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("بستن") }
        },
    )
}

@Composable
private fun InvoiceDetailDialog(
    invoice: Invoice,
    canVoid: Boolean,
    onVoidClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isVoided = invoice.status == InvoiceStatus.VOIDED
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("فاکتور ${invoice.invoiceNumber}")
                StatusBadge(
                    text = invoice.status.labelFa(),
                    backgroundColor = if (isVoided) GymColors.RedBg else GymColors.EmeraldBg,
                    contentColor = if (isVoided) GymColors.RedFg else GymColors.EmeraldFg,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "نوع: ${invoice.invoiceType.labelFa()} • ${invoice.createdAtMs.formatJalaliDateTime()}",
                    style = MaterialTheme.typography.bodySmall,
                )
                HorizontalDivider()
                Text("اقلام:", style = MaterialTheme.typography.labelLarge)
                invoice.items.forEach { item ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${item.description} (×${item.qty})", style = MaterialTheme.typography.bodySmall)
                        Text(item.lineTotalToman.formatToman(), style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("جمع کل:", style = MaterialTheme.typography.bodySmall)
                    Text(invoice.subtotalToman.formatToman(), style = MaterialTheme.typography.bodySmall)
                }
                if (invoice.discountToman > 0L) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("تخفیف:", style = MaterialTheme.typography.bodySmall)
                        Text("-${invoice.discountToman.formatToman()}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("قابل پرداخت:", fontWeight = FontWeight.Bold)
                    Text(invoice.totalPayableToman.formatToman(), fontWeight = FontWeight.Bold)
                }

                HorizontalDivider()
                Text("پرداخت‌ها:", style = MaterialTheme.typography.labelLarge)
                invoice.payments.forEach { pay ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (pay.isReversal) "${pay.channel.labelFa()} (برگشت ابطال)" else pay.channel.labelFa(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pay.isReversal) GymColors.RedFg else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (pay.isReversal) "-${pay.amountToman.formatToman()}" else pay.amountToman.formatToman(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pay.isReversal) GymColors.RedFg else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (isVoided && !invoice.voidReason.isNullOrBlank()) {
                    HorizontalDivider()
                    Text(
                        "علت ابطال: ${invoice.voidReason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = GymColors.RedFg,
                    )
                }
            }
        },
        confirmButton = {
            if (canVoid) {
                Button(
                    onClick = onVoidClick,
                    colors = ButtonDefaults.buttonColors(containerColor = GymColors.RedFg),
                ) {
                    Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ابطال فاکتور")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("بستن") }
            }
        },
        dismissButton = {
            if (canVoid) {
                TextButton(onClick = onDismiss) { Text("بستن") }
            }
        },
    )
}

@Composable
private fun VoidInvoiceDialog(
    invoice: Invoice,
    reason: String,
    isSubmitting: Boolean,
    onReasonChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ابطال فاکتور ${invoice.invoiceNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "با ابطال فاکتور، موجودی کالاها، تراکنش کیف پول و صندوق نقدی به‌صورت اتمیک برگشت داده می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = onReasonChange,
                    label = { Text("دلیل ابطال (الزامی)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSubmitting && reason.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = GymColors.RedFg),
            ) {
                Text("تایید ابطال قطعی")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}
