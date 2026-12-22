package com.gympro.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gympro.data.storage.THEME_MODE_DARK
import com.gympro.data.storage.THEME_MODE_LIGHT
import com.gympro.data.storage.THEME_MODE_SYSTEM
import gym_pro_kmp.composeapp.generated.resources.Res
import gym_pro_kmp.composeapp.generated.resources.Vazirmatn_Bold
import gym_pro_kmp.composeapp.generated.resources.Vazirmatn_Regular
import org.jetbrains.compose.resources.Font

@Immutable
data class GymSemanticColors(
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val emeraldBg: Color,
    val emeraldFg: Color,
    val amberBg: Color,
    val amberFg: Color,
    val redBg: Color,
    val redFg: Color,
    val slateBg: Color,
    val slateFg: Color,
    val infoBg: Color,
    val infoFg: Color,
)

private val LightSemanticColors = GymSemanticColors(
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF134E4A),
    emeraldBg = Color(0xFFD1FAE5),
    emeraldFg = Color(0xFF065F46),
    amberBg = Color(0xFFFEF3C7),
    amberFg = Color(0xFF92400E),
    redBg = Color(0xFFFEE2E2),
    redFg = Color(0xFF991B1B),
    slateBg = Color(0xFFE2E8F0),
    slateFg = Color(0xFF334155),
    infoBg = Color(0xFFDBEAFE),
    infoFg = Color(0xFF1E40AF),
)

private val DarkSemanticColors = GymSemanticColors(
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFF99F6E4),
    emeraldBg = Color(0xFF064E3B),
    emeraldFg = Color(0xFFA7F3D0),
    amberBg = Color(0xFF78350F),
    amberFg = Color(0xFFFDE68A),
    redBg = Color(0xFF7F1D1D),
    redFg = Color(0xFFFECACA),
    slateBg = Color(0xFF334155),
    slateFg = Color(0xFFE2E8F0),
    infoBg = Color(0xFF1E3A8A),
    infoFg = Color(0xFFBFDBFE),
)

val LocalGymSemanticColors = staticCompositionLocalOf { LightSemanticColors }

object GymColors {
    val Primary: Color
        @Composable get() = MaterialTheme.colorScheme.primary
    val OnPrimary: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimary
    val PrimaryContainer: Color
        @Composable get() = LocalGymSemanticColors.current.primaryContainer
    val OnPrimaryContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onPrimaryContainer

    val EmeraldBg: Color
        @Composable get() = LocalGymSemanticColors.current.emeraldBg
    val EmeraldFg: Color
        @Composable get() = LocalGymSemanticColors.current.emeraldFg
    val AmberBg: Color
        @Composable get() = LocalGymSemanticColors.current.amberBg
    val AmberFg: Color
        @Composable get() = LocalGymSemanticColors.current.amberFg
    val RedBg: Color
        @Composable get() = LocalGymSemanticColors.current.redBg
    val RedFg: Color
        @Composable get() = LocalGymSemanticColors.current.redFg
    val SlateBg: Color
        @Composable get() = LocalGymSemanticColors.current.slateBg
    val SlateFg: Color
        @Composable get() = LocalGymSemanticColors.current.slateFg
    val InfoBg: Color
        @Composable get() = LocalGymSemanticColors.current.infoBg
    val InfoFg: Color
        @Composable get() = LocalGymSemanticColors.current.infoFg
}

private val GymLightColorScheme = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF134E4A),
    secondary = Color(0xFF1E293B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFF4F6F9),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLow = Color(0xFFF4F6F9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFD8E0EA),
    error = Color(0xFF991B1B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B),
)

private val GymDarkColorScheme = darkColorScheme(
    primary = Color(0xFF2DD4BF),
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFE2E8F0),
    background = Color(0xFF0B1120),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFFCBD5E1),
    surfaceContainerLow = Color(0xFF0F172A),
    surfaceContainerLowest = Color(0xFF111827),
    outline = Color(0xFF475569),
    outlineVariant = Color(0xFF334155),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFECACA),
)

object GymRadii {
    val xs = 4.dp
    val sm = 8.dp
    val md = 10.dp
    val iconContainer = 12.dp
    val lg = 14.dp
    val xl = 20.dp
    val full = 9999.dp
}

object GymSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val item = 10.dp
    val sm = 12.dp
    val card = 14.dp
    val md = 16.dp
    val cardLg = 18.dp
    val lg = 20.dp
    val xl = 24.dp
    val section = 28.dp
    val minTouchTarget = 48.dp
}

object GymElevation {
    val none = 0.dp
    val card = 1.dp
    val border = 1.dp
}

val GymShapes = Shapes(
    extraSmall = RoundedCornerShape(GymRadii.xs),
    small = RoundedCornerShape(GymRadii.sm),
    medium = RoundedCornerShape(GymRadii.md),
    large = RoundedCornerShape(GymRadii.lg),
    extraLarge = RoundedCornerShape(GymRadii.xl),
)

private const val TABULAR_NUMS_FEATURE = "tnum"

fun TextStyle.withTabularNums(): TextStyle = copy(fontFeatureSettings = TABULAR_NUMS_FEATURE)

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
        headlineLarge = base.headlineLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        headlineSmall = base.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        titleLarge = base.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        titleMedium = base.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        titleSmall = base.titleSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        bodyLarge = base.bodyLarge.copy(fontFamily = family),
        bodyMedium = base.bodyMedium.copy(fontFamily = family),
        bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = base.labelLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        labelMedium = base.labelMedium.copy(fontFamily = family, fontFeatureSettings = TABULAR_NUMS_FEATURE),
        labelSmall = base.labelSmall.copy(fontFamily = family, fontFeatureSettings = TABULAR_NUMS_FEATURE),
    )
}

@Composable
fun GymProTheme(
    themeMode: String = THEME_MODE_SYSTEM,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode.trim().uppercase()) {
        THEME_MODE_DARK -> true
        THEME_MODE_LIGHT -> false
        else -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) GymDarkColorScheme else GymLightColorScheme
    val semanticColors = if (isDark) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalGymSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = GymShapes,
            typography = appTypography(),
            content = content,
        )
    }
}
