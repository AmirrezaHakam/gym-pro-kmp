package com.gympro.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gympro.app.ui.theme.GymElevation
import com.gympro.app.ui.theme.GymRadii
import com.gympro.app.ui.theme.GymSpacing
import com.gympro.app.ui.theme.withTabularNums

@Composable
fun KpiMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtext: String? = null,
    icon: ImageVector? = null,
    accentContainer: Color = MaterialTheme.colorScheme.surfaceVariant,
    onAccentContainer: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(
        modifier = modifier.defaultMinSize(minHeight = 96.dp),
        shape = RoundedCornerShape(GymRadii.pane),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = GymElevation.none,
        shadowElevation = GymElevation.none,
        border = BorderStroke(GymElevation.border, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.card),
            horizontalArrangement = Arrangement.spacedBy(GymSpacing.item),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.xxs),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium.withTabularNums(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtext.isNullOrBlank()) {
                    Text(
                        text = subtext,
                        style = MaterialTheme.typography.bodySmall.withTabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (icon != null) {
                Surface(
                    color = accentContainer,
                    shape = RoundedCornerShape(GymRadii.card),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = onAccentContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GymKpiCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentBg: Color,
    accentFg: Color,
    modifier: Modifier = Modifier,
) {
    KpiMetricCard(
        label = title,
        value = value,
        subtext = subtitle,
        icon = icon,
        accentContainer = accentBg,
        onAccentContainer = accentFg,
        modifier = modifier,
    )
}

@Composable
fun GymSectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBg: Color = MaterialTheme.colorScheme.primaryContainer,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    trailingHeader: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GymRadii.pane),
        color = containerColor,
        tonalElevation = GymElevation.none,
        shadowElevation = GymElevation.none,
        border = BorderStroke(GymElevation.border, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GymSpacing.cardLg),
            verticalArrangement = Arrangement.spacedBy(GymSpacing.card),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GymSpacing.item),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GymSpacing.item),
                ) {
                    Surface(
                        color = iconBg,
                        shape = RoundedCornerShape(GymRadii.control),
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (trailingHeader != null) {
                    trailingHeader()
                }
            }

            HorizontalDivider(
                thickness = GymElevation.border,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(GymSpacing.item),
                content = content,
            )
        }
    }
}
