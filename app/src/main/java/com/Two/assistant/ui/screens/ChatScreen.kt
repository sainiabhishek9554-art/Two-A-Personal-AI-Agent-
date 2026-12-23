package com.Two.assistant.ui.screens

import android.speech.tts.TextToSpeech
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.context.LiveContext
import com.Two.assistant.data.LanguagePreference
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.engine.ChatMessage
import com.Two.assistant.engine.ChatRepository
import com.Two.assistant.forge.ForgeIntent
import com.Two.assistant.memory.EmotionalMemoryEngine
import com.Two.assistant.memory.MemoryManager
import com.Two.assistant.memory.MessageEntity
import com.Two.assistant.memory.TwoDatabase
import com.Two.assistant.persona.PersonaAssets
import com.Two.assistant.persona.RiyaExpressionAvatar
import com.Two.assistant.sentiment.EmpathyPacingEngine
import com.Two.assistant.sentiment.SentimentStateManager
import com.Two.assistant.sentiment.StyleAdaptationEngine
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.OptionChips
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.LanguageDetector
import com.Two.assistant.voice.Personality
import com.Two.assistant.voice.PersonalityPromptBuilder
import com.Two.assistant.voice.VoiceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onNavigateToVoice: () -> Unit,
    onNavigateToForge: (String) -> Unit,
    onAttach: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val listState = rememberLazyListState()

    val savedPersonalityName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONALITY,
        NovaPreferences.DEFAULT_PERSONALITY
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONALITY)

    val savedLanguageName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_LANGUAGE,
        NovaPreferences.DEFAULT_LANGUAGE
    ).collectAsState(initial = NovaPreferences.DEFAULT_LANGUAGE)

    val assistantName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ASSISTANT_NAME,
        NovaPreferences.DEFAULT_ASSISTANT_NAME
    ).collectAsState(initial = NovaPreferences.DEFAULT_ASSISTANT_NAME)

    val savedOrbName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ORB_STYLE,
        NovaPreferences.DEFAULT_ORB_STYLE
    ).collectAsState(initial = NovaPreferences.DEFAULT_ORB_STYLE)

    val savedPersonaId by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONA_ID,
        NovaPreferences.DEFAULT_PERSONA_ID
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONA_ID)

    val memoryEnabled by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_MEMORY_ENABLED,
        true
    ).collectAsState(initial = true)

    val incognito by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_INCOGNITO,
        false
    ).collectAsState(initial = false)

    val userName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_USER_NAME,
        ""
    ).collectAsState(initial = "")

    val liveInternetEnabled by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_LIVE_INTERNET_ENABLED,
        true
    ).collectAsState(initial = true)

    val emotionalMemoryEnabled by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_EMOTIONAL_MEMORY_ENABLED,
        true
    ).collectAsState(initial = true)

    val baseSpeechSpeed by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_SPEECH_SPEED,
        1.0f
    ).collectAsState(initial = 1.0f)

    val orbStyle = remember(savedOrbName) {
        OrbStyle.entries.firstOrNull { it.name.equals(savedOrbName, ignoreCase = true) } ?: OrbStyle.SOLARIS
    }
    val personality = remember(savedPersonalityName) { Personality.fromString(savedPersonalityName) }
    val languagePref = remember(savedLanguageName) { LanguagePreference.fromString(savedLanguageName) }
    val personaName = remember(savedPersonaId) { PersonaAssets.getPersona(savedPersonaId).name }

    var inputText by remember { mutableStateOf("") }
    var isTyping by remember { mutableStateOf(false) }
    var showSentimentDetails by remember { mutableStateOf(false) }
    val sentiment by SentimentStateManager.snapshot.collectAsState()
    val empathyDirective by SentimentStateManager.empathyDirective.collectAsState()
    val styleProfile by SentimentStateManager.styleProfile.collectAsState()
    val isRiyaActive = personality == Personality.GF_MODE || savedPersonaId == "two_gf_riya"

    val initialGreeting = remember(personality, assistantName, userName) {
        val nameTag = if (userName.isNotBlank()) " $userName" else ""
        when (personality) {
            Personality.GF_MODE -> "Hii jaan$nameTag, kahan the itni der se? Main tumhara hi wait kar rahi thi... bolo kaise ho aaj?"
            Personality.COMPANION -> "Hey$nameTag, main yahin hoon tumhare liye. Dil se batao aaj kaisa feel kar rahe ho?"
            Personality.FUNNY -> "Lo aa gaye boss$nameTag! Bolo aaj kya toofani karna hai?"
            Personality.NAUTANKI -> "Arey wah$nameTag! Mere screen ke hero aa gaye — hukm kijiye, aaj kya dhamaka karein?"
            Personality.PROFESSIONAL -> "Ready$nameTag. How can I assist you today?"
            Personality.DEVELOPER -> "Systems online$nameTag. What are we building or debugging today?"
            else -> "Hey$nameTag, main $assistantName hoon. Kaise help karun aapki aaj?"
        }
    }

    val messages = remember {
        mutableStateListOf(
            ChatMessage(
                role = "assistant",
                content = initialGreeting
            )
        )
    }

    var loadedSavedHistory by remember { mutableStateOf(false) }

    LaunchedEffect(initialGreeting) {
        if (!loadedSavedHistory && messages.size == 1 && messages[0].role == "assistant") {
            messages[0] = messages[0].copy(content = initialGreeting)
        }
    }

    // Load persisted chat history once on launch
    LaunchedEffect(Unit) {
        try {
            val savedHistory = withContext(Dispatchers.IO) {
                TwoDatabase.getInstance(context).memoryDao().getMessagesForSession("chat_main")
            }
            if (savedHistory.isNotEmpty()) {
                loadedSavedHistory = true
                messages.clear()
                messages.addAll(savedHistory.takeLast(40).map { entity ->
                    ChatMessage(
                        id = entity.id,
                        role = entity.role,
                        content = entity.text,
                        timestamp = entity.timestamp
                    )
                })
            }
        } catch (_: Exception) {}
    }

    LaunchedEffect(messages.size, loadedSavedHistory, isTyping) {
        SentimentStateManager.updateFromMessages(messages.toList())
        if (messages.isNotEmpty()) {
            try {
                listState.animateScrollToItem(messages.size - 1)
            } catch (_: Exception) {}
        }
    }

    // TTS engine initialized safely
    var tts: TextToSpeech? by remember { mutableStateOf(null) }
    DisposableEffect(Unit) {
        lateinit var ttsInstance: TextToSpeech
        ttsInstance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                try {
                    ttsInstance.language = if (languagePref == LanguagePreference.ENGLISH) {
                        Locale.US
                    } else {
                        Locale("hi", "IN")
                    }
                } catch (_: Exception) {}
            }
        }
        tts = ttsInstance
        onDispose {
            ttsInstance.stop()
            ttsInstance.shutdown()
        }
    }

    fun speakText(text: String) {
        val engine = tts ?: return
        try {
            val detected = LanguageDetector.detect(text)
            engine.language = if (detected == LanguageDetector.DetectedLanguage.ENGLISH) {
                Locale.US
            } else {
                Locale("hi", "IN")
            }
            val directive = SentimentStateManager.empathyDirective.value
            engine.setSpeechRate(EmpathyPacingEngine.computeEffectiveSpeechRate(baseSpeechSpeed, directive))
            engine.setPitch(EmpathyPacingEngine.computeEffectivePitch(directive))
        } catch (_: Exception) {}
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "two_tts")
    }

    fun persistTurn(role: String, text: String) {
        if (!memoryEnabled || incognito || text.isBlank() || MemoryManager.containsProhibitedData(text)) return
        scope.launch(Dispatchers.IO) {
            try {
                TwoDatabase.getInstance(context).memoryDao().insertMessage(
                    MessageEntity(sessionId = "chat_main", role = role, text = text, channel = "chat")
                )
            } catch (_: Exception) {}
        }
    }

    fun sendUserMessage(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return

        // 1. Check ForgeIntent first
        val forgeCheck = ForgeIntent.extract(clean)
        if (forgeCheck.isForgeIntent && forgeCheck.extractedPrompt != null && forgeCheck.rejectionReason == null) {
            messages.add(ChatMessage(role = "user", content = clean))
            messages.add(ChatMessage(
                role = "assistant",
                content = "Launching Website Forge for '${forgeCheck.extractedPrompt}'..."
            ))
            persistTurn("user", clean)
            inputText = ""
            onNavigateToForge(forgeCheck.extractedPrompt)
            return
        }

        messages.add(ChatMessage(role = "user", content = clean))
        SentimentStateManager.updateFromMessages(messages.toList())
        persistTurn("user", clean)
        inputText = ""
        isTyping = true

        val assistantMsgId = java.util.UUID.randomUUID().toString()
        val pendingMsg = ChatMessage(id = assistantMsgId, role = "assistant", content = "...", isStreaming = true)
        messages.add(pendingMsg)

        scope.launch {
            val liveCtx = LiveContext.buildContextBlock(
                context = context,
                personaName = personaName,
                userName = userName,
                liveInternetEnabled = liveInternetEnabled
            )
            val memories = if (memoryEnabled && !incognito) {
                try {
                    MemoryManager.getFormattedMemorySnippets(context)
                } catch (_: Exception) {
                    ""
                }
            } else ""

            val emotionalMemory = if (memoryEnabled && emotionalMemoryEnabled && !incognito) {
                try {
                    EmotionalMemoryEngine.buildPromptBlock(context)
                } catch (_: Exception) {
                    ""
                }
            } else ""

            val updatedStyle = if (!incognito) {
                try {
                    StyleAdaptationEngine.observeUserMessage(context, clean).also {
                        SentimentStateManager.updateStyleProfile(it)
                    }
                } catch (_: Exception) {
                    styleProfile
                }
            } else {
                styleProfile
            }
            val stylePrompt = StyleAdaptationEngine.buildPromptDirective(updatedStyle)
            val empathyPrompt = EmpathyPacingEngine.buildDirective(
                snapshot = SentimentStateManager.snapshot.value,
                latestUserText = clean,
                styleProfile = updatedStyle
            ).promptGuidance

            val sysPrompt = PersonalityPromptBuilder.build(
                personality = personality,
                languagePreference = languagePref,
                detectedLanguage = LanguageDetector.detect(clean),
                assistantName = assistantName,
                liveContext = liveCtx,
                memorySnippets = memories,
                userName = userName,
                liveInternetEnabled = liveInternetEnabled,
                empathyDirective = empathyPrompt,
                styleDirective = stylePrompt,
                emotionalMemory = emotionalMemory
            )

            ChatRepository.sendChat(
                systemPrompt = sysPrompt,
                history = messages.filter { it.id != assistantMsgId },
                userMessage = clean
            ) { partial, isFinished, options, taskId ->
                val idx = messages.indexOfFirst { it.id == assistantMsgId }
                if (idx != -1) {
                    messages[idx] = messages[idx].copy(
                        content = partial,
                        isStreaming = !isFinished,
                        options = options,
                        taskId = taskId
                    )
                }
                if (isFinished) {
                    isTyping = false
                    SentimentStateManager.updateFromMessages(messages.toList())
                    if (!partial.startsWith("Error:")) {
                        persistTurn("assistant", partial)
                        if (memoryEnabled && emotionalMemoryEnabled && !incognito) {
                            scope.launch(Dispatchers.IO) {
                                try {
                                    EmotionalMemoryEngine.observeTurn(
                                        context = context,
                                        userText = clean,
                                        channel = "chat",
                                        assistantReply = partial
                                    )
                                } catch (_: Exception) {}
                            }
                        }
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header with Riya's expression avatar / Orb & Sentiment Mood Badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("chat_back_button")) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
                }
                Spacer(modifier = Modifier.width(6.dp))
                if (isRiyaActive) {
                    RiyaExpressionAvatar(
                        tone = sentiment.tone,
                        intensity = sentiment.intensity,
                        isTyping = isTyping,
                        size = 44.dp,
                        modifier = Modifier.clickable { showSentimentDetails = !showSentimentDetails }
                    )
                } else {
                    TwoOrb(
                        state = if (isTyping) VoiceState.THINKING else VoiceState.IDLE,
                        style = orbStyle,
                        size = 38.dp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isRiyaActive) "Riya • GF Mode" else "$assistantName AI",
                        fontFamily = InstrumentSerif,
                        fontSize = 20.sp,
                        color = colors.textPrimary
                    )
                    Text(
                        text = if (isTyping) {
                            if (isRiyaActive) "Riya is typing..." else "Thinking & acting..."
                        } else if (isRiyaActive) {
                            sentiment.tone.expressionLabel
                        } else {
                            "${personality.displayName} • $personaName"
                        },
                        fontSize = 11.sp,
                        color = colors.accent
                    )
                }

                // Interactive Emotional Tone Badge
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceGlass)
                        .border(1.dp, colors.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable { showSentimentDetails = !showSentimentDetails }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("chat_sentiment_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                    )
                    Text(
                        text = sentiment.tone.displayName,
                        color = colors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Expandable Sentiment Insight Card
            AnimatedVisibility(visible = showSentimentDetails) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceGlass)
                        .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("chat_sentiment_panel"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${sentiment.tone.badgeLabel} • ${(sentiment.confidence * 100).roundToInt()}% match",
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isRiyaActive) {
                            "Riya's Expression: ${sentiment.tone.expressionLabel} — ${sentiment.summaryHint}"
                        } else {
                            "Dynamic Tone: ${sentiment.summaryHint}"
                        },
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "Empathy: ${empathyDirective.responseGoal.replace('_', ' ')} — ${empathyDirective.subtextNote}",
                        color = colors.textSecondary,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Voice Pacing: ${(empathyDirective.speechRateMultiplier * 100).toInt()}% • ${empathyDirective.voiceDeliveryNote}",
                        color = colors.textTertiary,
                        fontSize = 11.sp
                    )
                    if (styleProfile.sampleCount >= 2) {
                        Text(
                            text = "Style Learned (${styleProfile.sampleCount}): ${styleProfile.languageBlendLabel} • ${styleProfile.lengthPreference}",
                            color = colors.accent.copy(alpha = 0.85f),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            val latestAssistantId = messages.lastOrNull { it.role != "user" }?.id

            // Message List
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!isUser && isRiyaActive && msg.id == latestAssistantId) {
                                RiyaExpressionAvatar(
                                    tone = sentiment.tone,
                                    intensity = sentiment.intensity,
                                    isTyping = msg.isStreaming,
                                    size = 28.dp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(
                                        topStart = 18.dp,
                                        topEnd = 18.dp,
                                        bottomStart = if (isUser) 18.dp else 4.dp,
                                        bottomEnd = if (isUser) 4.dp else 18.dp
                                    ))
                                    .background(if (isUser) colors.userBubble else colors.assistantBubble)
                                    .border(1.dp, colors.rimLight, RoundedCornerShape(18.dp))
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    text = msg.content,
                                    color = colors.textPrimary,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp
                                )
                            }
                        }

                        // Assistant bubble action toolbar
                        if (!isUser && msg.content.isNotBlank() && !msg.isStreaming) {
                            Row(
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Copy",
                                    fontSize = 11.sp,
                                    color = colors.textTertiary,
                                    modifier = Modifier.clickable {
                                        clipboardManager.setText(AnnotatedString(msg.content))
                                    }
                                )
                                Text(
                                    text = "Speak",
                                    fontSize = 11.sp,
                                    color = colors.accent,
                                    modifier = Modifier.clickable {
                                        speakText(msg.content)
                                    }
                                )
                            }
                        }

                        // Inline option chips for needs_choice
                        if (msg.options.isNotEmpty()) {
                            OptionChips(options = msg.options) { selectedChoice ->
                                sendUserMessage(selectedChoice)
                            }
                        }
                    }
                }
            }

            // "Try saying" quick prompts shown cleanly above input bar when chat opens
            AnimatedVisibility(visible = inputText.isEmpty() && !isTyping) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp)
                ) {
                    Text(
                        text = "TRY SAYING",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        color = colors.accent,
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val quickPrompts = remember {
                        listOf(
                            "Instagram pe jo message aaya hai usko reply kar do",
                            "Sanu ko call karke poocho aaj shaam aa raha hai?",
                            "Ek luxury cafe ki website banao",
                            "Rahul ko WhatsApp message bhejo",
                            "Is photo ko sketch bana do",
                            "Aaj ka mausam aur taaza khabrein"
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .testTag("chat_try_saying_row"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        quickPrompts.forEach { prompt ->
                            NovaGlassCard(
                                contentPadding = 12.dp,
                                modifier = Modifier
                                    .width(210.dp)
                                    .clickable { sendUserMessage(prompt) }
                            ) {
                                Text(
                                    text = "“$prompt”",
                                    color = colors.textPrimary,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }

            // Input Bar Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(colors.surfaceGlass)
                    .border(1.dp, colors.rimLight, RoundedCornerShape(28.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onAttach, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = colors.accent)
                }

                BasicTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .testTag("chat_input_field"),
                    decorationBox = { innerTextField ->
                        if (inputText.isEmpty()) {
                            Text("Type in Hindi, English, Hinglish...", color = colors.textTertiary, fontSize = 14.sp)
                        }
                        innerTextField()
                    }
                )

                if (inputText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .clickable { sendUserMessage(inputText) }
                            .testTag("chat_send_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "Send", tint = colors.onAccent, modifier = Modifier.size(18.dp))
                    }
                } else {
                    IconButton(onClick = onNavigateToVoice, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice", tint = colors.accent)
                    }
                }
            }
        }
    }
}
