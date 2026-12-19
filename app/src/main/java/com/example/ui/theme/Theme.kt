package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val AppDarkColorScheme = darkColorScheme(
    primary = BrandMagenta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1226),
    onPrimaryContainer = Color(0xFFFFB2C8),
    secondary = AiCyan,
    onSecondary = Color(0xFF001F29),
    secondaryContainer = Color(0xFF0B2A3C),
    onSecondaryContainer = Color(0xFF9EEAFF),
    tertiary = BrandOrange,
    onTertiary = Color(0xFF280D00),
    tertiaryContainer = Color(0xFF3B1B0B),
    onTertiaryContainer = Color(0xFFFFCCB3),
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceMuted,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceVariant,
    surfaceContainerHigh = DarkSurfaceElevated,
    surfaceContainerHighest = Color(0xFF262F47),
    outline = DarkOutline,
    outlineVariant = DarkOutlineSubtle,
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorContainerDark,
    onErrorContainer = Color(0xFFFFB4B4)
)

private val AppLightColorScheme = lightColorScheme(
    primary = BrandMagenta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCE7),
    onPrimaryContainer = Color(0xFF4A0721),
    secondary = Color(0xFF0096C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6F3FF),
    onSecondaryContainer = Color(0xFF002C3D),
    tertiary = BrandOrange,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE5D5),
    onTertiaryContainer = Color(0xFF4A1800),
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceMuted,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurfaceElevated,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = Color(0xFFE5E9F2),
    surfaceContainerHighest = Color(0xFFDCE2EE),
    outline = LightOutline,
    outlineVariant = LightOutlineSubtle,
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = StatusErrorContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

data class ExtendedColors(
    val isDark: Boolean,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val aiAccent: Color,
    val aiSecondary: Color,
    val surfaceElevated: Color
)

val LocalExtendedColors = staticCompositionLocalOf {
    ExtendedColors(
        isDark = true,
        success = StatusSuccess,
        successContainer = StatusSuccessContainerDark,
        warning = StatusWarning,
        warningContainer = StatusWarningContainerDark,
        aiAccent = AiCyan,
        aiSecondary = AiIndigo,
        surfaceElevated = DarkSurfaceElevated
    )
}

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object AppTheme {
    val extended: ExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalExtendedColors.current
}

@Composable
fun AllInOneDownloadTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AppDarkColorScheme else AppLightColorScheme
    val extendedColors = if (darkTheme) {
        ExtendedColors(
            isDark = true,
            success = StatusSuccess,
            successContainer = StatusSuccessContainerDark,
            warning = StatusWarning,
            warningContainer = StatusWarningContainerDark,
            aiAccent = AiCyan,
            aiSecondary = AiIndigo,
            surfaceElevated = DarkSurfaceElevated
        )
    } else {
        ExtendedColors(
            isDark = false,
            success = Color(0xFF059669),
            successContainer = StatusSuccessContainerLight,
            warning = Color(0xFFD97706),
            warningContainer = StatusWarningContainerLight,
            aiAccent = Color(0xFF0096C7),
            aiSecondary = AiIndigo,
            surfaceElevated = LightSurface
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
