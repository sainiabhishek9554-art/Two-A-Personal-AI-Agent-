package com.Two.assistant.ui.screens.autoreply

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.BuildStamp
import com.Two.assistant.autoreply.AutoReplyDirection
import com.Two.assistant.autoreply.AutoReplyEngine
import com.Two.assistant.autoreply.AutoReplyMessageEntity
import com.Two.assistant.autoreply.AutoReplyRuleEntity
import com.Two.assistant.autoreply.AutoReplyThreadStore
import com.Two.assistant.autoreply.AutoReplyTone
import com.Two.assistant.autoreply.SocialPlatform
import com.Two.assistant.data.KeyVault
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaSectionHeader
import com.Two.assistant.ui.components.StatusChip
import com.Two.assistant.ui.components.StatusLight
import com.Two.assistant.ui.theme.LocalNovaColors

@Composable
fun AutoReplyOverviewTab(
    masterEnabled: Boolean,
    notifConnected: Boolean,
    defaultInstruction: String,
    defaultTone: String,
    rulesCount: Int,
    sentCount: Int,
    simulatorPreview: String?,
    simulatorLoading: Boolean,
    onToggleMaster: (Boolean) -> Unit,
    onSaveDefaultInstruction: (String, AutoReplyTone) -> Unit,
    onRunSimulation: (SocialPlatform, String, String) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val hasAiKey = KeyVault.has(KeyVault.SLOT_GROQ) || KeyVault.has(KeyVault.SLOT_GEMINI)

    var instrDraft by remember(defaultInstruction) { mutableStateOf(defaultInstruction) }
    var selectedTone by remember(defaultTone) { mutableStateOf(AutoReplyTone.fromString(defaultTone)) }
    var simPlatform by remember { mutableStateOf(SocialPlatform.INSTAGRAM) }
    var simSender by remember { mutableStateOf("Aarav") }
    var simMessage by remember { mutableStateOf("Bhai kahan ho aaj milne ka plan hai kya?") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!BuildStamp.isDirect) {
            NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WarningAmber, contentDescription = "Play mode notice", tint = colors.accent)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Play Store Compliance Mode is ON — background notification auto-replies are paused. Switch to Direct mode in Settings to enable live social auto-reply.",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }

        // Master Status & Notification Access
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Reply Engine",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = if (masterEnabled) {
                                "Active across Instagram, Facebook & WhatsApp"
                            } else {
                                "Paused — Two still captures messages for voice reply"
                            },
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                    Switch(
                        checked = masterEnabled,
                        onCheckedChange = onToggleMaster,
                        modifier = Modifier.testTag("auto_reply_master_switch")
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusChip(
                        label = if (notifConnected) "Notification Access: ON" else "Grant Notification Access",
                        light = if (notifConnected) StatusLight.GREEN else StatusLight.RED,
                        onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            } catch (_: Exception) {}
                        }
                    )
                    StatusChip(
                        label = if (hasAiKey) "AI Brain: Ready" else "Add Groq/Gemini Key",
                        light = if (hasAiKey) StatusLight.GREEN else StatusLight.RED,
                        onClick = {}
                    )
                    StatusChip(
                        label = "$rulesCount Rule(s) • $sentCount Sent",
                        light = StatusLight.GREEN,
                        onClick = {}
                    )
                }

                if (!notifConnected) {
                    NovaButton(
                        text = "Enable Notification Access",
                        leadingIcon = Icons.Default.NotificationsActive,
                        onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            } catch (_: Exception) {}
                        },
                        type = NovaButtonType.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "auto_reply_notif_permission_button"
                    )
                }
            }
        }

        // Voice Control Tips
        NovaSectionHeader(title = "Bolkar Kaise Set Karein (Voice Commands)")
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "• “Two, Instagram pe jo message aaya hai usko reply kar do”",
                    fontSize = 13.sp,
                    color = colors.textPrimary
                )
                Text(
                    text = "• “WhatsApp pe Rahul ka message padho aur bol do 10 minute mein call karta hoon”",
                    fontSize = 13.sp,
                    color = colors.textPrimary
                )
                Text(
                    text = "• “Instagram pe aage se koi message aaye toh dost jaise Hinglish mein khud baat kar lena, bolna main gym mein hoon”",
                    fontSize = 13.sp,
                    color = colors.accent
                )
            }
        }

        // Default Custom Instruction
        NovaSectionHeader(title = "Default Talking Style & Instruction")
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = instrDraft,
                    onValueChange = { instrDraft = it },
                    label = { Text("Two ko batayein kaise baat karni hai") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_reply_default_instruction_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AutoReplyTone.entries.forEach { tone ->
                        FilterChip(
                            selected = selectedTone == tone,
                            onClick = { selectedTone = tone },
                            label = { Text(tone.displayName, fontSize = 12.sp) }
                        )
                    }
                }

                NovaButton(
                    text = "Save Default Style",
                    leadingIcon = Icons.Default.CheckCircle,
                    onClick = { onSaveDefaultInstruction(instrDraft, selectedTone) },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "auto_reply_save_default_button"
                )
            }
        }

        // Simulator / Test Preview
        NovaSectionHeader(title = "Test AI Reply Preview")
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        SocialPlatform.INSTAGRAM,
                        SocialPlatform.FACEBOOK,
                        SocialPlatform.WHATSAPP
                    ).forEach { platform ->
                        FilterChip(
                            selected = simPlatform == platform,
                            onClick = { simPlatform = platform },
                            label = { Text(platform.displayName, fontSize = 12.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = simSender,
                    onValueChange = { simSender = it },
                    label = { Text("Sender Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = simMessage,
                    onValueChange = { simMessage = it },
                    label = { Text("Incoming Message") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                NovaButton(
                    text = if (simulatorLoading) "Thinking..." else "Test Two's Reply",
                    leadingIcon = Icons.Default.AutoAwesome,
                    onClick = { if (!simulatorLoading) onRunSimulation(simPlatform, simSender, simMessage) },
                    type = NovaButtonType.PRIMARY,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "auto_reply_simulate_button"
                )

                if (!simulatorPreview.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceRaised)
                            .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = simulatorPreview,
                            fontSize = 13.sp,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AutoReplyRulesTab(
    rules: List<AutoReplyRuleEntity>,
    onAddRuleClick: () -> Unit,
    onToggleRule: (AutoReplyRuleEntity, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit
) {
    val colors = LocalNovaColors.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NovaButton(
            text = "Add Platform / Contact Rule",
            leadingIcon = Icons.Default.Add,
            onClick = onAddRuleClick,
            type = NovaButtonType.PRIMARY,
            modifier = Modifier.fillMaxWidth(),
            testTag = "auto_reply_add_rule_button"
        )

        if (rules.isEmpty()) {
            NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 18.dp) {
                Text(
                    text = "No custom rules added yet. Tap above to add rules for Instagram, Facebook, or WhatsApp — or simply tell Two by voice!",
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            }
        } else {
            rules.forEach { rule ->
                val platform = SocialPlatform.parse(rule.platform)
                val tone = AutoReplyTone.fromString(rule.tone)
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${platform.displayName} • ${if (rule.contactFilter == "*") "Everyone" else rule.contactFilter}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "${tone.displayName} • Max ${rule.maxTurnsPerChat} turns${if (rule.allowGroups) " • Groups ON" else ""}",
                                    fontSize = 11.sp,
                                    color = colors.accent
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { onToggleRule(rule, it) }
                                )
                                IconButton(
                                    onClick = { onDeleteRule(rule.id) },
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete rule",
                                        tint = colors.textTertiary
                                    )
                                }
                            }
                        }
                        if (rule.instruction.isNotBlank()) {
                            Text(
                                text = "Instruction: ${rule.instruction}",
                                fontSize = 12.sp,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AutoReplyActivityTab(
    messages: List<AutoReplyMessageEntity>,
    onQuickReply: (platform: String, sender: String) -> Unit,
    onClearHistory: () -> Unit
) {
    val colors = LocalNovaColors.current
    var filter by remember { mutableStateOf(SocialPlatform.ALL) }

    val filtered = remember(messages, filter) {
        messages.filter { filter == SocialPlatform.ALL || it.platform == filter.id }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                SocialPlatform.ALL,
                SocialPlatform.INSTAGRAM,
                SocialPlatform.FACEBOOK,
                SocialPlatform.WHATSAPP
            ).forEach { p ->
                FilterChip(
                    selected = filter == p,
                    onClick = { filter = p },
                    label = { Text(p.displayName, fontSize = 12.sp) }
                )
            }
            if (messages.isNotEmpty()) {
                Text(
                    text = "Clear",
                    fontSize = 12.sp,
                    color = colors.accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClearHistory() }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 18.dp) {
                Text(
                    text = "No Instagram, Facebook, or WhatsApp messages captured yet. Once Notification Access is enabled, incoming messages and Two's AI replies appear here live.",
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            }
        } else {
            filtered.forEach { msg ->
                val canQuickReply = msg.direction == AutoReplyDirection.INCOMING &&
                    AutoReplyThreadStore.getThread(msg.senderKey)?.canInlineReply == true
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${msg.platform} • ${msg.senderName}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = AutoReplyEngine.formatTime(msg.timestamp),
                                fontSize = 11.sp,
                                color = colors.textTertiary
                            )
                        }

                        Text(
                            text = when (msg.direction) {
                                AutoReplyDirection.INCOMING -> "Incoming: ${msg.text}"
                                AutoReplyDirection.OUTGOING_AI -> "Two Replied (${msg.status}): ${msg.text}"
                                AutoReplyDirection.OUTGOING_MANUAL -> "Sent (${msg.status}): ${msg.text}"
                                else -> msg.text
                            },
                            fontSize = 13.sp,
                            color = if (msg.direction == AutoReplyDirection.OUTGOING_AI) colors.accent else colors.textSecondary
                        )

                        if (canQuickReply) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.accent.copy(alpha = 0.14f))
                                    .clickable { onQuickReply(msg.platform, msg.senderName) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Send,
                                    contentDescription = "Quick AI reply",
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Let Two Reply Now",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
