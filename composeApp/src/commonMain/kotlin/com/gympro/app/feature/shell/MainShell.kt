package com.gympro.app.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.feature.checkin.CheckInScreen
import com.gympro.app.feature.checkin.CheckInViewModel
import com.gympro.app.feature.dashboard.DashboardViewModel
import com.gympro.app.feature.dashboard.OwnerLiveDashboardScreen
import com.gympro.app.feature.gate.GateKioskScreen
import com.gympro.app.feature.gate.GateKioskViewModel
import com.gympro.app.feature.lockers.LockerGridScreen
import com.gympro.app.feature.lockers.LockerGridViewModel
import com.gympro.app.feature.members.MembersScreen
import com.gympro.app.feature.members.MembersViewModel
import com.gympro.app.feature.pos.PosScreen
import com.gympro.app.feature.pos.PosViewModel
import com.gympro.app.feature.settings.SettingsScreen
import com.gympro.app.feature.settings.SettingsViewModel
import com.gympro.app.feature.shift.ShiftReconcileScreen
import com.gympro.app.feature.shift.ShiftViewModel
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.OfflineBanner
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import org.koin.compose.viewmodel.koinViewModel

enum class MainDestination(val labelFa: String, val icon: ImageVector) {
    DASHBOARD("داشبورد", Icons.Default.Dashboard),
    GATE_KIOSK("دروازه", Icons.Default.QrCodeScanner),
    CHECK_IN("پذیرش", Icons.Default.HowToReg),
    LOCKERS("کمدها", Icons.Default.Lock),
    MEMBERS("اعضا", Icons.Default.Groups),
    POS("بوفه", Icons.Default.PointOfSale),
    SHIFT("مالی", Icons.Default.AccountBalanceWallet),
    SETTINGS("تنظیمات", Icons.Default.Settings),
}

@Composable
fun MainShell(
    staff: StaffSummaryDto,
    shellViewModel: AppShellViewModel,
) {
    val shellState by shellViewModel.uiState.collectAsStateWithLifecycle()
    val isOffline by shellViewModel.isOffline.collectAsStateWithLifecycle()

    val dashboardViewModel: DashboardViewModel = koinViewModel()
    val gateKioskViewModel: GateKioskViewModel = koinViewModel()
    val checkInViewModel: CheckInViewModel = koinViewModel()
    val lockerGridViewModel: LockerGridViewModel = koinViewModel()
    val membersViewModel: MembersViewModel = koinViewModel()
    val posViewModel: PosViewModel = koinViewModel()
    val shiftViewModel: ShiftViewModel = koinViewModel()
    val settingsViewModel: SettingsViewModel = koinViewModel()

    val canViewDashboard = RbacPolicy.hasPermission(staff.role, Permission.VIEW_DASHBOARD_ANALYTICS)
    val railDestinations = buildList {
        if (canViewDashboard) add(MainDestination.DASHBOARD)
        add(MainDestination.GATE_KIOSK)
        add(MainDestination.CHECK_IN)
        add(MainDestination.LOCKERS)
        add(MainDestination.MEMBERS)
        add(MainDestination.POS)
        add(MainDestination.SHIFT)
        add(MainDestination.SETTINGS)
    }
    val compactBottomDestinations = buildList {
        if (canViewDashboard) add(MainDestination.DASHBOARD)
        add(MainDestination.GATE_KIOSK)
        add(MainDestination.CHECK_IN)
        add(MainDestination.LOCKERS)
        add(MainDestination.MEMBERS)
        add(MainDestination.POS)
        add(MainDestination.SHIFT)
    }

    var selectedDestination by rememberSaveable {
        mutableStateOf(if (canViewDashboard) MainDestination.DASHBOARD else MainDestination.CHECK_IN)
    }

    if (staff.mustChangePassword) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            MandatoryChangePasswordDialog(
                state = shellState,
                onCurrentChange = shellViewModel::onCurrentPasswordChange,
                onNewChange = shellViewModel::onNewPasswordChange,
                onConfirmChange = shellViewModel::onConfirmPasswordChange,
                onSubmit = shellViewModel::submitMandatoryPasswordChange,
                onLogout = shellViewModel::logout,
            )
        }
        return
    }

    LaunchedEffect(staff.id, staff.mustChangePassword, canViewDashboard) {
        if (!canViewDashboard && selectedDestination == MainDestination.DASHBOARD) {
            selectedDestination = MainDestination.CHECK_IN
        }
        shellViewModel.refreshShift()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp
        val isCompactHeader = maxWidth < 600.dp

        if (isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                PersistentOperatorShiftBar(
                    staff = staff,
                    state = shellState,
                    isExpanded = true,
                    isCompactHeader = false,
                    isSettingsSelected = selectedDestination == MainDestination.SETTINGS,
                    onOpenSettings = { selectedDestination = MainDestination.SETTINGS },
                    onRefreshShift = shellViewModel::refreshShift,
                    onOpenShift = shellViewModel::openOpenShiftDialog,
                    onPinSwitch = shellViewModel::openPinSwitchDialog,
                    onLogout = shellViewModel::logout,
                )
                if (isOffline) OfflineBanner()
                shellState.bannerMessage?.let { msg ->
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        InlineMessageBanner(message = msg, isError = shellState.bannerIsError, onDismiss = shellViewModel::clearBanner)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(Modifier.size(12.dp))
                        railDestinations.forEach { dest ->
                            NavigationRailItem(
                                selected = selectedDestination == dest,
                                onClick = { selectedDestination = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.labelFa) },
                                label = { Text(dest.labelFa) },
                            )
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        DestinationContent(
                            destination = selectedDestination,
                            staff = staff,
                            expanded = true,
                            dashboardViewModel = dashboardViewModel,
                            gateKioskViewModel = gateKioskViewModel,
                            checkInViewModel = checkInViewModel,
                            lockerGridViewModel = lockerGridViewModel,
                            membersViewModel = membersViewModel,
                            posViewModel = posViewModel,
                            shiftViewModel = shiftViewModel,
                            settingsViewModel = settingsViewModel,
                            onOpenShift = shellViewModel::openOpenShiftDialog,
                            onShiftRefreshNeeded = shellViewModel::refreshShift,
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        PersistentOperatorShiftBar(
                            staff = staff,
                            state = shellState,
                            isExpanded = false,
                            isCompactHeader = isCompactHeader,
                            isSettingsSelected = selectedDestination == MainDestination.SETTINGS,
                            onOpenSettings = { selectedDestination = MainDestination.SETTINGS },
                            onRefreshShift = shellViewModel::refreshShift,
                            onOpenShift = shellViewModel::openOpenShiftDialog,
                            onPinSwitch = shellViewModel::openPinSwitchDialog,
                            onLogout = shellViewModel::logout,
                        )
                        if (isOffline) OfflineBanner()
                        shellState.bannerMessage?.let { msg ->
                            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                InlineMessageBanner(message = msg, isError = shellState.bannerIsError, onDismiss = shellViewModel::clearBanner)
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                },
                bottomBar = {
                    Column {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            compactBottomDestinations.forEach { dest ->
                                NavigationBarItem(
                                    selected = selectedDestination == dest,
                                    onClick = { selectedDestination = dest },
                                    icon = { Icon(dest.icon, contentDescription = dest.labelFa) },
                                    label = {
                                        Text(
                                            text = dest.labelFa,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    DestinationContent(
                        destination = selectedDestination,
                        staff = staff,
                        expanded = false,
                        dashboardViewModel = dashboardViewModel,
                        gateKioskViewModel = gateKioskViewModel,
                        checkInViewModel = checkInViewModel,
                        lockerGridViewModel = lockerGridViewModel,
                        membersViewModel = membersViewModel,
                        posViewModel = posViewModel,
                        shiftViewModel = shiftViewModel,
                        settingsViewModel = settingsViewModel,
                        onOpenShift = shellViewModel::openOpenShiftDialog,
                        onShiftRefreshNeeded = shellViewModel::refreshShift,
                    )
                }
            }
        }
    }

    if (shellState.showOpenShiftDialog) {
        OpenShiftDialog(
            state = shellState,
            onTitleChange = shellViewModel::onOpenShiftTitleChange,
            onCashChange = shellViewModel::onOpenShiftCashChange,
            onDismiss = shellViewModel::dismissOpenShiftDialog,
            onConfirm = shellViewModel::submitOpenShift,
        )
    }

    if (shellState.showPinSwitchDialog) {
        PinSwitchDialog(
            state = shellState,
            onSelectStaff = shellViewModel::onSelectTargetStaff,
            onPinChange = shellViewModel::onPinInputChange,
            onDismiss = shellViewModel::dismissPinSwitchDialog,
            onConfirm = shellViewModel::submitPinSwitch,
        )
    }
}

@Composable
private fun DestinationContent(
    destination: MainDestination,
    staff: StaffSummaryDto,
    expanded: Boolean,
    dashboardViewModel: DashboardViewModel,
    gateKioskViewModel: GateKioskViewModel,
    checkInViewModel: CheckInViewModel,
    lockerGridViewModel: LockerGridViewModel,
    membersViewModel: MembersViewModel,
    posViewModel: PosViewModel,
    shiftViewModel: ShiftViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenShift: () -> Unit,
    onShiftRefreshNeeded: () -> Unit,
) {
    when (destination) {
        MainDestination.DASHBOARD -> OwnerLiveDashboardScreen(
            viewModel = dashboardViewModel,
            expanded = expanded,
        )
        MainDestination.GATE_KIOSK -> GateKioskScreen(
            viewModel = gateKioskViewModel,
            expanded = expanded,
        )
        MainDestination.CHECK_IN -> CheckInScreen(
            viewModel = checkInViewModel,
            actorRole = staff.role,
            expanded = expanded,
            onShiftRefreshNeeded = onShiftRefreshNeeded,
        )
        MainDestination.LOCKERS -> LockerGridScreen(
            viewModel = lockerGridViewModel,
            expanded = expanded,
        )
        MainDestination.MEMBERS -> MembersScreen(
            viewModel = membersViewModel,
            actorRole = staff.role,
            expanded = expanded,
            onShiftRefreshNeeded = onShiftRefreshNeeded,
        )
        MainDestination.POS -> PosScreen(
            viewModel = posViewModel,
            actorRole = staff.role,
            expanded = expanded,
            onShiftRefreshNeeded = onShiftRefreshNeeded,
        )
        MainDestination.SHIFT -> ShiftReconcileScreen(
            viewModel = shiftViewModel,
            actorRole = staff.role,
            onOpenShift = onOpenShift,
            onShiftRefreshNeeded = onShiftRefreshNeeded,
        )
        MainDestination.SETTINGS -> SettingsScreen(
            viewModel = settingsViewModel,
            actorRole = staff.role,
        )
    }
}

@Composable
private fun PersistentOperatorShiftBar(
    staff: StaffSummaryDto,
    state: AppShellUiState,
    isExpanded: Boolean,
    isCompactHeader: Boolean,
    isSettingsSelected: Boolean,
    onOpenSettings: () -> Unit,
    onRefreshShift: () -> Unit,
    onOpenShift: () -> Unit,
    onPinSwitch: () -> Unit,
    onLogout: () -> Unit,
) {
    val canPinSwitch = RbacPolicy.hasPermission(staff.role, Permission.PIN_QUICK_SWITCH)
    val shift = state.currentShift

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        val headerModifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 10.dp)

        if (isCompactHeader) {
            Column(
                modifier = headerModifier,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = staff.fullName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = staff.role.labelFa(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (canPinSwitch) {
                            IconButton(onClick = onPinSwitch) {
                                Icon(
                                    Icons.Default.SwitchAccount,
                                    contentDescription = "تغییر سریع اپراتور با پین",
                                )
                            }
                        }
                        if (!isExpanded) {
                            IconButton(onClick = onOpenSettings) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = "تنظیمات و حسابرسی",
                                    tint = if (isSettingsSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        IconButton(onClick = onRefreshShift) {
                            Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی شیفت")
                        }
                        IconButton(onClick = onLogout) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "خروج از حساب",
                                tint = GymColors.RedFg,
                            )
                        }
                    }
                }

                if (shift != null) {
                    Surface(
                        color = GymColors.EmeraldBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "شیفت باز • ${shift.liveExpectedCashToman.formatToman()}",
                            color = GymColors.EmeraldFg,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                } else {
                    Button(
                        onClick = onOpenShift,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("باز کردن شیفت")
                    }
                }
            }
        } else {
            Row(
                modifier = headerModifier,
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column {
                        Text(staff.fullName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            staff.role.labelFa(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (shift != null) {
                        StatusBadge(
                            text = if (isExpanded) {
                                "شیفت باز: ${shift.shift.title} • صندوق: ${shift.liveExpectedCashToman.formatToman()}"
                            } else {
                                "شیفت باز • ${shift.liveExpectedCashToman.formatToman()}"
                            },
                            backgroundColor = GymColors.EmeraldBg,
                            contentColor = GymColors.EmeraldFg,
                        )
                    } else {
                        Button(
                            onClick = onOpenShift,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("باز کردن شیفت")
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canPinSwitch) {
                        OutlinedButton(
                            onClick = onPinSwitch,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Icon(
                                Icons.Default.SwitchAccount,
                                contentDescription = "تغییر سریع اپراتور با پین",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isExpanded) "تغییر اپراتور (PIN)" else "تغییر اپراتور")
                        }
                    }
                    if (!isExpanded) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = "تنظیمات و حسابرسی",
                                tint = if (isSettingsSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    IconButton(onClick = onRefreshShift) {
                        Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی شیفت")
                    }
                    IconButton(onClick = onLogout) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "خروج از حساب",
                            tint = GymColors.RedFg,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenShiftDialog(
    state: AppShellUiState,
    onTitleChange: (String) -> Unit,
    onCashChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onDismiss() },
        title = { Text("باز کردن شیفت جدید") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.dialogError?.let {
                    InlineMessageBanner(message = it, isError = true)
                }
                OutlinedTextField(
                    value = state.openShiftTitle,
                    onValueChange = onTitleChange,
                    label = { Text("عنوان شیفت") },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    isError = state.openShiftTitleError != null,
                    supportingText = state.openShiftTitleError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.openShiftCashInput,
                    onValueChange = onCashChange,
                    label = { Text("تنخواه نقدی اولیه (تومان)") },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    isError = state.openShiftCashError != null,
                    supportingText = state.openShiftCashError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                com.gympro.app.ui.components.LoadingButtonContent(
                    isLoading = state.isSubmitting,
                    label = "شروع شیفت",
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
private fun PinSwitchDialog(
    state: AppShellUiState,
    onSelectStaff: (String) -> Unit,
    onPinChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onDismiss() },
        title = { Text("تغییر سریع اپراتور با پین") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.dialogError?.let {
                    InlineMessageBanner(message = it, isError = true)
                }
                Text("اپراتور مقصد:", style = MaterialTheme.typography.labelLarge)
                if (state.switchableStaff.isEmpty()) {
                    Text(
                        "هیچ اپراتوری با قابلیت تعویض PIN یافت نشد.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    state.switchableStaff.forEach { staff ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { onSelectStaff(staff.id) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = state.selectedTargetStaffId == staff.id,
                                onClick = { onSelectStaff(staff.id) },
                            )
                            Text("${staff.fullName} (${staff.role.labelFa()})", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                OutlinedTextField(
                    value = state.pinInput,
                    onValueChange = onPinChange,
                    label = { Text("پین ۴ تا ۶ رقمی") },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    isError = state.pinError != null,
                    supportingText = state.pinError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSubmitting && state.selectedTargetStaffId != null,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                com.gympro.app.ui.components.LoadingButtonContent(
                    isLoading = state.isSubmitting,
                    label = "تغییر اپراتور",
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
private fun MandatoryChangePasswordDialog(
    state: AppShellUiState,
    onCurrentChange: (String) -> Unit,
    onNewChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onLogout: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("تغییر الزامی رمز عبور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "برای ادامه کار، تغییر رمز عبور اولیه الزامی است (حداقل ۸ کاراکتر شامل حروف و عدد).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.changePasswordError?.let {
                    InlineMessageBanner(message = it, isError = true)
                }
                OutlinedTextField(
                    value = state.currentPasswordInput,
                    onValueChange = onCurrentChange,
                    label = { Text("رمز عبور فعلی") },
                    singleLine = true,
                    enabled = !state.isChangingPassword,
                    isError = state.currentPasswordError != null,
                    supportingText = state.currentPasswordError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.newPasswordInput,
                    onValueChange = onNewChange,
                    label = { Text("رمز عبور جدید") },
                    singleLine = true,
                    enabled = !state.isChangingPassword,
                    isError = state.newPasswordError != null,
                    supportingText = state.newPasswordError?.let { err -> { Text(err) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.confirmPasswordInput,
                    onValueChange = onConfirmChange,
                    label = { Text("تکرار رمز عبور جدید") },
                    singleLine = true,
                    enabled = !state.isChangingPassword,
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
                onClick = onSubmit,
                enabled = !state.isChangingPassword,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                com.gympro.app.ui.components.LoadingButtonContent(
                    isLoading = state.isChangingPassword,
                    label = "ثبت رمز عبور جدید",
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onLogout,
                enabled = !state.isChangingPassword,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("خروج")
            }
        },
    )
}
