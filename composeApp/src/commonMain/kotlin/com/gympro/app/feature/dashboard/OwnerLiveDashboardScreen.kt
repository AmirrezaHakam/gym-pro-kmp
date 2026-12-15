package com.gympro.app.feature.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoneyOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.platform.buildWhatsAppUrl
import com.gympro.app.platform.openExternalUrl
import com.gympro.app.ui.components.EmptyStateView
import com.gympro.app.ui.components.GymKpiCard
import com.gympro.app.ui.components.GymSectionCard
import com.gympro.app.ui.components.InlineMessageBanner
import com.gympro.app.ui.components.LoadingButtonContent
import com.gympro.app.ui.components.LoadingStateView
import com.gympro.app.ui.components.StatusBadge
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatJalaliDate
import com.gympro.app.ui.format.formatJalaliDateTime
import com.gympro.app.ui.format.formatJalaliShortDayLabel
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.labelFa
import com.gympro.app.ui.format.productCategoryLabelFa
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.data.remote.SocketConnectionState
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.ChurnRiskReason
import com.gympro.domain.dto.DailyTrendPointDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.model.PaymentChannel

private enum class TrendMetric {
    REVENUE,
    CHECKINS,
}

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
        val outerPadding = if (isWideScreen) 24.dp else 14.dp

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
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                DashboardHeader(
                    connectionState = connState,
                    lastUpdatedMs = state.summary?.generatedAtMs,
                    lastEventNote = state.lastLiveEventNote,
                    isCompact = availableWidth < 520.dp,
                    onRefresh = viewModel::loadSummary,
                )

                state.errorMessage?.let {
                    InlineMessageBanner(message = it, isError = true, onDismiss = viewModel::clearError)
                }
                state.reminderFeedbackMessage?.let {
                    InlineMessageBanner(message = it, isError = false, onDismiss = viewModel::clearError)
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
                            icon = Icons.Default.WarningAmber,
                            actionLabel = "تلاش مجدد",
                            onAction = viewModel::loadSummary,
                        )
                    }
                } else {
                    DashboardBody(
                        summary = summary,
                        recentLiveAlerts = state.recentLiveAlerts,
                        sendingReminderMemberIds = state.sendingReminderMemberIds,
                        onSendReminder = viewModel::sendChurnReminder,
                        availableWidth = availableWidth,
                        bottomPadding = outerPadding,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardHeader(
    connectionState: SocketConnectionState,
    lastUpdatedMs: Long?,
    lastEventNote: String?,
    isCompact: Boolean,
    onRefresh: () -> Unit,
) {
    val (bg, fg) = when (connectionState) {
        SocketConnectionState.CONNECTED -> GymColors.EmeraldBg to GymColors.EmeraldFg
        SocketConnectionState.CONNECTING, SocketConnectionState.RECONNECTING -> GymColors.AmberBg to GymColors.AmberFg
        SocketConnectionState.DISCONNECTED -> GymColors.RedBg to GymColors.RedFg
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.widthIn(min = 200.dp, max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "داشبورد زنده مدیریت",
                style = if (isCompact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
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
                modifier = Modifier.size(48.dp),
            ) {
                IconButton(onClick = onRefresh, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "به‌روزرسانی داشبورد",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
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
    sendingReminderMemberIds: Set<String>,
    onSendReminder: (AtRiskMemberDto) -> Unit,
    availableWidth: Dp,
    bottomPadding: Dp,
) {
    val snap = summary.snapshot
    val freeLockers = (snap.totalLockersCount - snap.occupiedLockersCount).coerceAtLeast(0)
    val primaryKpis = listOf(
        DashboardKpiSpec(
            title = "حاضرین باشگاه",
            value = "${snap.activeCheckInsCount.formatFa()} نفر",
            subtitle = "ورود فعال در لحظه",
            icon = Icons.Default.Groups,
            accentBg = GymColors.PrimaryContainer,
            accentFg = GymColors.OnPrimaryContainer,
        ),
        DashboardKpiSpec(
            title = "کمدهای پر",
            value = "${snap.occupiedLockersCount.formatFa()} از ${snap.totalLockersCount.formatFa()}",
            subtitle = "آزاد: ${freeLockers.formatFa()}",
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
    )

    val secondaryKpis = listOf(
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

    val primaryColumns = when {
        availableWidth >= 960.dp -> 4
        availableWidth >= 340.dp -> 2
        else -> 1
    }
    val secondaryColumns = if (availableWidth >= 340.dp) 2 else 1
    val gridGap = if (availableWidth >= 600.dp) 14.dp else 10.dp
    val sideBySideBottomPanels = availableWidth >= 840.dp
    val combinedAlerts = (recentLiveAlerts + summary.recentShiftAlerts).distinct()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(gridGap)) {
                KpiGridRows(items = primaryKpis, columns = primaryColumns, gap = gridGap)
                KpiGridRows(items = secondaryKpis, columns = secondaryColumns, gap = gridGap)
            }
        }

        item {
            WeeklyTrendChartCard(
                weeklyTrend = summary.weeklyTrend,
                isCompact = availableWidth < 600.dp,
            )
        }

        item {
            ChurnRadarSection(
                atRiskMembers = summary.atRiskMembers,
                sendingMemberIds = sendingReminderMemberIds,
                isCompact = availableWidth < 600.dp,
                onSendReminder = onSendReminder,
            )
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
                        isCompact = false,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    ExpiringSubscriptionsSection(
                        summary = summary,
                        isCompact = false,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    LowStockSection(summary = summary, isCompact = availableWidth < 460.dp)
                    ExpiringSubscriptionsSection(summary = summary, isCompact = availableWidth < 460.dp)
                }
            }
        }
    }
}

@Composable
private fun KpiGridRows(
    items: List<DashboardKpiSpec>,
    columns: Int,
    gap: Dp,
) {
    items.chunked(columns).forEach { rowItems ->
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(gap),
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
            repeat(columns - rowItems.size) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeeklyTrendChartCard(
    weeklyTrend: List<DailyTrendPointDto>,
    isCompact: Boolean,
) {
    var selectedMetric by rememberSaveable { mutableStateOf(TrendMetric.REVENUE) }

    val totalValue = when (selectedMetric) {
        TrendMetric.REVENUE -> weeklyTrend.sumOf { it.revenueToman }
        TrendMetric.CHECKINS -> weeklyTrend.sumOf { it.checkInsCount.toLong() }
    }
    val summaryBadge = when (selectedMetric) {
        TrendMetric.REVENUE -> "جمع ۷ روز: ${totalValue.formatToman()}"
        TrendMetric.CHECKINS -> "جمع ۷ روز: ${totalValue.formatFa()} ورود"
    }

    GymSectionCard(
        title = "نمودار روند ۷ روز اخیر",
        icon = Icons.AutoMirrored.Filled.ShowChart,
        iconTint = MaterialTheme.colorScheme.primary,
        iconBg = MaterialTheme.colorScheme.primaryContainer,
        trailingHeader = {
            StatusBadge(
                text = summaryBadge,
                backgroundColor = GymColors.PrimaryContainer,
                contentColor = GymColors.OnPrimaryContainer,
            )
        },
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedMetric == TrendMetric.REVENUE,
                onClick = { selectedMetric = TrendMetric.REVENUE },
                label = { Text("درآمد روزانه") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            )
            FilterChip(
                selected = selectedMetric == TrendMetric.CHECKINS,
                onClick = { selectedMetric = TrendMetric.CHECKINS },
                label = { Text("تعداد ورود") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            )
        }

        if (weeklyTrend.isEmpty()) {
            SectionEmptyContainer(text = "داده‌ای برای نمایش روند ۷ روز اخیر دریافت نشد.")
        } else {
            val values = weeklyTrend.map { point ->
                when (selectedMetric) {
                    TrendMetric.REVENUE -> point.revenueToman
                    TrendMetric.CHECKINS -> point.checkInsCount.toLong()
                }
            }
            val maxValue = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
            val allZero = values.all { it == 0L }
            val barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            val todayBarColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
            val lineColor = MaterialTheme.colorScheme.primary
            val dotBgColor = MaterialTheme.colorScheme.surface
            val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

            // Keep chart Canvas and axis labels in LTR so Canvas x=0 (physical left) matches column indices 0..6 (oldest->newest).
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        weeklyTrend.forEachIndexed { idx, _ ->
                            val value = values[idx]
                            val formatted = when (selectedMetric) {
                                TrendMetric.REVENUE -> formatCompactTomanLabel(value)
                                TrendMetric.CHECKINS -> value.formatFa()
                            }
                            Text(
                                text = formatted,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (idx == weeklyTrend.lastIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (value > 0L) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isCompact) 140.dp else 172.dp),
                    ) {
                        val count = weeklyTrend.size
                        val slotWidth = size.width / count.toFloat()
                        val topPadding = 12.dp.toPx()
                        val bottomPadding = 6.dp.toPx()
                        val usableHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(16f)
                        val baselineY = size.height - bottomPadding

                        // Horizontal gridlines (0%, 50%, 100%)
                        for (step in 0..2) {
                            val y = topPadding + usableHeight * (step / 2f)
                            drawLine(
                                color = gridLineColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        val barWidth = (slotWidth * 0.46f).coerceIn(12.dp.toPx(), 42.dp.toPx())
                        val points = ArrayList<Offset>(count)

                        for (i in 0 until count) {
                            val ratio = if (allZero) 0f else (values[i].toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)
                            val barHeight = if (values[i] > 0L) (usableHeight * ratio).coerceAtLeast(6.dp.toPx()) else 2.dp.toPx()
                            val centerX = slotWidth * (i + 0.5f)
                            val topY = baselineY - barHeight

                            drawRoundRect(
                                color = if (i == count - 1) todayBarColor else barColor,
                                topLeft = Offset(centerX - barWidth / 2f, topY),
                                size = Size(barWidth, barHeight),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            )
                            points += Offset(centerX, topY)
                        }

                        if (!allZero && points.size >= 2) {
                            val path = Path().apply {
                                moveTo(points[0].x, points[0].y)
                                for (i in 1 until points.size) {
                                    lineTo(points[i].x, points[i].y)
                                }
                            }
                            drawPath(
                                path = path,
                                color = lineColor,
                                style = Stroke(
                                    width = 2.5.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }

                        val outerRadius = 4.5.dp.toPx()
                        val innerRadius = 2.2.dp.toPx()
                        points.forEach { pt ->
                            drawCircle(color = lineColor, radius = outerRadius, center = pt)
                            drawCircle(color = dotBgColor, radius = innerRadius, center = pt)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        weeklyTrend.forEachIndexed { idx, point ->
                            Text(
                                text = point.dateEpochMs.formatJalaliShortDayLabel(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (idx == weeklyTrend.lastIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (idx == weeklyTrend.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (allZero) {
                Text(
                    text = "در ۷ روز اخیر تراکنش یا ورودی برای این شاخص ثبت نشده است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatCompactTomanLabel(amountToman: Long): String {
    if (amountToman == 0L) return "۰"
    return when {
        amountToman >= 1_000_000L -> {
            val whole = amountToman / 1_000_000L
            val tenth = (amountToman % 1_000_000L) / 100_000L
            val num = if (tenth == 0L) whole.toString() else "$whole.$tenth"
            "${num.toPersianDigits()} م"
        }
        amountToman >= 1_000L -> "${(amountToman / 1_000L).toString().toPersianDigits()} ه"
        else -> amountToman.formatFa()
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
                text = "${alerts.size.formatFa()} مورد",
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
                text = "• ${alert.toPersianDigits()}",
                style = MaterialTheme.typography.bodySmall,
                color = GymColors.AmberFg,
            )
        }
    }
}

@Composable
private fun LowStockSection(
    summary: OwnerDashboardDto,
    isCompact: Boolean,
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
                text = "${summary.lowStockProducts.size.formatFa()} کالا",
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
                val badgeBg = if (prod.stockQty <= 0) GymColors.RedBg else GymColors.AmberBg
                val badgeFg = if (prod.stockQty <= 0) GymColors.RedFg else GymColors.AmberFg
                val badgeText = "موجودی: ${prod.stockQty.formatFa()} (حداقل ${prod.minStockAlert.formatFa()})"
                if (isCompact) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(prod.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${prod.sku} • ${productCategoryLabelFa(prod.category)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusBadge(text = badgeText, backgroundColor = badgeBg, contentColor = badgeFg)
                    }
                } else {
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
                        StatusBadge(text = badgeText, backgroundColor = badgeBg, contentColor = badgeFg)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpiringSubscriptionsSection(
    summary: OwnerDashboardDto,
    isCompact: Boolean,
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
                text = "${summary.expiringSubscriptions.size.formatFa()} عضو",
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
                val badgeText = buildString {
                    append("${item.daysRemaining.formatFa()} روز")
                    item.remainingSessions?.let { append(" / ${it.formatFa()} جلسه") }
                }
                val badgeBg = if (item.daysRemaining <= 2) GymColors.RedBg else GymColors.AmberBg
                val badgeFg = if (item.daysRemaining <= 2) GymColors.RedFg else GymColors.AmberFg

                if (isCompact) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(item.memberName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${item.memberMobile.toPersianDigits()} • ${item.planTitle} • تا ${item.effectiveEndsAtMs.formatJalaliDate()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusBadge(text = badgeText, backgroundColor = badgeBg, contentColor = badgeFg)
                    }
                } else {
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
                                "${item.memberMobile.toPersianDigits()} • ${item.planTitle} • تا ${item.effectiveEndsAtMs.formatJalaliDate()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusBadge(text = badgeText, backgroundColor = badgeBg, contentColor = badgeFg)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChurnRadarSection(
    atRiskMembers: List<AtRiskMemberDto>,
    sendingMemberIds: Set<String>,
    isCompact: Boolean,
    onSendReminder: (AtRiskMemberDto) -> Unit,
) {
    GymSectionCard(
        title = "رادار ریزش اعضا (اعضای در معرض خروج)",
        icon = Icons.Default.PersonSearch,
        iconTint = if (atRiskMembers.isEmpty()) GymColors.EmeraldFg else GymColors.AmberFg,
        iconBg = if (atRiskMembers.isEmpty()) GymColors.EmeraldBg else GymColors.AmberBg,
        trailingHeader = {
            StatusBadge(
                text = "${atRiskMembers.size.formatFa()} عضو",
                backgroundColor = if (atRiskMembers.isEmpty()) GymColors.EmeraldBg else GymColors.AmberBg,
                contentColor = if (atRiskMembers.isEmpty()) GymColors.EmeraldFg else GymColors.AmberFg,
            )
        },
    ) {
        if (atRiskMembers.isEmpty()) {
            SectionEmptyContainer(text = "در حال حاضر عضوی در خطر ریزش (عدم حضور ۱۰+ روز یا انقضای بدون تمدید) شناسایی نشده است.")
        } else {
            atRiskMembers.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
                val isSending = item.memberId in sendingMemberIds
                val reasonBg = if (item.reason == ChurnRiskReason.EXPIRING_NO_RENEWAL) GymColors.RedBg else GymColors.AmberBg
                val reasonFg = if (item.reason == ChurnRiskReason.EXPIRING_NO_RENEWAL) GymColors.RedFg else GymColors.AmberFg
                val detailText = buildString {
                    append(item.memberMobile.toPersianDigits())
                    item.daysSinceLastCheckIn?.let { append(" • ${it.formatFa()} روز غیبت") }
                    item.daysUntilExpiry?.let { append(" • ${it.formatFa()} روز تا انقضا") }
                    item.lastReminderSentAtMs?.let { append(" • آخرین یادآوری: ${it.formatJalaliDateTime()}") }
                }
                val whatsappText = "سلام ${item.memberName} عزیز، منتظر دیدارتان در باشگاه هستیم!"
                val whatsAppUrl = buildWhatsAppUrl(item.memberMobile, whatsappText)

                if (isCompact) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                item.memberName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            StatusBadge(item.reason.labelFa(), reasonBg, reasonFg)
                        }
                        Text(
                            detailText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onSendReminder(item) },
                                enabled = !isSending,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                            ) {
                                if (!isSending) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                LoadingButtonContent(isLoading = isSending, label = "پیام یادآوری", loadingLabel = "در حال ارسال...")
                            }
                            if (whatsAppUrl != null) {
                                OutlinedButton(
                                    onClick = { openExternalUrl(whatsAppUrl) },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("واتساپ")
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(item.memberName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                StatusBadge(item.reason.labelFa(), reasonBg, reasonFg)
                            }
                            Text(
                                detailText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = { onSendReminder(item) },
                            enabled = !isSending,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            if (!isSending) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            LoadingButtonContent(isLoading = isSending, label = "پیام یادآوری", loadingLabel = "ارسال...")
                        }
                        if (whatsAppUrl != null) {
                            OutlinedButton(
                                onClick = { openExternalUrl(whatsAppUrl) },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("واتساپ")
                            }
                        }
                    }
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
