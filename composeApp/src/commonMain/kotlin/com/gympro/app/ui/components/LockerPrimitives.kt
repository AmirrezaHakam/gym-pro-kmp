package com.gympro.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gympro.app.ui.format.toPersianDigits
import com.gympro.app.ui.theme.GymColors
import com.gympro.app.ui.theme.GymElevation
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.LockerViewDto

@Composable
fun lockerDtoStatusColors(status: LockerStatus): Pair<Color, Color> = when (status) {
    LockerStatus.AVAILABLE -> GymColors.SuccessContainer to GymColors.OnSuccessContainer
    LockerStatus.OCCUPIED -> GymColors.DangerContainer to GymColors.OnDangerContainer
    LockerStatus.MAINTENANCE -> GymColors.MaintenanceContainer to GymColors.OnMaintenanceContainer
}

@Composable
fun lockerGenderColors(gender: LockerGender): Pair<Color, Color> = when (gender) {
    LockerGender.MALE -> GymColors.InfoContainer to GymColors.OnInfoContainer
    LockerGender.FEMALE -> GymColors.WarningContainer to GymColors.OnWarningContainer
    LockerGender.ANY -> GymColors.NeutralContainer to GymColors.OnNeutralContainer
}

fun LockerStatus.labelFa(): String = when (this) {
    LockerStatus.AVAILABLE -> "آزاد"
    LockerStatus.OCCUPIED -> "اشغال"
    LockerStatus.MAINTENANCE -> "تعمیرات"
}

fun LockerGender.labelFa(): String = when (this) {
    LockerGender.MALE -> "آقایان"
    LockerGender.FEMALE -> "بانوان"
    LockerGender.ANY -> "مشترک"
}

@Composable
fun LockerChip(
    text: String,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color? = MaterialTheme.colorScheme.outlineVariant,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(GymRadii.control),
        color = backgroundColor,
        contentColor = contentColor,
        border = borderColor?.let { BorderStroke(GymElevation.border, it) },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.withTabularNums(),
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = GymSpacing.item, vertical = GymSpacing.xxs),
        )
    }
}

@Composable
fun LockerCard(
    locker: LockerViewDto,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (statusBg, statusFg) = lockerDtoStatusColors(locker.status)
    val (genderBg, genderFg) = lockerGenderColors(locker.gender)

    val border = if (isSelected) {
        BorderStroke(GymElevation.selectedBorder, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant)
    }

    val occupantSummary = when (locker.status) {
        LockerStatus.OCCUPIED -> locker.currentMemberName?.takeIf { it.isNotBlank() } ?: "عضو نامشخص"
        LockerStatus.MAINTENANCE -> "در دست تعمیر"
        LockerStatus.AVAILABLE -> "آماده تحویل"
    }

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 112.dp),
        shape = RoundedCornerShape(GymRadii.card),
        color = statusBg,
        contentColor = statusFg,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
                ) {
                    Text(
                        text = locker.number.toPersianDigits(),
                        style = MaterialTheme.typography.titleLarge.withTabularNums(),
                        fontWeight = FontWeight.Bold,
                        color = statusFg,
                        maxLines = 1,
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "انتخاب شده",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                StatusBadge(
                    text = locker.status.labelFa(),
                    backgroundColor = MaterialTheme.colorScheme.surface,
                    contentColor = statusFg,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "زون ${locker.zone}",
                    style = MaterialTheme.typography.bodySmall,
                    color = statusFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                LockerChip(
                    text = locker.gender.labelFa(),
                    backgroundColor = genderBg,
                    contentColor = genderFg,
                    borderColor = null,
                )
            }

            Text(
                text = occupantSummary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (locker.status == LockerStatus.OCCUPIED) FontWeight.Bold else FontWeight.Normal,
                color = statusFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
