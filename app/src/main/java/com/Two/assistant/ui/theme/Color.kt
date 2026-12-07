package com.Two.assistant.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class NovaColors(
    val background: Color,
    val backgroundGradientTop: Color,
    val surface: Color,
    val surfaceGlass: Color,
    val surfaceBorder: Color,
    val surfaceRaised: Color,
    val accent: Color,
    val accentSecondary: Color,
    val accentGlow: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val userBubble: Color,
    val assistantBubble: Color,
    val depthShadow: Color,
    val rimLight: Color,
    val lagoon: Color,
    val lotus: Color,
    val stageAccents: List<Color>
)

val DarkNovaColors = NovaColors(
    background = Color(0xFF06050E),
    backgroundGradientTop = Color(0xFF15113A),
    surface = Color(0xFF17143A),
    surfaceGlass = Color(0xCC17143A),
    surfaceBorder = Color(0x33EEE9FF),
    surfaceRaised = Color(0xFF221E4D),
    accent = Color(0xFFFFB547), // Warm Marigold
    accentSecondary = Color(0xFFFF8A3D),
    accentGlow = Color(0x4DFFB547),
    onAccent = Color(0xFF15112E),
    textPrimary = Color(0xFFEEE9FF),
    textSecondary = Color(0xFFA7A0CC),
    textTertiary = Color(0xFF8F8CB8),
    success = Color(0xFF7CF0B0),
    warning = Color(0xFFFFC85A),
    error = Color(0xFFFF7A85),
    userBubble = Color(0xFF2B235E),
    assistantBubble = Color(0xFF17143A),
    depthShadow = Color(0x99000000),
    rimLight = Color(0x26FFFFFF),
    lagoon = Color(0xFF3FE0D0),
    lotus = Color(0xFFFF6FAE),
    stageAccents = listOf(
        Color(0xFF3FE0D0), // 1. Reading idea (teal)
        Color(0xFF7C8CFF), // 2. Structure (blue-indigo)
        Color(0xFFFF6FAE), // 3. Styling (lotus pink)
        Color(0xFFFF8A3D), // 4. Imagery (warm orange)
        Color(0xFFFFC85A), // 5. Motion (gold yellow)
        Color(0xFF7CF0B0)  // 6. Finish (mint green)
    )
)

val LightNovaColors = NovaColors(
    background = Color(0xFFF3F0FB),
    backgroundGradientTop = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceGlass = Color(0xF0FFFFFF),
    surfaceBorder = Color(0x2215112E),
    surfaceRaised = Color(0xFFEAE5F7),
    accent = Color(0xFFB86A00),
    accentSecondary = Color(0xFF9E5200),
    accentGlow = Color(0x33B86A00),
    onAccent = Color(0xFFFFFFFF),
    textPrimary = Color(0xFF15112E),
    textSecondary = Color(0xFF4C4569),
    textTertiary = Color(0xFF766E99),
    success = Color(0xFF1B874C),
    warning = Color(0xFF946200),
    error = Color(0xFFBA1A1A),
    userBubble = Color(0xFFE2DCF7),
    assistantBubble = Color(0xFFFFFFFF),
    depthShadow = Color(0x1A000000),
    rimLight = Color(0x40FFFFFF),
    lagoon = Color(0xFF009688),
    lotus = Color(0xFFD81B60),
    stageAccents = listOf(
        Color(0xFF009688),
        Color(0xFF5C6BC0),
        Color(0xFFD81B60),
        Color(0xFFE65100),
        Color(0xFFF57F17),
        Color(0xFF2E7D32)
    )
)
