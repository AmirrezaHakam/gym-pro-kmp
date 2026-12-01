package com.gympro.app.feature.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoneyOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.GymKpiCard
import com.gympro.app.ui.components.GymSectionCard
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
    @Suppress("UNUSED_PARAMETER") expanded: Boolean,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val connState by viewModel.connectionState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.startObserving()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availableWidth = maxWidth
        val isWideScreen = availableWidth >= 600.dp
        val outerPadding = if (isWideScreen) 24.dp else 16.dp

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 1440.dp)
                    .padding(horizontal = outerPadding)
                    .padding(top = outerPadding),
                verticalArrangement = Arrangement.spacedBy(20.dp),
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
                    GymSectionCard(
                        title = "وضعیت گزارش زنده",
                        icon = Icons.Default.WarningAmber,
                        iconTint = GymColors.AmberFg,
                        iconBg = GymColors.AmberBg,
                    ) {
                        EmptyStateView(
                            title = "اطلاعات داشبورد در دسترس نیست",
                            subtitle = "وضعیت اتصال به سرور را بررسی کرده و دوباره تلاش کنید.",
                            actionLabel = "تلاش مجدد",
                            onAction = viewModel::loadSummary,
                        )
                    }
                } else {
                    DashboardBody(
                        summary = summary,
                        recentLiveAlerts = state.recentLiveAlerts,
                        availableWidth = availableWidth,
                        bottomPadding = outerPadding,
                    )
                }
            }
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
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "داشبورد زنده مدیریت",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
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
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(38.dp),
            ) {
                IconButton(onClick = onRefresh, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "به‌روزرسانی داشبورد",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

private data class DashboardKpiSpec(
    val title: String,
    val value: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentBg: Color,
    val accentFg: Color,
)

@Composable
private fun DashboardBody(
    summary: OwnerDashboardDto,
    recentLiveAlerts: List<String>,
    availableWidth: Dp,
    bottomPadding: Dp,
) {
    val snap = summary.snapshot
    val kpiItems = listOf(
        DashboardKpiSpec(
            title = "حاضرین باشگاه",
            value = "${snap.activeCheckInsCount} نفر",
            subtitle = "ورود فعال در لحظه",
            icon = Icons.Default.Groups,
            accentBg = GymColors.PrimaryContainer,
            accentFg = GymColors.OnPrimaryContainer,
        ),
        DashboardKpiSpec(
            title = "کمدهای پر",
            value = "${snap.occupiedLockersCount} از ${snap.totalLockersCount}",
            subtitle = "آزاد: ${(snap.totalLockersCount - snap.occupiedLockersCount).coerceAtLeast(0)}",
            icon = Icons.Default.Lock,
            accentBg = GymColors.SlateBg,
            accentFg = GymColors.SlateFg,
        ),
        DashboardKpiSpec(
            title = "نقد موجود در صندوق",
            value = snap.liveShiftCashToman.formatToman(),
            subtitle = summary.activeShift?.shift?.title ?: "شیفت باز نیست",
            icon = Icons.Default.AttachMoney,
            accentBg = GymColors.EmeraldBg,
            accentFg = GymColors.EmeraldFg,
        ),
        DashboardKpiSpec(
            title = "فروش کل امروز",
            value = summary.todayRevenueToman.formatToman(),
            subtitle = "اشتراک: ${summary.todaySubscriptionRevenueToman.formatToman()}",
            icon = Icons.AutoMirrored.Filled.TrendingUp,
            accentBg = GymColors.EmeraldBg,
            accentFg = GymColors.EmeraldFg,
        ),
        DashboardKpiSpec(
            title = "فروش و سود بوفه امروز",
            value = summary.todayPosRevenueToman.formatToman(),
            subtitle = "سود ناخالص: ${summary.todayPosGrossProfitToman.formatToman()}",
            icon = Icons.Default.PointOfSale,
            accentBg = GymColors.PrimaryContainer,
            accentFg = GymColors.OnPrimaryContainer,
        ),
        DashboardKpiSpec(
            title = "هزینه‌های امروز",
            value = summary.todayExpensesToman.formatToman(),
            subtitle = "شارژ کیف پول: ${summary.todayWalletTopUpToman.formatToman()}",
            icon = Icons.Default.MoneyOff,
            accentBg = GymColors.AmberBg,
            accentFg = GymColors.AmberFg,
        ),
    )

    val kpiColumns = when {
        availableWidth >= 900.dp -> 3
        availableWidth >= 380.dp -> 2
        else -> 1
    }
    val gridGap = if (availableWidth >= 600.dp) 16.dp else 12.dp
    val sideBySideBottomPanels = availableWidth >= 840.dp
    val combinedAlerts = (recentLiveAlerts + summary.recentShiftAlerts).distinct()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(gridGap)) {
                kpiItems.chunked(kpiColumns).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(gridGap),
                    ) {
                        rowItems.forEach { kpi ->
                            GymKpiCard(
                                title = kpi.title,
                                value = kpi.value,
                                subtitle = kpi.subtitle,
                                icon = kpi.icon,
                                accentBg = kpi.accentBg,
                                accentFg = kpi.accentFg,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        repeat(kpiColumns - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        item {
            PaymentChannelsSection(
                revenueByChannel = summary.revenueByChannel,
                totalRevenueToman = summary.todayRevenueToman,
            )
        }

        if (combinedAlerts.isNotEmpty()) {
            item {
                AlertsListSection(alerts = combinedAlerts)
            }
        }

        item {
            if (sideBySideBottomPanels) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LowStockSection(
                        summary = summary,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    ExpiringSubscriptionsSection(
                        summary = summary,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    LowStockSection(summary = summary)
                    ExpiringSubscriptionsSection(summary = summary)
                }
            }
        }
    }
}

@Composable
private fun PaymentChannelsSection(
    revenueByChannel: Map<PaymentChannel, Long>,
    totalRevenueToman: Long,
) {
    val activeChannels = PaymentChannel.entries.mapNotNull { channel ->
        val amount = revenueByChannel[channel] ?: 0L
        if (amount > 0L) channel to amount else null
    }

    GymSectionCard(
        title = "تفکیک دریافتی امروز بر اساس روش پرداخت",
        icon = Icons.Default.AccountBalanceWallet,
        iconTint = MaterialTheme.colorScheme.primary,
        iconBg = MaterialTheme.colorScheme.primaryContainer,
        trailingHeader = {
            StatusBadge(
                text = if (activeChannels.isEmpty()) "بدون تراکنش" else totalRevenueToman.formatToman(),
                backgroundColor = if (activeChannels.isEmpty()) GymColors.SlateBg else GymColors.EmeraldBg,
                contentColor = if (activeChannels.isEmpty()) GymColors.SlateFg else GymColors.EmeraldFg,
            )
        },
    ) {
        if (activeChannels.isEmpty()) {
            SectionEmptyContainer(text = "امروز هنوز تراکنش پرداختی ثبت نشده است.")
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                activeChannels.forEach { (channel, amount) ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = channel.labelFa(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = amount.formatToman(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertsListSection(alerts: List<String>) {
    GymSectionCard(
        title = "هشدارهای عملیاتی و کسری/اضافه صندوق",
        icon = Icons.Default.NotificationsActive,
        iconTint = GymColors.AmberFg,
        iconBg = GymColors.AmberBg,
        containerColor = GymColors.AmberBg.copy(alpha = 0.25f),
        borderColor = GymColors.AmberFg.copy(alpha = 0.28f),
        trailingHeader = {
            StatusBadge(
                text = "${alerts.size} مورد",
                backgroundColor = GymColors.AmberBg,
                contentColor = GymColors.AmberFg,
            )
        },
    ) {
        alerts.forEachIndexed { idx, alert ->
            if (idx > 0) {
                HorizontalDivider(color = GymColors.AmberFg.copy(alpha = 0.16f))
            }
            Text(
                text = "• $alert",
                style = MaterialTheme.typography.bodySmall,
                color = GymColors.AmberFg,
            )
        }
    }
}

@Composable
private fun LowStockSection(
    summary: OwnerDashboardDto,
    modifier: Modifier = Modifier,
) {
    GymSectionCard(
        title = "کالاهای رو به اتمام",
        icon = Icons.Default.Inventory,
        iconTint = GymColors.AmberFg,
        iconBg = GymColors.AmberBg,
        modifier = modifier,
        trailingHeader = {
            StatusBadge(
                text = "${summary.lowStockProducts.size} کالا",
                backgroundColor = if (summary.lowStockProducts.isEmpty()) GymColors.EmeraldBg else GymColors.AmberBg,
                contentColor = if (summary.lowStockProducts.isEmpty()) GymColors.EmeraldFg else GymColors.AmberFg,
            )
        },
    ) {
        if (summary.lowStockProducts.isEmpty()) {
            SectionEmptyContainer(text = "موجودی تمام کالاها در وضعیت مناسب است.")
        } else {
            summary.lowStockProducts.forEachIndexed { idx, prod ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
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

@Composable
private fun ExpiringSubscriptionsSection(
    summary: OwnerDashboardDto,
    modifier: Modifier = Modifier,
) {
    GymSectionCard(
        title = "اشتراک‌های در آستانه انقضا (۷ روز آینده)",
        icon = Icons.Default.WarningAmber,
        iconTint = GymColors.AmberFg,
        iconBg = GymColors.AmberBg,
        modifier = modifier,
        trailingHeader = {
            StatusBadge(
                text = "${summary.expiringSubscriptions.size} عضو",
                backgroundColor = if (summary.expiringSubscriptions.isEmpty()) GymColors.EmeraldBg else GymColors.AmberBg,
                contentColor = if (summary.expiringSubscriptions.isEmpty()) GymColors.EmeraldFg else GymColors.AmberFg,
            )
        },
    ) {
        if (summary.expiringSubscriptions.isEmpty()) {
            SectionEmptyContainer(text = "اشتراکی در ۷ روز آینده منقضی نمی‌شود.")
        } else {
            summary.expiringSubscriptions.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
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

@Composable
private fun SectionEmptyContainer(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
        )
    }
}
