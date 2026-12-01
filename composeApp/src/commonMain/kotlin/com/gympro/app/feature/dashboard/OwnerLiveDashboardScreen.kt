package com.gympro.app.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoneyOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatJalaliDate
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.format.productCategoryLabelFa
import com.gympro.app.ui.theme.GymColors
import com.gympro.data.remote.SocketConnectionState
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.model.PaymentChannel

@Composable
fun OwnerLiveDashboardScreen(
    viewModel: DashboardViewModel,
    expanded: Boolean,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val connState by viewModel.connectionState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.startObserving()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DashboardHeader(
            connectionState = connState,
            lastUpdatedMs = state.summary?.generatedAtMs,
            lastEventNote = state.lastLiveEventNote,
            onRefresh = viewModel::loadSummary,
        )

        state.errorMessage?.let {
            InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearError)
        }

        val summary = state.summary
        if (state.isLoading && summary == null) {
            LoadingStateView(label = "در حال دریافت گزارش زنده باشگاه...")
        } else if (summary == null) {
            EmptyStateView(
                title = "اطلاعات داشبورد در دسترس نیست",
                subtitle = "وضعیت اتصال به سرور را بررسی کرده و دوباره تلاش کنید.",
                actionLabel = "تلاش مجدد",
                onAction = viewModel::loadSummary,
            )
        } else {
            DashboardBody(
                summary = summary,
                recentLiveAlerts = state.recentLiveAlerts,
                expanded = expanded,
            )
        }
    }
}

@Composable
private fun DashboardHeader(
    connectionState: SocketConnectionState,
    lastUpdatedMs: Long?,
    lastEventNote: String?,
    onRefresh: () -> Unit,
) {
    val (bg, fg) = when (connectionState) {
        SocketConnectionState.CONNECTED -> GymColors.EmeraldBg to GymColors.EmeraldFg
        SocketConnectionState.CONNECTING, SocketConnectionState.RECONNECTING -> GymColors.AmberBg to GymColors.AmberFg
        SocketConnectionState.DISCONNECTED -> GymColors.RedBg to GymColors.RedFg
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("داشبورد زنده مدیریت", style = MaterialTheme.typography.titleLarge)
            val subText = buildString {
                if (lastUpdatedMs != null) {
                    append("آخرین بروزرسانی: ${lastUpdatedMs.formatJalaliDateTime()}")
                }
                if (!lastEventNote.isNullOrBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(lastEventNote)
                }
            }
            if (subText.isNotEmpty()) {
                Text(
                    text = subText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusBadge(text = connectionState.labelFa(), backgroundColor = bg, contentColor = fg)
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی داشبورد")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardBody(
    summary: OwnerDashboardDto,
    recentLiveAlerts: List<String>,
    expanded: Boolean,
) {
    val snap = summary.snapshot
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiCard(
                    title = "حاضرین باشگاه",
                    value = "${snap.activeCheckInsCount} نفر",
                    subtitle = "ورود فعال در لحظه",
                    icon = Icons.Default.Groups,
                    accentBg = GymColors.PrimaryContainer,
                    accentFg = GymColors.OnPrimaryContainer,
                    expanded = expanded,
                )
                KpiCard(
                    title = "کمدهای پر",
                    value = "${snap.occupiedLockersCount} از ${snap.totalLockersCount}",
                    subtitle = "آزاد: ${(snap.totalLockersCount - snap.occupiedLockersCount).coerceAtLeast(0)}",
                    icon = Icons.Default.Lock,
                    accentBg = GymColors.SlateBg,
                    accentFg = GymColors.SlateFg,
                    expanded = expanded,
                )
                KpiCard(
                    title = "نقد موجود در صندوق",
                    value = snap.liveShiftCashToman.formatToman(),
                    subtitle = summary.activeShift?.shift?.title ?: "شیفت باز نیست",
                    icon = Icons.Default.AttachMoney,
                    accentBg = GymColors.EmeraldBg,
                    accentFg = GymColors.EmeraldFg,
                    expanded = expanded,
                )
                KpiCard(
                    title = "فروش کل امروز",
                    value = summary.todayRevenueToman.formatToman(),
                    subtitle = "اشتراک: ${summary.todaySubscriptionRevenueToman.formatToman()}",
                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                    accentBg = GymColors.EmeraldBg,
                    accentFg = GymColors.EmeraldFg,
                    expanded = expanded,
                )
                KpiCard(
                    title = "فروش و سود بوفه امروز",
                    value = summary.todayPosRevenueToman.formatToman(),
                    subtitle = "سود ناخالص: ${summary.todayPosGrossProfitToman.formatToman()}",
                    icon = Icons.Default.PointOfSale,
                    accentBg = GymColors.PrimaryContainer,
                    accentFg = GymColors.OnPrimaryContainer,
                    expanded = expanded,
                )
                KpiCard(
                    title = "هزینه‌های امروز",
                    value = summary.todayExpensesToman.formatToman(),
                    subtitle = "شارژ کیف پول: ${summary.todayWalletTopUpToman.formatToman()}",
                    icon = Icons.Default.MoneyOff,
                    accentBg = GymColors.AmberBg,
                    accentFg = GymColors.AmberFg,
                    expanded = expanded,
                )
            }
        }

        item {
            PaymentChannelsCard(revenueByChannel = summary.revenueByChannel)
        }

        val combinedAlerts = (recentLiveAlerts + summary.recentShiftAlerts).distinct()
        if (combinedAlerts.isNotEmpty()) {
            item {
                AlertsListCard(alerts = combinedAlerts)
            }
        }

        item {
            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        LowStockSection(summary)
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        ExpiringSubscriptionsSection(summary)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LowStockSection(summary)
                    ExpiringSubscriptionsSection(summary)
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentBg: Color,
    accentFg: Color,
    expanded: Boolean,
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = if (expanded) Modifier.widthIn(min = 210.dp, max = 280.dp) else Modifier.fillMaxWidth(0.48f),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = accentBg,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentFg,
                        modifier = Modifier.padding(6.dp).size(18.dp),
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaymentChannelsCard(revenueByChannel: Map<PaymentChannel, Long>) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("تفکیک دریافتی امروز بر اساس روش پرداخت", style = MaterialTheme.typography.titleSmall)
            if (revenueByChannel.isEmpty()) {
                Text(
                    "امروز هنوز تراکنش پرداختی ثبت نشده است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaymentChannel.entries.forEach { channel ->
                        val amount = revenueByChannel[channel] ?: 0L
                        if (amount > 0L) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(channel.labelFa(), style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        amount.formatToman(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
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
private fun AlertsListCard(alerts: List<String>) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = GymColors.AmberBg.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = GymColors.AmberFg,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "هشدارهای عملیاتی و کسری/اضافه صندوق",
                    style = MaterialTheme.typography.titleSmall,
                    color = GymColors.AmberFg,
                )
            }
            alerts.forEach { alert ->
                Text("• $alert", style = MaterialTheme.typography.bodySmall, color = GymColors.AmberFg)
            }
        }
    }
}

@Composable
private fun LowStockSection(summary: OwnerDashboardDto) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Inventory,
                        contentDescription = null,
                        tint = GymColors.AmberFg,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("کالاهای رو به اتمام", style = MaterialTheme.typography.titleSmall)
                }
                StatusBadge(
                    text = "${summary.lowStockProducts.size} کالا",
                    backgroundColor = if (summary.lowStockProducts.isEmpty()) GymColors.EmeraldBg else GymColors.AmberBg,
                    contentColor = if (summary.lowStockProducts.isEmpty()) GymColors.EmeraldFg else GymColors.AmberFg,
                )
            }
            if (summary.lowStockProducts.isEmpty()) {
                Text(
                    "موجودی تمام کالاها در وضعیت مناسب است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                summary.lowStockProducts.forEachIndexed { idx, prod ->
                    if (idx > 0) HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(prod.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${prod.sku} • ${productCategoryLabelFa(prod.category)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusBadge(
                            text = "موجودی: ${prod.stockQty} (حداقل ${prod.minStockAlert})",
                            backgroundColor = if (prod.stockQty <= 0) GymColors.RedBg else GymColors.AmberBg,
                            contentColor = if (prod.stockQty <= 0) GymColors.RedFg else GymColors.AmberFg,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpiringSubscriptionsSection(summary: OwnerDashboardDto) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = GymColors.AmberFg,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("اشتراک‌های در آستانه انقضا (۷ روز آینده)", style = MaterialTheme.typography.titleSmall)
                }
                StatusBadge(
                    text = "${summary.expiringSubscriptions.size} عضو",
                    backgroundColor = if (summary.expiringSubscriptions.isEmpty()) GymColors.EmeraldBg else GymColors.AmberBg,
                    contentColor = if (summary.expiringSubscriptions.isEmpty()) GymColors.EmeraldFg else GymColors.AmberFg,
                )
            }
            if (summary.expiringSubscriptions.isEmpty()) {
                Text(
                    "اشتراکی در ۷ روز آینده منقضی نمی‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                summary.expiringSubscriptions.forEachIndexed { idx, item ->
                    if (idx > 0) HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.memberName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${item.memberMobile} • ${item.planTitle} • تا ${item.effectiveEndsAtMs.formatJalaliDate()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val badgeText = buildString {
                            append("${item.daysRemaining} روز")
                            item.remainingSessions?.let { append(" / $it جلسه") }
                        }
                        StatusBadge(
                            text = badgeText,
                            backgroundColor = if (item.daysRemaining <= 2) GymColors.RedBg else GymColors.AmberBg,
                            contentColor = if (item.daysRemaining <= 2) GymColors.RedFg else GymColors.AmberFg,
                        )
                    }
                }
            }
        }
    }
}
