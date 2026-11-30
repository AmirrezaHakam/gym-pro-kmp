package com.gympro.app.feature.checkin

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Login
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.components.subscriptionStatusColors
import com.gympro.app.ui.format.formatJalaliDate
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy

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

    LaunchedEffect(Unit) {
        viewModel.refreshAll()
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
                MemberSearchPane(
                    state = state,
                    activeCheckInByMemberId = activeCheckInByMemberId,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onRefresh = viewModel::refreshAll,
                    onCheckInClick = viewModel::openCheckInDialog,
                    modifier = Modifier.weight(0.54f).fillMaxHeight(),
                )
                ActiveCheckInsPane(
                    state = state,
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
                        onRefresh = viewModel::refreshAll,
                    )
                }
                item {
                    Text(
                        text = "حاضرین باشگاه (${state.activeCheckIns.size})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (state.activeCheckIns.isEmpty()) {
                    item {
                        EmptyStateView(title = "در حال حاضر عضوی داخل باشگاه نیست")
                    }
                } else {
                    items(state.activeCheckIns, key = { it.checkIn.id }) { item ->
                        ActiveCheckInCard(
                            item = item,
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
                    item { EmptyStateView(title = "عضوی یافت نشد") }
                } else {
                    items(state.searchResults, key = { it.member.id }) { summary ->
                        MemberCheckInRow(
                            summary = summary,
                            activeCheckIn = activeCheckInByMemberId[summary.member.id],
                            onCheckInClick = { viewModel.openCheckInDialog(summary) },
                        )
                    }
                }
            }
        }
    }

    if (state.showCheckInDialog) {
        CheckInDialog(
            state = state,
            availableLockers = viewModel.availableLockers(),
            onDismiss = viewModel::dismissCheckInDialog,
            onSelectSubscription = viewModel::onSelectSubscription,
            onSelectLocker = viewModel::onSelectLocker,
            onNotesChange = viewModel::onCheckInNotesChange,
            onConfirm = { viewModel.confirmCheckIn(onShiftRefreshNeeded) },
        )
    }

    state.voidTarget?.let { target ->
        VoidCheckInDialog(
            target = target,
            reason = state.voidReason,
            isSubmitting = state.isSubmitting,
            onReasonChange = viewModel::onVoidReasonChange,
            onDismiss = viewModel::dismissVoidDialog,
            onConfirm = viewModel::confirmVoid,
        )
    }
}

@Composable
private fun SearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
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
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRefresh) {
            Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی")
        }
    }
}

@Composable
private fun MemberSearchPane(
    state: CheckInUiState,
    activeCheckInByMemberId: Map<String, ActiveCheckInDto>,
    onSearchChange: (String) -> Unit,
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
            SearchHeader(query = state.searchQuery, onQueryChange = onSearchChange, onRefresh = onRefresh)

            if (state.isLoading && state.searchResults.isEmpty()) {
                LoadingStateView()
            } else if (state.searchResults.isEmpty()) {
                EmptyStateView(
                    title = "عضوی با این مشخصات یافت نشد",
                    subtitle = "از بخش اعضا می‌توانید عضو جدید ثبت کنید.",
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.searchResults, key = { it.member.id }) { summary ->
                        MemberCheckInRow(
                            summary = summary,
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
                    text = "حاضرین باشگاه (${state.activeCheckIns.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusBadge(
                    text = "کمد آزاد: $availableCount از $totalCount",
                    backgroundColor = GymColors.SlateBg,
                    contentColor = GymColors.SlateFg,
                )
            }

            if (state.activeCheckIns.isEmpty()) {
                EmptyStateView(
                    title = "هیچ عضوی در حال حاضر داخل نیست",
                    subtitle = "برای ثبت ورود، عضو را از پنل جستجو انتخاب کنید.",
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.activeCheckIns, key = { it.checkIn.id }) { item ->
                        ActiveCheckInCard(
                            item = item,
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

@Composable
private fun MemberCheckInRow(
    summary: MemberSummaryDto,
    activeCheckIn: ActiveCheckInDto?,
    onCheckInClick: () -> Unit,
) {
    val sub = summary.activeSubscription
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(summary.member.fullName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = summary.member.memberCode,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = summary.member.mobile,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sub != null) {
                    val (bg, fg) = subscriptionStatusColors(sub.status)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusBadge(text = "${sub.planTitleSnapshot} (${sub.status.labelFa()})", backgroundColor = bg, contentColor = fg)
                        val sessionLabel = sub.remainingSessions?.let { "$it جلسه" }
                            ?: "تا ${sub.effectiveEndsAtMs.formatJalaliDate()}"
                        Text(sessionLabel, style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    StatusBadge(
                        text = "بدون اشتراک فعال",
                        backgroundColor = GymColors.RedBg,
                        contentColor = GymColors.RedFg,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))
            if (activeCheckIn != null) {
                val presentLabel = activeCheckIn.lockerNumber?.let { "حاضر در باشگاه • کمد $it" } ?: "حاضر در باشگاه"
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = GymColors.SlateBg,
                    border = BorderStroke(1.dp, GymColors.SlateFg.copy(alpha = 0.25f)),
                ) {
                    Text(
                        text = presentLabel,
                        color = GymColors.SlateFg,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            } else {
                Button(
                    onClick = onCheckInClick,
                    enabled = summary.member.isActive,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ثبت ورود")
                }
            }
        }
    }
}

@Composable
private fun ActiveCheckInCard(
    item: ActiveCheckInDto,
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(item.memberName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "ورود: ${item.checkIn.checkedInAtMs.formatJalaliDateTime()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.lockerNumber != null) {
                    StatusBadge(
                        text = "کمد ${item.lockerNumber}",
                        backgroundColor = GymColors.PrimaryContainer,
                        contentColor = GymColors.OnPrimaryContainer,
                    )
                }
            }

            val subInfo = buildString {
                item.remainingSessions?.let { append("جلسات باقی‌مانده: $it  •  ") }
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
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Icon(Icons.Default.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("خروج")
                }
                if (canVoid) {
                    OutlinedButton(
                        onClick = onVoid,
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = GymColors.RedFg),
                        shape = RoundedCornerShape(8.dp),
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
    availableLockers: List<Locker>,
    onDismiss: () -> Unit,
    onSelectSubscription: (String) -> Unit,
    onSelectLocker: (String?) -> Unit,
    onNotesChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val detail = state.selectedMemberDetail
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(detail?.let { "ثبت ورود: ${it.member.fullName}" } ?: "در حال دریافت اطلاعات...") },
        text = {
            if (detail == null) {
                LoadingStateView(modifier = Modifier.height(140.dp))
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("انتخاب اشتراک:", style = MaterialTheme.typography.labelLarge)
                    if (detail.subscriptions.isEmpty()) {
                        Text("این عضو هیچ اشتراکی ندارد.", color = GymColors.RedFg)
                    } else {
                        detail.subscriptions.forEach { sub ->
                            val (bg, fg) = subscriptionStatusColors(sub.status)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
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
                                        sub.remainingSessions?.let { append(" • $it جلسه") }
                                    }
                                    Text(desc, style = MaterialTheme.typography.bodySmall)
                                }
                                StatusBadge(sub.status.labelFa(), bg, fg)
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
                        )
                        availableLockers.forEach { locker ->
                            FilterChip(
                                selected = state.selectedLockerId == locker.id,
                                onClick = { onSelectLocker(locker.id) },
                                label = { Text(locker.lockerNumber) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.checkInNotes,
                        onValueChange = onNotesChange,
                        label = { Text("یادداشت (اختیاری)") },
                        singleLine = true,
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
            ) {
                Text(if (activeSubExists) "تایید و ثبت ورود" else "ارسال درخواست ورود")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun VoidCheckInDialog(
    target: ActiveCheckInDto,
    reason: String,
    isSubmitting: Boolean,
    onReasonChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("لغو ورود ${target.memberName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "با لغو ورود، کمد آزاد شده و در صورت کسر جلسه، ۱ جلسه به اشتراک بازمی‌گردد.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = onReasonChange,
                    label = { Text("دلیل لغو ورود (الزامی)") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSubmitting && reason.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = GymColors.RedFg),
            ) {
                Text("تایید لغو ورود")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}
