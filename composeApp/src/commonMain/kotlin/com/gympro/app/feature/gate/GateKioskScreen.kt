package com.gympro.app.feature.gate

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.domain.dto.AccessAction
import com.gympro.domain.dto.AccessMethod
import com.gympro.domain.dto.AccessScanResultDto

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GateKioskScreen(
    viewModel: GateKioskViewModel,
    expanded: Boolean,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompact = maxWidth < 600.dp
        val outerPadding = if (isCompact) 12.dp else 16.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "دروازه زنده پذیرش",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "اسکن ورود/خروج عضو با ثبت خودکار کمد و کنترل اشتراک",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.errorMessage?.let {
                InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearResult)
            }

            // Method selector
            Text("روش اسکن", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    AccessMethod.MANUAL,
                    AccessMethod.QR,
                    AccessMethod.FACE,
                    AccessMethod.FINGERPRINT,
                ).forEach { method ->
                    FilterChip(
                        selected = state.method == method,
                        onClick = { viewModel.onMethodChange(method) },
                        enabled = !state.isScanning,
                        label = { Text(method.labelFa()) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                }
            }

            // Action selector
            Text("عملیات", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = state.action == AccessAction.CHECK_IN,
                    onClick = { viewModel.onActionChange(AccessAction.CHECK_IN) },
                    enabled = !state.isScanning,
                    label = { Text("ورود") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
                FilterChip(
                    selected = state.action == AccessAction.CHECK_OUT,
                    onClick = { viewModel.onActionChange(AccessAction.CHECK_OUT) },
                    enabled = !state.isScanning,
                    label = { Text("خروج") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
            }

            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::onInputChange,
                label = { Text(state.method.inputLabelFa()) },
                singleLine = true,
                enabled = !state.isScanning,
                isError = state.inputError != null,
                supportingText = state.inputError?.let { err -> { Text(err) } },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { viewModel.submitScan() }),
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.method == AccessMethod.FACE || state.method == AccessMethod.FINGERPRINT) {
                Text(
                    text = "اسکن چهره/اثر انگشت نیازمند دستگاه بیومتریک متصل است؛ برای آزمایش شناسه عضو را وارد کنید و نتیجه واقعی سرور نمایش داده می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GymColors.AmberFg,
                )
            }

            Button(
                onClick = viewModel::submitScan,
                enabled = !state.isScanning && state.input.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                LoadingButtonContent(
                    isLoading = state.isScanning,
                    label = if (state.action == AccessAction.CHECK_OUT) "ثبت خروج" else "ثبت ورود",
                    loadingLabel = "در حال اسکن...",
                )
            }

            state.result?.let { result ->
                ScanResultCard(
                    result = result,
                    onDismiss = viewModel::clearResult,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("تاریخچه اسکن این نشست", style = MaterialTheme.typography.titleMedium)
                if (state.history.isNotEmpty()) {
                    TextButton(
                        onClick = viewModel::clearHistory,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("پاک کردن")
                    }
                }
            }

            if (state.history.isEmpty()) {
                EmptyStateView(
                    title = "هنوز اسکنی ثبت نشده است",
                    subtitle = "نتیجه آخرین ۱۰ اسکن این نشست در این بخش نمایش داده می‌شود.",
                    icon = Icons.Default.QrCodeScanner,
                )
            } else {
                state.history.forEachIndexed { index, item ->
                    HistoryRow(item = item, index = index)
                }
            }
        }
    }
}

@Composable
private fun ScanResultCard(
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
        isDenied -> GymColors.RedBg to GymColors.RedFg
        isLockersFull -> GymColors.AmberBg to GymColors.AmberFg
        isCheckOut -> GymColors.InfoBg to GymColors.InfoFg
        else -> GymColors.EmeraldBg to GymColors.EmeraldFg
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = bg, contentColor = fg),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = result.action.cardTitleFa(),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                    )
                    Text(
                        text = "روش: ${result.method.labelFa()} • ${result.occurredAtMs.formatJalaliDateTime()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = fg,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "بستن نتیجه", tint = fg)
                }
            }

            result.memberName?.takeIf { it.isNotBlank() }?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                )
            }

            if (isDenied) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = fg,
                    contentColor = bg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = denialHeadlineFa(result.reasonCode),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = bg,
                        )
                        if (result.messageFa.isNotBlank()) {
                            Text(
                                text = result.messageFa,
                                style = MaterialTheme.typography.bodyMedium,
                                color = bg,
                            )
                        }
                    }
                }
            } else if (result.action == AccessAction.CHECK_IN) {
                Text(
                    text = "وضعیت عضویت: فعال",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                )
                if (isLockersFull) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = fg,
                        contentColor = bg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "کمد خالی موجود نیست",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = bg,
                            )
                            Text(
                                text = "ورود ثبت شد اما کمدی برای تخصیص آزاد نبود (LOCKERS_FULL).",
                                style = MaterialTheme.typography.bodySmall,
                                color = bg,
                            )
                        }
                    }
                } else {
                    LockerBadge(
                        text = "کمد ${result.lockerNumber.orEmpty().toPersianDigits()}",
                        bg = bg,
                        fg = fg,
                    )
                }
            } else if (isCheckOut) {
                Text(
                    text = "خداحافظ! خروج با موفقیت ثبت شد.",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                )
                LockerBadge(
                    text = result.lockerNumber
                        ?.let { "کمد ${it.toPersianDigits()} آزاد شد" }
                        ?: "خروج ثبت شد",
                    bg = bg,
                    fg = fg,
                )
                if (result.messageFa.isNotBlank()) {
                    Text(
                        text = result.messageFa,
                        style = MaterialTheme.typography.bodyMedium,
                        color = fg,
                    )
                }
            }

            if (!isDenied && result.messageFa.isNotBlank() && !isLockersFull && !isCheckOut) {
                Text(
                    text = result.messageFa,
                    style = MaterialTheme.typography.bodySmall,
                    color = fg,
                )
            }
        }
    }
}

@Composable
private fun LockerBadge(
    text: String,
    bg: Color,
    fg: Color,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = fg,
        contentColor = bg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = bg,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
        )
    }
}

@Composable
private fun HistoryRow(
    item: AccessScanResultDto,
    index: Int,
) {
    val isDenied = item.action == AccessAction.DENIED || !item.allowed
    val isLockersFull = item.action == AccessAction.CHECK_IN && !isDenied && item.lockerNumber == null
    val lockerNumber = item.lockerNumber
    val (bg, fg) = when {
        isDenied -> GymColors.RedBg to GymColors.RedFg
        isLockersFull -> GymColors.AmberBg to GymColors.AmberFg
        item.action == AccessAction.CHECK_OUT -> GymColors.InfoBg to GymColors.InfoFg
        else -> GymColors.EmeraldBg to GymColors.EmeraldFg
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = bg,
                contentColor = fg,
            ) {
                Text(
                    text = item.action.shortLabelFa(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.memberName ?: "عضو نامشخص",
                    style = MaterialTheme.typography.titleSmall,
                )
                val lockerText = when {
                    isDenied -> item.messageFa.ifBlank { denialHeadlineFa(item.reasonCode) }
                    isLockersFull -> "کمد خالی موجود نیست"
                    lockerNumber != null && item.action == AccessAction.CHECK_OUT ->
                        "کمد ${lockerNumber.toPersianDigits()} آزاد شد"
                    lockerNumber != null -> "کمد ${lockerNumber.toPersianDigits()}"
                    else -> item.messageFa
                }
                Text(
                    text = "$lockerText • ${item.occurredAtMs.formatJalaliDateTime()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "#${(index + 1).toPersianDigits()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
    AccessAction.CHECK_IN -> "ورود"
    AccessAction.CHECK_OUT -> "خروج"
    AccessAction.DENIED -> "رد"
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
