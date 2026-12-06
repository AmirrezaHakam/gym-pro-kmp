package com.gympro.app.feature.shift

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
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

@Composable
fun ShiftReconcileScreen(
    viewModel: ShiftViewModel,
    actorRole: StaffRole,
    onOpenShift: () -> Unit,
    onShiftRefreshNeeded: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canViewPastShifts = RbacPolicy.hasPermission(actorRole, Permission.VIEW_PAST_SHIFTS)
    val canRecordPayroll = RbacPolicy.hasPermission(actorRole, Permission.RECORD_PAYROLL_EXPENSE)
    val canCloseShift = RbacPolicy.hasPermission(actorRole, Permission.CLOSE_SHIFT)

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabCount = if (canViewPastShifts) 3 else 2
    val effectiveTab = selectedTab.coerceIn(0, tabCount - 1)

    LaunchedEffect(actorRole) {
        viewModel.loadAll(canViewPastShifts)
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("مدیریت مالی، صندوق و هزینه‌ها", style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { viewModel.loadAll(canViewPastShifts) }) {
                Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی")
            }
        }

        TabRow(selectedTabIndex = effectiveTab) {
            Tab(selected = effectiveTab == 0, onClick = { selectedTab = 0 }, text = { Text("صندوق و بستن شیفت") })
            Tab(selected = effectiveTab == 1, onClick = { selectedTab = 1 }, text = { Text("هزینه‌ها") })
            if (canViewPastShifts) {
                Tab(selected = effectiveTab == 2, onClick = { selectedTab = 2 }, text = { Text("تاریخچه شیفت‌ها") })
            }
        }

        if (state.isLoading && state.currentShift == null && state.expenses.isEmpty()) {
            LoadingStateView()
        } else {
            when (effectiveTab) {
                0 -> CashDrawerAndCloseTab(
                    state = state,
                    canCloseShift = canCloseShift,
                    onOpenShift = onOpenShift,
                    onOpenCloseDialog = viewModel::openCloseShiftDialog,
                )
                1 -> ExpensesTab(
                    state = state,
                    onOpenExpenseDialog = viewModel::openExpenseDialog,
                )
                2 -> ShiftHistoryTab(state = state)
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

    if (state.showCloseShiftDialog && state.currentShift != null) {
        CloseShiftReconcileDialog(
            shiftDetail = state.currentShift!!,
            countedInput = state.countedCashInput,
            notes = state.closeShiftNotes,
            isSubmitting = state.isSubmitting,
            onCountedChange = viewModel::onCountedCashChange,
            onNotesChange = viewModel::onCloseShiftNotesChange,
            onDismiss = viewModel::dismissCloseShiftDialog,
            onConfirm = { viewModel.submitCloseShift(onShiftRefreshNeeded) },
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
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("در حال حاضر شیفت بازی وجود ندارد.", style = MaterialTheme.typography.titleMedium)
                Text(
                    "برای ثبت پذیرش، فروش، هزینه و تسویه صندوق ابتدا شیفت جدید را باز کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onOpenShift, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("باز کردن شیفت جدید")
                }
            }
        }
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("تنخواه اولیه", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(shiftDetail.shift.openingCashToman.formatToman(), style = MaterialTheme.typography.titleSmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("نقد مورد انتظار در صندوق", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                shiftDetail.liveExpectedCashToman.formatToman(),
                                style = MaterialTheme.typography.titleMedium,
                                color = GymColors.EmeraldFg,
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
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("شمارش صندوق و بستن شیفت")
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
            Text("گردش نقدی صندوق این شیفت (${state.cashLedger.size})", style = MaterialTheme.typography.titleSmall)
        }

        if (state.cashLedger.isEmpty()) {
            item {
                EmptyStateView(title = "تراکنش نقدی ثبت نشده است")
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

@Composable
private fun ExpensesTab(
    state: ShiftUiState,
    onOpenExpenseDialog: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onOpenExpenseDialog,
                enabled = state.currentShift != null,
                shape = RoundedCornerShape(8.dp),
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
                )
            }
        }

        if (state.expenses.isEmpty()) {
            EmptyStateView(title = "هزینه‌ای ثبت نشده است")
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
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

@Composable
private fun ShiftHistoryTab(state: ShiftUiState) {
    if (state.shiftHistory.isEmpty()) {
        EmptyStateView(title = "تاریخچه شیفتی یافت نشد")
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
                disc == 0L -> Triple(GymColors.EmeraldBg, GymColors.EmeraldFg, "تراز کامل")
                disc > 0L -> Triple(GymColors.AmberBg, GymColors.AmberFg, "اضافه +${disc.formatToman()}")
                else -> Triple(GymColors.RedBg, GymColors.RedFg, "کسری -${(-disc).formatToman()}")
            }

            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.title, style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(s.status.labelFa(), statusBg, statusFg)
                            StatusBadge(discText, discBg, discFg)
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "نقد مورد انتظار: ${item.liveExpectedCashToman.formatToman()}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        s.actualCountedCashToman?.let { counted ->
                            Text(
                                "شمارش‌شده: ${counted.formatToman()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (item.expenseCount > 0) {
                        Text(
                            "هزینه‌ها: ${item.expenseCount} مورد (${item.totalExpensesToman.formatToman()})",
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
        onDismissRequest = onDismiss,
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
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("دسته‌بندی:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    allowedCategories.forEach { cat ->
                        FilterChip(
                            selected = state.expenseCategory == cat,
                            onClick = { onFormChange(null, cat, null, null) },
                            label = { Text(cat.labelFa()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.expenseAmountInput,
                    onValueChange = { onFormChange(null, null, it, null) },
                    label = { Text("مبلغ (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("محل پرداخت:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpensePaidFrom.entries.forEach { source ->
                        FilterChip(
                            selected = state.expensePaidFrom == source,
                            onClick = { onFormChange(null, null, null, source) },
                            label = { Text(source.labelFa()) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !state.isSubmitting) {
                Text("ثبت هزینه")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun CloseShiftReconcileDialog(
    shiftDetail: ShiftDetailDto,
    countedInput: String,
    notes: String,
    isSubmitting: Boolean,
    onCountedChange: (String) -> Unit,
    onNotesChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val expected = shiftDetail.liveExpectedCashToman
    val counted = countedInput.toLongOrNull() ?: 0L
    val discrepancy = counted - expected
    val (discBg, discFg, discLabel) = when {
        discrepancy == 0L -> Triple(GymColors.EmeraldBg, GymColors.EmeraldFg, "تراز کامل (بدون مغایرت)")
        discrepancy > 0L -> Triple(GymColors.AmberBg, GymColors.AmberFg, "اضافه صندوق: +${discrepancy.formatToman()}")
        else -> Triple(GymColors.RedBg, GymColors.RedFg, "کسری صندوق: -${(-discrepancy).formatToman()}")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("بستن شیفت و مغایرت‌گیری صندوق") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text(expected.formatToman(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = countedInput,
                    onValueChange = onCountedChange,
                    label = { Text("مبلغ شمارش‌شده واقعی در صندوق (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Surface(
                    color = discBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = discLabel,
                        color = discFg,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                val requiresNote = discrepancy != 0L
                val noteMissing = requiresNote && notes.trim().isEmpty()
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
                    isError = noteMissing,
                    supportingText = if (noteMissing) {
                        { Text("در صورت وجود کسری یا اضافه صندوق، ثبت دلیل الزامی است.") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            val requiresNote = discrepancy != 0L
            Button(
                onClick = onConfirm,
                enabled = !isSubmitting && countedInput.toLongOrNull() != null && (!requiresNote || notes.trim().isNotEmpty()),
            ) {
                Text("تایید و بستن قطعی شیفت")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}
