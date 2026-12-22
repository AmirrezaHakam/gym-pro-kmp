package com.gympro.app.feature.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.runtime.remember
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
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.OfflineBanner
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.theme.GymColors
import com.gympro.app.ui.theme.GymElevation
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums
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

    val primaryMobileDestinations = buildList {
        add(MainDestination.GATE_KIOSK)
        add(MainDestination.LOCKERS)
        add(MainDestination.MEMBERS)
        add(MainDestination.SHIFT)
    }
    val overflowMobileDestinations = railDestinations.filterNot { it in primaryMobileDestinations }

    var selectedDestination by rememberSaveable {
        mutableStateOf(if (canViewDashboard) MainDestination.DASHBOARD else MainDestination.GATE_KIOSK)
    }
    var showMoreMenu by remember { mutableStateOf(false) }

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
            selectedDestination = MainDestination.GATE_KIOSK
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
                    Box(Modifier.padding(horizontal = GymSpacing.md, vertical = GymSpacing.compact)) {
                        InlineMessageBanner(
                            message = msg,
                            isError = shellState.bannerIsError,
                            onDismiss = shellViewModel::clearBanner,
                        )
                    }
                }
                HorizontalDivider(thickness = GymElevation.border, color = MaterialTheme.colorScheme.outlineVariant)

                Row(modifier = Modifier.fillMaxSize()) {
                    // Stitch RTL start-edge sidebar (right edge in RTL)
                    RtlNavigationSidebar(
                        destinations = railDestinations,
                        selectedDestination = selectedDestination,
                        isOffline = isOffline,
                        onSelect = { selectedDestination = it },
                    )
                    VerticalDivider(thickness = GymElevation.border, color = MaterialTheme.colorScheme.outlineVariant)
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
                            isOffline = isOffline,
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
                            Box(Modifier.padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xxs)) {
                                InlineMessageBanner(
                                    message = msg,
                                    isError = shellState.bannerIsError,
                                    onDismiss = shellViewModel::clearBanner,
                                )
                            }
                        }
                        HorizontalDivider(thickness = GymElevation.border, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                },
                bottomBar = {
                    Column {
                        HorizontalDivider(thickness = GymElevation.border, color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = GymElevation.none,
                        ) {
                            primaryMobileDestinations.forEach { dest ->
                                NavigationBarItem(
                                    selected = selectedDestination == dest,
                                    onClick = { selectedDestination = dest },
                                    icon = { Icon(dest.icon, contentDescription = dest.labelFa) },
                                    label = {
                                        Text(
                                            text = dest.labelFa,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                            if (overflowMobileDestinations.isNotEmpty()) {
                                val isOverflowSelected = selectedDestination in overflowMobileDestinations
                                NavigationBarItem(
                                    selected = isOverflowSelected,
                                    onClick = { showMoreMenu = true },
                                    icon = {
                                        Box {
                                            Icon(Icons.Default.MoreHoriz, contentDescription = "بیشتر")
                                            DropdownMenu(
                                                expanded = showMoreMenu,
                                                onDismissRequest = { showMoreMenu = false },
                                            ) {
                                                overflowMobileDestinations.forEach { dest ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = dest.labelFa,
                                                                fontWeight = if (selectedDestination == dest) {
                                                                    FontWeight.Bold
                                                                } else {
                                                                    FontWeight.Normal
                                                                },
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(dest.icon, contentDescription = null)
                                                        },
                                                        onClick = {
                                                            selectedDestination = dest
                                                            showMoreMenu = false
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = if (isOverflowSelected) selectedDestination.labelFa else "بیشتر",
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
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
                        isOffline = isOffline,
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
private fun RtlNavigationSidebar(
    destinations: List<MainDestination>,
    selectedDestination: MainDestination,
    isOffline: Boolean,
    onSelect: (MainDestination) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .width(220.dp)
            .fillMaxHeight(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(GymSpacing.md),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.compact),
            ) {
                destinations.forEach { dest ->
                    val selected = selectedDestination == dest
                    Surface(
                        onClick = { onSelect(dest) },
                        shape = RoundedCornerShape(GymRadii.control),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                        ) {
                            Icon(
                                imageVector = dest.icon,
                                contentDescription = dest.labelFa,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = dest.labelFa,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.xs)) {
                HorizontalDivider(
                    thickness = GymElevation.border,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Spacer(Modifier.height(GymSpacing.xxs))
                Text(
                    text = "وضعیت اتصال گیت",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(GymRadii.control),
                    color = if (isOffline) GymColors.WarningContainer else GymColors.SuccessContainer,
                    contentColor = if (isOffline) GymColors.OnWarningContainer else GymColors.OnSuccessContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.compact),
                    ) {
                        Icon(
                            imageVector = if (isOffline) Icons.Default.CloudOff else Icons.Default.Sensors,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (isOffline) "حالت آفلاین" else "گیت ورودی متصل",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    destination: MainDestination,
    staff: StaffSummaryDto,
    expanded: Boolean,
    isOffline: Boolean,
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
            isOffline = isOffline,
            showOfflineBanner = false,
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
            isOffline = isOffline,
            showOfflineBanner = false,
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
            .padding(
                horizontal = if (isExpanded) GymSpacing.section else GymSpacing.md,
                vertical = GymSpacing.item,
            )

        if (isCompactHeader) {
            Column(
                modifier = headerModifier,
                verticalArrangement = Arrangement.spacedBy(GymSpacing.xs),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = RoundedCornerShape(GymRadii.card),
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.FitnessCenter,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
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
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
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
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                if (shift != null) {
                    Surface(
                        color = GymColors.SuccessContainer,
                        contentColor = GymColors.OnSuccessContainer,
                        shape = RoundedCornerShape(GymRadii.control),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "شیفت باز • ${shift.liveExpectedCashToman.formatToman()}",
                            color = GymColors.OnSuccessContainer,
                            style = MaterialTheme.typography.labelMedium.withTabularNums(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                        )
                    }
                } else {
                    Button(
                        onClick = onOpenShift,
                        shape = RoundedCornerShape(GymRadii.control),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(GymSpacing.compact))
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
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                ) {
                    // Stitch brand mark
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(GymRadii.card),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.FitnessCenter,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                        ) {
                            Text(
                                text = "جیم‌پرو",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            StatusBadge(
                                text = "v1.5",
                                backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = "${staff.fullName} • ${staff.role.labelFa()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (shift != null) {
                        Surface(
                            color = GymColors.SuccessContainer,
                            contentColor = GymColors.OnSuccessContainer,
                            shape = RoundedCornerShape(GymRadii.banner),
                            border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = if (isExpanded) {
                                    "شیفت باز: ${shift.shift.title} • ${shift.liveExpectedCashToman.formatToman()}"
                                } else {
                                    "شیفت باز • ${shift.liveExpectedCashToman.formatToman()}"
                                },
                                style = MaterialTheme.typography.labelLarge.withTabularNums(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                            )
                        }
                    } else {
                        Button(
                            onClick = onOpenShift,
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(GymSpacing.xxs))
                            Text("باز کردن شیفت")
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                ) {
                    if (canPinSwitch) {
                        OutlinedButton(
                            onClick = onPinSwitch,
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        ) {
                            Icon(
                                Icons.Default.SwitchAccount,
                                contentDescription = "تغییر سریع اپراتور با پین",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(GymSpacing.xxs))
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
                            tint = MaterialTheme.colorScheme.error,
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
        shape = RoundedCornerShape(GymRadii.sheet),
        title = { Text("باز کردن شیفت جدید") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.item)) {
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
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                LoadingButtonContent(
                    isLoading = state.isSubmitting,
                    label = "شروع شیفت",
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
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
        shape = RoundedCornerShape(GymRadii.sheet),
        title = { Text("تغییر سریع اپراتور با پین") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.item)) {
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
                                .defaultMinSize(minHeight = GymSpacing.minTouchTarget)
                                .clickable { onSelectStaff(staff.id) }
                                .padding(vertical = GymSpacing.xxs),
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
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                LoadingButtonContent(
                    isLoading = state.isSubmitting,
                    label = "تغییر اپراتور",
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSubmitting,
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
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
        shape = RoundedCornerShape(GymRadii.sheet),
        title = { Text("تغییر الزامی رمز عبور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.item)) {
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
                shape = RoundedCornerShape(GymRadii.control),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                LoadingButtonContent(
                    isLoading = state.isChangingPassword,
                    label = "ثبت رمز جدید",
                    loadingLabel = "در حال تغییر...",
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onLogout,
                enabled = !state.isChangingPassword,
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                Text("خروج از حساب")
            }
        },
    )
}
