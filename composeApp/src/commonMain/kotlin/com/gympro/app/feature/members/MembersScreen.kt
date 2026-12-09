package com.gympro.app.feature.members

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.gympro.app.ui.components.subscriptionStatusColors
import com.gympro.app.ui.format.formatJalaliDate
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy

@Composable
fun MembersScreen(
    viewModel: MembersViewModel,
    actorRole: StaffRole,
    expanded: Boolean,
    onShiftRefreshNeeded: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canManageCredit = RbacPolicy.hasPermission(actorRole, Permission.APPROVE_CREDIT_OR_BONUS)

    LaunchedEffect(Unit) {
        viewModel.loadMembers()
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.errorMessage?.let {
            InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearMessages)
        }
        state.successMessage?.let {
            InlineMessageBanner(message = it, isError = false, onDismiss = viewModel::clearMessages)
        }

        if (expanded) {
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MemberListPane(
                    state = state,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onAddMember = viewModel::openCreateMemberDialog,
                    onSelectMember = viewModel::selectMember,
                    modifier = Modifier.weight(0.42f).fillMaxHeight(),
                )
                MemberDetailPane(
                    detail = state.selectedMemberDetail,
                    walletLedger = state.walletLedger,
                    debtLedger = state.debtLedger,
                    isLoading = state.isLoadingDetail,
                    isSaving = state.isSaving,
                    showBack = false,
                    onBack = viewModel::clearSelectedMember,
                    onEditMember = { viewModel.openEditMemberDialog(it) },
                    onSellSubscription = viewModel::openSellSubscriptionDialog,
                    onTopUpWallet = viewModel::openTopUpDialog,
                    onSettleDebt = viewModel::openSettleDebtDialog,
                    onFreezeSub = viewModel::openFreezeDialog,
                    onUnfreezeSub = viewModel::unfreezeSubscription,
                    modifier = Modifier.weight(0.58f).fillMaxHeight(),
                )
            }
        } else {
            val detail = state.selectedMemberDetail
            if (detail == null) {
                MemberListPane(
                    state = state,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onAddMember = viewModel::openCreateMemberDialog,
                    onSelectMember = viewModel::selectMember,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                MemberDetailPane(
                    detail = detail,
                    walletLedger = state.walletLedger,
                    debtLedger = state.debtLedger,
                    isLoading = state.isLoadingDetail,
                    isSaving = state.isSaving,
                    showBack = true,
                    onBack = viewModel::clearSelectedMember,
                    onEditMember = { viewModel.openEditMemberDialog(it) },
                    onSellSubscription = viewModel::openSellSubscriptionDialog,
                    onTopUpWallet = viewModel::openTopUpDialog,
                    onSettleDebt = viewModel::openSettleDebtDialog,
                    onFreezeSub = viewModel::openFreezeDialog,
                    onUnfreezeSub = viewModel::unfreezeSubscription,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (state.showMemberDialog) {
        MemberEditorDialog(
            state = state,
            canManageCreditAndStatus = canManageCredit,
            onDismiss = viewModel::dismissMemberDialog,
            onFormChange = viewModel::updateMemberForm,
            onSave = { viewModel.saveMember(actorRole) },
        )
    }

    if (state.showSellSubDialog) {
        SellSubscriptionDialog(
            state = state,
            onDismiss = viewModel::dismissSellSubDialog,
            onSelectPlan = viewModel::onSelectPlan,
            onSelectChannel = viewModel::onSelectPaymentChannel,
            onDiscountChange = viewModel::onDiscountChange,
            onConfirm = { viewModel.confirmSellSubscription(onShiftRefreshNeeded) },
        )
    }

    if (state.showTopUpDialog) {
        WalletTopUpDialog(
            state = state,
            canAddBonus = canManageCredit,
            onDismiss = viewModel::dismissTopUpDialog,
            onAmountChange = viewModel::onTopUpAmountChange,
            onBonusChange = viewModel::onTopUpBonusChange,
            onChannelChange = viewModel::onTopUpChannelChange,
            onNoteChange = viewModel::onTopUpNoteChange,
            onConfirm = { viewModel.confirmWalletTopUp(actorRole, onShiftRefreshNeeded) },
        )
    }

    if (state.showSettleDebtDialog) {
        SettleDebtDialog(
            state = state,
            onDismiss = viewModel::dismissSettleDebtDialog,
            onAmountChange = viewModel::onSettleDebtAmountChange,
            onChannelChange = viewModel::onSettleDebtChannelChange,
            onNoteChange = viewModel::onSettleDebtNoteChange,
            onConfirm = { viewModel.confirmSettleDebt(onShiftRefreshNeeded) },
        )
    }

    state.freezeTargetSub?.let { sub ->
        FreezeSubscriptionDialog(
            sub = sub,
            days = state.freezeDaysInput,
            reason = state.freezeReasonInput,
            isSaving = state.isSaving,
            onDaysChange = viewModel::onFreezeDaysChange,
            onReasonChange = viewModel::onFreezeReasonChange,
            onDismiss = viewModel::dismissFreezeDialog,
            onConfirm = viewModel::confirmFreeze,
        )
    }
}

@Composable
private fun MemberListPane(
    state: MembersUiState,
    onSearchChange: (String) -> Unit,
    onAddMember: () -> Unit,
    onSelectMember: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("فهرست اعضا (${state.members.size})", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onAddMember, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("عضو جدید")
                }
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("جستجو با نام، موبایل یا کد...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.isLoadingList && state.members.isEmpty()) {
                LoadingStateView()
            } else if (state.members.isEmpty()) {
                EmptyStateView(
                    title = "عضوی یافت نشد",
                    actionLabel = "ثبت اولین عضو",
                    onAction = onAddMember,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.members, key = { it.member.id }) { item ->
                        val isSelected = state.selectedMemberDetail?.member?.id == item.member.id
                        MemberDirectoryItem(
                            summary = item,
                            selected = isSelected,
                            onClick = { onSelectMember(item.member.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberDirectoryItem(
    summary: MemberSummaryDto,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(summary.member.fullName, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${summary.member.memberCode} • ${summary.member.mobile}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                summary.activeSubscription?.let { sub ->
                    val (badgeBg, badgeFg) = subscriptionStatusColors(sub.status)
                    StatusBadge(sub.status.labelFa(), badgeBg, badgeFg)
                }
                if (summary.member.debtBalanceToman > 0L) {
                    StatusBadge(
                        text = "بدهی: ${summary.member.debtBalanceToman.formatToman()}",
                        backgroundColor = GymColors.RedBg,
                        contentColor = GymColors.RedFg,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberDetailPane(
    detail: MemberDetailDto?,
    walletLedger: List<WalletLedgerEntry>,
    debtLedger: List<DebtLedgerEntry>,
    isLoading: Boolean,
    isSaving: Boolean,
    showBack: Boolean,
    onBack: () -> Unit,
    onEditMember: (com.gympro.domain.model.Member) -> Unit,
    onSellSubscription: () -> Unit,
    onTopUpWallet: () -> Unit,
    onSettleDebt: () -> Unit,
    onFreezeSub: (Subscription) -> Unit,
    onUnfreezeSub: (Subscription) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        when {
            isLoading && detail == null -> LoadingStateView()
            detail == null -> EmptyStateView(
                title = "یک عضو را از فهرست انتخاب کنید",
                subtitle = "برای مشاهده سوابق اشتراک، فروش پلن یا فریز، روی نام عضو کلیک کنید.",
            )
            else -> {
                val member = detail.member
                val remainingCredit = (member.creditDebtLimitToman - member.debtBalanceToman).coerceAtLeast(0L)
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            if (showBack) {
                                IconButton(onClick = onBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                                }
                            }
                            Column {
                                Text(member.fullName, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "${member.memberCode} • ${member.mobile}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onEditMember(member) }, shape = RoundedCornerShape(8.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("ویرایش")
                            }
                            Button(onClick = onSellSubscription, shape = RoundedCornerShape(8.dp)) {
                                Icon(Icons.Default.CardMembership, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("فروش اشتراک")
                            }
                        }
                    }

                    // Wallet & Debt Card (strictly separated balances)
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        Icons.Default.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "موجودی کیف پول: ${member.walletBalanceToman.formatToman()}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            StatusBadge(
                                                text = if (member.debtBalanceToman > 0L) {
                                                    "بدهی نسیه: ${member.debtBalanceToman.formatToman()}"
                                                } else {
                                                    "بدون بدهی نسیه"
                                                },
                                                backgroundColor = if (member.debtBalanceToman > 0L) GymColors.RedBg else GymColors.EmeraldBg,
                                                contentColor = if (member.debtBalanceToman > 0L) GymColors.RedFg else GymColors.EmeraldFg,
                                            )
                                            if (!member.isActive) {
                                                StatusBadge("غیرفعال", GymColors.RedBg, GymColors.RedFg)
                                            }
                                        }
                                        Text(
                                            "سقف اعتبار نسیه: ${member.creditDebtLimitToman.formatToman()} • اعتبار باقیمانده: ${remainingCredit.formatToman()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (member.debtBalanceToman > 0L) {
                                        OutlinedButton(
                                            onClick = onSettleDebt,
                                            enabled = !isSaving,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text("تسویه بدهی")
                                        }
                                    }
                                    Button(
                                        onClick = onTopUpWallet,
                                        enabled = member.isActive && !isSaving,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("شارژ کیف پول")
                                    }
                                }
                            }

                            if (walletLedger.isNotEmpty()) {
                                HorizontalDivider()
                                Text("گردش اخیر کیف پول", style = MaterialTheme.typography.labelMedium)
                                walletLedger.take(5).forEach { entry ->
                                    val sign = if (entry.signedAmountToman >= 0L) "+" else ""
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "${entry.entryType.labelFa()} • ${entry.createdAtMs.formatJalaliDateTime()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "$sign${entry.signedAmountToman.formatToman()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (entry.signedAmountToman >= 0L) GymColors.EmeraldFg else GymColors.RedFg,
                                        )
                                    }
                                }
                            }

                            if (debtLedger.isNotEmpty()) {
                                HorizontalDivider()
                                Text("گردش اخیر بدهی (نسیه)", style = MaterialTheme.typography.labelMedium)
                                debtLedger.take(5).forEach { entry ->
                                    val sign = if (entry.signedAmountToman >= 0L) "+" else ""
                                    val channelSuffix = entry.paymentChannel?.let { " (${it.labelFa()})" }.orEmpty()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "${entry.entryType.labelFa()}$channelSuffix • ${entry.createdAtMs.formatJalaliDateTime()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "$sign${entry.signedAmountToman.formatToman()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (entry.signedAmountToman > 0L) GymColors.RedFg else GymColors.EmeraldFg,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (member.notes.isNotBlank()) {
                        Text("یادداشت: ${member.notes}", style = MaterialTheme.typography.bodySmall)
                    }

                    HorizontalDivider()
                    Text("اشتراک‌ها (${detail.subscriptions.size})", style = MaterialTheme.typography.titleMedium)

                    if (detail.subscriptions.isEmpty()) {
                        EmptyStateView(
                            title = "هنوز اشتراکی برای این عضو ثبت نشده است",
                            actionLabel = "فروش اشتراک",
                            onAction = onSellSubscription,
                        )
                    } else {
                        detail.subscriptions.forEach { sub ->
                            val (bg, fg) = subscriptionStatusColors(sub.status)
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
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
                                        Text(sub.planTitleSnapshot, style = MaterialTheme.typography.titleSmall)
                                        StatusBadge(sub.status.labelFa(), bg, fg)
                                    }
                                    Text(
                                        "شروع: ${sub.startsAtMs.formatJalaliDate()}  •  پایان مؤثر: ${sub.effectiveEndsAtMs.formatJalaliDate()}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    val quotaText = buildString {
                                        sub.remainingSessions?.let { rem ->
                                            append("جلسات: $rem از ${sub.totalSessions ?: rem}  •  ")
                                        }
                                        append("فریز استفاده‌شده: ${sub.usedFreezeDays} از ${sub.maxFreezeDays} روز")
                                    }
                                    Text(
                                        quotaText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (sub.status == SubscriptionStatus.ACTIVE && sub.usedFreezeDays < sub.maxFreezeDays) {
                                            OutlinedButton(
                                                onClick = { onFreezeSub(sub) },
                                                enabled = !isSaving,
                                                shape = RoundedCornerShape(8.dp),
                                            ) {
                                                Icon(Icons.Default.AcUnit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("فریز")
                                            }
                                        }
                                        if (sub.status == SubscriptionStatus.FROZEN) {
                                            Button(
                                                onClick = { onUnfreezeSub(sub) },
                                                enabled = !isSaving,
                                                shape = RoundedCornerShape(8.dp),
                                            ) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("لغو فریز")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (detail.recentCheckIns.isNotEmpty()) {
                        HorizontalDivider()
                        Text("ترددهای اخیر", style = MaterialTheme.typography.titleMedium)
                        detail.recentCheckIns.take(10).forEach { chk ->
                            Text(
                                text = "• ${chk.checkedInAtMs.formatJalaliDateTime()} — وضعیت: ${chk.status.name}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberEditorDialog(
    state: MembersUiState,
    canManageCreditAndStatus: Boolean,
    onDismiss: () -> Unit,
    onFormChange: (
        fullName: String?,
        mobile: String?,
        nationalCode: String?,
        notes: String?,
        creditDebtLimit: String?,
        isActive: Boolean?,
    ) -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.editingMember == null) "ثبت عضو جدید" else "ویرایش اطلاعات عضو") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.formFullName,
                    onValueChange = { onFormChange(it, null, null, null, null, null) },
                    label = { Text("نام و نام خانوادگی") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.formMobile,
                    onValueChange = { onFormChange(null, it, null, null, null, null) },
                    label = { Text("شماره موبایل") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.formNationalCode,
                    onValueChange = { onFormChange(null, null, it, null, null, null) },
                    label = { Text("کد ملی (اختیاری)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.formNotes,
                    onValueChange = { onFormChange(null, null, null, it, null, null) },
                    label = { Text("یادداشت") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canManageCreditAndStatus) {
                    OutlinedTextField(
                        value = state.formCreditDebtLimit,
                        onValueChange = { onFormChange(null, null, null, null, it, null) },
                        label = { Text("سقف اعتبار نسیه (تومان)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.editingMember != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("حساب عضو فعال باشد")
                            Switch(
                                checked = state.formIsActive,
                                onCheckedChange = { onFormChange(null, null, null, null, null, it) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onSave, enabled = !state.isSaving) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SellSubscriptionDialog(
    state: MembersUiState,
    onDismiss: () -> Unit,
    onSelectPlan: (String) -> Unit,
    onSelectChannel: (PaymentChannel) -> Unit,
    onDiscountChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val selectedPlan = state.activePlans.firstOrNull { it.id == state.selectedPlanId }
    val discount = state.discountInput.toLongOrNull() ?: 0L
    val payable = ((selectedPlan?.priceToman ?: 0L) - discount).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("فروش اشتراک به ${state.selectedMemberDetail?.member?.fullName.orEmpty()}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("انتخاب پلن:", style = MaterialTheme.typography.labelLarge)
                if (state.activePlans.isEmpty()) {
                    Text("پلن فعالی یافت نشد.", color = GymColors.RedFg)
                } else {
                    state.activePlans.forEach { plan ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlan(plan.id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = state.selectedPlanId == plan.id,
                                onClick = { onSelectPlan(plan.id) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(plan.title, fontWeight = FontWeight.Bold)
                                Text(
                                    "${plan.durationDays} روز • ${plan.priceToman.formatToman()}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.discountInput,
                    onValueChange = onDiscountChange,
                    label = { Text("تخفیف (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("روش پرداخت:", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PaymentChannel.entries.forEach { ch ->
                        FilterChip(
                            selected = state.selectedPaymentChannel == ch,
                            onClick = { onSelectChannel(ch) },
                            label = { Text(ch.labelFa()) },
                        )
                    }
                }

                Text(
                    text = "مبلغ قابل پرداخت: ${payable.formatToman()}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving && selectedPlan != null,
            ) {
                Text("ثبت فروش و صدور فاکتور")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun FreezeSubscriptionDialog(
    sub: Subscription,
    days: String,
    reason: String,
    isSaving: Boolean,
    onDaysChange: (String) -> Unit,
    onReasonChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val remainingQuota = (sub.maxFreezeDays - sub.usedFreezeDays).coerceAtLeast(0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("فریز اشتراک ${sub.planTitleSnapshot}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("سهمیه فریز باقی‌مانده: $remainingQuota روز", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = days,
                    onValueChange = onDaysChange,
                    label = { Text("تعداد روز فریز") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = onReasonChange,
                    label = { Text("علت فریز (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !isSaving) {
                Text("تایید فریز")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WalletTopUpDialog(
    state: MembersUiState,
    canAddBonus: Boolean,
    onDismiss: () -> Unit,
    onAmountChange: (String) -> Unit,
    onBonusChange: (String) -> Unit,
    onChannelChange: (PaymentChannel) -> Unit,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val memberName = state.selectedMemberDetail?.member?.fullName.orEmpty()
    val allowedChannels = listOf(PaymentChannel.CASH, PaymentChannel.POS_CARD, PaymentChannel.BANK_TRANSFER)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("شارژ کیف پول $memberName") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.topUpAmountInput,
                    onValueChange = onAmountChange,
                    label = { Text("مبلغ شارژ (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canAddBonus) {
                    OutlinedTextField(
                        value = state.topUpBonusInput,
                        onValueChange = onBonusChange,
                        label = { Text("اعتبار هدیه / بونوس (تومان)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("روش دریافت وجه:", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allowedChannels.forEach { ch ->
                        FilterChip(
                            selected = state.topUpChannel == ch,
                            onClick = { onChannelChange(ch) },
                            label = { Text(ch.labelFa()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.topUpNoteInput,
                    onValueChange = onNoteChange,
                    label = { Text("توضیحات (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving && (state.topUpAmountInput.toLongOrNull() ?: 0L) > 0L,
            ) {
                Text("تایید شارژ و ثبت فاکتور")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettleDebtDialog(
    state: MembersUiState,
    onDismiss: () -> Unit,
    onAmountChange: (String) -> Unit,
    onChannelChange: (PaymentChannel) -> Unit,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val member = state.selectedMemberDetail?.member ?: return
    val allowedChannels = buildList {
        add(PaymentChannel.CASH)
        add(PaymentChannel.POS_CARD)
        add(PaymentChannel.BANK_TRANSFER)
        if (member.walletBalanceToman > 0L) {
            add(PaymentChannel.WALLET_DEDUCT)
        }
    }
    val enteredAmount = state.settleDebtAmountInput.toLongOrNull() ?: 0L
    val exceedsDebt = enteredAmount > member.debtBalanceToman
    val exceedsWallet = state.settleDebtChannel == PaymentChannel.WALLET_DEDUCT &&
        enteredAmount > member.walletBalanceToman

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسویه بدهی ${member.fullName}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "بدهی فعلی: ${member.debtBalanceToman.formatToman()}  •  موجودی کیف پول: ${member.walletBalanceToman.formatToman()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.settleDebtAmountInput,
                    onValueChange = onAmountChange,
                    label = { Text("مبلغ تسویه (تومان)") },
                    singleLine = true,
                    isError = exceedsDebt || exceedsWallet,
                    supportingText = when {
                        exceedsDebt -> ({ Text("مبلغ بیشتر از بدهی فعلی است.") })
                        exceedsWallet -> ({ Text("مبلغ بیشتر از موجودی کیف پول است.") })
                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("روش تسویه:", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allowedChannels.forEach { ch ->
                        FilterChip(
                            selected = state.settleDebtChannel == ch,
                            onClick = { onChannelChange(ch) },
                            label = { Text(ch.labelFa()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.settleDebtNoteInput,
                    onValueChange = onNoteChange,
                    label = { Text("توضیحات (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving && enteredAmount > 0L && !exceedsDebt && !exceedsWallet,
            ) {
                Text("ثبت تسویه بدهی")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}
