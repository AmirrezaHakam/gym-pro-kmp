package com.gympro.app.feature.gate

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyState
import com.gympro.app.ui.components.ErrorState
import com.gympro.app.ui.components.KpiMetricCard
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingState
import com.gympro.app.ui.components.LockerChip
import com.gympro.app.ui.components.OfflineBanner
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.app.ui.theme.GymElevation
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums
import com.gympro.domain.dto.AccessAction
import com.gympro.domain.dto.AccessMethod
import com.gympro.domain.dto.AccessScanResultDto

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GateKioskScreen(
    viewModel: GateKioskViewModel,
    expanded: Boolean,
    isOffline: Boolean = false,
    showOfflineBanner: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val checkInCount = state.history.count { it.allowed && it.action == AccessAction.CHECK_IN }
    val checkOutCount = state.history.count { it.allowed && it.action == AccessAction.CHECK_OUT }
    val deniedOrFullCount = state.history.count {
        !it.allowed || it.action == AccessAction.DENIED ||
            (it.action == AccessAction.CHECK_IN && it.lockerNumber == null)
    }
    val totalCount = state.history.size

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompact = maxWidth < 600.dp
        val showSideFeed = expanded && maxWidth >= 900.dp
        val outerPadding = if (isCompact) GymSpacing.sm else GymSpacing.section

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.md),
        ) {
            if (isOffline && showOfflineBanner) {
                OfflineBanner()
            }

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
                ) {
                    Text(
                        text = "کیوسک گیت تردد",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "ثبت ورود و خروج عضو با کنترل اشتراک و تخصیص خودکار کمد",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(
                    text = if (isOffline) "آفلاین" else "آماده اسکن",
                    backgroundColor = if (isOffline) GymColors.WarningContainer else GymColors.SuccessContainer,
                    contentColor = if (isOffline) GymColors.OnWarningContainer else GymColors.OnSuccessContainer,
                )
            }

            // Top KPI Strip using KpiMetricCard
            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(GymSpacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    ) {
                        KpiMetricCard(
                            label = "ورود موفق نشست",
                            value = checkInCount.toPersianDigits(),
                            subtext = "تردد مجاز",
                            icon = Icons.AutoMirrored.Filled.Login,
                            accentContainer = GymColors.SuccessContainer,
                            onAccentContainer = GymColors.OnSuccessContainer,
                            modifier = Modifier.weight(1f),
                        )
                        KpiMetricCard(
                            label = "خروج ثبت‌شده",
                            value = checkOutCount.toPersianDigits(),
                            subtext = "آزادسازی کمد",
                            icon = Icons.AutoMirrored.Filled.Logout,
                            accentContainer = GymColors.InfoContainer,
                            onAccentContainer = GymColors.OnInfoContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    ) {
                        KpiMetricCard(
                            label = "رد یا تکمیل کمد",
                            value = deniedOrFullCount.toPersianDigits(),
                            subtext = "نیازمند بررسی",
                            icon = Icons.Default.WarningAmber,
                            accentContainer = GymColors.DangerContainer,
                            onAccentContainer = GymColors.OnDangerContainer,
                            modifier = Modifier.weight(1f),
                        )
                        KpiMetricCard(
                            label = "کل اسکن‌ها",
                            value = totalCount.toPersianDigits(),
                            subtext = "۱۰ رکورد اخیر",
                            icon = Icons.Default.QrCodeScanner,
                            accentContainer = GymColors.NeutralContainer,
                            onAccentContainer = GymColors.OnNeutralContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                ) {
                    KpiMetricCard(
                        label = "ورود موفق نشست",
                        value = checkInCount.toPersianDigits(),
                        subtext = "تردد مجاز",
                        icon = Icons.AutoMirrored.Filled.Login,
                        accentContainer = GymColors.SuccessContainer,
                        onAccentContainer = GymColors.OnSuccessContainer,
                        modifier = Modifier.weight(1f),
                    )
                    KpiMetricCard(
                        label = "خروج ثبت‌شده",
                        value = checkOutCount.toPersianDigits(),
                        subtext = "آزادسازی کمد",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        accentContainer = GymColors.InfoContainer,
                        onAccentContainer = GymColors.OnInfoContainer,
                        modifier = Modifier.weight(1f),
                    )
                    KpiMetricCard(
                        label = "رد یا تکمیل کمد",
                        value = deniedOrFullCount.toPersianDigits(),
                        subtext = "نیازمند بررسی",
                        icon = Icons.Default.WarningAmber,
                        accentContainer = GymColors.DangerContainer,
                        onAccentContainer = GymColors.OnDangerContainer,
                        modifier = Modifier.weight(1f),
                    )
                    KpiMetricCard(
                        label = "کل اسکن‌ها",
                        value = totalCount.toPersianDigits(),
                        subtext = "۱۰ رکورد اخیر",
                        icon = Icons.Default.QrCodeScanner,
                        accentContainer = GymColors.NeutralContainer,
                        onAccentContainer = GymColors.OnNeutralContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (showSideFeed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1.35f),
                        verticalArrangement = Arrangement.spacedBy(GymSpacing.md),
                    ) {
                        ScanInputPane(
                            state = state,
                            isCompact = false,
                            onMethodChange = viewModel::onMethodChange,
                            onActionChange = viewModel::onActionChange,
                            onInputChange = viewModel::onInputChange,
                            onSubmitScan = viewModel::submitScan,
                        )
                        ScanStateFeedback(
                            state = state,
                            onRetry = viewModel::submitScan,
                            onDismissResult = viewModel::clearResult,
                        )
                        RecentScansTablePane(
                            history = state.history,
                            isCompact = false,
                            onClearHistory = viewModel::clearHistory,
                        )
                    }

                    LiveGateFeedPanel(
                        history = state.history,
                        isOffline = isOffline,
                        modifier = Modifier.weight(0.65f),
                    )
                }
            } else {
                ScanInputPane(
                    state = state,
                    isCompact = isCompact,
                    onMethodChange = viewModel::onMethodChange,
                    onActionChange = viewModel::onActionChange,
                    onInputChange = viewModel::onInputChange,
                    onSubmitScan = viewModel::submitScan,
                )
                ScanStateFeedback(
                    state = state,
                    onRetry = viewModel::submitScan,
                    onDismissResult = viewModel::clearResult,
                )
                RecentScansTablePane(
                    history = state.history,
                    isCompact = isCompact,
                    onClearHistory = viewModel::clearHistory,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanInputPane(
    state: GateKioskUiState,
    isCompact: Boolean,
    onMethodChange: (AccessMethod) -> Unit,
    onActionChange: (AccessAction) -> Unit,
    onInputChange: (String) -> Unit,
    onSubmitScan: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GymRadii.pane),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.md),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.sm),
        ) {
            if (isCompact) {
                OutlinedTextField(
                    value = state.input,
                    onValueChange = onInputChange,
                    label = { Text(state.method.inputLabelFa()) },
                    leadingIcon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                    singleLine = true,
                    enabled = !state.isScanning,
                    isError = state.inputError != null,
                    supportingText = state.inputError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmitScan() }),
                    shape = RoundedCornerShape(GymRadii.card),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = onSubmitScan,
                    enabled = !state.isScanning && state.input.isNotBlank(),
                    shape = RoundedCornerShape(GymRadii.control),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(GymSpacing.xs))
                    LoadingButtonContent(
                        isLoading = state.isScanning,
                        label = if (state.action == AccessAction.CHECK_OUT) "ثبت خروج" else "ثبت ورود",
                        loadingLabel = "در حال اسکن...",
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                    verticalAlignment = Alignment.Top,
                ) {
                    OutlinedTextField(
                        value = state.input,
                        onValueChange = onInputChange,
                        label = { Text(state.method.inputLabelFa()) },
                        leadingIcon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                        singleLine = true,
                        enabled = !state.isScanning,
                        isError = state.inputError != null,
                        supportingText = state.inputError?.let { err -> { Text(err) } },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onSubmitScan() }),
                        shape = RoundedCornerShape(GymRadii.card),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onSubmitScan,
                        enabled = !state.isScanning && state.input.isNotBlank(),
                        shape = RoundedCornerShape(GymRadii.control),
                        modifier = Modifier
                            .padding(top = GymSpacing.xxs)
                            .defaultMinSize(minHeight = 56.dp),
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(GymSpacing.xs))
                        LoadingButtonContent(
                            isLoading = state.isScanning,
                            label = if (state.action == AccessAction.CHECK_OUT) "ثبت خروج" else "ثبت ورود",
                            loadingLabel = "در حال اسکن...",
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GymSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
                ) {
                    listOf(
                        AccessMethod.MANUAL,
                        AccessMethod.QR,
                        AccessMethod.FACE,
                        AccessMethod.FINGERPRINT,
                    ).forEach { method ->
                        FilterChip(
                            selected = state.method == method,
                            onClick = { onMethodChange(method) },
                            enabled = !state.isScanning,
                            label = { Text(method.labelFa()) },
                            shape = RoundedCornerShape(GymRadii.control),
                            modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
            ) {
                FilterChip(
                    selected = state.action == AccessAction.CHECK_IN,
                    onClick = { onActionChange(AccessAction.CHECK_IN) },
                    enabled = !state.isScanning,
                    label = { Text("عملیات: ورود") },
                    shape = RoundedCornerShape(GymRadii.control),
                    modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                )
                FilterChip(
                    selected = state.action == AccessAction.CHECK_OUT,
                    onClick = { onActionChange(AccessAction.CHECK_OUT) },
                    enabled = !state.isScanning,
                    label = { Text("عملیات: خروج") },
                    shape = RoundedCornerShape(GymRadii.control),
                    modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                )
            }

            if (state.method == AccessMethod.FACE || state.method == AccessMethod.FINGERPRINT) {
                Surface(
                    shape = RoundedCornerShape(GymRadii.banner),
                    color = GymColors.WarningContainer,
                    contentColor = GymColors.OnWarningContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "اسکن چهره/اثر انگشت نیازمند دستگاه بیومتریک متصل است؛ برای آزمایش شناسه عضو را وارد کنید و نتیجه واقعی سرور نمایش داده می‌شود.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanStateFeedback(
    state: GateKioskUiState,
    onRetry: () -> Unit,
    onDismissResult: () -> Unit,
) {
    when {
        state.isScanning -> {
            LoadingState(label = "در حال استعلام تردد و تخصیص کمد...")
        }
        state.errorMessage != null -> {
            ErrorState(
                title = "خطا در ثبت تردد گیت",
                message = state.errorMessage,
                retryLabel = "تلاش مجدد",
                onRetry = if (state.input.isNotBlank()) onRetry else null,
            )
        }
        state.result != null -> {
            ScanResultBanner(
                result = state.result,
                onDismiss = onDismissResult,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ScanResultBanner(
    result: AccessScanResultDto,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDenied = result.action == AccessAction.DENIED || !result.allowed
    val isLockersFull = result.action == AccessAction.CHECK_IN &&
        !isDenied &&
        result.lockerNumber == null &&
        result.reasonCode == "LOCKERS_FULL"
    val isCheckOut = result.action == AccessAction.CHECK_OUT

    val (bg, fg) = when {
        isDenied -> GymColors.DangerContainer to GymColors.OnDangerContainer
        isLockersFull -> GymColors.WarningContainer to GymColors.OnWarningContainer
        isCheckOut -> GymColors.InfoContainer to GymColors.OnInfoContainer
        else -> GymColors.SuccessContainer to GymColors.OnSuccessContainer
    }
    val statusCode = when {
        isDenied -> "DENIED"
        isLockersFull -> "LOCKERS_FULL"
        isCheckOut -> "CHECK_OUT"
        else -> "CHECK_IN"
    }
    val statusIcon = when {
        isDenied -> Icons.Default.Block
        isLockersFull -> Icons.Default.WarningAmber
        isCheckOut -> Icons.AutoMirrored.Filled.Logout
        else -> Icons.Default.CheckCircle
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(GymRadii.pane),
        color = bg,
        contentColor = fg,
        border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.cardLg),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(GymRadii.card),
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = fg,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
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
                            StatusBadge(
                                text = statusCode,
                                backgroundColor = MaterialTheme.colorScheme.surface,
                                contentColor = fg,
                            )
                            Text(
                                text = "${result.method.labelFa()} • ${result.occurredAtMs.formatJalaliDateTime()}",
                                style = MaterialTheme.typography.bodySmall.withTabularNums(),
                                color = fg,
                            )
                        }
                        Text(
                            text = buildString {
                                append(result.action.cardTitleFa())
                                result.memberName?.takeIf { it.isNotBlank() }?.let {
                                    append(" — ")
                                    append(it)
                                }
                            },
                            style = MaterialTheme.typography.headlineLarge,
                            color = fg,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "بستن نتیجه", tint = fg)
                }
            }

            if (isDenied) {
                LargeLockerHighlightBadge(
                    headline = denialHeadlineFa(result.reasonCode),
                    subtext = result.messageFa.takeIf { it.isNotBlank() },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = fg,
                )
            } else if (result.action == AccessAction.CHECK_IN) {
                if (isLockersFull) {
                    LargeLockerHighlightBadge(
                        headline = "کمد خالی موجود نیست",
                        subtext = "ورود ثبت شد اما کمدی برای تخصیص آزاد نبود (LOCKERS_FULL).",
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = fg,
                    )
                } else {
                    LargeLockerHighlightBadge(
                        headline = "کمد ${result.lockerNumber.orEmpty().toPersianDigits()}",
                        subtext = result.messageFa.ifBlank { "وضعیت عضویت: فعال • کمد به‌صورت خودکار تخصیص یافت" },
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = fg,
                    )
                }
            } else if (isCheckOut) {
                LargeLockerHighlightBadge(
                    headline = result.lockerNumber
                        ?.let { "کمد ${it.toPersianDigits()} آزاد شد" }
                        ?: "خروج ثبت شد",
                    subtext = result.messageFa.ifBlank { "خداحافظ! خروج با موفقیت ثبت شد." },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = fg,
                )
            }
        }
    }
}

@Composable
private fun LargeLockerHighlightBadge(
    headline: String,
    subtext: String?,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(GymRadii.card),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GymSpacing.md, vertical = GymSpacing.card),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
        ) {
            Text(
                text = headline,
                style = MaterialTheme.typography.displayMedium.withTabularNums(),
                fontWeight = FontWeight.Bold,
                color = contentColor,
                textAlign = TextAlign.Center,
            )
            if (!subtext.isNullOrBlank()) {
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun LiveGateFeedPanel(
    history: List<AccessScanResultDto>,
    isOffline: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(GymRadii.pane),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.md),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Default.Sensors,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "فید زنده گیت",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                StatusBadge(
                    text = if (isOffline) "آفلاین" else "متصل",
                    backgroundColor = if (isOffline) GymColors.WarningContainer else GymColors.SuccessContainer,
                    contentColor = if (isOffline) GymColors.OnWarningContainer else GymColors.OnSuccessContainer,
                )
            }

            HorizontalDivider(thickness = GymElevation.border, color = MaterialTheme.colorScheme.outlineVariant)

            // Semantic state legend matching Stitch swatch strip
            StateLegendItem(
                code = "CHECK_IN",
                label = "ورود مجاز و تخصیص کمد",
                bg = GymColors.SuccessContainer,
                fg = GymColors.OnSuccessContainer,
            )
            StateLegendItem(
                code = "CHECK_OUT",
                label = "خروج ثبت‌شده و آزادسازی کمد",
                bg = GymColors.InfoContainer,
                fg = GymColors.OnInfoContainer,
            )
            StateLegendItem(
                code = "DENIED",
                label = "رد دسترسی (اشتراک/بیومتریک)",
                bg = GymColors.DangerContainer,
                fg = GymColors.OnDangerContainer,
            )
            StateLegendItem(
                code = "LOCKERS_FULL",
                label = "ورود بدون کمد (ظرفیت تکمیل)",
                bg = GymColors.WarningContainer,
                fg = GymColors.OnWarningContainer,
            )

            if (history.isNotEmpty()) {
                HorizontalDivider(thickness = GymElevation.border, color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "آخرین رویدادهای لحظه‌ای",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                history.take(4).forEach { item ->
                    val (bg, fg) = scanResultColors(item)
                    Surface(
                        shape = RoundedCornerShape(GymRadii.banner),
                        color = bg,
                        contentColor = fg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.memberName ?: "عضو نامشخص",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.occurredAtMs.formatJalaliDateTime(),
                                    style = MaterialTheme.typography.bodySmall.withTabularNums(),
                                )
                            }
                            LockerChip(
                                text = item.lockerNumber?.let { "کمد ${it.toPersianDigits()}" }
                                    ?: item.action.shortLabelFa(),
                                backgroundColor = MaterialTheme.colorScheme.surface,
                                contentColor = fg,
                                borderColor = null,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StateLegendItem(
    code: String,
    label: String,
    bg: Color,
    fg: Color,
) {
    Surface(
        shape = RoundedCornerShape(GymRadii.banner),
        color = bg,
        contentColor = fg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusBadge(
                text = code,
                backgroundColor = MaterialTheme.colorScheme.surface,
                contentColor = fg,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RecentScansTablePane(
    history: List<AccessScanResultDto>,
    isCompact: Boolean,
    onClearHistory: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GymRadii.pane),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.md),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "۱۰ تردد اخیر گیت",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${history.size.toPersianDigits()} رکورد ثبت‌شده در این نشست",
                        style = MaterialTheme.typography.bodySmall.withTabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (history.isNotEmpty()) {
                    TextButton(
                        onClick = onClearHistory,
                        modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                    ) {
                        Text("پاک کردن")
                    }
                }
            }

            if (history.isEmpty()) {
                EmptyState(
                    title = "هنوز اسکنی ثبت نشده است",
                    subtitle = "نتیجه آخرین ۱۰ اسکن این نشست در این جدول نمایش داده می‌شود.",
                    icon = Icons.Default.QrCodeScanner,
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(GymRadii.card),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        history.forEachIndexed { index, item ->
                            RecentScanTableRow(
                                item = item,
                                index = index,
                                isCompact = isCompact,
                            )
                            if (index < history.lastIndex) {
                                HorizontalDivider(
                                    thickness = GymElevation.border,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentScanTableRow(
    item: AccessScanResultDto,
    index: Int,
    isCompact: Boolean,
) {
    val isDenied = item.action == AccessAction.DENIED || !item.allowed
    val isLockersFull = item.action == AccessAction.CHECK_IN && !isDenied && item.lockerNumber == null
    val (bg, fg) = scanResultColors(item)
    val rowBg = when {
        isDenied -> GymColors.DangerContainer.copy(alpha = 0.5f)
        isLockersFull -> GymColors.WarningContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface
    }
    val lockerLabel = when {
        isDenied -> "بدون کمد"
        isLockersFull -> "ظرفیت پر"
        item.lockerNumber != null && item.action == AccessAction.CHECK_OUT ->
            "کمد ${item.lockerNumber.orEmpty().toPersianDigits()} آزاد"
        item.lockerNumber != null -> "کمد ${item.lockerNumber.orEmpty().toPersianDigits()}"
        else -> "—"
    }
    val detailText = when {
        isDenied -> item.messageFa.ifBlank { denialHeadlineFa(item.reasonCode) }
        isLockersFull -> "ورود بدون کمد"
        else -> "${item.method.labelFa()} • #${(index + 1).toPersianDigits()}"
    }

    Surface(
        color = rowBg,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GymSpacing.minTouchTarget),
    ) {
        if (isCompact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GymSpacing.sm, vertical = GymSpacing.item),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(fg, CircleShape),
                        )
                        Text(
                            text = item.action.shortLabelFa(),
                            style = MaterialTheme.typography.labelMedium,
                            color = fg,
                        )
                        Text(
                            text = item.memberName ?: "عضو نامشخص",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LockerChip(
                        text = lockerLabel,
                        backgroundColor = if (isDenied || isLockersFull) bg else MaterialTheme.colorScheme.background,
                        contentColor = if (isDenied || isLockersFull) fg else MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodySmall.withTabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = item.occurredAtMs.formatJalaliDateTime(),
                        style = MaterialTheme.typography.bodySmall.withTabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GymSpacing.md, vertical = GymSpacing.item),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GymSpacing.sm),
            ) {
                Row(
                    modifier = Modifier.weight(0.20f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(fg, CircleShape),
                    )
                    Text(
                        text = item.action.shortLabelFa(),
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = item.memberName ?: "عضو نامشخص",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(0.30f),
                )
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall.withTabularNums(),
                    color = if (isDenied || isLockersFull) fg else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(0.24f),
                )
                Box(modifier = Modifier.weight(0.14f)) {
                    LockerChip(
                        text = lockerLabel,
                        backgroundColor = if (isDenied || isLockersFull) bg else MaterialTheme.colorScheme.background,
                        contentColor = if (isDenied || isLockersFull) fg else MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = item.occurredAtMs.formatJalaliDateTime(),
                    style = MaterialTheme.typography.bodySmall.withTabularNums(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.weight(0.12f),
                )
            }
        }
    }
}

@Composable
private fun scanResultColors(item: AccessScanResultDto): Pair<Color, Color> {
    val isDenied = item.action == AccessAction.DENIED || !item.allowed
    val isLockersFull = item.action == AccessAction.CHECK_IN && !isDenied && item.lockerNumber == null
    return when {
        isDenied -> GymColors.DangerContainer to GymColors.OnDangerContainer
        isLockersFull -> GymColors.WarningContainer to GymColors.OnWarningContainer
        item.action == AccessAction.CHECK_OUT -> GymColors.InfoContainer to GymColors.OnInfoContainer
        else -> GymColors.SuccessContainer to GymColors.OnSuccessContainer
    }
}

private fun AccessMethod.labelFa(): String = when (this) {
    AccessMethod.MANUAL -> "دستی"
    AccessMethod.QR -> "QR"
    AccessMethod.FACE -> "چهره"
    AccessMethod.FINGERPRINT -> "اثر انگشت"
}

private fun AccessMethod.inputLabelFa(): String = when (this) {
    AccessMethod.MANUAL -> "شناسه عضو"
    AccessMethod.QR -> "داده QR / شناسه عضو / موبایل"
    AccessMethod.FACE, AccessMethod.FINGERPRINT -> "شناسه عضو (برای آزمایش)"
}

private fun AccessAction.cardTitleFa(): String = when (this) {
    AccessAction.CHECK_IN -> "ورود مجاز"
    AccessAction.CHECK_OUT -> "خروج ثبت شد"
    AccessAction.DENIED -> "دسترسی رد شد"
}

private fun AccessAction.shortLabelFa(): String = when (this) {
    AccessAction.CHECK_IN -> "ورود مجاز"
    AccessAction.CHECK_OUT -> "خروج"
    AccessAction.DENIED -> "رد دسترسی"
}

private fun denialHeadlineFa(reasonCode: String?): String = when (reasonCode) {
    "NO_ACTIVE_SUBSCRIPTION" -> "اشتراک فعال ندارد"
    "SUBSCRIPTION_FROZEN" -> "اشتراک فریز است"
    "SUBSCRIPTION_EXPIRED" -> "اشتراک منقضی شده است"
    "SUBSCRIPTION_DEPLETED" -> "جلسات اشتراک تمام شده است"
    "MEMBER_INACTIVE" -> "حساب عضو غیرفعال است"
    "MEMBER_NOT_FOUND" -> "عضو یافت نشد"
    "MEMBER_ID_REQUIRED" -> "شناسه عضو الزامی است"
    "QR_PAYLOAD_REQUIRED" -> "داده QR الزامی است"
    "INVALID_QR_PAYLOAD" -> "داده QR نامعتبر است"
    "TEMPLATE_REQUIRED" -> "قالب بیومتریک رمزنگاری‌شده لازم است"
    "CONSENT_REQUIRED" -> "رضایت بیومتریک ثبت نشده است"
    "CREDENTIAL_REVOKED" -> "دسترسی بیومتریک ابطال شده است"
    "CREDENTIAL_NOT_FOUND" -> "دسترسی بیومتریک یافت نشد"
    "CREDENTIAL_TYPE_MISMATCH" -> "نوع بیومتریک مطابقت ندارد"
    else -> "دسترسی رد شد"
}

private fun Int.toPersianDigits(): String = toString().toPersianDigits()
