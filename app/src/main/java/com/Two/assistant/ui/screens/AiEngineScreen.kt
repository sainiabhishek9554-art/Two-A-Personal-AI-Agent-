package com.Two.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.data.KeyTypeDetector
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.ConnectionDoctor
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.VoiceSessionManager
import kotlinx.coroutines.launch

@Composable
fun AiEngineScreen(
    onBack: () -> Unit,
    onNavigateToDoctor: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val doctorReport by ConnectionDoctor.report.collectAsState()

    var groqInput by remember { mutableStateOf(KeyVault.get(KeyVault.SLOT_GROQ) ?: "") }
    var geminiInput by remember { mutableStateOf(KeyVault.get(KeyVault.SLOT_GEMINI) ?: "") }

    var groqFeedback by remember { mutableStateOf("") }
    var geminiFeedback by remember { mutableStateOf("") }

    var showGroqKey by remember { mutableStateOf(false) }
    var showGeminiKey by remember { mutableStateOf(false) }

    var hasGroq by remember { mutableStateOf(KeyVault.has(KeyVault.SLOT_GROQ)) }
    var hasGemini by remember { mutableStateOf(KeyVault.has(KeyVault.SLOT_GEMINI)) }

    val groqRow = doctorReport.rows.firstOrNull { it.id == "groq_models" }
    val geminiTextRow = doctorReport.rows.firstOrNull { it.id == "gemini_text" }
    val geminiLiveRow = doctorReport.rows.firstOrNull { it.id == "gemini_live" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            NovaTopBar(title = "AI Engines & Keys", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    text = "Keys are hardware-encrypted with Android Keystore on your device. They are never sent to third-party logs.",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    lineHeight = 18.sp
                )

                // 1. Groq Card (Chat & Reasoning)
                NovaGlassCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Groq Key (Chat & Brain)",
                                fontFamily = InstrumentSerif,
                                fontSize = 20.sp,
                                color = colors.textPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(if (hasGroq) colors.success else colors.error, CircleShape)
                            )
                        }

                        val groqModelText = groqRow?.modelUsed ?: ModelManager.getSelectedModel(ModelManager.Role.GROQ_CHAT)
                        Text(
                            text = if (hasGroq) "Active: $groqModelText" else "Not connected (starts with gsk_)",
                            fontSize = 12.sp,
                            color = colors.accent
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceRaised)
                                .border(1.dp, colors.rimLight, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            if (groqInput.isEmpty()) {
                                Text(
                                    text = "Paste Groq API key (gsk_...)",
                                    color = colors.textTertiary,
                                    fontSize = 14.sp
                                )
                            }
                            BasicTextField(
                                value = groqInput,
                                onValueChange = { groqInput = it },
                                singleLine = true,
                                visualTransformation = if (showGroqKey) VisualTransformation.None else PasswordVisualTransformation(),
                                textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth().testTag("groq_key_input")
                            )
                        }

                        if (groqFeedback.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(groqFeedback, color = colors.warning, fontSize = 12.sp)
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            NovaButton(
                                text = "Paste",
                                onClick = {
                                    val clip = clipboardManager.getText()?.text?.trim() ?: ""
                                    groqInput = clip
                                    groqFeedback = ""
                                },
                                type = NovaButtonType.SECONDARY,
                                modifier = Modifier.weight(1f)
                            )
                            NovaButton(
                                text = if (showGroqKey) "Hide" else "Show",
                                onClick = { showGroqKey = !showGroqKey },
                                type = NovaButtonType.SECONDARY,
                                modifier = Modifier.weight(1f)
                            )
                            NovaButton(
                                text = "Save",
                                onClick = {
                                    val cleaned = groqInput.trim()
                                    groqInput = cleaned
                                    val validation = KeyTypeDetector.validateForSlot(KeyVault.SLOT_GROQ, cleaned)
                                    when (validation) {
                                        is KeyTypeDetector.ValidationResult.Mismatched -> {
                                            groqFeedback = validation.message
                                        }
                                        is KeyTypeDetector.ValidationResult.Invalid -> {
                                            groqFeedback = validation.message
                                        }
                                        is KeyTypeDetector.ValidationResult.Valid -> {
                                            KeyVault.save(KeyVault.SLOT_GROQ, cleaned)
                                            hasGroq = KeyVault.has(KeyVault.SLOT_GROQ)
                                            ModelManager.clearKeyCaches()
                                            groqFeedback = if (hasGroq) "Saved! Verifying models..." else "Groq key cleared."
                                            scope.launch {
                                                ConnectionDoctor.runDiagnostics(context)
                                                val updated = ConnectionDoctor.report.value.rows.firstOrNull { it.id == "groq_models" }
                                                if (updated != null && hasGroq) {
                                                    groqFeedback = if (updated.errorText != null) {
                                                        "Error: ${updated.errorText}"
                                                    } else {
                                                        updated.detail
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                type = NovaButtonType.PRIMARY,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 2. Gemini Card (Voice & Forge)
                NovaGlassCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Gemini Key (Voice & Forge)",
                                fontFamily = InstrumentSerif,
                                fontSize = 20.sp,
                                color = colors.textPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(if (hasGemini) colors.success else colors.error, CircleShape)
                            )
                        }

                        val activeTextModel = geminiTextRow?.modelUsed ?: ModelManager.getSelectedModel(ModelManager.Role.GEMINI_TEXT)
                        val activeLiveModel = geminiLiveRow?.modelUsed ?: ModelManager.getSelectedModel(ModelManager.Role.GEMINI_LIVE)
                        Text(
                            text = if (hasGemini) {
                                "Text: $activeTextModel | Live: $activeLiveModel"
                            } else {
                                "Not connected (starts with AIza or AQ.)"
                            },
                            fontSize = 12.sp,
                            color = colors.accent
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceRaised)
                                .border(1.dp, colors.rimLight, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            if (geminiInput.isEmpty()) {
                                Text(
                                    text = "Paste Google AI Studio key (AIza...)",
                                    color = colors.textTertiary,
                                    fontSize = 14.sp
                                )
                            }
                            BasicTextField(
                                value = geminiInput,
                                onValueChange = { geminiInput = it },
                                singleLine = true,
                                visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth().testTag("gemini_key_input")
                            )
                        }

                        if (geminiFeedback.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(geminiFeedback, color = colors.warning, fontSize = 12.sp)
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            NovaButton(
                                text = "Paste",
                                onClick = {
                                    val clip = clipboardManager.getText()?.text?.trim() ?: ""
                                    geminiInput = clip
                                    geminiFeedback = ""
                                },
                                type = NovaButtonType.SECONDARY,
                                modifier = Modifier.weight(1f)
                            )
                            NovaButton(
                                text = if (showGeminiKey) "Hide" else "Show",
                                onClick = { showGeminiKey = !showGeminiKey },
                                type = NovaButtonType.SECONDARY,
                                modifier = Modifier.weight(1f)
                            )
                            NovaButton(
                                text = "Save",
                                onClick = {
                                    val cleaned = geminiInput.trim()
                                    geminiInput = cleaned
                                    val validation = KeyTypeDetector.validateForSlot(KeyVault.SLOT_GEMINI, cleaned)
                                    when (validation) {
                                        is KeyTypeDetector.ValidationResult.Mismatched -> {
                                            geminiFeedback = validation.message
                                        }
                                        is KeyTypeDetector.ValidationResult.Invalid -> {
                                            geminiFeedback = validation.message
                                        }
                                        is KeyTypeDetector.ValidationResult.Valid -> {
                                            KeyVault.save(KeyVault.SLOT_GEMINI, cleaned)
                                            hasGemini = KeyVault.has(KeyVault.SLOT_GEMINI)
                                            ModelManager.clearKeyCaches()
                                            VoiceSessionManager.resetLiveFailures()
                                            geminiFeedback = if (hasGemini) "Saved! Probing Gemini & Live WebSocket..." else "Gemini key cleared."
                                            scope.launch {
                                                ConnectionDoctor.runDiagnostics(context)
                                                val rep = ConnectionDoctor.report.value
                                                val liveRow = rep.rows.firstOrNull { it.id == "gemini_live" }
                                                if (liveRow != null && hasGemini) {
                                                    geminiFeedback = if (liveRow.errorText != null) {
                                                        "${liveRow.detail} (${liveRow.errorText})"
                                                    } else {
                                                        liveRow.detail
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                type = NovaButtonType.PRIMARY,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                NovaButton(
                    text = "Open Connection Doctor",
                    onClick = onNavigateToDoctor,
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}
