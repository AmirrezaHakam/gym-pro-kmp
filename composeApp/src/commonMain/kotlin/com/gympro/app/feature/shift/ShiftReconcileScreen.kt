package com.gympro.app.feature.shift

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.ConfirmDestructiveActionDialog
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import kotlin.math.abs

private enum class ShiftScreenTab(val labelFa: String) {
    CASH_DRAWER("صندوق و بستن شیفت"),
    EXPENSES("هزینه‌ها"),
    HISTORY("تاریخچه شیفت‌ها"),
    REPORTS("گزارش مالی و اکسل"),
}

@Composable
fun ShiftReconcileScreen(
    viewModel: ShiftViewModel,
    actorRole: StaffRole,
    onOpenShift: () -> Unit,
    onShiftRefreshNeeded: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canViewPastShifts = RbacPolicy.hasPermission(actorRole, Permission.VIEW_PAST_SHIFTS)
    val canViewReports = RbacPolicy.hasPermission(actorRole, Permission.VIEW_FINANCIAL_REPORTS)
    val canRecordPayroll = RbacPolicy.hasPermission(actorRole, Permission.RECORD_PAYROLL_EXPENSE)
    val canCloseShift = RbacPolicy.hasPermission(actorRole, Permission.CLOSE_SHIFT)

    val visibleTabs = buildList {
        add(ShiftScreenTab.CASH_DRAWER)
        add(ShiftScreenTab.EXPENSES)
        if (canViewPastShifts) add(ShiftScreenTab.HISTORY)
        if (canViewReports) add(ShiftScreenTab.REPORTS)
    }

    var selectedTabIdx by rememberSaveable { mutableIntStateOf(0) }
    val effectiveIdx = selectedTabIdx.coerceIn(0, visibleTabs.lastIndex)
    val activeTab = visibleTabs[effectiveIdx]

    LaunchedEffect(actorRole) {
        viewModel.loadAll(canViewPastShifts)
        if (canViewReports) {
            viewModel.loadFinancialReport()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompact = maxWidth < 600.dp
        val outerPadding = if (isCompact) 12.dp else 16.dp

        Column(
            modifier = Modifier.fillMaxSize().padding(outerPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.errorMessage?.let {
                InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearMessages)
            }
            state.successMessage?.let {
                InlineMessageBanner(message = it, isError = false, onDismiss = viewModel::clearMessages)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "مدیریت مالی، صندوق و هزینه‌ها",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        viewModel.loadAll(canViewPastShifts)
                        if (canViewReports) viewModel.loadFinancialReport()
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی")
                }
            }

            if (isCompact) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = effectiveIdx,
                    edgePadding = 0.dp,
                ) {
                    visibleTabs.forEachIndexed { idx, tab ->
                        Tab(
                            selected = effectiveIdx == idx,
                            onClick = {
                                selectedTabIdx = idx
                                if (tab == ShiftScreenTab.REPORTS && state.financialSummary == null) {
                                    viewModel.loadFinancialReport()
                                }
                            },
                            text = { Text(tab.labelFa, maxLines = 1) },
                        )
                    }
                }
            } else {
                PrimaryTabRow(selectedTabIndex = effectiveIdx) {
                    visibleTabs.forEachIndexed { idx, tab ->
                        Tab(
                            selected = effectiveIdx == idx,
                            onClick = {
                                selectedTabIdx = idx
                                if (tab == ShiftScreenTab.REPORTS && state.financialSummary == null) {
                                    viewModel.loadFinancialReport()
                                }
                            },
                            text = { Text(tab.labelFa, maxLines = 1) },
                        )
                    }
                }
            }

            if (state.isLoading && state.currentShift == null && state.expenses.isEmpty() && activeTab != ShiftScreenTab.REPORTS) {
                LoadingStateView()
            } else {
                when (activeTab) {
                    ShiftScreenTab.CASH_DRAWER -> CashDrawerAndCloseTab(
                        state = state,
                        canCloseShift = canCloseShift,
                        onOpenShift = onOpenShift,
                        onOpenCloseDialog = viewModel::openCloseShiftDialog,
                    )
                    ShiftScreenTab.EXPENSES -> ExpensesTab(
                        state = state,
                        onOpenExpenseDialog = viewModel::openExpenseDialog,
                    )
                    ShiftScreenTab.HISTORY -> ShiftHistoryTab(state = state)
                    ShiftScreenTab.REPORTS -> FinancialReportsTab(
                        state = state,
                        onSelectPeriod = viewModel::selectReportPeriod,
                        onRefresh = { viewModel.loadFinancialReport() },
                        onExportFinancialCsv = viewModel::exportFinancialCsv,
                        onExportInvoicesCsv = viewModel::exportInvoicesCsv,
                        onCsvCopied = viewModel::markCsvCopied,
                    )
                }
            }
        }
    }

    if (state.showExpenseDialog) {
        CreateExpenseDialog(
            state = state,
            canRecordPayroll = canRecordPayroll,
            onFormChange = viewModel::updateExpenseForm,
            onDismiss = viewModel::dismissExpenseDialog,
            onConfirm = { viewModel.submitExpense(onShiftRefreshNeeded) },
        )
    }

    val currentShift = state.currentShift
    if (state.showCloseShiftDialog && currentShift != null && !state.showCloseShiftConfirmStep) {
        CloseShiftReconcileDialog(
            shiftDetail = currentShift,
            countedInput = state.countedCashInput,
            actualCardInput = state.actualCardInput,
            notes = state.closeShiftNotes,
            countedError = state.countedCashError,
            actualCardError = state.actualCardError,
            notesError = state.closeShiftNotesError,
            isSubmitting = state.isSubmitting,
            onCountedChange = viewModel::onCountedCashChange,
            onActualCardChange = viewModel::onActualCardChange,
            onNotesChange = viewModel::onCloseShiftNotesChange,
            onDismiss = viewModel::dismissCloseShiftDialog,
            onRequestConfirm = viewModel::requestCloseShiftConfirmation,
        )
    }

    if (state.showCloseShiftConfirmStep && currentShift != null) {
        val counted = state.countedCashInput.toLongOrNull() ?: 0L
        val actualCard = state.actualCardInput.toLongOrNull() ?: 0L
        val cashDiff = counted - currentShift.liveExpectedCashToman
        val cardDiff = actualCard - currentShift.shift.expectedCardToman
        val cashStatus = when {
            cashDiff == 0L -> "صندوق تراز"
            cashDiff > 0L -> "اضافه صندوق +${cashDiff.formatToman()}"
            else -> "کسری صندوق -${(-cashDiff).formatToman()}"
        }
        val cardStatus = when {
            cardDiff == 0L -> "کارتخوان تراز"
            cardDiff > 0L -> "اضافه کارتخوان +${cardDiff.formatToman()}"
            else -> "کسری کارتخوان -${(-cardDiff).formatToman()}"
        }

        ConfirmDestructiveActionDialog(
            title = "تایید نهایی بستن شیفت",
            message = "شیفت «${currentShift.shift.title}» با مبلغ نقدی ${counted.formatToman()} ($cashStatus) و جمع کارتخوان ${actualCard.formatToman()} ($cardStatus) بسته خواهد شد. پس از بستن شیفت امکان ویرایش وجود ندارد.",
            confirmLabel = "بله، شیفت بسته شود",
            isProcessing = state.isSubmitting,
            onConfirm = { viewModel.submitCloseShift(onShiftRefreshNeeded) },
            onDismiss = viewModel::dismissCloseShiftConfirmation,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CashDrawerAndCloseTab(
    state: ShiftUiState,
    canCloseShift: Boolean,
    onOpenShift: () -> Unit,
    onOpenCloseDialog: () -> Unit,
) {
    val shiftDetail = state.currentShift
    if (shiftDetail == null) {
        EmptyStateView(
            title = "در حال حاضر شیفت بازی وجود ندارد",
            subtitle = "برای ثبت پذیرش، فروش، هزینه و تسویه صندوق ابتدا شیفت جدید را باز کنید.",
            icon = Icons.Default.LockOpen,
            actionLabel = "باز کردن شیفت جدید",
            onAction = onOpenShift,
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(shiftDetail.shift.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "شروع: ${shiftDetail.shift.openedAtMs.formatJalaliDateTime()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusBadge("باز", GymColors.EmeraldBg, GymColors.EmeraldFg)
                    }

                    HorizontalDivider()

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column {
                            Text("تنخواه اولیه", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(shiftDetail.shift.openingCashToman.formatToman(), style = MaterialTheme.typography.titleSmall)
                        }
                        Column {
                            Text("نقد مورد انتظار در صندوق", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                shiftDetail.liveExpectedCashToman.formatToman(),
                                style = MaterialTheme.typography.titleMedium,
                                color = GymColors.EmeraldFg,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column {
                            Text("کارتخوان مورد انتظار (POS)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                shiftDetail.shift.expectedCardToman.formatToman(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (shiftDetail.paymentBreakdownToman.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PaymentChannel.entries.forEach { ch ->
                                val v = shiftDetail.paymentBreakdownToman[ch] ?: 0L
                                if (v > 0L) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Text(
                                            text = "${ch.labelFa()}: ${v.formatToman()}",
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (canCloseShift) {
                        Button(
                            onClick = onOpenCloseDialog,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary,
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("شمارش صندوق، تطبیق کارتخوان و بستن شیفت")
                        }
                    } else {
                        Text(
                            text = "بستن شیفت و تسویه نهایی صندوق فقط برای مالک یا مدیر باشگاه مجاز است.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            Text(
                "گردش نقدی صندوق این شیفت (${state.cashLedger.size.formatFa()})",
                style = MaterialTheme.typography.titleSmall,
            )
        }

        if (state.cashLedger.isEmpty()) {
            item {
                EmptyStateView(
                    title = "تراکنش نقدی ثبت نشده است",
                    subtitle = "فروش‌ها، اشتراک‌ها و هزینه‌های نقدی این شیفت در این لیست ثبت می‌شوند.",
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                )
            }
        } else {
            items(state.cashLedger, key = { it.id }) { entry ->
                val isPositive = entry.signedAmountToman >= 0L
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(entry.entryType.labelFa(), style = MaterialTheme.typography.titleSmall)
                            if (entry.note.isNotBlank()) {
                                Text(entry.note, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                entry.createdAtMs.formatJalaliDateTime(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val sign = if (isPositive) "+" else "-"
                        StatusBadge(
                            text = "$sign${abs(entry.signedAmountToman).formatToman()}",
                            backgroundColor = if (isPositive) GymColors.EmeraldBg else GymColors.RedBg,
                            contentColor = if (isPositive) GymColors.EmeraldFg else GymColors.RedFg,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpensesTab(
    state: ShiftUiState,
    onOpenExpenseDialog: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onOpenExpenseDialog,
                enabled = state.currentShift != null,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("ثبت هزینه جدید")
            }
            if (state.currentShift == null) {
                Text(
                    "برای ثبت هزینه ابتدا شیفت را باز کنید",
                    style = MaterialTheme.typography.bodySmall,
                    color = GymColors.AmberFg,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }

        if (state.expenses.isEmpty()) {
            EmptyStateView(
                title = "هزینه‌ای ثبت نشده است",
                subtitle = "هزینه‌های خرید اقلام، تعمیرات یا دستمزد از صندوق یا حساب بانکی اینجا ثبت می‌شود.",
                icon = Icons.Default.Payments,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.expenses, key = { it.id }) { exp ->
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(exp.title, style = MaterialTheme.typography.titleSmall)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    StatusBadge(exp.category.labelFa(), GymColors.SlateBg, GymColors.SlateFg)
                                    StatusBadge(
                                        exp.paidFrom.labelFa(),
                                        if (exp.paidFrom == ExpensePaidFrom.CASH_DRAWER) GymColors.AmberBg else GymColors.PrimaryContainer,
                                        if (exp.paidFrom == ExpensePaidFrom.CASH_DRAWER) GymColors.AmberFg else GymColors.OnPrimaryContainer,
                                    )
                                }
                                Text(
                                    exp.createdAtMs.formatJalaliDateTime(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                exp.amountToman.formatToman(),
                                style = MaterialTheme.typography.titleSmall,
                                color = GymColors.RedFg,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShiftHistoryTab(state: ShiftUiState) {
    if (state.shiftHistory.isEmpty()) {
        EmptyStateView(
            title = "تاریخچه شیفتی یافت نشد",
            subtitle = "شیفت‌های ثبت‌شده و تسویه‌شده در این بخش نمایش داده می‌شوند.",
            icon = Icons.Default.History,
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.shiftHistory, key = { it.shift.id }) { item ->
            val s = item.shift
            val (statusBg, statusFg) = if (s.status == ShiftStatus.OPEN) {
                GymColors.EmeraldBg to GymColors.EmeraldFg
            } else {
                GymColors.SlateBg to GymColors.SlateFg
            }
            val disc = s.discrepancyToman
            val (discBg, discFg, discText) = when {
                s.status == ShiftStatus.OPEN -> Triple(GymColors.PrimaryContainer, GymColors.OnPrimaryContainer, "در جریان")
                disc == 0L -> Triple(GymColors.EmeraldBg, GymColors.EmeraldFg, "نقد تراز")
                disc > 0L -> Triple(GymColors.AmberBg, GymColors.AmberFg, "اضافه نقد +${disc.formatToman()}")
                else -> Triple(GymColors.RedBg, GymColors.RedFg, "کسری نقد -${(-disc).formatToman()}")
            }
            val cardDisc = s.cardDiscrepancyToman
            val (cardBg, cardFg, cardText) = when {
                s.status == ShiftStatus.OPEN || s.actualCardToman == null -> null
                cardDisc == 0L -> Triple(GymColors.EmeraldBg, GymColors.EmeraldFg, "کارت تراز")
                cardDisc > 0L -> Triple(GymColors.AmberBg, GymColors.AmberFg, "اضافه کارت +${cardDisc.formatToman()}")
                else -> Triple(GymColors.RedBg, GymColors.RedFg, "کسری کارت -${(-cardDisc).formatToman()}")
            } ?: Triple(GymColors.SlateBg, GymColors.SlateFg, "")

            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(s.title, style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StatusBadge(s.status.labelFa(), statusBg, statusFg)
                            StatusBadge(discText, discBg, discFg)
                            if (cardText.isNotEmpty()) {
                                StatusBadge(cardText, cardBg, cardFg)
                            }
                        }
                    }
                    Text(
                        buildString {
                            append("شروع: ${s.openedAtMs.formatJalaliDateTime()}")
                            s.closedAtMs?.let { append(" • پایان: ${it.formatJalaliDateTime()}") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "نقد مورد انتظار: ${item.liveExpectedCashToman.formatToman()}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        s.actualCountedCashToman?.let { counted ->
                            Text(
                                "نقد شمارش‌شده: ${counted.formatToman()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (s.expectedCardToman > 0L || s.actualCardToman != null) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "کارتخوان سیستم: ${s.expectedCardToman.formatToman()}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            s.actualCardToman?.let { actualCard ->
                                Text(
                                    "گزارش دستگاه POS: ${actualCard.formatToman()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    if (item.expenseCount > 0) {
                        Text(
                            "هزینه‌ها: ${item.expenseCount.formatFa()} مورد (${item.totalExpensesToman.formatToman()})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (s.notes.isNotBlank()) {
                        Text("توضیحات: ${s.notes}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FinancialReportsTab(
    state: ShiftUiState,
    onSelectPeriod: (Int) -> Unit,
    onRefresh: () -> Unit,
    onExportFinancialCsv: () -> Unit,
    onExportInvoicesCsv: () -> Unit,
    onCsvCopied: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val summary = state.financialSummary

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("بازه گزارش حسابداری", style = MaterialTheme.typography.titleSmall)
                        IconButton(
                            onClick = onRefresh,
                            enabled = !state.isLoadingReport,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی گزارش")
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(1 to "امروز", 7 to "۷ روز اخیر", 30 to "۳۰ روز اخیر").forEach { (days, label) ->
                            FilterChip(
                                selected = state.reportPeriodDays == days,
                                onClick = { onSelectPeriod(days) },
                                label = { Text(label) },
                            )
                        }
                    }
                    summary?.let {
                        Text(
                            "از ${it.fromShamsi.toPersianDigits()} تا ${it.toShamsi.toPersianDigits()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (state.isLoadingReport && summary == null) {
            item { LoadingStateView() }
        } else if (summary == null) {
            item {
                EmptyStateView(
                    title = "داده‌ای برای گزارش مالی یافت نشد",
                    subtitle = "بازه زمانی دیگری را انتخاب کنید یا دکمه به‌روزرسانی را بزنید.",
                    icon = Icons.Default.Assessment,
                )
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("خلاصه عملکرد مالی", style = MaterialTheme.typography.titleMedium)
                        HorizontalDivider()
                        ReportMetricRow("کل درآمد ناخالص", summary.totalGrossRevenueToman.formatToman(), bold = true)
                        ReportMetricRow("درآمد اشتراک‌ها", summary.subscriptionRevenueToman.formatToman())
                        ReportMetricRow("فروش بوفه و مکمل (POS)", summary.posRevenueToman.formatToman())
                        ReportMetricRow("بهای تمام‌شده کالای فروخته‌شده (COGS)", summary.posCogsToman.formatToman())
                        ReportMetricRow("سود ناخالص بوفه", summary.posGrossProfitToman.formatToman(), color = GymColors.EmeraldFg)
                        ReportMetricRow("شارژ کیف پول", summary.walletTopUpToman.formatToman())
                        ReportMetricRow("نسیه ثبت‌شده در دوره", summary.debtChargedToman.formatToman(), color = GymColors.AmberFg)
                        ReportMetricRow("بدهی تسویه‌شده در دوره", summary.debtSettledToman.formatToman(), color = GymColors.EmeraldFg)
                        ReportMetricRow("برگشتی به کیف پول بابت ابطال نسیه", summary.settledCreditRefundedToWalletToman.formatToman(), color = GymColors.EmeraldFg)
                        ReportMetricRow("کل مانده بدهی اعضا", summary.totalOutstandingDebtToman.formatToman(), bold = true)
                        ReportMetricRow("مجموع هزینه‌ها", summary.totalExpensesToman.formatToman(), color = GymColors.RedFg)
                        HorizontalDivider()
                        ReportMetricRow(
                            label = "سود عملیاتی خالص",
                            value = summary.netOperatingProfitToman.formatToman(),
                            bold = true,
                            color = if (summary.netOperatingProfitToman >= 0L) GymColors.EmeraldFg else GymColors.RedFg,
                        )
                        Text(
                            "فاکتورهای معتبر: ${summary.paidInvoiceCount.formatFa()}  •  فاکتورهای ابطالی: ${summary.voidedInvoiceCount.formatFa()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (summary.revenueByChannel.isNotEmpty() || summary.expensesByCategory.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (summary.revenueByChannel.isNotEmpty()) {
                                Text("تفکیک درآمد بر اساس روش پرداخت", style = MaterialTheme.typography.titleSmall)
                                PaymentChannel.entries.forEach { ch ->
                                    val amt = summary.revenueByChannel[ch] ?: 0L
                                    if (amt > 0L) {
                                        ReportMetricRow(ch.labelFa(), amt.formatToman())
                                    }
                                }
                            }
                            if (summary.revenueByChannel.isNotEmpty() && summary.expensesByCategory.isNotEmpty()) {
                                HorizontalDivider()
                            }
                            if (summary.expensesByCategory.isNotEmpty()) {
                                Text("تفکیک هزینه‌ها بر اساس دسته‌بندی", style = MaterialTheme.typography.titleSmall)
                                ExpenseCategory.entries.forEach { cat ->
                                    val amt = summary.expensesByCategory[cat] ?: 0L
                                    if (amt > 0L) {
                                        ReportMetricRow(cat.labelFa(), amt.formatToman(), color = GymColors.RedFg)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("خروجی اکسل (CSV با UTF-8 BOM و تاریخ شمسی)", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onExportFinancialCsv,
                                enabled = !state.isExportingCsv,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                LoadingButtonContent(
                                    isLoading = state.isExportingCsv,
                                    label = "دانلود خلاصه مالی (financial.csv)",
                                    loadingLabel = "در حال دریافت...",
                                )
                            }
                            OutlinedButton(
                                onClick = onExportInvoicesCsv,
                                enabled = !state.isExportingCsv,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("دانلود لیست فاکتورها (invoices.csv)")
                            }
                        }
                        if (state.lastCsvExportContent != null) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(state.lastCsvExportContent))
                                    onCsvCopied()
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("کپی آخرین CSV (${state.lastCsvExportFilename.orEmpty()})")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportMetricRow(
    label: String,
    value: String,
    bold: Boolean = false,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = color,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateExpenseDialog(
    state: ShiftUiState,
    canRecordPayroll: Boolean,
    onFormChange: (
        title: String?,
        category: ExpenseCategory?,
        amountInput: String?,
        paidFrom: ExpensePaidFrom?,
    ) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val allowedCategories = ExpenseCategory.entries.filter { cat ->
        if (cat == ExpenseCategory.COACH_PAYOUT || cat == ExpenseCategory.STAFF_SALARY) {
            canRecordPayroll
        } else {
            true
        }
    }

    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onDismiss() },
        title = { Text("ثبت هزینه جدید") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.expenseTitle,
                    onValueChange = { onFormChange(it, null, null, null) },
                    label = { Text("شرح هزینه") },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    isError = state.expenseTitleError != null,
                    supportingText = state.expenseTitleError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("دسته‌بندی:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    allowedCategories.forEach { cat ->
                        FilterChip(
                            selected = state.expenseCategory == cat,
                            onClick = { onFormChange(null, cat, null, null) },
                            enabled = !state.isSubmitting,
                            label = { Text(cat.labelFa()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.expenseAmountInput,
                    onValueChange = { onFormChange(null, null, it, null) },
                    label = { Text("مبلغ (تومان)") },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    isError = state.expenseAmountError != null,
                    supportingText = state.expenseAmountError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("محل پرداخت:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpensePaidFrom.entries.forEach { source ->
                        FilterChip(
                            selected = state.expensePaidFrom == source,
                            onClick = { onFormChange(null, null, null, source) },
                            enabled = !state.isSubmitting,
                            label = { Text(source.labelFa()) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSubmitting, label = "ثبت هزینه")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
        },
    )
}

@Composable
private fun CloseShiftReconcileDialog(
    shiftDetail: ShiftDetailDto,
    countedInput: String,
    actualCardInput: String,
    notes: String,
    countedError: String?,
    actualCardError: String?,
    notesError: String?,
    isSubmitting: Boolean,
    onCountedChange: (String) -> Unit,
    onActualCardChange: (String) -> Unit,
    onNotesChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onRequestConfirm: () -> Unit,
) {
    val expectedCash = shiftDetail.liveExpectedCashToman
    val countedCash = countedInput.toLongOrNull() ?: 0L
    val cashDiscrepancy = countedCash - expectedCash
    val (cashBg, cashFg, cashLabel) = when {
        cashDiscrepancy == 0L -> Triple(GymColors.EmeraldBg, GymColors.EmeraldFg, "صندوق تراز کامل (بدون مغایرت)")
        cashDiscrepancy > 0L -> Triple(GymColors.AmberBg, GymColors.AmberFg, "اضافه صندوق: +${cashDiscrepancy.formatToman()}")
        else -> Triple(GymColors.RedBg, GymColors.RedFg, "کسری صندوق: -${(-cashDiscrepancy).formatToman()}")
    }

    val expectedCard = shiftDetail.shift.expectedCardToman
    val actualCard = actualCardInput.toLongOrNull() ?: 0L
    val cardDiscrepancy = actualCard - expectedCard
    val (cardBg, cardFg, cardLabel) = when {
        cardDiscrepancy == 0L -> Triple(GymColors.EmeraldBg, GymColors.EmeraldFg, "کارتخوان تراز کامل (بدون مغایرت)")
        cardDiscrepancy > 0L -> Triple(GymColors.AmberBg, GymColors.AmberFg, "اضافه کارتخوان: +${cardDiscrepancy.formatToman()}")
        else -> Triple(GymColors.RedBg, GymColors.RedFg, "کسری کارتخوان: -${(-cardDiscrepancy).formatToman()}")
    }

    val requiresNote = cashDiscrepancy != 0L || cardDiscrepancy != 0L
    val liveNoteMissing = requiresNote && notes.trim().isEmpty()
    val effectiveNotesError = notesError ?: if (liveNoteMissing) {
        "در صورت وجود مغایرت نقدی یا کارتخوان، ثبت دلیل الزامی است."
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("بستن شیفت و مغایرت‌گیری صندوق و کارتخوان") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("نقد مورد انتظار سیستم:", style = MaterialTheme.typography.bodyMedium)
                        Text(expectedCash.formatToman(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = countedInput,
                    onValueChange = onCountedChange,
                    label = { Text("مبلغ شمارش‌شده واقعی در صندوق (تومان)") },
                    singleLine = true,
                    enabled = !isSubmitting,
                    isError = countedError != null,
                    supportingText = countedError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Surface(
                    color = cashBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = cashLabel,
                        color = cashFg,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                HorizontalDivider()

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("کارتخوان مورد انتظار سیستم:", style = MaterialTheme.typography.bodyMedium)
                        Text(expectedCard.formatToman(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = actualCardInput,
                    onValueChange = onActualCardChange,
                    label = { Text("جمع گزارش دستگاه کارتخوان POS (تومان)") },
                    singleLine = true,
                    enabled = !isSubmitting,
                    isError = actualCardError != null,
                    supportingText = actualCardError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Surface(
                    color = cardBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = cardLabel,
                        color = cardFg,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = onNotesChange,
                    label = {
                        Text(
                            if (requiresNote) {
                                "توضیحات تحویل شیفت (الزامی در صورت مغایرت)"
                            } else {
                                "توضیحات تحویل شیفت (اختیاری)"
                            }
                        )
                    },
                    enabled = !isSubmitting,
                    isError = effectiveNotesError != null,
                    supportingText = effectiveNotesError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onRequestConfirm,
                enabled = !isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("ادامه و تایید نهایی")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
        },
    )
}
