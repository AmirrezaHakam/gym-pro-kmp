package com.gympro.app.feature.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.feature.checkin.CheckInScreen
import com.gympro.app.feature.checkin.CheckInViewModel
import com.gympro.app.feature.members.MembersScreen
import com.gympro.app.feature.members.MembersViewModel
import com.gympro.app.feature.settings.SettingsScreen
import com.gympro.app.feature.settings.SettingsViewModel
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
    CHECK_IN("پذیرش و کمد", Icons.Default.HowToReg),
    MEMBERS("اعضا و اشتراک", Icons.Default.Groups),
    SETTINGS("تنظیمات", Icons.Default.Settings),
}

@Composable
fun MainShell(
    staff: StaffSummaryDto,
    shellViewModel: AppShellViewModel,
) {
    val shellState by shellViewModel.uiState.collectAsStateWithLifecycle()
    val isOffline by shellViewModel.isOffline.collectAsStateWithLifecycle()

    val checkInViewModel: CheckInViewModel = koinViewModel()
    val membersViewModel: MembersViewModel = koinViewModel()
    val settingsViewModel: SettingsViewModel = koinViewModel()

    var selectedDestination by rememberSaveable { mutableStateOf(MainDestination.CHECK_IN) }

    LaunchedEffect(staff.id) {
        shellViewModel.refreshShift()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp

        if (isExpanded) {
            Column(modifier = Modifier.fillMaxSize()) {
                PersistentOperatorShiftBar(
                    staff = staff,
                    state = shellState,
                    isExpanded = true,
                    onRefreshShift = shellViewModel::refreshShift,
                    onOpenShift = shellViewModel::openOpenShiftDialog,
                    onPinSwitch = shellViewModel::openPinSwitchDialog,
                    onLogout = shellViewModel::logout,
                )
                if (isOffline) OfflineBanner()
                shellState.bannerMessage?.let { msg ->
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        InlineMessageBanner(message = msg, isError = false, onDismiss = shellViewModel::clearBanner)
                    }
                }
                HorizontalDivider()

                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(Modifier.size(12.dp))
                        MainDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = selectedDestination == dest,
                                onClick = { selectedDestination = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.labelFa) },
                                label = { Text(dest.labelFa) },
                            )
                        }
                    }
                    VerticalDivider()
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        DestinationContent(
                            destination = selectedDestination,
                            staff = staff,
                            expanded = true,
                            checkInViewModel = checkInViewModel,
                            membersViewModel = membersViewModel,
                            settingsViewModel = settingsViewModel,
                            onShiftRefreshNeeded = shellViewModel::refreshShift,
                        )
                    }
                }
            }
        } else {
            Scaffold(
                topBar = {
                    Column {
                        PersistentOperatorShiftBar(
                            staff = staff,
                            state = shellState,
                            isExpanded = false,
                            onRefreshShift = shellViewModel::refreshShift,
                            onOpenShift = shellViewModel::openOpenShiftDialog,
                            onPinSwitch = shellViewModel::openPinSwitchDialog,
                            onLogout = shellViewModel::logout,
                        )
                        if (isOffline) OfflineBanner()
                        shellState.bannerMessage?.let { msg ->
                            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                InlineMessageBanner(message = msg, isError = false, onDismiss = shellViewModel::clearBanner)
                            }
                        }
                        HorizontalDivider()
                    }
                },
                bottomBar = {
                    NavigationBar {
                        MainDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = selectedDestination == dest,
                                onClick = { selectedDestination = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.labelFa) },
                                label = { Text(dest.labelFa) },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    DestinationContent(
                        destination = selectedDestination,
                        staff = staff,
                        expanded = false,
                        checkInViewModel = checkInViewModel,
                        membersViewModel = membersViewModel,
                        settingsViewModel = settingsViewModel,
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
    checkInViewModel: CheckInViewModel,
    membersViewModel: MembersViewModel,
    settingsViewModel: SettingsViewModel,
    onShiftRefreshNeeded: () -> Unit,
) {
    when (destination) {
        MainDestination.CHECK_IN -> CheckInScreen(
            viewModel = checkInViewModel,
            actorRole = staff.role,
            expanded = expanded,
            onShiftRefreshNeeded = onShiftRefreshNeeded,
        )
        MainDestination.MEMBERS -> MembersScreen(
            viewModel = membersViewModel,
            actorRole = staff.role,
            expanded = expanded,
            onShiftRefreshNeeded = onShiftRefreshNeeded,
        )
        MainDestination.SETTINGS -> SettingsScreen(
            viewModel = settingsViewModel,
            actorRole = staff.role,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersistentOperatorShiftBar(
    staff: StaffSummaryDto,
    state: AppShellUiState,
    isExpanded: Boolean,
    onRefreshShift: () -> Unit,
    onOpenShift: () -> Unit,
    onPinSwitch: () -> Unit,
    onLogout: () -> Unit,
) {
    val canPinSwitch = RbacPolicy.hasPermission(staff.role, Permission.PIN_QUICK_SWITCH)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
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

                val shift = state.currentShift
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
                        Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isExpanded) "تغییر اپراتور (PIN)" else "PIN")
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

@Composable
private fun OpenShiftDialog(
    state: AppShellUiState,
    onTitleChange: (String) -> Unit,
    onCashChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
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
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.openShiftCashInput,
                    onValueChange = onCashChange,
                    label = { Text("تنخواه نقدی اولیه (تومان)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !state.isSubmitting) {
                Text("شروع شیفت")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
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
        onDismissRequest = onDismiss,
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
            ) {
                Text("تغییر اپراتور")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}
