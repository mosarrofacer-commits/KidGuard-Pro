package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class KidGuardStatusColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val restricted: Color,
    val restrictedContainer: Color,
    val offline: Color,
    val offlineContainer: Color,
    val heroGradientStart: Color,
    val heroGradientEnd: Color,
)

private val LightStatusColors = KidGuardStatusColors(
    success = StatusSuccessLight,
    successContainer = StatusSuccessContainerLight,
    warning = StatusWarningLight,
    warningContainer = StatusWarningContainerLight,
    restricted = StatusRestrictedLight,
    restrictedContainer = StatusRestrictedContainerLight,
    offline = StatusOfflineLight,
    offlineContainer = StatusOfflineContainerLight,
    heroGradientStart = DeepIndigo900,
    heroGradientEnd = ElectricBlue600,
)

private val DarkStatusColors = KidGuardStatusColors(
    success = StatusSuccessDark,
    successContainer = StatusSuccessContainerDark,
    warning = StatusWarningDark,
    warningContainer = StatusWarningContainerDark,
    restricted = StatusRestrictedDark,
    restrictedContainer = StatusRestrictedContainerDark,
    offline = StatusOfflineDark,
    offlineContainer = StatusOfflineContainerDark,
    heroGradientStart = DeepIndigo950,
    heroGradientEnd = DeepIndigo800,
)

val LocalKidGuardStatusColors = staticCompositionLocalOf { LightStatusColors }

private val LightColorScheme = lightColorScheme(
    primary = DeepIndigo800,
    onPrimary = Color.White,
    primaryContainer = DeepIndigo100,
    onPrimaryContainer = DeepIndigo900,
    secondary = ElectricBlue600,
    onSecondary = Color.White,
    secondaryContainer = ElectricBlue100,
    onSecondaryContainer = ElectricBlue900,
    tertiary = DeepIndigo600,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = Color(0xFFF9FAFD),
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = LightSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = StatusRestrictedLight,
    onError = Color.White,
    errorContainer = StatusRestrictedContainerLight,
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColorScheme = darkColorScheme(
    primary = DeepIndigo400,
    onPrimary = DeepIndigo950,
    primaryContainer = DeepIndigo800,
    onPrimaryContainer = DeepIndigo100,
    secondary = ElectricBlue400,
    onSecondary = ElectricBlue900,
    secondaryContainer = ElectricBlue900,
    onSecondaryContainer = ElectricBlue100,
    tertiary = ElectricBlue500,
    onTertiary = Color.White,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFF060A13),
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = StatusRestrictedDark,
    onError = Color(0xFF450A0A),
    errorContainer = StatusRestrictedContainerDark,
    onErrorContainer = StatusRestrictedContainerLight,
)

val KidGuardShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

enum class ThemePreference { SYSTEM, LIGHT, DARK }

object KidGuardThemeExtras {
    val statusColors: KidGuardStatusColors
        @Composable get() = LocalKidGuardStatusColors.current
}

@Composable
fun KidGuardProTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors

    CompositionLocalProvider(LocalKidGuardStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = KidGuardShapes,
            content = content
        )
    }
}
