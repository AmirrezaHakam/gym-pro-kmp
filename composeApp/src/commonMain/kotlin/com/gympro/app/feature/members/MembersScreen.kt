package com.gympro.app.feature.members

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.platform.buildWhatsAppUrl
import com.gympro.app.platform.openExternalUrl
import com.gympro.app.ui.components.EmptyState
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.ErrorState
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingState
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.MemberAvatar
import com.gympro.app.ui.components.MemberPhotoStore
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.components.subscriptionStatusColors
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatJalaliDate
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.isExpiringSoon
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.format.subscriptionBadgeLabelFa
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.app.ui.theme.GymElevation
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricProvider
import com.gympro.domain.dto.BiometricType
import com.gympro.domain.dto.ChurnRiskReason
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
import kotlin.time.Clock

@Composable
fun MembersScreen(
    viewModel: MembersViewModel,
    actorRole: StaffRole,
    expanded: Boolean,
    onShiftRefreshNeeded: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canManageCredit = RbacPolicy.hasPermission(actorRole, Permission.APPROVE_CREDIT_OR_BONUS)
    val nowMs = Clock.System.now().toEpochMilliseconds()

    LaunchedEffect(Unit) {
        viewModel.loadMembers()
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

            if (expanded) {
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MemberListPane(
                        state = state,
                        nowMs = nowMs,
                        photoStore = viewModel.photoStore,
                        onSearchChange = viewModel::onSearchQueryChange,
                        onSearchSubmit = viewModel::submitSearchEnter,
                        onAddMember = viewModel::openCreateMemberDialog,
                        onSelectMember = viewModel::selectMember,
                        onSendReminder = viewModel::sendRetentionReminder,
                        modifier = Modifier.weight(0.42f).fillMaxHeight(),
                    )
                    MemberDetailPane(
                        detail = state.selectedMemberDetail,
                        walletLedger = state.walletLedger,
                        debtLedger = state.debtLedger,
                        photoStore = viewModel.photoStore,
                        nowMs = nowMs,
                        isCompact = false,
                        isLoading = state.isLoadingDetail,
                        isSaving = state.isSaving,
                        isUploadingPhoto = state.isUploadingPhoto,
                        biometrics = state.biometrics,
                        isLoadingBiometrics = state.isLoadingBiometrics,
                        biometricErrorMessage = state.biometricErrorMessage,
                        isEnrollingBiometric = state.isEnrollingBiometric,
                        revokingBiometricId = state.revokingBiometricId,
                        onOpenEnrollBiometric = viewModel::openEnrollBiometricDialog,
                        onRetryBiometrics = { state.selectedMemberDetail?.member?.id?.let(viewModel::loadBiometrics) },
                        onRevokeBiometric = viewModel::revokeBiometric,
                        showBack = false,
                        onBack = viewModel::clearSelectedMember,
                        onEditMember = { viewModel.openEditMemberDialog(it) },
                        onUploadPhoto = viewModel::uploadSelectedMemberPhoto,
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
                        nowMs = nowMs,
                        photoStore = viewModel.photoStore,
                        onSearchChange = viewModel::onSearchQueryChange,
                        onSearchSubmit = viewModel::submitSearchEnter,
                        onAddMember = viewModel::openCreateMemberDialog,
                        onSelectMember = viewModel::selectMember,
                        onSendReminder = viewModel::sendRetentionReminder,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    MemberDetailPane(
                        detail = detail,
                        walletLedger = state.walletLedger,
                        debtLedger = state.debtLedger,
                        photoStore = viewModel.photoStore,
                        nowMs = nowMs,
                        isCompact = isCompact,
                        isLoading = state.isLoadingDetail,
                        isSaving = state.isSaving,
                        isUploadingPhoto = state.isUploadingPhoto,
                        biometrics = state.biometrics,
                        isLoadingBiometrics = state.isLoadingBiometrics,
                        biometricErrorMessage = state.biometricErrorMessage,
                        isEnrollingBiometric = state.isEnrollingBiometric,
                        revokingBiometricId = state.revokingBiometricId,
                        onOpenEnrollBiometric = viewModel::openEnrollBiometricDialog,
                        onRetryBiometrics = { state.selectedMemberDetail?.member?.id?.let(viewModel::loadBiometrics) },
                        onRevokeBiometric = viewModel::revokeBiometric,
                        showBack = true,
                        onBack = viewModel::clearSelectedMember,
                        onEditMember = { viewModel.openEditMemberDialog(it) },
                        onUploadPhoto = viewModel::uploadSelectedMemberPhoto,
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
            daysError = state.freezeDaysError,
            reason = state.freezeReasonInput,
            isSaving = state.isSaving,
            onDaysChange = viewModel::onFreezeDaysChange,
            onReasonChange = viewModel::onFreezeReasonChange,
            onDismiss = viewModel::dismissFreezeDialog,
            onConfirm = viewModel::confirmFreeze,
        )
    }

    if (state.showEnrollBiometricDialog) {
        EnrollBiometricDialog(
            state = state,
            onDismiss = viewModel::dismissEnrollBiometricDialog,
            onConsentChange = viewModel::onBiometricConsentChange,
            onTypeChange = viewModel::onBiometricTypeChange,
            onProviderChange = viewModel::onBiometricProviderChange,
            onTemplateChange = viewModel::onBiometricTemplateChange,
            onQualityChange = viewModel::onBiometricQualityChange,
            onConfirm = viewModel::confirmEnrollBiometric,
        )
    }
}

@Composable
private fun MemberListPane(
    state: MembersUiState,
    nowMs: Long,
    photoStore: MemberPhotoStore?,
    onSearchChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onAddMember: () -> Unit,
    onSelectMember: (String) -> Unit,
    onSendReminder: (AtRiskMemberDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    var radarExpanded by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("فهرست اعضا (${state.members.size.formatFa()})", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = onAddMember,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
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
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "پاک کردن جستجو")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.atRiskMembers.isNotEmpty()) {
                CompactChurnRadarCard(
                    atRiskMembers = state.atRiskMembers,
                    sendingMemberIds = state.sendingReminderMemberIds,
                    expanded = radarExpanded,
                    onToggleExpand = { radarExpanded = !radarExpanded },
                    onSelectMember = onSelectMember,
                    onSendReminder = onSendReminder,
                )
            }

            if (state.isLoadingList && state.members.isEmpty()) {
                LoadingStateView()
            } else if (state.members.isEmpty()) {
                EmptyStateView(
                    title = "عضوی یافت نشد",
                    subtitle = "نام یا شماره موبایل دیگری جستجو کنید یا عضو جدید ثبت نمایید.",
                    icon = Icons.Default.Groups,
                    actionLabel = "ثبت عضو جدید",
                    onAction = onAddMember,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.members, key = { it.member.id }) { item ->
                        val isSelected = state.selectedMemberDetail?.member?.id == item.member.id
                        MemberDirectoryItem(
                            summary = item,
                            nowMs = nowMs,
                            photoStore = photoStore,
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
private fun CompactChurnRadarCard(
    atRiskMembers: List<AtRiskMemberDto>,
    sendingMemberIds: Set<String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectMember: (String) -> Unit,
    onSendReminder: (AtRiskMemberDto) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = GymColors.AmberBg.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleExpand),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.PersonSearch,
                        contentDescription = null,
                        tint = GymColors.AmberFg,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "رادار ریزش (${atRiskMembers.size.formatFa()} عضو)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = GymColors.AmberFg,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "بستن" else "باز کردن",
                    tint = GymColors.AmberFg,
                )
            }

            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    atRiskMembers.take(6).forEach { item ->
                        val isSending = item.memberId in sendingMemberIds
                        val reasonBg = if (item.reason == ChurnRiskReason.EXPIRING_NO_RENEWAL) GymColors.RedBg else GymColors.AmberBg
                        val reasonFg = if (item.reason == ChurnRiskReason.EXPIRING_NO_RENEWAL) GymColors.RedFg else GymColors.AmberFg
                        val whatsAppUrl = buildWhatsAppUrl(
                            item.memberMobile,
                            "سلام ${item.memberName} عزیز، منتظر دیدارتان در باشگاه هستیم!",
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().clickable { onSelectMember(item.memberId) },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        item.memberName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatusBadge(item.reason.labelFa(), reasonBg, reasonFg)
                                }
                                Text(
                                    item.memberMobile.toPersianDigits(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onSendReminder(item) },
                                        enabled = !isSending,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp),
                                    ) {
                                        if (!isSending) {
                                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        LoadingButtonContent(isLoading = isSending, label = "پیام یادآوری", loadingLabel = "ارسال...")
                                    }
                                    if (whatsAppUrl != null) {
                                        OutlinedButton(
                                            onClick = { openExternalUrl(whatsAppUrl) },
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("واتساپ")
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
}

@Composable
private fun MemberDirectoryItem(
    summary: MemberSummaryDto,
    nowMs: Long,
    photoStore: MemberPhotoStore?,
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
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MemberAvatar(
                memberId = summary.member.id,
                fullName = summary.member.fullName,
                hasPhoto = summary.member.hasPhoto,
                photoStore = photoStore,
                size = 44.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(summary.member.fullName, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${summary.member.memberCode.toPersianDigits()} • ${summary.member.mobile.toPersianDigits()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                summary.activeSubscription?.let { sub ->
                    val expiringSoon = sub.isExpiringSoon(nowMs)
                    val (badgeBg, badgeFg) = subscriptionStatusColors(sub.status, expiringSoon)
                    StatusBadge(subscriptionBadgeLabelFa(sub, nowMs), badgeBg, badgeFg)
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
    photoStore: MemberPhotoStore?,
    nowMs: Long,
    isCompact: Boolean,
    isLoading: Boolean,
    isSaving: Boolean,
    isUploadingPhoto: Boolean,
    biometrics: List<BiometricCredentialSummaryDto>,
    isLoadingBiometrics: Boolean,
    biometricErrorMessage: String?,
    isEnrollingBiometric: Boolean,
    revokingBiometricId: String?,
    onOpenEnrollBiometric: () -> Unit,
    onRetryBiometrics: () -> Unit,
    onRevokeBiometric: (String) -> Unit,
    showBack: Boolean,
    onBack: () -> Unit,
    onEditMember: (com.gympro.domain.model.Member) -> Unit,
    onUploadPhoto: () -> Unit,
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
                subtitle = "برای مشاهده سوابق اشتراک، کیف پول و بدهی، روی نام عضو کلیک کنید.",
                icon = Icons.Default.Groups,
            )
            else -> {
                val member = detail.member
                val remainingCredit = (member.creditDebtLimitToman - member.debtBalanceToman).coerceAtLeast(0L)
                Column(
                    modifier = Modifier.fillMaxSize().padding(14.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (showBack) {
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                                }
                            }
                            MemberAvatar(
                                memberId = member.id,
                                fullName = member.fullName,
                                hasPhoto = member.hasPhoto,
                                photoStore = photoStore,
                                size = 72.dp,
                            )
                            Column {
                                Text(member.fullName, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "${member.memberCode.toPersianDigits()} • ${member.mobile.toPersianDigits()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onUploadPhoto,
                                enabled = !isUploadingPhoto && !isSaving,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                if (!isUploadingPhoto) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                                LoadingButtonContent(
                                    isLoading = isUploadingPhoto,
                                    label = "ثبت / تغییر عکس",
                                    loadingLabel = "در حال بارگذاری...",
                                    spinnerColor = MaterialTheme.colorScheme.primary,
                                )
                            }
                            OutlinedButton(
                                onClick = { onEditMember(member) },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("ویرایش")
                            }
                            Button(
                                onClick = onSellSubscription,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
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
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Default.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "موجودی کیف پول: ${member.walletBalanceToman.formatToman()}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (member.debtBalanceToman > 0L) {
                                    OutlinedButton(
                                        onClick = onSettleDebt,
                                        enabled = !isSaving,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = (if (isCompact) Modifier.fillMaxWidth() else Modifier)
                                            .defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Text("تسویه بدهی")
                                    }
                                }
                                Button(
                                    onClick = onTopUpWallet,
                                    enabled = member.isActive && !isSaving,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = (if (isCompact) Modifier.fillMaxWidth() else Modifier)
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("شارژ کیف پول")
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
                                            modifier = Modifier.weight(1f),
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
                                            modifier = Modifier.weight(1f),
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
                    Text("اشتراک‌ها (${detail.subscriptions.size.formatFa()})", style = MaterialTheme.typography.titleMedium)

                    if (detail.subscriptions.isEmpty()) {
                        EmptyStateView(
                            title = "هنوز اشتراکی برای این عضو ثبت نشده است",
                            subtitle = "برای شروع حضور عضو در باشگاه، اولین اشتراک را صادر کنید.",
                            icon = Icons.Default.CardMembership,
                            actionLabel = "فروش اشتراک",
                            onAction = onSellSubscription,
                        )
                    } else {
                        detail.subscriptions.forEach { sub ->
                            val expiringSoon = sub.isExpiringSoon(nowMs)
                            val (bg, fg) = subscriptionStatusColors(sub.status, expiringSoon)
                            val badgeLabel = subscriptionBadgeLabelFa(sub, nowMs)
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
                                        Text(sub.planTitleSnapshot, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        StatusBadge(badgeLabel, bg, fg)
                                    }
                                    Text(
                                        "شروع: ${sub.startsAtMs.formatJalaliDate()}  •  پایان مؤثر: ${sub.effectiveEndsAtMs.formatJalaliDate()}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    val quotaText = buildString {
                                        sub.remainingSessions?.let { rem ->
                                            append("جلسات: ${rem.formatFa()} از ${(sub.totalSessions ?: rem).formatFa()}  •  ")
                                        }
                                        append("فریز استفاده‌شده: ${sub.usedFreezeDays.formatFa()} از ${sub.maxFreezeDays.formatFa()} روز")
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
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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

                    HorizontalDivider(
                        thickness = GymElevation.border,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
                        ) {
                            Text("ثبت و مدیریت بیومتریک عضو", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${biometrics.size.formatFa()} اعتبار فعال ثبت‌شده",
                                style = MaterialTheme.typography.bodySmall.withTabularNums(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = onOpenEnrollBiometric,
                            enabled = !isEnrollingBiometric && !isSaving,
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(GymSpacing.xxs))
                            Text("ثبت بیومتریک")
                        }
                    }

                    // Stitch Privacy Guarantee Banner (Steel Mist infoContainer)
                    Surface(
                        shape = RoundedCornerShape(GymRadii.banner),
                        color = GymColors.InfoContainer,
                        contentColor = GymColors.OnInfoContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GymSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs)) {
                                Text(
                                    text = "تضمین حریم خصوصی و امنیت داده‌های بیومتریک",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "الگوی خام اثر انگشت یا تصویر چهره هرگز در سامانه نمایش داده نمی‌شود؛ تنها فراداده امن اعتبار (نوع، ارائه‌دهنده، کیفیت و تاریخ ثبت) برای مدیریت تردد قابل مشاهده است.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    when {
                        isLoadingBiometrics -> {
                            LoadingState(label = "در حال بارگذاری اعتبارهای بیومتریک...")
                        }
                        biometricErrorMessage != null && biometrics.isEmpty() -> {
                            ErrorState(
                                title = "بارگذاری داده‌های بیومتریک ناموفق بود",
                                message = biometricErrorMessage,
                                retryLabel = "تلاش مجدد",
                                onRetry = onRetryBiometrics,
                            )
                        }
                        biometrics.isEmpty() -> {
                            EmptyState(
                                title = "اعتبار بیومتریکی ثبت نشده است",
                                subtitle = "پس از اخذ رضایت آگاهانه عضو، اثر انگشت یا تشخیص چهره را برای ورود سریع ثبت کنید.",
                                icon = Icons.Default.Fingerprint,
                                actionLabel = "ثبت بیومتریک",
                                onAction = onOpenEnrollBiometric,
                            )
                        }
                        else -> {
                            biometricErrorMessage?.let { message ->
                                InlineMessageBanner(message = message, isError = true)
                            }
                            biometrics.forEach { credential ->
                                Surface(
                                    shape = RoundedCornerShape(GymRadii.card),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        GymElevation.border,
                                        MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(GymSpacing.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(GymRadii.card),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(GymSpacing.minTouchTarget),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.Fingerprint,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                                            ) {
                                                Text(
                                                    text = "${credential.type.labelFa()} • ${credential.provider.labelFa()}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                                StatusBadge(
                                                    text = "فعال",
                                                    backgroundColor = GymColors.SuccessContainer,
                                                    contentColor = GymColors.OnSuccessContainer,
                                                )
                                            }
                                            val qualityText = credential.qualityScore?.let { q ->
                                                val percent = (q * 100.0).toInt().toString().toPersianDigits()
                                                "کیفیت: $percent٪"
                                            } ?: "کیفیت: ثبت نشده"
                                            Text(
                                                text = "$qualityText • تاریخ ثبت: ${credential.createdAtMs.formatJalaliDate()}",
                                                style = MaterialTheme.typography.bodySmall.withTabularNums(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onRevokeBiometric(credential.id) },
                                            enabled = revokingBiometricId == null,
                                            shape = RoundedCornerShape(GymRadii.control),
                                            border = BorderStroke(
                                                GymElevation.border,
                                                MaterialTheme.colorScheme.error,
                                            ),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surface,
                                                contentColor = MaterialTheme.colorScheme.error,
                                            ),
                                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(GymSpacing.xxs))
                                            LoadingButtonContent(
                                                isLoading = revokingBiometricId == credential.id,
                                                label = "لغو اعتبار",
                                                loadingLabel = "لغو...",
                                                spinnerColor = MaterialTheme.colorScheme.error,
                                            )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnrollBiometricDialog(
    state: MembersUiState,
    onDismiss: () -> Unit,
    onConsentChange: (Boolean) -> Unit,
    onTypeChange: (BiometricType) -> Unit,
    onProviderChange: (BiometricProvider) -> Unit,
    onTemplateChange: (String) -> Unit,
    onQualityChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isEnrollingBiometric) onDismiss() },
        shape = RoundedCornerShape(GymRadii.sheet),
        title = { Text("ثبت اعتبار بیومتریک جدید") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.item),
            ) {
                state.errorMessage?.let {
                    InlineMessageBanner(message = it, isError = true)
                }
                Text("نوع بیومتریک", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(GymSpacing.compact),
                ) {
                    BiometricType.entries.forEach { type ->
                        FilterChip(
                            selected = state.biometricType == type,
                            onClick = { onTypeChange(type) },
                            enabled = !state.isEnrollingBiometric,
                            label = { Text(type.labelFa()) },
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        )
                    }
                }
                Text("ارائه‌دهنده", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(GymSpacing.compact),
                ) {
                    BiometricProvider.entries.forEach { provider ->
                        FilterChip(
                            selected = state.biometricProvider == provider,
                            onClick = { onProviderChange(provider) },
                            enabled = !state.isEnrollingBiometric,
                            label = { Text(provider.labelFa()) },
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        )
                    }
                }
                OutlinedTextField(
                    value = state.biometricTemplateInput,
                    onValueChange = onTemplateChange,
                    label = { Text("قالب بیومتریک رمزنگاری‌شده") },
                    enabled = !state.isEnrollingBiometric,
                    isError = state.biometricTemplateError != null,
                    supportingText = state.biometricTemplateError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.biometricQualityInput,
                    onValueChange = onQualityChange,
                    label = { Text("امتیاز کیفیت (۰ تا ۱، اختیاری)") },
                    singleLine = true,
                    enabled = !state.isEnrollingBiometric,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Surface(
                    shape = RoundedCornerShape(GymRadii.banner),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GymSpacing.minTouchTarget)
                            .clickable(enabled = !state.isEnrollingBiometric) {
                                onConsentChange(!state.biometricConsent)
                            }
                            .padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    ) {
                        Checkbox(
                            checked = state.biometricConsent,
                            enabled = !state.isEnrollingBiometric,
                            onCheckedChange = onConsentChange,
                        )
                        Text(
                            text = "رضایت آگاهانه عضو برای ثبت و استفاده از اعتبار بیومتریک اخذ شده است.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Text(
                    text = "قالب ارسالی باید از قبل توسط دستگاه بیومتریک رمزنگاری شده باشد؛ تصویر خام یا قالب ساده پذیرفته نمی‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isEnrollingBiometric && state.biometricConsent,
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                LoadingButtonContent(
                    isLoading = state.isEnrollingBiometric,
                    label = "ثبت بیومتریک",
                    loadingLabel = "در حال ثبت...",
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isEnrollingBiometric,
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                Text("انصراف")
            }
        },
    )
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
        onDismissRequest = { if (!state.isSaving) onDismiss() },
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
                    enabled = !state.isSaving,
                    isError = state.formFullNameError != null,
                    supportingText = state.formFullNameError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.formMobile,
                    onValueChange = { onFormChange(null, it, null, null, null, null) },
                    label = { Text("شماره موبایل") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.formMobileError != null,
                    supportingText = state.formMobileError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.formNationalCode,
                    onValueChange = { onFormChange(null, null, it, null, null, null) },
                    label = { Text("کد ملی (اختیاری)") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.formNationalCodeError != null,
                    supportingText = state.formNationalCodeError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.formNotes,
                    onValueChange = { onFormChange(null, null, null, it, null, null) },
                    label = { Text("یادداشت") },
                    enabled = !state.isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canManageCreditAndStatus) {
                    OutlinedTextField(
                        value = state.formCreditDebtLimit,
                        onValueChange = { onFormChange(null, null, null, null, it, null) },
                        label = { Text("سقف اعتبار نسیه (تومان)") },
                        singleLine = true,
                        enabled = !state.isSaving,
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
                                enabled = !state.isSaving,
                                onCheckedChange = { onFormChange(null, null, null, null, null, it) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSaving, label = "ذخیره")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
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
        onDismissRequest = { if (!state.isSaving) onDismiss() },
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
                                .defaultMinSize(minHeight = 48.dp)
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
                                    "${plan.durationDays.formatFa()} روز • ${plan.priceToman.formatToman()}",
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
                    enabled = !state.isSaving,
                    isError = state.discountError != null,
                    supportingText = state.discountError?.let { err -> { Text(err) } },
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
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSaving, label = "ثبت فروش و صدور فاکتور")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
        },
    )
}

@Composable
private fun FreezeSubscriptionDialog(
    sub: Subscription,
    days: String,
    daysError: String?,
    reason: String,
    isSaving: Boolean,
    onDaysChange: (String) -> Unit,
    onReasonChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val remainingQuota = (sub.maxFreezeDays - sub.usedFreezeDays).coerceAtLeast(0)
    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("فریز اشتراک ${sub.planTitleSnapshot}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("سهمیه فریز باقی‌مانده: ${remainingQuota.formatFa()} روز", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = days,
                    onValueChange = onDaysChange,
                    label = { Text("تعداد روز فریز") },
                    singleLine = true,
                    enabled = !isSaving,
                    isError = daysError != null,
                    supportingText = daysError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = onReasonChange,
                    label = { Text("علت فریز (اختیاری)") },
                    singleLine = true,
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = isSaving, label = "تایید فریز")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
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
        onDismissRequest = { if (!state.isSaving) onDismiss() },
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
                    enabled = !state.isSaving,
                    isError = state.topUpAmountError != null,
                    supportingText = state.topUpAmountError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canAddBonus) {
                    OutlinedTextField(
                        value = state.topUpBonusInput,
                        onValueChange = onBonusChange,
                        label = { Text("اعتبار هدیه / بونوس (تومان)") },
                        singleLine = true,
                        enabled = !state.isSaving,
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
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = state.topUpNoteInput,
                    onValueChange = onNoteChange,
                    label = { Text("توضیحات (اختیاری)") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving && (state.topUpAmountInput.toLongOrNull() ?: 0L) > 0L,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSaving, label = "تایید شارژ و ثبت فاکتور")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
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
    val inlineError = state.settleDebtAmountError ?: when {
        exceedsDebt -> "مبلغ بیشتر از بدهی فعلی است."
        exceedsWallet -> "مبلغ بیشتر از موجودی کیف پول است."
        else -> null
    }

    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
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
                    enabled = !state.isSaving,
                    isError = inlineError != null,
                    supportingText = inlineError?.let { err -> { Text(err) } },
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
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = state.settleDebtNoteInput,
                    onValueChange = onNoteChange,
                    label = { Text("توضیحات (اختیاری)") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving && enteredAmount > 0L && !exceedsDebt && !exceedsWallet,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSaving, label = "ثبت تسویه بدهی")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
        },
    )
}

private fun BiometricType.labelFa(): String = when (this) {
    BiometricType.FINGERPRINT -> "اثر انگشت"
    BiometricType.FACE -> "چهره"
}

private fun BiometricProvider.labelFa(): String = when (this) {
    BiometricProvider.LOCAL_USB -> "دستگاه USB محلی"
    BiometricProvider.ONNX_FACE -> "تشخیص چهره ONNX"
    BiometricProvider.EXTERNAL_TERMINAL -> "ترمینال بیومتریک خارجی"
    BiometricProvider.ANDROID_BIOMETRIC -> "بیومتریک اندروید"
}
