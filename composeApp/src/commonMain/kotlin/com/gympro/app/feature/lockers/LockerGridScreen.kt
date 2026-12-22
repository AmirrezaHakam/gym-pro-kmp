package com.gympro.app.feature.lockers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.gympro.app.ui.components.EmptyState
import com.gympro.app.ui.components.ErrorState
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingState
import com.gympro.app.ui.components.LockerCard
import com.gympro.app.ui.components.LockerChip
import com.gympro.app.ui.components.OfflineBanner
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.components.labelFa
import com.gympro.app.ui.components.lockerDtoStatusColors
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.app.ui.theme.GymElevation
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.LockerViewDto

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LockerGridScreen(
    viewModel: LockerGridViewModel,
    expanded: Boolean,
    isOffline: Boolean = false,
    showOfflineBanner: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.loadLockers()
    }

    val totalCount = state.lockers.size
    val availableCount = state.lockers.count { it.status == LockerStatus.AVAILABLE }
    val occupiedCount = state.lockers.count { it.status == LockerStatus.OCCUPIED }
    val maintenanceCount = state.lockers.count { it.status == LockerStatus.MAINTENANCE }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(if (expanded) GymSpacing.section else GymSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(GymSpacing.sm),
    ) {
        if (isOffline && showOfflineBanner) {
            OfflineBanner()
        }

        // Header + KPI chips + primary add CTA
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(GymSpacing.xs),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs)) {
                Text(
                    text = "مدیریت و نقشه کمدها",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "پایش لحظه‌ای وضعیت کمدها، فیلتر زون، آزادسازی دستی و تعمیرات",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = viewModel::openAddDialog,
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(GymSpacing.xxs))
                Text("کمد جدید")
            }
        }

        // Live KPI count chips
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.xs),
        ) {
            LockerChip(
                text = "کل ${totalCount.toString().toPersianDigits()}",
                backgroundColor = GymColors.NeutralContainer,
                contentColor = GymColors.OnNeutralContainer,
                borderColor = null,
            )
            LockerChip(
                text = "آزاد ${availableCount.toString().toPersianDigits()}",
                backgroundColor = GymColors.SuccessContainer,
                contentColor = GymColors.OnSuccessContainer,
                borderColor = null,
            )
            LockerChip(
                text = "اشغال ${occupiedCount.toString().toPersianDigits()}",
                backgroundColor = GymColors.DangerContainer,
                contentColor = GymColors.OnDangerContainer,
                borderColor = null,
            )
            LockerChip(
                text = "تعمیرات ${maintenanceCount.toString().toPersianDigits()}",
                backgroundColor = GymColors.MaintenanceContainer,
                contentColor = GymColors.OnMaintenanceContainer,
                borderColor = null,
            )
        }

        state.errorMessage?.let {
            if (state.lockers.isNotEmpty()) {
                InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearMessages)
            }
        }
        state.successMessage?.let {
            InlineMessageBanner(message = it, isError = false, onDismiss = viewModel::clearMessages)
        }

        // Filter bar pane
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(GymRadii.pane),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(GymSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.xs),
            ) {
                ChipSelector(
                    label = "وضعیت",
                    options = listOf<Pair<LockerStatus?, String>>(
                        null to "همه",
                        LockerStatus.AVAILABLE to "آزاد",
                        LockerStatus.OCCUPIED to "اشغال",
                        LockerStatus.MAINTENANCE to "تعمیرات",
                    ),
                    selected = state.statusFilter,
                    onSelect = viewModel::onStatusFilterChange,
                )
                ChipSelector(
                    label = "جنسیت",
                    options = listOf<Pair<LockerGender?, String>>(
                        null to "همه",
                        LockerGender.MALE to "آقایان",
                        LockerGender.FEMALE to "بانوان",
                        LockerGender.ANY to "مشترک",
                    ),
                    selected = state.genderFilter,
                    onSelect = viewModel::onGenderFilterChange,
                )
                if (state.zones.isNotEmpty()) {
                    ChipSelector(
                        label = "ناحیه",
                        options = listOf<Pair<String?, String>>(null to "همه") + state.zones.map { it to it },
                        selected = state.zoneFilter,
                        onSelect = viewModel::onZoneFilterChange,
                    )
                }
            }
        }

        when {
            state.isLoading && state.lockers.isEmpty() -> {
                LoadingState(label = "در حال بارگذاری وضعیت کمدها...")
            }
            state.errorMessage != null && state.lockers.isEmpty() -> {
                ErrorState(
                    title = "بارگذاری کمدها ناموفق بود",
                    message = state.errorMessage,
                    retryLabel = "تلاش مجدد",
                    onRetry = viewModel::loadLockers,
                )
            }
            state.filteredLockers.isEmpty() -> {
                EmptyState(
                    title = if (state.lockers.isEmpty()) "هیچ کمدی ثبت نشده است" else "کمدی با این فیلترها یافت نشد",
                    subtitle = if (state.lockers.isEmpty()) {
                        "برای شروع، اولین کمد باشگاه را با دکمه «کمد جدید» اضافه کنید."
                    } else {
                        "فیلترها را تغییر دهید یا فیلتر وضعیت را روی «همه» بگذارید."
                    },
                    icon = Icons.Default.Lock,
                    actionLabel = if (state.lockers.isEmpty()) "تلاش مجدد" else "نمایش همه",
                    onAction = if (state.lockers.isEmpty()) {
                        viewModel::loadLockers
                    } else {
                        {
                            viewModel.onStatusFilterChange(null)
                            viewModel.onGenderFilterChange(null)
                            viewModel.onZoneFilterChange(null)
                        }
                    },
                )
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (expanded) 176.dp else 152.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.item),
                    verticalArrangement = Arrangement.spacedBy(GymSpacing.item),
                ) {
                    items(state.filteredLockers, key = { it.id }) { locker ->
                        LockerCard(
                            locker = locker,
                            isSelected = state.selectedLocker?.id == locker.id,
                            onClick = { viewModel.selectLocker(locker) },
                        )
                    }
                }
            }
        }
    }

    state.selectedLocker?.let { locker ->
        LockerDetailDialog(
            locker = locker,
            isMutating = state.isMutating,
            onDismiss = viewModel::dismissLockerDetail,
            onForceRelease = viewModel::forceReleaseSelected,
            onToggleMaintenance = { viewModel.toggleMaintenance(locker) },
        )
    }

    if (state.showAddDialog) {
        AddLockerDialog(
            state = state,
            onDismiss = viewModel::dismissAddDialog,
            onNumberChange = viewModel::onAddNumberChange,
            onZoneChange = viewModel::onAddZoneChange,
            onGenderChange = viewModel::onAddGenderChange,
            onConfirm = viewModel::confirmAddLocker,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipSelector(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
        ) {
            options.forEach { (value, text) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(text) },
                    shape = RoundedCornerShape(GymRadii.control),
                    modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                )
            }
        }
    }
}

@Composable
private fun LockerDetailDialog(
    locker: LockerViewDto,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onForceRelease: () -> Unit,
    onToggleMaintenance: () -> Unit,
) {
    val (statusBg, statusFg) = lockerDtoStatusColors(locker.status)
    val isOccupied = locker.status == LockerStatus.OCCUPIED

    AlertDialog(
        onDismissRequest = { if (!isMutating) onDismiss() },
        shape = RoundedCornerShape(GymRadii.sheet),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                ) {
                    Surface(
                        shape = RoundedCornerShape(GymRadii.card),
                        color = statusBg,
                        contentColor = statusFg,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = locker.number.toPersianDigits(),
                                style = MaterialTheme.typography.titleMedium.withTabularNums(),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "کمد ${locker.number.toPersianDigits()}",
                            style = MaterialTheme.typography.titleMedium.withTabularNums(),
                        )
                        Text(
                            text = "${locker.gender.labelFa()} • زون ${locker.zone}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StatusBadge(
                    text = locker.status.labelFa(),
                    backgroundColor = statusBg,
                    contentColor = statusFg,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.sm)) {
                Surface(
                    shape = RoundedCornerShape(GymRadii.card),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GymSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    ) {
                        if (isOccupied) {
                            DetailRow(
                                label = "عضو استفاده‌کننده",
                                value = locker.currentMemberName?.takeIf { it.isNotBlank() }
                                    ?: locker.currentMemberId
                                    ?: "نامشخص",
                            )
                            locker.assignedAtMs?.let { assignedAt ->
                                DetailRow(
                                    label = "زمان تخصیص",
                                    value = assignedAt.formatJalaliDateTime(),
                                )
                            }
                        } else {
                            Text(
                                text = if (locker.status == LockerStatus.MAINTENANCE) {
                                    "این کمد در حالت تعمیرات است و در تخصیص خودکار استفاده نمی‌شود."
                                } else {
                                    "این کمد آزاد است و آماده تخصیص به عضو بعدی است."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (isOccupied) {
                    Surface(
                        shape = RoundedCornerShape(GymRadii.banner),
                        color = GymColors.WarningContainer,
                        contentColor = GymColors.OnWarningContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(GymSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "آزادسازی دستی، کمد را آزاد و تخصیص را با دلیل STAFF_OVERRIDE در گزارش حسابرسی ثبت می‌کند.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isOccupied) {
                Button(
                    onClick = onForceRelease,
                    enabled = !isMutating,
                    shape = RoundedCornerShape(GymRadii.control),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(GymSpacing.compact))
                    LoadingButtonContent(
                        isLoading = isMutating,
                        label = "آزادسازی دستی",
                        loadingLabel = "در حال آزادسازی...",
                        spinnerColor = MaterialTheme.colorScheme.onError,
                    )
                }
            } else {
                Button(
                    onClick = onToggleMaintenance,
                    enabled = !isMutating,
                    shape = RoundedCornerShape(GymRadii.control),
                    modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                ) {
                    LoadingButtonContent(
                        isLoading = isMutating,
                        label = if (locker.status == LockerStatus.MAINTENANCE) "بازگشت به آزاد" else "انتقال به تعمیرات",
                        loadingLabel = "در حال ثبت...",
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isMutating,
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                Text("بستن")
            }
        },
    )
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.withTabularNums(),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddLockerDialog(
    state: LockerGridUiState,
    onDismiss: () -> Unit,
    onNumberChange: (String) -> Unit,
    onZoneChange: (String) -> Unit,
    onGenderChange: (LockerGender) -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isMutating) onDismiss() },
        shape = RoundedCornerShape(GymRadii.sheet),
        title = { Text("افزودن کمد جدید") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.item),
            ) {
                state.errorMessage?.let {
                    InlineMessageBanner(message = it, isError = true)
                }
                OutlinedTextField(
                    value = state.addNumber,
                    onValueChange = onNumberChange,
                    label = { Text("شماره کمد") },
                    singleLine = true,
                    enabled = !state.isMutating,
                    isError = state.addNumberError != null,
                    supportingText = state.addNumberError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.addZone,
                    onValueChange = onZoneChange,
                    label = { Text("ناحیه (Zone)") },
                    singleLine = true,
                    enabled = !state.isMutating,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("جنسیت", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
                ) {
                    LockerGender.entries.forEach { gender ->
                        FilterChip(
                            selected = state.addGender == gender,
                            onClick = { onGenderChange(gender) },
                            enabled = !state.isMutating,
                            label = { Text(gender.labelFa()) },
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isMutating,
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                LoadingButtonContent(
                    isLoading = state.isMutating,
                    label = "ثبت کمد",
                    loadingLabel = "در حال ثبت...",
                )
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !state.isMutating,
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                Text("انصراف")
            }
        },
    )
}
