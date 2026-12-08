package com.Two.assistant.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.Two.assistant.BuildStamp
import com.Two.assistant.agent.TwoAccessibilityService
import com.Two.assistant.agent.TwoNotificationListenerService
import com.Two.assistant.context.LiveContext
import com.Two.assistant.data.KeyVault
import com.Two.assistant.data.LanguagePreference
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.persona.PersonaAssets
import com.Two.assistant.persona.PersonaAvatar
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaSectionHeader
import com.Two.assistant.ui.components.NovaSettingsDivider
import com.Two.assistant.ui.components.NovaSettingsRow
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.vision.FaceProfileStore
import com.Two.assistant.voice.Personality
import com.Two.assistant.voice.VoiceSessionManager
import com.Two.assistant.wake.WakeService
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToAiEngine: () -> Unit,
    onNavigateToPersonas: () -> Unit,
    onNavigateToOrbStyle: () -> Unit,
    onNavigateToMemory: () -> Unit,
    onNavigateToFaceRecognition: () -> Unit,
    onNavigateToCallAssistant: () -> Unit = {},
    onNavigateToAutoReply: () -> Unit = {},
    onNavigateToPermissions: () -> Unit,
    onNavigateToDoctor: () -> Unit,
    onNavigateToSketch: () -> Unit,
    onNavigateToAbout: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val faceProfiles by FaceProfileStore.profilesFlow.collectAsState()

    val savedPersonaId by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONA_ID,
        NovaPreferences.DEFAULT_PERSONA_ID
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONA_ID)

    val savedPersonalityName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONALITY,
        NovaPreferences.DEFAULT_PERSONALITY
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONALITY)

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

    val userName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_USER_NAME,
        ""
    ).collectAsState(initial = "")

    val themeMode by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_THEME_MODE,
        NovaPreferences.DEFAULT_THEME
    ).collectAsState(initial = NovaPreferences.DEFAULT_THEME)

    val reducedMotion by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_REDUCED_MOTION,
        false
    ).collectAsState(initial = false)

    val liveInternetEnabled by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_LIVE_INTERNET_ENABLED,
        true
    ).collectAsState(initial = true)

    val handsFreeWake by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_WAKE_WORD_ENABLED,
        false
    ).collectAsState(initial = false)

    val voiceBrainMode by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_VOICE_BRAIN_MODE,
        "AUTO"
    ).collectAsState(initial = "AUTO")

    val sttEngine by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_STT_ENGINE,
        "AUTO"
    ).collectAsState(initial = "AUTO")

    val voiceName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_VOICE_NAME,
        NovaPreferences.DEFAULT_VOICE
    ).collectAsState(initial = NovaPreferences.DEFAULT_VOICE)

    val languageName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_LANGUAGE,
        NovaPreferences.DEFAULT_LANGUAGE
    ).collectAsState(initial = NovaPreferences.DEFAULT_LANGUAGE)

    val loudMode by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_LOUD_MODE,
        false
    ).collectAsState(initial = false)

    val memoryEnabled by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_MEMORY_ENABLED,
        true
    ).collectAsState(initial = true)

    val incognitoMode by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_INCOGNITO,
        false
    ).collectAsState(initial = false)

    val fastConfirmMode by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_FAST_CONFIRM_MODE,
        false
    ).collectAsState(initial = false)

    var flavorPlayMode by remember { mutableStateOf(!BuildStamp.isDirect) }
    var editingAssistantName by remember { mutableStateOf(false) }
    var editingUserName by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }

    val wakeMicPermissionLauncher = rememberLauncherForActivityResult(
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

    val persona = PersonaAssets.getPersona(savedPersonaId)
    val personality = Personality.fromString(savedPersonalityName)
    val orbStyle = OrbStyle.entries.firstOrNull { it.name.equals(savedOrbName, ignoreCase = true) } ?: OrbStyle.SOLARIS
    val languagePref = LanguagePreference.fromString(languageName)

    val hasGroq = KeyVault.has(KeyVault.SLOT_GROQ)
    val hasGemini = KeyVault.has(KeyVault.SLOT_GEMINI)
    val a11yActive = TwoAccessibilityService.isConnected()
    val notifActive = TwoNotificationListenerService.isConnected
    val netSummary = remember(liveInternetEnabled) { LiveContext.getInternetStatusSummary(context) }

    val voiceBrainSubtitle = when (voiceBrainMode) {
        "LIVE_ONLY" -> "Gemini Live WebSocket only"
        "PIPELINE_ONLY" -> "REST STT -> LLM -> TTS Pipeline only"
        else -> "Auto (Gemini Live with Pipeline failover)"
    }

    val sttSubtitle = when (sttEngine) {
        "GEMINI" -> "Gemini Multimodal STT"
        "GROQ_WHISPER" -> "Groq Whisper Large v3"
        else -> "Auto (Gemini -> Groq Whisper)"
    }

    val themeSubtitle = when (themeMode) {
        "LIGHT" -> "Light Daylight Theme"
        "SYSTEM" -> "Follow System Theme"
        else -> "Dark Night Sky Theme"
    }

    val voiceChoices = listOf("Aoede", "Kore", "Puck", "Charon", "Fenrir")

    if (editingAssistantName) {
        AlertDialog(
            onDismissRequest = { editingAssistantName = false },
            title = { Text("Assistant Name", color = colors.textPrimary) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    label = { Text("Name (e.g. Two, Riya)") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = nameDraft.trim().ifBlank { NovaPreferences.DEFAULT_ASSISTANT_NAME }
                    editingAssistantName = false
                    scope.launch {
                        NovaPreferences.set(context, NovaPreferences.KEY_ASSISTANT_NAME, clean)
                        VoiceSessionManager.refreshInstructions()
                    }
                }) { Text("Save", color = colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingAssistantName = false }) { Text("Cancel", color = colors.textTertiary) }
            },
            containerColor = colors.surfaceRaised
        )
    }

    if (editingUserName) {
        AlertDialog(
            onDismissRequest = { editingUserName = false },
            title = { Text("Your Name / Nickname", color = colors.textPrimary) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    label = { Text("What should $assistantName call you?") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = nameDraft.trim()
                    editingUserName = false
                    scope.launch {
                        NovaPreferences.set(context, NovaPreferences.KEY_USER_NAME, clean)
                        VoiceSessionManager.refreshInstructions()
                    }
                }) { Text("Save", color = colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingUserName = false }) { Text("Cancel", color = colors.textTertiary) }
            },
            containerColor = colors.surfaceRaised
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Settings", onBack = onBack)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Profile & Persona Hero Card
                NovaGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToPersonas() }
                        .testTag("persona_profile_card"),
                    contentPadding = 16.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PersonaAvatar(personaId = savedPersonaId, size = 56.dp)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (personality == Personality.GF_MODE) "Riya • GF Mode" else "$assistantName AI Assistant",
                                fontFamily = InstrumentSerif,
                                fontSize = 22.sp,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "${persona.name} • ${personality.displayName}",
                                fontSize = 13.sp,
                                color = colors.accent
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Change", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // 1. Persona, Identity & Appearance
                NovaSectionHeader(title = "Persona, Identity & Appearance")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NovaSettingsRow(
                            title = "Persona & Tone",
                            subtitle = "${persona.name} (${personality.displayName})",
                            leadingIcon = Icons.Default.Face,
                            onClick = onNavigateToPersonas
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Assistant Name",
                            subtitle = "Active name: $assistantName",
                            leadingIcon = Icons.Default.Badge,
                            onClick = {
                                nameDraft = assistantName
                                editingAssistantName = true
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Your Name / Nickname",
                            subtitle = if (userName.isBlank()) "Not set (tap to personalize)" else "Calls you: $userName",
                            leadingIcon = Icons.Default.Person,
                            onClick = {
                                nameDraft = userName
                                editingUserName = true
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "3D Living Orb Style",
                            subtitle = "Active: ${orbStyle.displayName}",
                            leadingIcon = Icons.Default.Brush,
                            onClick = onNavigateToOrbStyle
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "App Theme",
                            subtitle = themeSubtitle,
                            leadingIcon = Icons.Default.DarkMode,
                            onClick = {
                                val next = when (themeMode) {
                                    "DARK" -> "LIGHT"
                                    "LIGHT" -> "SYSTEM"
                                    else -> "DARK"
                                }
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_THEME_MODE, next)
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Reduced Motion",
                            subtitle = if (reducedMotion) "Subtle transitions active" else "Full 3D motion & effects",
                            leadingIcon = Icons.Default.Animation,
                            checked = reducedMotion,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_REDUCED_MOTION, enabled)
                                }
                            }
                        )
                    }
                }

                // 2. AI Engine & Live Internet
                NovaSectionHeader(title = "AI Engine & Live Internet")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NovaSettingsRow(
                            title = "AI Keys & Models",
                            subtitle = when {
                                hasGroq && hasGemini -> "Groq + Gemini connected"
                                hasGemini -> "Gemini connected (Groq optional)"
                                hasGroq -> "Groq connected (Gemini needed for Live)"
                                else -> "Setup required"
                            },
                            leadingIcon = Icons.Default.SmartToy,
                            onClick = onNavigateToAiEngine
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Always-Updated Live Internet",
                            subtitle = if (liveInternetEnabled) {
                                "Active ($netSummary) — real-time news, web search & grounding"
                            } else {
                                "Paused — offline reasoning only unless asked"
                            },
                            leadingIcon = Icons.Default.Public,
                            checked = liveInternetEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_LIVE_INTERNET_ENABLED, enabled)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Connection Doctor",
                            subtitle = "Live model probes & failover diagnostics",
                            leadingIcon = Icons.Default.BugReport,
                            onClick = onNavigateToDoctor
                        )
                    }
                }

                // 3. Voice & Audio
                NovaSectionHeader(title = "Voice & Audio")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NovaSettingsRow(
                            title = "One Voice (Hands-Free Wake)",
                            subtitle = "Say 'Hey $assistantName' to wake without touching",
                            leadingIcon = Icons.Default.Mic,
                            checked = handsFreeWake,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    val hasMic = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (!hasMic) {
                                        wakeMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        scope.launch {
                                            NovaPreferences.set(context, NovaPreferences.KEY_WAKE_WORD_ENABLED, true)
                                        }
                                        try {
                                            context.startForegroundService(Intent(context, WakeService::class.java))
                                        } catch (_: Exception) {}
                                    }
                                } else {
                                    scope.launch {
                                        NovaPreferences.set(context, NovaPreferences.KEY_WAKE_WORD_ENABLED, false)
                                    }
                                    try {
                                        context.stopService(Intent(context, WakeService::class.java))
                                    } catch (_: Exception) {}
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Voice Engine Mode",
                            subtitle = voiceBrainSubtitle,
                            leadingIcon = Icons.Default.Tune,
                            onClick = {
                                val nextMode = when (voiceBrainMode) {
                                    "AUTO" -> "LIVE_ONLY"
                                    "LIVE_ONLY" -> "PIPELINE_ONLY"
                                    else -> "AUTO"
                                }
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_VOICE_BRAIN_MODE, nextMode)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Speech Recognition (STT)",
                            subtitle = sttSubtitle,
                            leadingIcon = Icons.Default.GraphicEq,
                            onClick = {
                                val nextStt = when (sttEngine) {
                                    "AUTO" -> "GEMINI"
                                    "GEMINI" -> "GROQ_WHISPER"
                                    else -> "AUTO"
                                }
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_STT_ENGINE, nextStt)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Assistant Voice Timbre",
                            subtitle = "Active voice: $voiceName (tap to switch)",
                            leadingIcon = Icons.Default.RecordVoiceOver,
                            onClick = {
                                val currIdx = voiceChoices.indexOfFirst { it.equals(voiceName, ignoreCase = true) }
                                val nextVoice = voiceChoices[(currIdx + 1) % voiceChoices.size]
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_VOICE_NAME, nextVoice)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Speech & Reply Language",
                            subtitle = languagePref.displayName,
                            leadingIcon = Icons.Default.Language,
                            onClick = {
                                val entries = LanguagePreference.entries
                                val nextIdx = (entries.indexOf(languagePref) + 1) % entries.size
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_LANGUAGE, entries[nextIdx].name)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Loud Speaker Boost",
                            subtitle = if (loudMode) "Extra gain active on speakerphone" else "Standard voice volume",
                            leadingIcon = Icons.Default.VolumeUp,
                            checked = loudMode,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_LOUD_MODE, enabled)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                    }
                }

                // 4. Memory & Privacy
                NovaSectionHeader(title = "Memory & Privacy")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NovaSettingsRow(
                            title = "Encrypted Local Memory",
                            subtitle = "Manage saved facts, people & history",
                            leadingIcon = Icons.Default.Psychology,
                            onClick = onNavigateToMemory
                        )
                        NovaSettingsDivider()
                        val ownerFace = faceProfiles.firstOrNull { it.isOwner }
                        NovaSettingsRow(
                            title = "Face Recognition & Vision",
                            subtitle = when {
                                faceProfiles.isEmpty() -> "Tap to register your face locally (100% on-device)"
                                ownerFace != null -> "${faceProfiles.size} face(s) saved • Owner: ${ownerFace.name}"
                                else -> "${faceProfiles.size} face profile(s) saved locally"
                            },
                            leadingIcon = Icons.Default.Face,
                            trailingBadge = if (faceProfiles.isNotEmpty()) "${faceProfiles.size}" else null,
                            onClick = onNavigateToFaceRecognition
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Remember Conversations",
                            subtitle = if (memoryEnabled) "Saves helpful facts across chats" else "Memory saving paused",
                            leadingIcon = Icons.Default.Psychology,
                            checked = memoryEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_MEMORY_ENABLED, enabled)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Incognito Mode",
                            subtitle = if (incognitoMode) "No messages or facts are stored" else "Normal history & memory logging",
                            leadingIcon = Icons.Default.VisibilityOff,
                            checked = incognitoMode,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_INCOGNITO, enabled)
                                    VoiceSessionManager.refreshInstructions()
                                }
                            }
                        )
                    }
                }

                // 5. Phone Control, Tools & Permissions
                NovaSectionHeader(title = "Phone Control, Tools & Permissions")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NovaSettingsRow(
                            title = "Social Auto-Reply Engine",
                            subtitle = "Instagram, Facebook & WhatsApp AI auto-reply & rules",
                            leadingIcon = Icons.Default.NotificationsActive,
                            trailingBadge = "NEW",
                            onClick = onNavigateToAutoReply
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Call Assistant & Screening",
                            subtitle = "Spam screening, forwarding wizard, call history & rules",
                            leadingIcon = Icons.Default.Call,
                            onClick = onNavigateToCallAssistant
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Accessibility Screen Control",
                            subtitle = if (a11yActive) "Active — can read, click, type & scroll" else "Disabled — tap to enable in system settings",
                            leadingIcon = Icons.Default.Accessibility,
                            trailingBadge = if (a11yActive) "ON" else "OFF",
                            onClick = {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                } catch (_: Exception) {}
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Notification Access",
                            subtitle = if (notifActive) "Connected — can read phone notifications" else "Disabled — tap to grant notification access",
                            leadingIcon = Icons.Default.NotificationsActive,
                            trailingBadge = if (notifActive) "ON" else "OFF",
                            onClick = {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                } catch (_: Exception) {}
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "System Permissions",
                            subtitle = "Microphone, contacts, phone, SMS & notifications",
                            leadingIcon = Icons.Default.Security,
                            onClick = onNavigateToPermissions
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Fast Confirmation Mode",
                            subtitle = if (fastConfirmMode) "Quick execution for low-friction tasks" else "Standard safety confirmation",
                            leadingIcon = Icons.Default.Bolt,
                            checked = fastConfirmMode,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    NovaPreferences.set(context, NovaPreferences.KEY_FAST_CONFIRM_MODE, enabled)
                                }
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Play Store Compliance Mode",
                            subtitle = if (flavorPlayMode) "Safe stubs only (Play Store rules)" else "Direct sideload mode with full automation",
                            leadingIcon = Icons.Default.PhoneAndroid,
                            checked = flavorPlayMode,
                            onCheckedChange = {
                                flavorPlayMode = it
                                BuildStamp.setFlavor(if (it) "play" else "direct")
                                VoiceSessionManager.refreshInstructions()
                            }
                        )
                        NovaSettingsDivider()
                        NovaSettingsRow(
                            title = "Photo to Artistic Sketch",
                            subtitle = "On-device pencil, fine-line, and ink sketch tool",
                            leadingIcon = Icons.Default.Brush,
                            onClick = onNavigateToSketch
                        )
                    }
                }

                // 6. Application
                NovaSectionHeader(title = "Application")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NovaSettingsRow(
                            title = "About Two AI",
                            subtitle = "Architecture, open source licenses & privacy",
                            leadingIcon = Icons.Default.Info,
                            onClick = onNavigateToAbout
                        )
                    }
                }

                // Build Stamp Footer
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = BuildStamp.summary,
                        fontSize = 11.sp,
                        color = colors.textTertiary
                    )
                }
            }
        }
    }
}
