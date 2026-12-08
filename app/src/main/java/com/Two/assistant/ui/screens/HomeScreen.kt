package com.Two.assistant.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.Two.assistant.agent.TwoAccessibilityService
import com.Two.assistant.data.KeyVault
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.persona.PersonaAvatar
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.StatusChip
import com.Two.assistant.ui.components.StatusLight
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.VoiceSessionManager
import com.Two.assistant.voice.VoiceState
import com.Two.assistant.wake.WakeService
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun HomeScreen(
    onNavigateToVoice: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToForge: (String) -> Unit,
    onNavigateToDoctor: () -> Unit,
    onNavigateToCallAssistant: () -> Unit = {},
    onNavigateToAutoReply: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val voiceState by VoiceSessionManager.state.collectAsState()
    val liveRms by VoiceSessionManager.liveRms.collectAsState()
    val enginesInUse by VoiceSessionManager.enginesInUse.collectAsState()

    val savedPersonaId by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONA_ID,
        NovaPreferences.DEFAULT_PERSONA_ID
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONA_ID)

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

    val handsFreeEnabled by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_WAKE_WORD_ENABLED,
        false
    ).collectAsState(initial = false)

    val orbStyle = remember(savedOrbName) {
        OrbStyle.entries.firstOrNull { it.name.equals(savedOrbName, ignoreCase = true) } ?: OrbStyle.SOLARIS
    }

    val wakeMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                NovaPreferences.set(context, NovaPreferences.KEY_WAKE_WORD_ENABLED, true)
            }
            try {
                context.startForegroundService(Intent(context, WakeService::class.java))
            } catch (_: Exception) {}
        }
    }

    fun toggleHandsFree() {
        if (!handsFreeEnabled) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                wakeMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                return
            }
            scope.launch {
                NovaPreferences.set(context, NovaPreferences.KEY_WAKE_WORD_ENABLED, true)
            }
            try {
                context.startForegroundService(Intent(context, WakeService::class.java))
            } catch (_: Exception) {}
        } else {
            scope.launch {
                NovaPreferences.set(context, NovaPreferences.KEY_WAKE_WORD_ENABLED, false)
            }
            try {
                context.stopService(Intent(context, WakeService::class.java))
            } catch (_: Exception) {}
        }
    }

    val hasGroq = KeyVault.has(KeyVault.SLOT_GROQ)
    val hasGemini = KeyVault.has(KeyVault.SLOT_GEMINI)
    val chatStatusLabel = when {
        hasGroq -> "Chat: Groq Ready"
        hasGemini -> "Chat: Gemini Ready"
        else -> "Chat: Add API Key"
    }
    val chatStatusLight = if (hasGroq || hasGemini) StatusLight.GREEN else StatusLight.RED
    val wiringLight = if (hasGroq || hasGemini) StatusLight.GREEN else StatusLight.AMBER
    val wiringLabel = if (hasGroq || hasGemini) "Keys Ready" else "Setup Keys"
    val voiceStatusLight = when (voiceState) {
        VoiceState.ERROR -> StatusLight.RED
        VoiceState.CONNECTING, VoiceState.THINKING -> StatusLight.AMBER
        else -> if (hasGemini || hasGroq) StatusLight.GREEN else StatusLight.AMBER
    }
    val a11yActive = TwoAccessibilityService.isConnected()

    val greeting = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Night owl hours"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 90.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header: Persona Avatar & Settings Icon
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonaAvatar(personaId = savedPersonaId, size = 42.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "$assistantName AI",
                        fontFamily = InstrumentSerif,
                        fontSize = 24.sp,
                        color = colors.textPrimary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(
                        label = wiringLabel,
                        light = wiringLight,
                        onClick = onNavigateToDoctor
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = onNavigateToSettings,
                        modifier = Modifier.size(48.dp).testTag("settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = colors.textPrimary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Greeting & Subtitle
            Text(
                text = greeting,
                fontFamily = InstrumentSerif,
                fontSize = 36.sp,
                color = colors.textPrimary
            )
            Text(
                text = "Tap me to talk",
                fontStyle = FontStyle.Italic,
                fontSize = 15.sp,
                color = colors.textSecondary
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Center Hero Living Orb (55% width)
            TwoOrb(
                state = voiceState,
                style = orbStyle,
                amplitude = liveRms,
                size = 230.dp,
                onClick = onNavigateToVoice,
                modifier = Modifier.testTag("home_living_orb")
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Floating action pills: Talk (marigold) and Type (glass)
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(horizontal = 20.dp)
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

            Spacer(modifier = Modifier.height(24.dp))

            val callAssistantEnabled by NovaPreferences.getFlow(
                context,
                NovaPreferences.KEY_CALL_ASSISTANT_ENABLED,
                false
            ).collectAsState(initial = false)

            val autoReplyEnabled by NovaPreferences.getFlow(
                context,
                NovaPreferences.KEY_AUTOREPLY_ENABLED,
                false
            ).collectAsState(initial = false)

            // Status Chips Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusChip(
                    label = if (autoReplyEnabled) "Auto-Reply: ON" else "Auto-Reply: Setup",
                    light = if (autoReplyEnabled) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onNavigateToAutoReply
                )
                StatusChip(
                    label = if (callAssistantEnabled) "Call Assistant: ON" else "Call Assistant: Setup",
                    light = if (callAssistantEnabled) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onNavigateToCallAssistant
                )
                StatusChip(chatStatusLabel, chatStatusLight, onClick = onNavigateToDoctor)
                StatusChip(enginesInUse, voiceStatusLight, onClick = onNavigateToDoctor)
                StatusChip(
                    label = if (handsFreeEnabled) "Hey $assistantName: ON" else "Hey $assistantName: OFF",
                    light = if (handsFreeEnabled) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = { toggleHandsFree() }
                )
                StatusChip(
                    label = if (a11yActive) "Phone Control: Active" else "Phone Control: Tap to Enable",
                    light = if (a11yActive) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onNavigateToSettings
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // "Try saying" Glass Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                Text(
                    text = "TRY SAYING",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = colors.accent
                )
                Spacer(modifier = Modifier.height(10.dp))

                val quickPrompts = listOf(
                    "Instagram pe jo message aaya hai usko reply kar do" to { onNavigateToAutoReply() },
                    "Ek luxury cafe ki website banao" to { onNavigateToForge("luxury cafe") },
                    "YouTube kholo" to { onNavigateToChat() },
                    "Rahul ko WhatsApp message bhejo" to { onNavigateToChat() },
                    "Is photo ko sketch bana do" to { onNavigateToChat() },
                    "Aaj ka mausam aur taaza khabrein" to { onNavigateToChat() }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    for ((label, action) in quickPrompts) {
                        NovaGlassCard(
                            modifier = Modifier
                                .width(220.dp)
                                .clickable { action() }
                        ) {
                            Text(
                                text = "“$label”",
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

