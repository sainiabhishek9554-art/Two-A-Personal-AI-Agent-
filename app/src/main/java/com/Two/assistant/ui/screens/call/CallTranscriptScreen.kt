package com.Two.assistant.ui.screens.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.Two.assistant.call.CallAssistantConfig
import com.Two.assistant.call.CallMemoryRepository
import com.Two.assistant.call.CallSpeaker
import com.Two.assistant.call.CallUrgency
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaSectionHeader
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlinx.coroutines.launch

@SuppressLint("MissingPermission")
@Composable
fun CallTranscriptScreen(
    sessionId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    val repo = remember { CallMemoryRepository.getInstance(context) }

    val session by repo.sessionFlow(sessionId).collectAsState(initial = null)
    val turns by repo.turnsFlow(sessionId).collectAsState(initial = emptyList())
    val notes by repo.notesFlow(sessionId).collectAsState(initial = emptyList())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Call Transcript", onBack = onBack)

            val activeSession = session
            if (activeSession == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Call session not found.", color = colors.textSecondary)
                }
            } else {
                val callerLabel = activeSession.contactName?.takeIf { it.isNotBlank() } ?: activeSession.number

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = callerLabel,
                                fontFamily = InstrumentSerif,
                                fontSize = 24.sp,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "${activeSession.number} • ${activeSession.direction} • ${activeSession.handledBy} • ${activeSession.urgency}",
                                color = if (activeSession.urgency == CallUrgency.URGENT) colors.error else colors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = CallMemoryRepository.formatTime(activeSession.startedAt),
                                color = colors.textTertiary,
                                fontSize = 11.sp
                            )
                            if (activeSession.summary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = activeSession.summary,
                                    color = colors.textPrimary,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp
                                )
                            }
                            if (!activeSession.spamReason.isNullOrBlank()) {
                                Text(
                                    text = "Screening Note (score ${activeSession.spamScore}): ${activeSession.spamReason}",
                                    color = colors.warning,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    // Action Buttons: Call back, Mark read, Block
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NovaButton(
                            text = "Call back",
                            leadingIcon = Icons.Default.Call,
                            onClick = {
                                val uri = Uri.fromParts("tel", activeSession.number, null)
                                val hasCall = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CALL_PHONE
                                ) == PackageManager.PERMISSION_GRANTED
                                val placed = if (hasCall) {
                                    val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                                    runCatching { tm?.placeCall(uri, Bundle()); tm != null }.getOrDefault(false)
                                } else false
                                if (!placed) {
                                    context.startActivity(Intent(Intent.ACTION_DIAL, uri).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    })
                                }
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "transcript_call_back_button"
                        )
                        if (notes.any { !it.isRead }) {
                            NovaButton(
                                text = "Mark read",
                                leadingIcon = Icons.Default.MarkEmailRead,
                                type = NovaButtonType.SECONDARY,
                                onClick = {
                                    scope.launch { repo.markMessagesRead(activeSession.id) }
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "transcript_mark_read_button"
                            )
                        }
                        NovaButton(
                            text = "Block",
                            leadingIcon = Icons.Default.Block,
                            type = NovaButtonType.SECONDARY,
                            onClick = {
                                scope.launch {
                                    CallAssistantConfig.markBridgeSpamFast(context, activeSession.number, true)
                                    CallAssistantConfig.addBlockListNumber(context, activeSession.number)
                                }
                            },
                            testTag = "transcript_block_button"
                        )
                    }

                    if (notes.isNotEmpty()) {
                        NovaSectionHeader("Saved Notes & Tasks")
                        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                notes.forEach { n ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.surfaceRaised)
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${n.type} ${if (n.isRead) "(Read)" else "(Unread)"}", color = colors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Text(n.text, color = colors.textPrimary, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    NovaSectionHeader("Conversation Transcript")
                    if (turns.isEmpty()) {
                        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                            Text(
                                text = "No live voice turns recorded for this call.",
                                color = colors.textSecondary,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            turns.forEach { turn ->
                                val isTwo = turn.speaker == CallSpeaker.TWO
                                val isSystem = turn.speaker == CallSpeaker.SYSTEM
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = when {
                                        isSystem -> Arrangement.Center
                                        isTwo -> Arrangement.End
                                        else -> Arrangement.Start
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 300.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(
                                                when {
                                                    isTwo -> colors.accent.copy(alpha = 0.2f)
                                                    isSystem -> colors.surfaceGlass
                                                    else -> colors.surfaceRaised
                                                }
                                            )
                                            .border(1.dp, colors.rimLight, RoundedCornerShape(16.dp))
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Column {
                                            Text(
                                                text = "${turn.speaker} • ${turn.mood}",
                                                color = colors.accent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = turn.text,
                                                color = colors.textPrimary,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
