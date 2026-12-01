package com.gympro.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import gym_pro_kmp.composeapp.generated.resources.Res
import gym_pro_kmp.composeapp.generated.resources.Vazirmatn_Bold
import gym_pro_kmp.composeapp.generated.resources.Vazirmatn_Regular
import org.jetbrains.compose.resources.Font

object GymColors {
    val Primary = Color(0xFF0F766E)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = Color(0xFFCCFBF1)
    val OnPrimaryContainer = Color(0xFF134E4A)

    val Secondary = Color(0xFF1E293B)
    val OnSecondary = Color(0xFFFFFFFF)
    val SecondaryContainer = Color(0xFFE2E8F0)
    val OnSecondaryContainer = Color(0xFF0F172A)

    val Background = Color(0xFFF4F6F9)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceVariant = Color(0xFFF1F5F9)
    val Outline = Color(0xFFCBD5E1)
    val OutlineVariant = Color(0xFFD8E0EA)

    val EmeraldBg = Color(0xFFD1FAE5)
    val EmeraldFg = Color(0xFF065F46)
    val AmberBg = Color(0xFFFEF3C7)
    val AmberFg = Color(0xFF92400E)
    val RedBg = Color(0xFFFEE2E2)
    val RedFg = Color(0xFF991B1B)
    val SlateBg = Color(0xFFE2E8F0)
    val SlateFg = Color(0xFF334155)
}

private val GymLightColorScheme = lightColorScheme(
    primary = GymColors.Primary,
    onPrimary = GymColors.OnPrimary,
    primaryContainer = GymColors.PrimaryContainer,
    onPrimaryContainer = GymColors.OnPrimaryContainer,
    secondary = GymColors.Secondary,
    onSecondary = GymColors.OnSecondary,
    secondaryContainer = GymColors.SecondaryContainer,
    onSecondaryContainer = GymColors.OnSecondaryContainer,
    background = GymColors.Background,
    onBackground = Color(0xFF0F172A),
    surface = GymColors.Surface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = GymColors.SurfaceVariant,
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLow = GymColors.Background,
    surfaceContainerLowest = GymColors.Surface,
    outline = GymColors.Outline,
    outlineVariant = GymColors.OutlineVariant,
    error = GymColors.RedFg,
    errorContainer = GymColors.RedBg,
    onErrorContainer = GymColors.RedFg,
)

@Composable
fun appFontFamily(): FontFamily = FontFamily(
    Font(Res.font.Vazirmatn_Regular, weight = FontWeight.Normal),
    Font(Res.font.Vazirmatn_Bold, weight = FontWeight.Bold),
)

@Composable
fun appTypography(): Typography {
    val family = appFontFamily()
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = family),
        displayMedium = base.displayMedium.copy(fontFamily = family),
        displaySmall = base.displaySmall.copy(fontFamily = family),
        headlineLarge = base.headlineLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleSmall = base.titleSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        bodyLarge = base.bodyLarge.copy(fontFamily = family),
        bodyMedium = base.bodyMedium.copy(fontFamily = family),
        bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = base.labelLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        labelMedium = base.labelMedium.copy(fontFamily = family),
        labelSmall = base.labelSmall.copy(fontFamily = family),
    )
}

@Composable
fun GymProTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GymLightColorScheme,
        typography = appTypography(),
        content = content,
    )
}
