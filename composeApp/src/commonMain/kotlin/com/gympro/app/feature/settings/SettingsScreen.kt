package com.gympro.app.feature.settings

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.components.lockerStatusColors
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.formatWithSeparators
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.data.storage.THEME_MODE_DARK
import com.gympro.data.storage.THEME_MODE_LIGHT
import com.gympro.data.storage.THEME_MODE_SYSTEM
import com.gympro.domain.dto.SmsLogsPageDto
import com.gympro.domain.dto.BackupVerifyResponse
import com.gympro.domain.dto.SystemHealthDto
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.SmsSendStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    actorRole: StaffRole,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val canManagePlans = RbacPolicy.hasPermission(actorRole, Permission.MANAGE_PLANS)
    val canManageLockers = RbacPolicy.hasPermission(actorRole, Permission.MANAGE_LOCKERS)
    val canManageStaff = RbacPolicy.hasPermission(actorRole, Permission.MANAGE_STAFF)
    val canViewAuditLogs = RbacPolicy.hasPermission(actorRole, Permission.VIEW_AUDIT_LOGS)
    val canVerifyChain = RbacPolicy.hasPermission(actorRole, Permission.VERIFY_AUDIT_CHAIN)
    val canTriggerBackup = RbacPolicy.hasPermission(actorRole, Permission.TRIGGER_BACKUP)
    val canViewSystemHealth = RbacPolicy.hasPermission(actorRole, Permission.VIEW_SYSTEM_HEALTH)
    val canViewSmsLogs = RbacPolicy.hasPermission(actorRole, Permission.VIEW_SMS_LOGS)

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabCount = if (canViewAuditLogs) 4 else 3
    val effectiveTab = selectedTab.coerceIn(0, tabCount - 1)

    LaunchedEffect(canViewAuditLogs, canViewSystemHealth, canViewSmsLogs) {
        viewModel.loadAll()
        if (canViewSystemHealth) {
            viewModel.loadSystemHealth()
        }
        if (canViewAuditLogs) {
            viewModel.loadAuditLogs()
        }
        if (canViewSmsLogs) {
            viewModel.loadSmsLogs()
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

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "تنظیمات، پرسنل و لاگ حسابرسی",
                        style = if (isCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    )
                    state.systemInfo?.let { info ->
                        val demoSuffix = if (info.demoMode) " • نسخه دمو" else ""
                        Text(
                            "نسخه سامانه: v${info.version} (${info.buildTimestamp})$demoSuffix".toPersianDigits(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = viewModel::openChangePasswordDialog,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Icon(Icons.Default.Password, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تغییر رمز عبور")
                    }
                    IconButton(
                        onClick = {
                            viewModel.loadAll()
                            if (canViewSystemHealth) viewModel.loadSystemHealth()
                            if (canViewAuditLogs) viewModel.loadAuditLogs()
                            if (canViewSmsLogs) viewModel.loadSmsLogs()
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی")
                    }
                }
            }

            ThemeSelectorCard(
                currentThemeMode = themeMode,
                onThemeModeSelect = viewModel::setThemeMode,
            )

            if (canViewSystemHealth) {
                state.systemHealth?.let { health ->
                    SystemHealthStatusCard(
                        health = health,
                        verification = state.backupVerification,
                        isVerifyingBackup = state.isVerifyingBackup,
                        onVerifyBackup = viewModel::verifyLatestBackup,
                    )
                }
            }

            if (canViewSmsLogs) {
                state.smsLogsPage?.let { smsPage ->
                    SmsLogsStatusCard(smsLogsPage = smsPage)
                }
            }

            if (isCompact) {
                PrimaryScrollableTabRow(selectedTabIndex = effectiveTab, edgePadding = 0.dp) {
                    Tab(selected = effectiveTab == 0, onClick = { selectedTab = 0 }, text = { Text("پلن‌ها") })
                    Tab(selected = effectiveTab == 1, onClick = { selectedTab = 1 }, text = { Text("کمدها") })
                    Tab(selected = effectiveTab == 2, onClick = { selectedTab = 2 }, text = { Text("پرسنل") })
                    if (canViewAuditLogs) {
                        Tab(selected = effectiveTab == 3, onClick = { selectedTab = 3 }, text = { Text("حسابرسی و بکاپ") })
                    }
                }
            } else {
                PrimaryTabRow(selectedTabIndex = effectiveTab) {
                    Tab(selected = effectiveTab == 0, onClick = { selectedTab = 0 }, text = { Text("پلن‌ها") })
                    Tab(selected = effectiveTab == 1, onClick = { selectedTab = 1 }, text = { Text("کمدها") })
                    Tab(selected = effectiveTab == 2, onClick = { selectedTab = 2 }, text = { Text("پرسنل") })
                    if (canViewAuditLogs) {
                        Tab(selected = effectiveTab == 3, onClick = { selectedTab = 3 }, text = { Text("حسابرسی و بکاپ") })
                    }
                }
            }

            if (state.isLoading && state.plans.isEmpty() && state.lockers.isEmpty()) {
                LoadingStateView()
            } else {
                when (effectiveTab) {
                    0 -> PlansTab(
                        state = state,
                        isCompact = isCompact,
                        canManagePlans = canManagePlans,
                        onCreatePlan = viewModel::openCreatePlanDialog,
                        onEditPlan = viewModel::openEditPlanDialog,
                    )
                    1 -> LockersTab(
                        state = state,
                        isCompact = isCompact,
                        canManageLockers = canManageLockers,
                        onCreateLocker = viewModel::openCreateLockerDialog,
                        onToggleMaintenance = viewModel::toggleLockerOutOfService,
                    )
                    2 -> StaffTab(
                        state = state,
                        isCompact = isCompact,
                        canManageStaff = canManageStaff,
                        onCreateStaff = viewModel::openCreateStaffDialog,
                        onUnlockStaff = viewModel::unlockStaff,
                    )
                    3 -> AuditAndBackupTab(
                        state = state,
                        canVerifyChain = canVerifyChain,
                        canTriggerBackup = canTriggerBackup,
                        onSeverityFilterChange = viewModel::onAuditSeverityFilterChange,
                        onActionFilterChange = viewModel::onAuditActionFilterChange,
                        onRefreshAudit = viewModel::loadAuditLogs,
                        onVerifyChain = viewModel::verifyAuditChain,
                        onTriggerBackup = viewModel::triggerBackup,
                    )
                }
            }
        }
    }

    if (state.showPlanDialog) {
        PlanEditorDialog(
            state = state,
            onDismiss = viewModel::dismissPlanDialog,
            onFormChange = viewModel::updatePlanForm,
            onSave = viewModel::savePlan,
        )
    }

    if (state.showLockerDialog) {
        CreateLockerDialog(
            number = state.lockerNumberInput,
            numberError = state.lockerNumberError,
            zone = state.lockerZoneInput,
            isSaving = state.isSaving,
            onNumberChange = viewModel::onLockerNumberChange,
            onZoneChange = viewModel::onLockerZoneChange,
            onDismiss = viewModel::dismissLockerDialog,
            onConfirm = viewModel::createLocker,
        )
    }

    if (state.showStaffDialog) {
        CreateStaffDialog(
            state = state,
            onFormChange = viewModel::updateStaffForm,
            onDismiss = viewModel::dismissStaffDialog,
            onConfirm = viewModel::createStaff,
        )
    }

    if (state.showChangePasswordDialog) {
        ChangePasswordDialog(
            state = state,
            onFormChange = viewModel::updateChangePasswordForm,
            onDismiss = viewModel::dismissChangePasswordDialog,
            onConfirm = viewModel::submitChangePassword,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeSelectorCard(
    currentThemeMode: String,
    onThemeModeSelect: (String) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text("پوسته ظاهری (تم)", style = MaterialTheme.typography.titleSmall)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = currentThemeMode == THEME_MODE_SYSTEM,
                    onClick = { onThemeModeSelect(THEME_MODE_SYSTEM) },
                    leadingIcon = { Icon(Icons.Default.BrightnessAuto, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("سیستم") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
                FilterChip(
                    selected = currentThemeMode == THEME_MODE_LIGHT,
                    onClick = { onThemeModeSelect(THEME_MODE_LIGHT) },
                    leadingIcon = { Icon(Icons.Default.LightMode, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("روشن") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
                FilterChip(
                    selected = currentThemeMode == THEME_MODE_DARK,
                    onClick = { onThemeModeSelect(THEME_MODE_DARK) },
                    leadingIcon = { Icon(Icons.Default.DarkMode, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("تیره") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun PlansTab(
    state: SettingsUiState,
    isCompact: Boolean,
    canManagePlans: Boolean,
    onCreatePlan: () -> Unit,
    onEditPlan: (com.gympro.domain.model.MembershipPlan) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canManagePlans) {
            Button(
                onClick = onCreatePlan,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("افزودن پلن جدید")
            }
        } else {
            Text(
                "ویرایش تعرفه‌ها فقط برای مالک یا مدیر باشگاه مجاز است.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.plans.isEmpty()) {
            EmptyStateView(
                title = "پلنی تعریف نشده است",
                subtitle = "برای فروش اشتراک ابتدا یک پلن عضویت ایجاد کنید.",
                icon = Icons.Default.CardMembership,
                actionLabel = if (canManagePlans) "افزودن پلن جدید" else null,
                onAction = if (canManagePlans) onCreatePlan else null,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.plans, key = { it.id }) { plan ->
                    val meta = buildString {
                        append(plan.planType.labelFa())
                        append(" • ${plan.durationDays.formatFa()} روز")
                        plan.includedSessions?.let { append(" • ${it.formatFa()} جلسه") }
                        append(" • سقف فریز: ${plan.maxFreezeDays.formatFa()} روز")
                    }
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(plan.title, style = MaterialTheme.typography.titleSmall)
                                        StatusBadge(
                                            text = if (plan.isActive) "فعال" else "غیرفعال",
                                            backgroundColor = if (plan.isActive) GymColors.EmeraldBg else GymColors.SlateBg,
                                            contentColor = if (plan.isActive) GymColors.EmeraldFg else GymColors.SlateFg,
                                        )
                                    }
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(plan.priceToman.formatToman(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                }
                                if (canManagePlans && !isCompact) {
                                    OutlinedButton(
                                        onClick = { onEditPlan(plan) },
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("ویرایش")
                                    }
                                }
                            }
                            if (canManagePlans && isCompact) {
                                OutlinedButton(
                                    onClick = { onEditPlan(plan) },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("ویرایش پلن")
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
private fun LockersTab(
    state: SettingsUiState,
    isCompact: Boolean,
    canManageLockers: Boolean,
    onCreateLocker: () -> Unit,
    onToggleMaintenance: (com.gympro.domain.model.Locker) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canManageLockers) {
            Button(
                onClick = onCreateLocker,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("افزودن کمد جدید")
            }
        }

        if (state.lockers.isEmpty()) {
            EmptyStateView(
                title = "کمدی ثبت نشده است",
                subtitle = "برای تخصیص کمد هنگام ورود اعضا، کمدهای باشگاه را تعریف کنید.",
                icon = Icons.Default.Lock,
                actionLabel = if (canManageLockers) "افزودن کمد جدید" else null,
                onAction = if (canManageLockers) onCreateLocker else null,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.lockers, key = { it.id }) { locker ->
                    val (bg, fg) = lockerStatusColors(locker.status)
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("کمد ${locker.lockerNumber.toPersianDigits()}", style = MaterialTheme.typography.titleSmall)
                                    Text(locker.zone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    StatusBadge(locker.status.labelFa(), bg, fg)
                                }
                                if (canManageLockers && locker.status != LockerStatus.OCCUPIED && !isCompact) {
                                    OutlinedButton(
                                        onClick = { onToggleMaintenance(locker) },
                                        enabled = !state.isSaving,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (locker.status == LockerStatus.OUT_OF_SERVICE) "بازگشت به سرویس" else "تعمیرات")
                                    }
                                }
                            }
                            if (canManageLockers && locker.status != LockerStatus.OCCUPIED && isCompact) {
                                OutlinedButton(
                                    onClick = { onToggleMaintenance(locker) },
                                    enabled = !state.isSaving,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (locker.status == LockerStatus.OUT_OF_SERVICE) "بازگشت به سرویس" else "ارسال به تعمیرات")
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
private fun StaffTab(
    state: SettingsUiState,
    isCompact: Boolean,
    canManageStaff: Boolean,
    onCreateStaff: () -> Unit,
    onUnlockStaff: (com.gympro.domain.dto.StaffSummaryDto) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canManageStaff) {
            Button(
                onClick = onCreateStaff,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("افزودن پرسنل جدید")
            }
        } else {
            Text(
                "ایجاد یا مدیریت حساب پرسنل فقط برای مالک باشگاه مجاز است.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.staffList.isEmpty()) {
            EmptyStateView(
                title = "پرسنلی یافت نشد",
                subtitle = "کاربران پذیرش و مدیر باشگاه را از این بخش مدیریت کنید.",
                icon = Icons.Default.People,
                actionLabel = if (canManageStaff) "افزودن پرسنل جدید" else null,
                onAction = if (canManageStaff) onCreateStaff else null,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.staffList, key = { it.id }) { staff ->
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(staff.fullName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (staff.mobile.isNotBlank()) {
                                            "${staff.username} • ${staff.mobile.toPersianDigits()}"
                                        } else {
                                            staff.username
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    StatusBadge(staff.role.labelFa(), GymColors.PrimaryContainer, GymColors.OnPrimaryContainer)
                                    if (staff.allowPinSwitch) {
                                        StatusBadge("PIN فعال", GymColors.SlateBg, GymColors.SlateFg)
                                    }
                                    if (canManageStaff && !isCompact) {
                                        OutlinedButton(
                                            onClick = { onUnlockStaff(staff) },
                                            enabled = !state.isSaving,
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                        ) {
                                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("رفع قفل")
                                        }
                                    }
                                }
                            }
                            if (canManageStaff && isCompact) {
                                OutlinedButton(
                                    onClick = { onUnlockStaff(staff) },
                                    enabled = !state.isSaving,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("رفع قفل حساب")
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
private fun PlanEditorDialog(
    state: SettingsUiState,
    onDismiss: () -> Unit,
    onFormChange: (
        title: String?,
        planType: PlanType?,
        durationDays: String?,
        includedSessions: String?,
        maxFreezeDays: String?,
        priceToman: String?,
        isActive: Boolean?,
    ) -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        title = { Text(if (state.editingPlan == null) "افزودن پلن جدید" else "ویرایش پلن") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.planTitle,
                    onValueChange = { onFormChange(it, null, null, null, null, null, null) },
                    label = { Text("عنوان پلن") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.planTitleError != null,
                    supportingText = state.planTitleError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.editingPlan == null) {
                    Text("نوع پلن:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PlanType.entries.forEach { t ->
                            FilterChip(
                                selected = state.planType == t,
                                onClick = { onFormChange(null, t, null, null, null, null, null) },
                                label = { Text(t.labelFa()) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = state.planDurationDays,
                    onValueChange = { onFormChange(null, null, it, null, null, null, null) },
                    label = { Text("مدت اعتبار (روز)") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.planDurationError != null,
                    supportingText = state.planDurationError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.planType == PlanType.SESSION_PACK) {
                    OutlinedTextField(
                        value = state.planIncludedSessions,
                        onValueChange = { onFormChange(null, null, null, it, null, null, null) },
                        label = { Text("تعداد جلسات") },
                        singleLine = true,
                        enabled = !state.isSaving,
                        isError = state.planSessionsError != null,
                        supportingText = state.planSessionsError?.let { err -> { Text(err) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = state.planMaxFreezeDays,
                    onValueChange = { onFormChange(null, null, null, null, it, null, null) },
                    label = { Text("حداکثر روز فریز") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.planPriceToman,
                    onValueChange = { onFormChange(null, null, null, null, null, it, null) },
                    label = { Text("قیمت (تومان)") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.planPriceError != null,
                    supportingText = state.planPriceError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.editingPlan != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("پلن فعال باشد")
                        Switch(
                            checked = state.planIsActive,
                            enabled = !state.isSaving,
                            onCheckedChange = { onFormChange(null, null, null, null, null, null, it) },
                        )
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

@Composable
private fun CreateLockerDialog(
    number: String,
    numberError: String?,
    zone: String,
    isSaving: Boolean,
    onNumberChange: (String) -> Unit,
    onZoneChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("افزودن کمد جدید") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = number,
                    onValueChange = onNumberChange,
                    label = { Text("شماره کمد (مثلاً M-07)") },
                    singleLine = true,
                    enabled = !isSaving,
                    isError = numberError != null,
                    supportingText = numberError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = zone,
                    onValueChange = onZoneChange,
                    label = { Text("بخش / زون") },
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
                LoadingButtonContent(isLoading = isSaving, label = "ایجاد")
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
private fun CreateStaffDialog(
    state: SettingsUiState,
    onFormChange: (
        fullName: String?,
        username: String?,
        mobile: String?,
        role: StaffRole?,
        password: String?,
        pin: String?,
        allowPinSwitch: Boolean?,
    ) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        title = { Text("افزودن کاربر پرسنل") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.staffFullName,
                    onValueChange = { onFormChange(it, null, null, null, null, null, null) },
                    label = { Text("نام و نام خانوادگی") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.staffFullNameError != null,
                    supportingText = state.staffFullNameError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.staffUsername,
                    onValueChange = { onFormChange(null, it, null, null, null, null, null) },
                    label = { Text("نام کاربری (انگلیسی)") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.staffUsernameError != null,
                    supportingText = state.staffUsernameError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.staffMobile,
                    onValueChange = { onFormChange(null, null, it, null, null, null, null) },
                    label = { Text("شماره موبایل") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.staffMobileError != null,
                    supportingText = state.staffMobileError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("نقش کاربری:", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StaffRole.entries.forEach { role ->
                        FilterChip(
                            selected = state.staffRole == role,
                            onClick = { onFormChange(null, null, null, role, null, null, null) },
                            label = { Text(role.labelFa()) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = state.staffPassword,
                    onValueChange = { onFormChange(null, null, null, null, it, null, null) },
                    label = { Text("رمز عبور") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.staffPasswordError != null,
                    supportingText = state.staffPasswordError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.staffRole != StaffRole.OWNER) {
                    OutlinedTextField(
                        value = state.staffPin,
                        onValueChange = { onFormChange(null, null, null, null, null, it, null) },
                        label = { Text("پین ۴ تا ۶ رقمی (اختیاری)") },
                        singleLine = true,
                        enabled = !state.isSaving,
                        isError = state.staffPinError != null,
                        supportingText = state.staffPinError?.let { err -> { Text(err) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("امکان تعویض سریع با پین")
                        Switch(
                            checked = state.staffAllowPinSwitch,
                            enabled = !state.isSaving,
                            onCheckedChange = { onFormChange(null, null, null, null, null, null, it) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSaving, label = "ایجاد کاربر")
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
private fun AuditAndBackupTab(
    state: SettingsUiState,
    canVerifyChain: Boolean,
    canTriggerBackup: Boolean,
    onSeverityFilterChange: (AuditSeverity?) -> Unit,
    onActionFilterChange: (String) -> Unit,
    onRefreshAudit: () -> Unit,
    onVerifyChain: () -> Unit,
    onTriggerBackup: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canVerifyChain || canTriggerBackup) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canVerifyChain) {
                    Button(
                        onClick = onVerifyChain,
                        enabled = !state.isVerifyingChain,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isVerifyingChain) "در حال بررسی..." else "بررسی اصالت زنجیره SHA-256")
                    }
                }
                if (canTriggerBackup) {
                    OutlinedButton(
                        onClick = onTriggerBackup,
                        enabled = !state.isBackingUp,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isBackingUp) "در حال پشتیبان‌گیری..." else "تهیه بکاپ آنلاین SQLite")
                    }
                }
            }
        }

        state.auditVerifyResult?.let { res ->
            StatusBadge(
                text = if (res.valid) {
                    "زنجیره حسابرسی سالم (${res.totalRecords.formatFa()} رکورد)"
                } else {
                    "تغییر غیرمجاز در ردیف ${(res.brokenAtSequence ?: 0L).formatFa()}"
                },
                backgroundColor = if (res.valid) GymColors.EmeraldBg else GymColors.RedBg,
                contentColor = if (res.valid) GymColors.EmeraldFg else GymColors.RedFg,
            )
        }

        state.lastBackup?.let { bkp ->
            val kb = (bkp.sizeBytes / 1024L).coerceAtLeast(1L)
            val encNote = if (bkp.encrypted) " • رمزنگاری‌شده" else ""
            StatusBadge(
                text = "آخرین بکاپ: ${bkp.filename} (${kb.formatWithSeparators()} KB$encNote)",
                backgroundColor = GymColors.PrimaryContainer,
                contentColor = GymColors.OnPrimaryContainer,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.auditActionFilter,
                onValueChange = onActionFilterChange,
                label = { Text("فیلتر نوع عملیات (مثلاً SHIFT_CLOSED)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onRefreshAudit() }),
                trailingIcon = {
                    if (state.auditActionFilter.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                onActionFilterChange("")
                                onRefreshAudit()
                            },
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "پاک کردن فیلتر")
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onRefreshAudit,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Default.Search, contentDescription = "جستجو")
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = state.auditSeverityFilter == null,
                onClick = { onSeverityFilterChange(null) },
                label = { Text("همه") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            )
            AuditSeverity.entries.forEach { sev ->
                FilterChip(
                    selected = state.auditSeverityFilter == sev,
                    onClick = { onSeverityFilterChange(sev) },
                    label = { Text(sev.labelFa()) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
            }
        }

        if (state.isLoadingAudit && state.auditLogs.isEmpty()) {
            LoadingStateView(label = "در حال دریافت لاگ حسابرسی...")
        } else if (state.auditLogs.isEmpty()) {
            EmptyStateView(
                title = "رکورد حسابرسی یافت نشد",
                subtitle = "فیلتر نوع عملیات یا سطح اهمیت را تغییر دهید و دوباره جستجو کنید.",
                icon = Icons.Default.History,
                actionLabel = "به‌روزرسانی لاگ",
                onAction = onRefreshAudit,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.auditLogs, key = { it.id }) { log ->
                    val (bg, fg) = when (log.severity) {
                        AuditSeverity.INFO -> GymColors.SlateBg to GymColors.SlateFg
                        AuditSeverity.WARNING -> GymColors.AmberBg to GymColors.AmberFg
                        AuditSeverity.CRITICAL -> GymColors.RedBg to GymColors.RedFg
                    }
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "#${log.sequenceNumber.formatFa()} • ${log.actionType}",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                StatusBadge(log.severity.labelFa(), bg, fg)
                            }
                            Text(log.description, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "${log.staffName} • ${log.timestampMs.formatJalaliDateTime()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Hash: ${log.currentHash.take(16)}...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangePasswordDialog(
    state: SettingsUiState,
    onFormChange: (current: String?, newPass: String?, confirm: String?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        title = { Text("تغییر رمز عبور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "رمز عبور جدید باید حداقل ۸ کاراکتر و شامل حروف و عدد باشد.".toPersianDigits(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.currentPasswordInput,
                    onValueChange = { onFormChange(it, null, null) },
                    label = { Text("رمز عبور فعلی") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.currentPasswordError != null,
                    supportingText = state.currentPasswordError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.newPasswordInput,
                    onValueChange = { onFormChange(null, it, null) },
                    label = { Text("رمز عبور جدید") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.newPasswordError != null,
                    supportingText = state.newPasswordError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.confirmPasswordInput,
                    onValueChange = { onFormChange(null, null, it) },
                    label = { Text("تکرار رمز عبور جدید") },
                    singleLine = true,
                    enabled = !state.isSaving,
                    isError = state.confirmPasswordError != null,
                    supportingText = state.confirmPasswordError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                LoadingButtonContent(isLoading = state.isSaving, label = "ذخیره رمز جدید")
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
private fun SystemHealthStatusCard(
    health: SystemHealthDto,
    verification: BackupVerifyResponse?,
    isVerifyingBackup: Boolean,
    onVerifyBackup: () -> Unit,
) {
    val hasWarning = health.lowDiskWarning || health.backupStatus != "OK" || health.dbStatus != "ok"
    val (badgeText, badgeBg, badgeFg) = when {
        health.dbStatus != "ok" -> Triple("خطای دیتابیس", GymColors.RedBg, GymColors.RedFg)
        health.lowDiskWarning -> Triple("هشدار فضای دیسک", GymColors.AmberBg, GymColors.AmberFg)
        health.backupStatus == "MISSING" -> Triple("بدون بکاپ", GymColors.AmberBg, GymColors.AmberFg)
        health.backupStatus == "STALE" -> Triple("بکاپ قدیمی", GymColors.AmberBg, GymColors.AmberFg)
        else -> Triple("سالم", GymColors.EmeraldBg, GymColors.EmeraldFg)
    }

    Card(
        shape = RoundedCornerShape(10.dp),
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
                Text("سلامت سرور و بکاپ", style = MaterialTheme.typography.titleSmall)
                StatusBadge(text = badgeText, backgroundColor = badgeBg, contentColor = badgeFg)
            }
            val freeBytes = minOf(health.dbDiskFreeBytes, health.backupDiskFreeBytes)
            val encLabel = if (health.lastBackupEncrypted) " (رمزنگاری‌شده)" else ""
            val backupSummary = when (health.backupStatus) {
                "OK" -> "بکاپ: به‌روز$encLabel • ${health.lastBackupAtMs?.formatJalaliDateTime() ?: ""}"
                "STALE" -> "بکاپ: قدیمی$encLabel • ${health.lastBackupAtMs?.formatJalaliDateTime() ?: ""}"
                else -> "بکاپ: ثبت نشده"
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "دیتابیس: ${formatBytesCompact(health.dbSizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "فضای آزاد: ${formatBytesCompact(freeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (health.lowDiskWarning) GymColors.AmberFg else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    backupSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasWarning && health.backupStatus != "OK") GymColors.AmberFg else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "وب‌سوکت فعال: ${health.activeWebSocketClients.formatFa()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onVerifyBackup,
                enabled = !isVerifyingBackup,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                if (isVerifyingBackup) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (isVerifyingBackup) "در حال بررسی بکاپ…" else "بررسی سلامت آخرین بکاپ")
            }
            verification?.let { result ->
                StatusBadge(
                    text = if (result.valid) "بکاپ تأیید شد" else "بکاپ تأیید نشد",
                    backgroundColor = if (result.valid) GymColors.EmeraldBg else GymColors.RedBg,
                    contentColor = if (result.valid) GymColors.EmeraldFg else GymColors.RedFg,
                )
                Text(result.messageFa, style = MaterialTheme.typography.bodySmall)
                if (result.filename.isNotEmpty()) {
                    Text("فایل: ${result.filename}", style = MaterialTheme.typography.bodySmall)
                    val integrity = result.integrityCheck.ifEmpty { "بررسی نشد" }
                    val audit = when {
                        result.auditChainValid -> "معتبر"
                        result.integrityCheck == "ok" -> "تأیید نشد"
                        else -> "بررسی نشد"
                    }
                    Text("PRAGMA integrity_check: $integrity", style = MaterialTheme.typography.bodySmall)
                    Text("زنجیره حسابرسی: $audit", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "۰ B"
    val gb = 1024L * 1024L * 1024L
    val mb = 1024L * 1024L
    val kb = 1024L
    return when {
        bytes >= gb -> {
            val tenths = (bytes * 10L) / gb
            "${(tenths / 10).toString().toPersianDigits()}.${(tenths % 10).toString().toPersianDigits()} GB"
        }
        bytes >= mb -> "${(bytes / mb).formatFa()} MB"
        bytes >= kb -> "${(bytes / kb).formatFa()} KB"
        else -> "${bytes.formatFa()} B"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmsLogsStatusCard(smsLogsPage: SmsLogsPageDto) {
    var showRecentRows by rememberSaveable { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Sms,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("گزارش و هزینه پیامک", style = MaterialTheme.typography.titleSmall)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(
                        text = smsLogsPage.activeProvider.labelFa(),
                        backgroundColor = GymColors.PrimaryContainer,
                        contentColor = GymColors.OnPrimaryContainer,
                    )
                    if (smsLogsPage.items.isNotEmpty()) {
                        IconButton(
                            onClick = { showRecentRows = !showRecentRows },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = if (showRecentRows) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showRecentRows) "بستن گزارش پیامک" else "نمایش گزارش پیامک",
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "کل رکوردها: ${smsLogsPage.totalCount.formatFa()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "ارسال موفق: ${smsLogsPage.sentCount.formatFa()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = GymColors.EmeraldFg,
                )
                Text(
                    "مجموع هزینه: ${smsLogsPage.totalCostToman.formatToman()}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (showRecentRows && smsLogsPage.items.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    smsLogsPage.items.take(8).forEach { log ->
                        val (bg, fg) = when (log.status) {
                            SmsSendStatus.SENT -> GymColors.EmeraldBg to GymColors.EmeraldFg
                            SmsSendStatus.MOCK_SENT -> GymColors.PrimaryContainer to GymColors.OnPrimaryContainer
                            SmsSendStatus.FAILED -> GymColors.RedBg to GymColors.RedFg
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${log.recipientMobile.toPersianDigits()} • ${log.templateType.labelFa()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "${log.createdAtMs.formatJalaliDateTime()} • ${log.costToman.formatToman()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusBadge(text = log.status.labelFa(), backgroundColor = bg, contentColor = fg)
                        }
                    }
                }
            }
        }
    }
}
