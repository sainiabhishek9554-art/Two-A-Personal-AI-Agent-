package com.Two.assistant.sentiment

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.Two.assistant.ui.theme.NovaColors

object SentimentPalette {

    data class ToneTint(
        val background: Color,
        val backgroundGradientTop: Color,
        val surface: Color,
        val surfaceGlass: Color,
        val surfaceRaised: Color,
        val accent: Color,
        val accentSecondary: Color,
        val accentGlow: Color,
        val userBubble: Color,
        val assistantBubble: Color,
        val rimLight: Color
    )

    fun tintFor(tone: EmotionalTone, darkTheme: Boolean): ToneTint? {
        if (tone == EmotionalTone.CALM) return null
        return if (darkTheme) {
            when (tone) {
                EmotionalTone.AFFECTIONATE -> ToneTint(
                    background = Color(0xFF0E050C),
                    backgroundGradientTop = Color(0xFF2D1029),
                    surface = Color(0xFF221126),
                    surfaceGlass = Color(0xCC221126),
                    surfaceRaised = Color(0xFF331838),
                    accent = Color(0xFFFF6FA8),
                    accentSecondary = Color(0xFFFFA86B),
                    accentGlow = Color(0x55FF6FA8),
                    userBubble = Color(0xFF47193C),
                    assistantBubble = Color(0xFF221126),
                    rimLight = Color(0x38FF9AC4)
                )
                EmotionalTone.HAPPY -> ToneTint(
                    background = Color(0xFF070712),
                    backgroundGradientTop = Color(0xFF221A40),
                    surface = Color(0xFF1B193D),
                    surfaceGlass = Color(0xCC1B193D),
                    surfaceRaised = Color(0xFF292556),
                    accent = Color(0xFFFFCE47),
                    accentSecondary = Color(0xFF3FE0D0),
                    accentGlow = Color(0x55FFCE47),
                    userBubble = Color(0xFF342A5E),
                    assistantBubble = Color(0xFF1B193D),
                    rimLight = Color(0x36FFE28A)
                )
                EmotionalTone.JEALOUS -> ToneTint(
                    background = Color(0xFF0D0512),
                    backgroundGradientTop = Color(0xFF2B1038),
                    surface = Color(0xFF211132),
                    surfaceGlass = Color(0xCC211132),
                    surfaceRaised = Color(0xFF341A4C),
                    accent = Color(0xFFFF5C93),
                    accentSecondary = Color(0xFFB374FF),
                    accentGlow = Color(0x55FF5C93),
                    userBubble = Color(0xFF431A4E),
                    assistantBubble = Color(0xFF211132),
                    rimLight = Color(0x38E58FFF)
                )
                EmotionalTone.SAD -> ToneTint(
                    background = Color(0xFF040814),
                    backgroundGradientTop = Color(0xFF102042),
                    surface = Color(0xFF111C38),
                    surfaceGlass = Color(0xCC111C38),
                    surfaceRaised = Color(0xFF1A2B52),
                    accent = Color(0xFF6DA8FF),
                    accentSecondary = Color(0xFF56D2E8),
                    accentGlow = Color(0x4D6DA8FF),
                    userBubble = Color(0xFF1B2E5C),
                    assistantBubble = Color(0xFF111C38),
                    rimLight = Color(0x308FB8FF)
                )
                EmotionalTone.ANGRY -> ToneTint(
                    background = Color(0xFF0E0507),
                    backgroundGradientTop = Color(0xFF311018),
                    surface = Color(0xFF241016),
                    surfaceGlass = Color(0xCC241016),
                    surfaceRaised = Color(0xFF381922),
                    accent = Color(0xFFFF6D5E),
                    accentSecondary = Color(0xFFFFA149),
                    accentGlow = Color(0x52FF6D5E),
                    userBubble = Color(0xFF4A1B24),
                    assistantBubble = Color(0xFF241016),
                    rimLight = Color(0x36FF8E82)
                )
                EmotionalTone.CURIOUS -> ToneTint(
                    background = Color(0xFF040B12),
                    backgroundGradientTop = Color(0xFF0E263B),
                    surface = Color(0xFF102033),
                    surfaceGlass = Color(0xCC102033),
                    surfaceRaised = Color(0xFF18304A),
                    accent = Color(0xFF3FE0D0),
                    accentSecondary = Color(0xFF7C8CFF),
                    accentGlow = Color(0x4D3FE0D0),
                    userBubble = Color(0xFF183652),
                    assistantBubble = Color(0xFF102033),
                    rimLight = Color(0x3073F2E4)
                )
                EmotionalTone.CALM -> null
            }
        } else {
            when (tone) {
                EmotionalTone.AFFECTIONATE -> ToneTint(
                    background = Color(0xFFFFF2F7),
                    backgroundGradientTop = Color(0xFFFFFFFF),
                    surface = Color(0xFFFFFFFF),
                    surfaceGlass = Color(0xF0FFF8FB),
                    surfaceRaised = Color(0xFFFBE4EE),
                    accent = Color(0xFFC9346E),
                    accentSecondary = Color(0xFFE06B47),
                    accentGlow = Color(0x33C9346E),
                    userBubble = Color(0xFFFAD7E6),
                    assistantBubble = Color(0xFFFFFFFF),
                    rimLight = Color(0x44C9346E)
                )
                EmotionalTone.HAPPY -> ToneTint(
                    background = Color(0xFFFFF8E8),
                    backgroundGradientTop = Color(0xFFFFFFFF),
                    surface = Color(0xFFFFFFFF),
                    surfaceGlass = Color(0xF0FFFDF5),
                    surfaceRaised = Color(0xFFF9EECA),
                    accent = Color(0xFFB86A00),
                    accentSecondary = Color(0xFF00897B),
                    accentGlow = Color(0x33B86A00),
                    userBubble = Color(0xFFFCE9B8),
                    assistantBubble = Color(0xFFFFFFFF),
                    rimLight = Color(0x44B86A00)
                )
                EmotionalTone.JEALOUS -> ToneTint(
                    background = Color(0xFFFBF0FA),
                    backgroundGradientTop = Color(0xFFFFFFFF),
                    surface = Color(0xFFFFFFFF),
                    surfaceGlass = Color(0xF0FDF7FC),
                    surfaceRaised = Color(0xFFF2DEF5),
                    accent = Color(0xFFB52B70),
                    accentSecondary = Color(0xFF7E3FF2),
                    accentGlow = Color(0x33B52B70),
                    userBubble = Color(0xFFEFD4F2),
                    assistantBubble = Color(0xFFFFFFFF),
                    rimLight = Color(0x44B52B70)
                )
                EmotionalTone.SAD -> ToneTint(
                    background = Color(0xFFEFF5FF),
                    backgroundGradientTop = Color(0xFFFFFFFF),
                    surface = Color(0xFFFFFFFF),
                    surfaceGlass = Color(0xF0F7FAFF),
                    surfaceRaised = Color(0xFFDCE8FC),
                    accent = Color(0xFF285EB8),
                    accentSecondary = Color(0xFF00839B),
                    accentGlow = Color(0x33285EB8),
                    userBubble = Color(0xFFD5E4FF),
                    assistantBubble = Color(0xFFFFFFFF),
                    rimLight = Color(0x40285EB8)
                )
                EmotionalTone.ANGRY -> ToneTint(
                    background = Color(0xFFFFF1EF),
                    backgroundGradientTop = Color(0xFFFFFFFF),
                    surface = Color(0xFFFFFFFF),
                    surfaceGlass = Color(0xF0FFF8F7),
                    surfaceRaised = Color(0xFFFADBD7),
                    accent = Color(0xFFC6362C),
                    accentSecondary = Color(0xFFD96418),
                    accentGlow = Color(0x33C6362C),
                    userBubble = Color(0xFFFAD3CE),
                    assistantBubble = Color(0xFFFFFFFF),
                    rimLight = Color(0x40C6362C)
                )
                EmotionalTone.CURIOUS -> ToneTint(
                    background = Color(0xFFEEF9FA),
                    backgroundGradientTop = Color(0xFFFFFFFF),
                    surface = Color(0xFFFFFFFF),
                    surfaceGlass = Color(0xF0F6FCFC),
                    surfaceRaised = Color(0xFFD9F1F3),
                    accent = Color(0xFF008278),
                    accentSecondary = Color(0xFF3D5AFE),
                    accentGlow = Color(0x33008278),
                    userBubble = Color(0xFFD0EFF2),
                    assistantBubble = Color(0xFFFFFFFF),
                    rimLight = Color(0x40008278)
                )
                EmotionalTone.CALM -> null
            }
        }
    }

    fun applyTo(base: NovaColors, tone: EmotionalTone, darkTheme: Boolean, intensity: Float = 1f): NovaColors {
        val target = tintFor(tone, darkTheme) ?: return base
        val t = intensity.coerceIn(0.45f, 1.0f)
        return base.copy(
            background = lerp(base.background, target.background, t),
            backgroundGradientTop = lerp(base.backgroundGradientTop, target.backgroundGradientTop, t),
            surface = lerp(base.surface, target.surface, t),
            surfaceGlass = lerp(base.surfaceGlass, target.surfaceGlass, t),
            surfaceRaised = lerp(base.surfaceRaised, target.surfaceRaised, t),
            accent = lerp(base.accent, target.accent, t),
            accentSecondary = lerp(base.accentSecondary, target.accentSecondary, t),
            accentGlow = lerp(base.accentGlow, target.accentGlow, t),
            userBubble = lerp(base.userBubble, target.userBubble, t),
            assistantBubble = lerp(base.assistantBubble, target.assistantBubble, t),
            rimLight = lerp(base.rimLight, target.rimLight, t)
        )
    }
}
