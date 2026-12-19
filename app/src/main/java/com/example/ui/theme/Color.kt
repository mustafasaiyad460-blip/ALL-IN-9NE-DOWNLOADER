package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Brand Accent Tokens (Instagram-inspired magenta/orange + AI electric cyan)
val BrandMagenta = Color(0xFFE1306C)
val BrandCoral = Color(0xFFF56040)
val BrandOrange = Color(0xFFF77737)
val BrandAmber = Color(0xFFFCAF45)
val AiCyan = Color(0xFF00D4FF)
val AiIndigo = Color(0xFF4361EE)
val AiTeal = Color(0xFF00B4D8)

// Dark Studio Obsidian Palette (Default)
val DarkBackground = Color(0xFF090C14)
val DarkSurface = Color(0xFF101522)
val DarkSurfaceVariant = Color(0xFF171D2E)
val DarkSurfaceElevated = Color(0xFF1E2538)
val DarkOutline = Color(0xFF28324B)
val DarkOutlineSubtle = Color(0xFF1D2437)
val DarkOnBackground = Color(0xFFF3F6FC)
val DarkOnSurface = Color(0xFFE8ECF5)
val DarkOnSurfaceMuted = Color(0xFF94A0B8)

// Crisp Light Slate Palette
val LightBackground = Color(0xFFF6F7FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFECEFF6)
val LightSurfaceElevated = Color(0xFFF3F5FA)
val LightOutline = Color(0xFFD5DCE9)
val LightOutlineSubtle = Color(0xFFE6EAF2)
val LightOnBackground = Color(0xFF111521)
val LightOnSurface = Color(0xFF161B29)
val LightOnSurfaceMuted = Color(0xFF5D677E)

// Semantic Status Colors
val StatusSuccess = Color(0xFF10B981)
val StatusSuccessContainerDark = Color(0xFF0C2E24)
val StatusSuccessContainerLight = Color(0xFFDFF7EE)
val StatusWarning = Color(0xFFF59E0B)
val StatusWarningContainerDark = Color(0xFF33260B)
val StatusWarningContainerLight = Color(0xFFFEF3C7)
val StatusError = Color(0xFFEF4444)
val StatusErrorContainerDark = Color(0xFF3B151A)
val StatusErrorContainerLight = Color(0xFFFEE2E2)

// Reusable Brand Brushes
val ReelGradientBrush = Brush.linearGradient(
    colors = listOf(BrandMagenta, BrandCoral, BrandAmber)
)

val ReelHorizontalBrush = Brush.horizontalGradient(
    colors = listOf(BrandMagenta, BrandOrange, BrandAmber)
)

val AiGradientBrush = Brush.linearGradient(
    colors = listOf(AiCyan, AiIndigo)
)

val HeroGlowBrushDark = Brush.linearGradient(
    colors = listOf(
        BrandMagenta.copy(alpha = 0.22f),
        BrandOrange.copy(alpha = 0.14f),
        AiCyan.copy(alpha = 0.12f)
    )
)

val HeroGlowBrushLight = Brush.linearGradient(
    colors = listOf(
        BrandMagenta.copy(alpha = 0.11f),
        BrandOrange.copy(alpha = 0.08f),
        AiCyan.copy(alpha = 0.09f)
    )
)
