package com.Two.assistant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.data.KeyVault
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.StatusChip
import com.Two.assistant.ui.components.StatusLight
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.VoiceSessionManager

@Suppress("UNUSED_PARAMETER")
@Composable
fun HomeScreen(
    onNavigateToVoice: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToForge: (String) -> Unit = {},
    onNavigateToDoctor: () -> Unit,
    onNavigateToCallAssistant: () -> Unit = {},
    onNavigateToAutoReply: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current

    val voiceState by VoiceSessionManager.state.collectAsState()
    val liveRms by VoiceSessionManager.liveRms.collectAsState()

    val savedOrbName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ORB_STYLE,
        NovaPreferences.DEFAULT_ORB_STYLE
    ).collectAsState(initial = NovaPreferences.DEFAULT_ORB_STYLE)

    val assistantName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ASSISTANT_NAME,
        NovaPreferences.DEFAULT_ASSISTANT_NAME
    ).collectAsState(initial = NovaPreferences.DEFAULT_ASSISTANT_NAME)

    val orbStyle = remember(savedOrbName) {
        OrbStyle.entries.firstOrNull { it.name.equals(savedOrbName, ignoreCase = true) } ?: OrbStyle.SOLARIS
    }

    val hasGroq = KeyVault.has(KeyVault.SLOT_GROQ)
    val hasGemini = KeyVault.has(KeyVault.SLOT_GEMINI)
    val wiringLight = if (hasGroq || hasGemini) StatusLight.GREEN else StatusLight.AMBER
    val wiringLabel = if (hasGroq || hasGemini) "Keys Ready" else "Setup Keys"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar: Setup Keys (left), Two AI (centered), Settings (right)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    StatusChip(
                        label = wiringLabel,
                        light = wiringLight,
                        onClick = onNavigateToDoctor
                    )
                }

                Text(
                    text = "$assistantName AI",
                    fontFamily = InstrumentSerif,
                    fontSize = 26.sp,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("home_title_two_ai")
                )

                IconButton(
                    onClick = onNavigateToSettings,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(48.dp)
                        .testTag("settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = colors.textPrimary
                    )
                }
            }

            // Original TwoOrb centered cleanly in the screen (20% larger showcase)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val orbSize = minOf(318.dp, maxWidth * 0.92f, maxHeight * 0.92f)
                TwoOrb(
                    state = voiceState,
                    style = orbStyle,
                    amplitude = liveRms,
                    size = orbSize,
                    onClick = onNavigateToVoice,
                    modifier = Modifier.testTag("home_living_orb")
                )
            }

            // Action pills cleanly above bottom navigation
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 14.dp)
            ) {
                NovaButton(
                    text = "Talk to $assistantName",
                    leadingIcon = Icons.Default.Mic,
                    onClick = onNavigateToVoice,
                    type = NovaButtonType.PRIMARY,
                    testTag = "talk_pill_button"
                )
                NovaButton(
                    text = "Type a message",
                    onClick = onNavigateToChat,
                    type = NovaButtonType.SECONDARY,
                    testTag = "type_pill_button"
                )
            }
        }
    }
}
