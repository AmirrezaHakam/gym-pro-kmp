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
import androidx.compose.ui.unit.sp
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
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
    val maintenanceContainer: Color,
    val onMaintenanceContainer: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
) {
    // Backwards-compatible aliases mapped to Stitch v1.5 semantic pairs
    val emeraldBg: Color get() = successContainer
    val emeraldFg: Color get() = onSuccessContainer
    val amberBg: Color get() = warningContainer
    val amberFg: Color get() = onWarningContainer
    val redBg: Color get() = dangerContainer
    val redFg: Color get() = onDangerContainer
    val slateBg: Color get() = neutralContainer
    val slateFg: Color get() = onNeutralContainer
    val infoBg: Color get() = infoContainer
    val infoFg: Color get() = onInfoContainer
}

private val LightSemanticColors = GymSemanticColors(
    primaryContainer = Color(0xFFE9ECEF),
    onPrimaryContainer = Color(0xFF212529),
    successContainer = Color(0xFFEAEFEE),
    onSuccessContainer = Color(0xFF223A36),
    warningContainer = Color(0xFFF2EDE4),
    onWarningContainer = Color(0xFF4A3B22),
    dangerContainer = Color(0xFFF3E9E9),
    onDangerContainer = Color(0xFF5C282B),
    infoContainer = Color(0xFFE8EDF2),
    onInfoContainer = Color(0xFF25384B),
    maintenanceContainer = Color(0xFFF2EDE4),
    onMaintenanceContainer = Color(0xFF4A3B22),
    neutralContainer = Color(0xFFDEE2E6),
    onNeutralContainer = Color(0xFF212529),
)

private val DarkSemanticColors = GymSemanticColors(
    primaryContainer = Color(0xFF343A40),
    onPrimaryContainer = Color(0xFFF8F9FA),
    successContainer = Color(0xFF323B39),
    onSuccessContainer = Color(0xFFCFE3DC),
    warningContainer = Color(0xFF3D3324),
    onWarningContainer = Color(0xFFEAE0CE),
    dangerContainer = Color(0xFF41262A),
    onDangerContainer = Color(0xFFF2CFD4),
    infoContainer = Color(0xFF243240),
    onInfoContainer = Color(0xFFD4DFE9),
    maintenanceContainer = Color(0xFF3D3324),
    onMaintenanceContainer = Color(0xFFEAE0CE),
    neutralContainer = Color(0xFF495057),
    onNeutralContainer = Color(0xFFF8F9FA),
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

    val SuccessContainer: Color
        @Composable get() = LocalGymSemanticColors.current.successContainer
    val OnSuccessContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onSuccessContainer
    val WarningContainer: Color
        @Composable get() = LocalGymSemanticColors.current.warningContainer
    val OnWarningContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onWarningContainer
    val DangerContainer: Color
        @Composable get() = LocalGymSemanticColors.current.dangerContainer
    val OnDangerContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onDangerContainer
    val InfoContainer: Color
        @Composable get() = LocalGymSemanticColors.current.infoContainer
    val OnInfoContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onInfoContainer
    val MaintenanceContainer: Color
        @Composable get() = LocalGymSemanticColors.current.maintenanceContainer
    val OnMaintenanceContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onMaintenanceContainer
    val NeutralContainer: Color
        @Composable get() = LocalGymSemanticColors.current.neutralContainer
    val OnNeutralContainer: Color
        @Composable get() = LocalGymSemanticColors.current.onNeutralContainer

    // Backwards-compatible aliases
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
    primary = Color(0xFF212529),
    onPrimary = Color(0xFFF8F9FA),
    primaryContainer = Color(0xFFE9ECEF),
    onPrimaryContainer = Color(0xFF212529),
    secondary = Color(0xFF495057),
    onSecondary = Color(0xFFF8F9FA),
    secondaryContainer = Color(0xFFDEE2E6),
    onSecondaryContainer = Color(0xFF212529),
    background = Color(0xFFF8F9FA),
    onBackground = Color(0xFF212529),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF212529),
    surfaceVariant = Color(0xFFE9ECEF),
    onSurfaceVariant = Color(0xFF495057),
    surfaceContainerLow = Color(0xFFF8F9FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    outline = Color(0xFFCED4DA),
    outlineVariant = Color(0xFFDEE2E6),
    error = Color(0xFF6E2E32),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF3E9E9),
    onErrorContainer = Color(0xFF5C282B),
)

private val GymDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF8F9FA),
    onPrimary = Color(0xFF212529),
    primaryContainer = Color(0xFF343A40),
    onPrimaryContainer = Color(0xFFF8F9FA),
    secondary = Color(0xFFADB5BD),
    onSecondary = Color(0xFF212529),
    secondaryContainer = Color(0xFF495057),
    onSecondaryContainer = Color(0xFFF8F9FA),
    background = Color(0xFF212529),
    onBackground = Color(0xFFF8F9FA),
    surface = Color(0xFF343A40),
    onSurface = Color(0xFFF8F9FA),
    surfaceVariant = Color(0xFF495057),
    onSurfaceVariant = Color(0xFFE9ECEF),
    surfaceContainerLow = Color(0xFF212529),
    surfaceContainerLowest = Color(0xFF343A40),
    outline = Color(0xFF6C757D),
    outlineVariant = Color(0xFF495057),
    error = Color(0xFFE0B4AC),
    onError = Color(0xFF382D2B),
    errorContainer = Color(0xFF41262A),
    onErrorContainer = Color(0xFFF2CFD4),
)

object GymRadii {
    val xs = 4.dp
    val control = 8.dp
    val sm = 8.dp
    val banner = 10.dp
    val md = 10.dp
    val card = 12.dp
    val iconContainer = 12.dp
    val pane = 14.dp
    val lg = 14.dp
    val sheet = 20.dp
    val xl = 20.dp
    val full = 9999.dp
}

object GymSpacing {
    val xxs = 4.dp
    val compact = 6.dp
    val xs = 8.dp
    val item = 10.dp
    val sm = 12.dp
    val card = 14.dp
    val md = 16.dp
    val cardLg = 18.dp
    val lg = 20.dp
    val xl = 24.dp
    val section = 24.dp
    val minTouchTarget = 48.dp
}

object GymElevation {
    val none = 0.dp
    val card = 1.dp
    val border = 1.dp
    val selectedBorder = 2.dp
}

val GymShapes = Shapes(
    extraSmall = RoundedCornerShape(GymRadii.xs),
    small = RoundedCornerShape(GymRadii.control),
    medium = RoundedCornerShape(GymRadii.card),
    large = RoundedCornerShape(GymRadii.pane),
    extraLarge = RoundedCornerShape(GymRadii.sheet),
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
        displayLarge = base.displayLarge.copy(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        displayMedium = base.displayMedium.copy(
            fontFamily = family,
            fontSize = 28.sp,
            lineHeight = 36.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        displaySmall = base.displaySmall.copy(
            fontFamily = family,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        headlineLarge = base.headlineLarge.copy(
            fontFamily = family,
            fontSize = 22.sp,
            lineHeight = 30.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = family,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = family,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = family,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = family,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        titleSmall = base.titleSmall.copy(
            fontFamily = family,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        bodyLarge = base.bodyLarge.copy(
            fontFamily = family,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = base.bodyMedium.copy(
            fontFamily = family,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodySmall = base.bodySmall.copy(
            fontFamily = family,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = base.labelLarge.copy(
            fontFamily = family,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        labelMedium = base.labelMedium.copy(
            fontFamily = family,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
        labelSmall = base.labelSmall.copy(
            fontFamily = family,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Normal,
            fontFeatureSettings = TABULAR_NUMS_FEATURE,
        ),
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
