package com.Two.assistant.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.Two.assistant.sentiment.EmotionalTone
import com.Two.assistant.sentiment.SentimentPalette

val LocalNovaColors = staticCompositionLocalOf { DarkNovaColors }
val LocalNovaReducedMotion = staticCompositionLocalOf { false }

@Composable
fun TwoTheme(
    darkTheme: Boolean = true,
    reducedMotion: Boolean = false,
    emotionalTone: EmotionalTone = EmotionalTone.CALM,
    emotionalIntensity: Float = 0.3f,
    content: @Composable () -> Unit
) {
    val baseColors = if (darkTheme) DarkNovaColors else LightNovaColors
    val targetColors = SentimentPalette.applyTo(
        base = baseColors,
        tone = emotionalTone,
        darkTheme = darkTheme,
        intensity = emotionalIntensity
    )

    val animDuration = if (reducedMotion) 0 else 550
    val animBg by animateColorAsState(targetColors.background, tween(animDuration), label = "theme_bg")
    val animBgTop by animateColorAsState(targetColors.backgroundGradientTop, tween(animDuration), label = "theme_bg_top")
    val animSurface by animateColorAsState(targetColors.surface, tween(animDuration), label = "theme_surface")
    val animSurfaceGlass by animateColorAsState(targetColors.surfaceGlass, tween(animDuration), label = "theme_surface_glass")
    val animSurfaceRaised by animateColorAsState(targetColors.surfaceRaised, tween(animDuration), label = "theme_surface_raised")
    val animAccent by animateColorAsState(targetColors.accent, tween(animDuration), label = "theme_accent")
    val animAccentSec by animateColorAsState(targetColors.accentSecondary, tween(animDuration), label = "theme_accent_sec")
    val animAccentGlow by animateColorAsState(targetColors.accentGlow, tween(animDuration), label = "theme_accent_glow")
    val animUserBubble by animateColorAsState(targetColors.userBubble, tween(animDuration), label = "theme_user_bubble")
    val animAssistantBubble by animateColorAsState(targetColors.assistantBubble, tween(animDuration), label = "theme_assistant_bubble")
    val animRim by animateColorAsState(targetColors.rimLight, tween(animDuration), label = "theme_rim")

    val novaColors = targetColors.copy(
        background = animBg,
        backgroundGradientTop = animBgTop,
        surface = animSurface,
        surfaceGlass = animSurfaceGlass,
        surfaceRaised = animSurfaceRaised,
        accent = animAccent,
        accentSecondary = animAccentSec,
        accentGlow = animAccentGlow,
        userBubble = animUserBubble,
        assistantBubble = animAssistantBubble,
        rimLight = animRim
    )

    val m3Colors = if (darkTheme) {
        darkColorScheme(
            primary = novaColors.accent,
            onPrimary = novaColors.onAccent,
            surface = novaColors.surface,
            onSurface = novaColors.textPrimary,
            background = novaColors.background,
            onBackground = novaColors.textPrimary
        )
    } else {
        lightColorScheme(
            primary = novaColors.accent,
            onPrimary = novaColors.onAccent,
            surface = novaColors.surface,
            onSurface = novaColors.textPrimary,
            background = novaColors.background,
            onBackground = novaColors.textPrimary
        )
    }

    CompositionLocalProvider(
        LocalNovaColors provides novaColors,
        LocalNovaReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = m3Colors,
            typography = TwoTypography,
            content = content
        )
    }
}
