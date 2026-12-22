package com.gympro.app.feature.lockers

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.LockerViewDto

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LockerGridScreen(
    viewModel: LockerGridViewModel,
    expanded: Boolean,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.loadLockers()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(if (expanded) 16.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("مدیریت کمدها", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "وضعیت لحظه‌ای کمدها، آزادسازی دستی و تعمیرات",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = viewModel::openAddDialog,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("+ کمد جدید")
            }
        }

        state.errorMessage?.let {
            InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearMessages)
        }
        state.successMessage?.let {
            InlineMessageBanner(message = it, isError = false, onDismiss = viewModel::clearMessages)
        }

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
        ChipSelector(
            label = "ناحیه",
            options = listOf<Pair<String?, String>>(null to "همه") + state.zones.map { it to it },
            selected = state.zoneFilter,
            onSelect = viewModel::onZoneFilterChange,
        )

        when {
            state.isLoading && state.lockers.isEmpty() -> {
                LoadingStateView(label = "در حال بارگذاری کمدها...")
            }
            state.errorMessage != null && state.lockers.isEmpty() -> {
                EmptyStateView(
                    title = "بارگذاری کمدها ناموفق بود",
                    subtitle = "اتصال به سرور را بررسی کنید و دوباره تلاش کنید.",
                    icon = Icons.Default.ErrorOutline,
                    actionLabel = "تلاش مجدد",
                    onAction = viewModel::loadLockers,
                )
            }
            state.filteredLockers.isEmpty() -> {
                EmptyStateView(
                    title = if (state.lockers.isEmpty()) "هیچ کمدی ثبت نشده است" else "کمدی با این فیلترها یافت نشد",
                    subtitle = if (state.lockers.isEmpty()) {
                        "برای شروع، اولین کمد باشگاه را با دکمه «+ کمد جدید» اضافه کنید."
                    } else {
                        "فیلترها را تغییر دهید یا فیلترها را روی «همه» بگذارید."
                    },
                    icon = Icons.Default.Lock,
                    actionLabel = if (state.lockers.isEmpty()) "تلاش مجدد" else null,
                    onAction = if (state.lockers.isEmpty()) viewModel::loadLockers else null,
                )
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (expanded) 170.dp else 148.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.filteredLockers, key = { it.id }) { locker ->
                        LockerTile(
                            locker = locker,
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
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEach { (value, text) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(text) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun LockerTile(
    locker: LockerViewDto,
    onClick: () -> Unit,
) {
    val (statusBg, statusFg) = lockerStatusColors(locker.status)
    val (genderBg, genderFg) = lockerGenderColors(locker.gender)

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                    text = locker.number,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                StatusBadge(
                    text = locker.status.labelFa(),
                    backgroundColor = statusBg,
                    contentColor = statusFg,
                )
            }
            Text(
                text = "ناحیه: ${locker.zone}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatusBadge(
                text = locker.gender.labelFa(),
                backgroundColor = genderBg,
                contentColor = genderFg,
            )
            Text(
                text = when (locker.status) {
                    LockerStatus.OCCUPIED -> locker.currentMemberName?.takeIf { it.isNotBlank() } ?: "عضو نامشخص"
                    LockerStatus.MAINTENANCE -> "در دست تعمیر"
                    LockerStatus.AVAILABLE -> "آماده تحویل"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (locker.status == LockerStatus.OCCUPIED) FontWeight.Bold else FontWeight.Normal,
                color = if (locker.status == LockerStatus.OCCUPIED) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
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
    val (statusBg, statusFg) = lockerStatusColors(locker.status)
    val isOccupied = locker.status == LockerStatus.OCCUPIED

    AlertDialog(
        onDismissRequest = { if (!isMutating) onDismiss() },
        title = { Text("کمد ${locker.number}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("وضعیت:", style = MaterialTheme.typography.bodyMedium)
                    StatusBadge(
                        text = locker.status.labelFa(),
                        backgroundColor = statusBg,
                        contentColor = statusFg,
                    )
                }
                Text("ناحیه: ${locker.zone}", style = MaterialTheme.typography.bodyMedium)
                Text("جنسیت: ${locker.gender.labelFa()}", style = MaterialTheme.typography.bodyMedium)
                if (isOccupied) {
                    Text(
                        text = "متصدی فعلی: ${locker.currentMemberName?.takeIf { it.isNotBlank() } ?: locker.currentMemberId ?: "نامشخص"}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    locker.assignedAtMs?.let { assignedAt ->
                        Text(
                            text = "زمان تخصیص: ${assignedAt.formatJalaliDateTime()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "آزادسازی دستی، کمد را آزاد و تخصیص را با دلیل STAFF_OVERRIDE ثبت می‌کند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
        },
        confirmButton = {
            if (isOccupied) {
                Button(
                    onClick = onForceRelease,
                    enabled = !isMutating,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GymColors.RedFg,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    LoadingButtonContent(
                        isLoading = isMutating,
                        label = "آزادسازی دستی",
                        loadingLabel = "در حال آزادسازی...",
                        spinnerColor = Color.White,
                    )
                }
            } else {
                Button(
                    onClick = onToggleMaintenance,
                    enabled = !isMutating,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("بستن")
            }
        },
    )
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
        title = { Text("افزودن کمد جدید") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LockerGender.entries.forEach { gender ->
                        FilterChip(
                            selected = state.addGender == gender,
                            onClick = { onGenderChange(gender) },
                            enabled = !state.isMutating,
                            label = { Text(gender.labelFa()) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isMutating,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("انصراف")
            }
        },
    )
}

@Composable
private fun lockerStatusColors(status: LockerStatus): Pair<Color, Color> = when (status) {
    LockerStatus.AVAILABLE -> GymColors.EmeraldBg to GymColors.EmeraldFg
    LockerStatus.OCCUPIED -> GymColors.RedBg to GymColors.RedFg
    LockerStatus.MAINTENANCE -> GymColors.AmberBg to GymColors.AmberFg
}

@Composable
private fun lockerGenderColors(gender: LockerGender): Pair<Color, Color> = when (gender) {
    LockerGender.MALE -> GymColors.InfoBg to GymColors.InfoFg
    LockerGender.FEMALE -> GymColors.AmberBg to GymColors.AmberFg
    LockerGender.ANY -> GymColors.SlateBg to GymColors.SlateFg
}

private fun LockerStatus.labelFa(): String = when (this) {
    LockerStatus.AVAILABLE -> "آزاد"
    LockerStatus.OCCUPIED -> "اشغال"
    LockerStatus.MAINTENANCE -> "تعمیرات"
}

private fun LockerGender.labelFa(): String = when (this) {
    LockerGender.MALE -> "آقایان"
    LockerGender.FEMALE -> "بانوان"
    LockerGender.ANY -> "مشترک"
}
