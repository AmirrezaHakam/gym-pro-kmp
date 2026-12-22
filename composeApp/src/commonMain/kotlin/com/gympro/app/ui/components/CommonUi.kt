package com.gympro.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gympro.app.ui.theme.GymColors
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.SubscriptionStatus

@Composable
fun StatusBadge(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(backgroundColor, RoundedCornerShape(GymRadii.control))
            .padding(horizontal = GymSpacing.item, vertical = GymSpacing.xxs),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.withTabularNums(),
            fontWeight = FontWeight.Bold,
            color = contentColor,
        )
    }
}

@Composable
fun subscriptionStatusColors(
    status: SubscriptionStatus,
    isExpiringSoon: Boolean = false,
): Pair<Color, Color> = when (status) {
    SubscriptionStatus.ACTIVE -> if (isExpiringSoon) {
        GymColors.WarningContainer to GymColors.OnWarningContainer
    } else {
        GymColors.SuccessContainer to GymColors.OnSuccessContainer
    }
    SubscriptionStatus.FROZEN -> GymColors.InfoContainer to GymColors.OnInfoContainer
    SubscriptionStatus.EXPIRED, SubscriptionStatus.DEPLETED, SubscriptionStatus.CANCELED ->
        GymColors.DangerContainer to GymColors.OnDangerContainer
}

@Composable
fun lockerStatusColors(status: LockerStatus): Pair<Color, Color> = when (status) {
    LockerStatus.AVAILABLE -> GymColors.SuccessContainer to GymColors.OnSuccessContainer
    LockerStatus.OCCUPIED -> GymColors.DangerContainer to GymColors.OnDangerContainer
    LockerStatus.OUT_OF_SERVICE -> GymColors.MaintenanceContainer to GymColors.OnMaintenanceContainer
}

@Composable
fun InlineMessageBanner(
    message: String,
    isError: Boolean,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isError) GymColors.DangerContainer else GymColors.SuccessContainer,
        contentColor = if (isError) GymColors.OnDangerContainer else GymColors.OnSuccessContainer,
        shape = RoundedCornerShape(GymRadii.banner),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = GymSpacing.sm, vertical = GymSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.Info,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(GymSpacing.xs))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
                ) {
                    Text("بستن")
                }
            }
        }
    }
}

@Composable
fun LoadingStateView(
    label: String = "در حال بارگذاری...",
    modifier: Modifier = Modifier,
) {
    LoadingState(label = label, modifier = modifier)
}

@Composable
fun EmptyStateView(
    title: String,
    subtitle: String? = null,
    icon: ImageVector = Icons.Default.Inbox,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    EmptyState(
        title = title,
        subtitle = subtitle,
        icon = icon,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = modifier,
    )
}

@Composable
fun LoadingButtonContent(
    isLoading: Boolean,
    label: String,
    loadingLabel: String = "در حال ثبت...",
    spinnerColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    if (isLoading) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GymSpacing.xs),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = spinnerColor,
            )
            Text(loadingLabel)
        }
    } else {
        Text(label)
    }
}

@Composable
fun ConfirmDestructiveActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isProcessing: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp),
            )
        },
        title = { Text(title) },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isProcessing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                LoadingButtonContent(
                    isLoading = isProcessing,
                    label = confirmLabel,
                    spinnerColor = MaterialTheme.colorScheme.onError,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                modifier = Modifier.defaultMinSize(minHeight = GymSpacing.minTouchTarget),
            ) {
                Text("بازگشت")
            }
        },
    )
}
