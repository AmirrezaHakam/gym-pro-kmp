package com.gympro.app.feature.checkin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.ConfirmDestructiveActionDialog
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.MemberAvatar
import com.gympro.app.ui.components.MemberPhotoStore
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.components.subscriptionStatusColors
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatJalaliDate
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.isExpiringSoon
import com.gympro.app.ui.format.subscriptionBadgeLabelFa
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import kotlin.time.Clock

@Composable
fun CheckInScreen(
    viewModel: CheckInViewModel,
    actorRole: StaffRole,
    expanded: Boolean,
    onShiftRefreshNeeded: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canVoid = RbacPolicy.hasPermission(actorRole, Permission.VOID_CHECKIN)
    val activeCheckInByMemberId = state.activeCheckIns.associateBy { it.checkIn.memberId }
    val nowMs = Clock.System.now().toEpochMilliseconds()

    LaunchedEffect(Unit) {
        viewModel.refreshAll()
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
                    MemberSearchPane(
                        state = state,
                        nowMs = nowMs,
                        photoStore = viewModel.photoStore,
                        activeCheckInByMemberId = activeCheckInByMemberId,
                        onSearchChange = viewModel::onSearchQueryChange,
                        onSearchSubmit = viewModel::submitSearchEnter,
                        onRefresh = viewModel::refreshAll,
                        onCheckInClick = viewModel::openCheckInDialog,
                        modifier = Modifier.weight(0.54f).fillMaxHeight(),
                    )
                    ActiveCheckInsPane(
                        state = state,
                        photoStore = viewModel.photoStore,
                        canVoid = canVoid,
                        onCheckOut = viewModel::checkOut,
                        onVoid = viewModel::openVoidDialog,
                        modifier = Modifier.weight(0.46f).fillMaxHeight(),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        SearchHeader(
                            query = state.searchQuery,
                            onQueryChange = viewModel::onSearchQueryChange,
                            onSearchSubmit = viewModel::submitSearchEnter,
                            onRefresh = viewModel::refreshAll,
                        )
                    }
                    item {
                        Text(
                            text = "حاضرین باشگاه (${state.activeCheckIns.size.formatFa()})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (state.activeCheckIns.isEmpty()) {
                        item {
                            EmptyStateView(
                                title = "در حال حاضر عضوی داخل باشگاه نیست",
                                subtitle = "با جستجوی نام یا شماره موبایل عضو، ورود جدید ثبت کنید.",
                                icon = Icons.Default.HowToReg,
                            )
                        }
                    } else {
                        items(state.activeCheckIns, key = { it.checkIn.id }) { item ->
                            ActiveCheckInCard(
                                item = item,
                                photoStore = viewModel.photoStore,
                                canVoid = canVoid,
                                isSubmitting = state.isSubmitting,
                                onCheckOut = { viewModel.checkOut(item.checkIn.id) },
                                onVoid = { viewModel.openVoidDialog(item) },
                            )
                        }
                    }
                    item {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text(
                            text = "جستجو و ثبت ورود اعضا",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (state.searchResults.isEmpty()) {
                        item {
                            EmptyStateView(
                                title = "عضوی یافت نشد",
                                subtitle = "عبارت جستجو را تغییر دهید یا از بخش اعضا عضو جدید ثبت کنید.",
                                icon = Icons.Default.Groups,
                            )
                        }
                    } else {
                        items(state.searchResults, key = { it.member.id }) { summary ->
                            MemberCheckInRow(
                                summary = summary,
                                nowMs = nowMs,
                                photoStore = viewModel.photoStore,
                                isCompact = isCompact,
                                activeCheckIn = activeCheckInByMemberId[summary.member.id],
                                onCheckInClick = { viewModel.openCheckInDialog(summary) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showCheckInDialog) {
        CheckInDialog(
            state = state,
            nowMs = nowMs,
            photoStore = viewModel.photoStore,
            availableLockers = viewModel.availableLockers(),
            onDismiss = viewModel::dismissCheckInDialog,
            onSelectSubscription = viewModel::onSelectSubscription,
            onSelectLocker = viewModel::onSelectLocker,
            onNotesChange = viewModel::onCheckInNotesChange,
            onConfirm = { viewModel.confirmCheckIn(onShiftRefreshNeeded) },
        )
    }

    state.voidTarget?.let { target ->
        if (state.showVoidConfirmStep) {
            ConfirmDestructiveActionDialog(
                title = "تایید نهایی لغو ورود",
                message = "آیا از لغو ورود «${target.memberName}» مطمئن هستید؟ در صورت کسر جلسه، ۱ جلسه بازگردانده شده و کمد آزاد می‌شود.",
                confirmLabel = "بله، لغو شود",
                isProcessing = state.isSubmitting,
                onConfirm = viewModel::confirmVoid,
                onDismiss = viewModel::dismissVoidConfirmation,
            )
        } else {
            VoidCheckInDialog(
                target = target,
                reason = state.voidReason,
                reasonError = state.voidReasonError,
                isSubmitting = state.isSubmitting,
                onReasonChange = viewModel::onVoidReasonChange,
                onDismiss = viewModel::dismissVoidDialog,
                onConfirm = viewModel::requestVoidConfirmation,
            )
        }
    }
}

@Composable
private fun SearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("جستجوی نام، موبایل یا کد عضویت...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "پاک کردن جستجو")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onRefresh,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی")
        }
    }
}

@Composable
private fun MemberSearchPane(
    state: CheckInUiState,
    nowMs: Long,
    photoStore: MemberPhotoStore?,
    activeCheckInByMemberId: Map<String, ActiveCheckInDto>,
    onSearchChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onRefresh: () -> Unit,
    onCheckInClick: (MemberSummaryDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("پذیرش و ثبت ورود سریع", style = MaterialTheme.typography.titleMedium)
            SearchHeader(
                query = state.searchQuery,
                onQueryChange = onSearchChange,
                onSearchSubmit = onSearchSubmit,
                onRefresh = onRefresh,
            )

            if (state.isLoading && state.searchResults.isEmpty()) {
                LoadingStateView()
            } else if (state.searchResults.isEmpty()) {
                EmptyStateView(
                    title = "عضوی با این مشخصات یافت نشد",
                    subtitle = "از بخش اعضا می‌توانید عضو جدید ثبت کنید.",
                    icon = Icons.Default.Groups,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.searchResults, key = { it.member.id }) { summary ->
                        MemberCheckInRow(
                            summary = summary,
                            nowMs = nowMs,
                            photoStore = photoStore,
                            isCompact = false,
                            activeCheckIn = activeCheckInByMemberId[summary.member.id],
                            onCheckInClick = { onCheckInClick(summary) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveCheckInsPane(
    state: CheckInUiState,
    photoStore: MemberPhotoStore?,
    canVoid: Boolean,
    onCheckOut: (String) -> Unit,
    onVoid: (ActiveCheckInDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val availableCount = state.lockers.count { it.status == LockerStatus.AVAILABLE }
    val totalCount = state.lockers.size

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
                Text(
                    text = "حاضرین باشگاه (${state.activeCheckIns.size.formatFa()})",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusBadge(
                    text = "کمد آزاد: ${availableCount.formatFa()} از ${totalCount.formatFa()}",
                    backgroundColor = GymColors.SlateBg,
                    contentColor = GymColors.SlateFg,
                )
            }

            if (state.activeCheckIns.isEmpty()) {
                EmptyStateView(
                    title = "هیچ عضوی در حال حاضر داخل نیست",
                    subtitle = "برای ثبت ورود، عضو را از پنل جستجو انتخاب کنید.",
                    icon = Icons.Default.HowToReg,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.activeCheckIns, key = { it.checkIn.id }) { item ->
                        ActiveCheckInCard(
                            item = item,
                            photoStore = photoStore,
                            canVoid = canVoid,
                            isSubmitting = state.isSubmitting,
                            onCheckOut = { onCheckOut(item.checkIn.id) },
                            onVoid = { onVoid(item) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberCheckInRow(
    summary: MemberSummaryDto,
    nowMs: Long,
    photoStore: MemberPhotoStore?,
    isCompact: Boolean,
    activeCheckIn: ActiveCheckInDto?,
    onCheckInClick: () -> Unit,
) {
    val sub = summary.activeSubscription
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MemberAvatar(
                    memberId = summary.member.id,
                    fullName = summary.member.fullName,
                    hasPhoto = summary.member.hasPhoto,
                    photoStore = photoStore,
                    size = 44.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(summary.member.fullName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = summary.member.memberCode.toPersianDigits(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = summary.member.mobile.toPersianDigits(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sub != null) {
                        val expiringSoon = sub.isExpiringSoon(nowMs)
                        val (bg, fg) = subscriptionStatusColors(sub.status, expiringSoon)
                        val badgeLabel = subscriptionBadgeLabelFa(sub, nowMs)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StatusBadge(
                                text = "${sub.planTitleSnapshot} ($badgeLabel)",
                                backgroundColor = bg,
                                contentColor = fg,
                            )
                            val sessionLabel = sub.remainingSessions?.let { "${it.formatFa()} جلسه" }
                                ?: "تا ${sub.effectiveEndsAtMs.formatJalaliDate()}"
                            Text(
                                text = sessionLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    } else {
                        StatusBadge(
                            text = "بدون اشتراک فعال",
                            backgroundColor = GymColors.RedBg,
                            contentColor = GymColors.RedFg,
                        )
                    }
                }

                if (!isCompact) {
                    MemberCheckInActionControl(
                        activeCheckIn = activeCheckIn,
                        memberActive = summary.member.isActive,
                        onCheckInClick = onCheckInClick,
                    )
                }
            }

            if (isCompact) {
                MemberCheckInActionControl(
                    activeCheckIn = activeCheckIn,
                    memberActive = summary.member.isActive,
                    onCheckInClick = onCheckInClick,
                    fillWidth = true,
                )
            }
        }
    }
}

@Composable
private fun MemberCheckInActionControl(
    activeCheckIn: ActiveCheckInDto?,
    memberActive: Boolean,
    onCheckInClick: () -> Unit,
    fillWidth: Boolean = false,
) {
    if (activeCheckIn != null) {
        val presentLabel = activeCheckIn.lockerNumber?.let {
            "حاضر در باشگاه • کمد ${it.toPersianDigits()}"
        } ?: "حاضر در باشگاه"
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = GymColors.SlateBg,
            border = BorderStroke(1.dp, GymColors.SlateFg.copy(alpha = 0.25f)),
            modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier,
        ) {
            Text(
                text = presentLabel,
                color = GymColors.SlateFg,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    } else {
        Button(
            onClick = onCheckInClick,
            enabled = memberActive,
            shape = RoundedCornerShape(8.dp),
            modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("ثبت ورود")
        }
    }
}

@Composable
private fun ActiveCheckInCard(
    item: ActiveCheckInDto,
    photoStore: MemberPhotoStore?,
    canVoid: Boolean,
    isSubmitting: Boolean,
    onCheckOut: () -> Unit,
    onVoid: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MemberAvatar(
                    memberId = item.checkIn.memberId,
                    fullName = item.memberName,
                    hasPhoto = item.hasPhoto,
                    photoStore = photoStore,
                    size = 42.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.memberName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "ورود: ${item.checkIn.checkedInAtMs.formatJalaliDateTime()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.lockerNumber != null) {
                    StatusBadge(
                        text = "کمد ${item.lockerNumber!!.toPersianDigits()}",
                        backgroundColor = GymColors.PrimaryContainer,
                        contentColor = GymColors.OnPrimaryContainer,
                    )
                }
            }

            val subInfo = buildString {
                item.remainingSessions?.let { append("جلسات باقی‌مانده: ${it.formatFa()}  •  ") }
                append("پایان اعتبار: ${item.effectiveEndsAtMs.formatJalaliDate()}")
            }
            Text(subInfo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onCheckOut,
                    enabled = !isSubmitting,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("خروج")
                }
                if (canVoid) {
                    OutlinedButton(
                        onClick = onVoid,
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = GymColors.RedFg),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("لغو ورود")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckInDialog(
    state: CheckInUiState,
    nowMs: Long,
    photoStore: MemberPhotoStore?,
    availableLockers: List<Locker>,
    onDismiss: () -> Unit,
    onSelectSubscription: (String) -> Unit,
    onSelectLocker: (String?) -> Unit,
    onNotesChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val detail = state.selectedMemberDetail
    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onDismiss() },
        title = { Text(detail?.let { "ثبت ورود: ${it.member.fullName}" } ?: "در حال دریافت اطلاعات...") },
        text = {
            if (detail == null) {
                LoadingStateView(modifier = Modifier.height(140.dp))
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MemberAvatar(
                            memberId = detail.member.id,
                            fullName = detail.member.fullName,
                            hasPhoto = detail.member.hasPhoto,
                            photoStore = photoStore,
                            size = 88.dp,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(detail.member.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${detail.member.memberCode.toPersianDigits()} • ${detail.member.mobile.toPersianDigits()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            StatusBadge(
                                text = if (detail.member.hasPhoto) "تصویر ثبت شده (تطبیق چهره)" else "بدون تصویر",
                                backgroundColor = if (detail.member.hasPhoto) GymColors.EmeraldBg else GymColors.SlateBg,
                                contentColor = if (detail.member.hasPhoto) GymColors.EmeraldFg else GymColors.SlateFg,
                            )
                        }
                    }
                    HorizontalDivider()
                    Text("انتخاب اشتراک:", style = MaterialTheme.typography.labelLarge)
                    if (detail.subscriptions.isEmpty()) {
                        Text("این عضو هیچ اشتراکی ندارد.", color = GymColors.RedFg)
                    } else {
                        detail.subscriptions.forEach { sub ->
                            val expiringSoon = sub.isExpiringSoon(nowMs)
                            val (bg, fg) = subscriptionStatusColors(sub.status, expiringSoon)
                            val badgeLabel = subscriptionBadgeLabelFa(sub, nowMs)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { onSelectSubscription(sub.id) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state.selectedSubscriptionId == sub.id,
                                    onClick = { onSelectSubscription(sub.id) },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sub.planTitleSnapshot, fontWeight = FontWeight.Bold)
                                    val desc = buildString {
                                        append("تا ${sub.effectiveEndsAtMs.formatJalaliDate()}")
                                        sub.remainingSessions?.let { append(" • ${it.formatFa()} جلسه") }
                                    }
                                    Text(desc, style = MaterialTheme.typography.bodySmall)
                                }
                                StatusBadge(badgeLabel, bg, fg)
                            }
                        }
                    }

                    Text("انتخاب کمد آزاد (اختیاری):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = state.selectedLockerId == null,
                            onClick = { onSelectLocker(null) },
                            label = { Text("بدون کمد") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                        availableLockers.forEach { locker ->
                            FilterChip(
                                selected = state.selectedLockerId == locker.id,
                                onClick = { onSelectLocker(locker.id) },
                                label = { Text(locker.lockerNumber.toPersianDigits()) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.checkInNotes,
                        onValueChange = onNotesChange,
                        label = { Text("یادداشت (اختیاری)") },
                        singleLine = true,
                        enabled = !state.isSubmitting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            val activeSubExists = detail?.subscriptions?.any {
                it.id == state.selectedSubscriptionId && it.status == SubscriptionStatus.ACTIVE
            } == true
            Button(
                onClick = onConfirm,
                enabled = detail != null && !state.isSubmitting && detail.subscriptions.isNotEmpty(),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(
                    isLoading = state.isSubmitting,
                    label = if (activeSubExists) "تایید و ثبت ورود" else "ارسال درخواست ورود",
                )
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
private fun VoidCheckInDialog(
    target: ActiveCheckInDto,
    reason: String,
    reasonError: String?,
    isSubmitting: Boolean,
    onReasonChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("لغو ورود ${target.memberName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "با لغو ورود، کمد آزاد شده و در صورت کسر جلسه، ۱ جلسه به اشتراک بازمی‌گردد.".toPersianDigits(),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = onReasonChange,
                    label = { Text("دلیل لغو ورود (الزامی)") },
                    singleLine = false,
                    enabled = !isSubmitting,
                    isError = reasonError != null,
                    supportingText = reasonError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSubmitting,
                colors = ButtonDefaults.buttonColors(containerColor = GymColors.RedFg),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("ادامه و تایید لغو")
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
