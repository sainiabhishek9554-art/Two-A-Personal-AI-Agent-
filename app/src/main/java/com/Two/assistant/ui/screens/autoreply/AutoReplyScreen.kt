package com.Two.assistant.ui.screens.autoreply

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.Two.assistant.autoreply.AutoReplyDirection
import com.Two.assistant.autoreply.AutoReplyStatus
import com.Two.assistant.autoreply.AutoReplyTone
import com.Two.assistant.autoreply.SocialPlatform
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlin.math.roundToInt

@Composable
fun AutoReplyScreen(
    onBack: () -> Unit,
    vm: AutoReplyViewModel = viewModel()
) {
    val colors = LocalNovaColors.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val masterEnabled by vm.masterEnabled.collectAsState()
    val notifConnected by vm.notifAccessConnected.collectAsState()
    val defaultInstruction by vm.defaultInstruction.collectAsState()
    val defaultTone by vm.defaultTone.collectAsState()
    val rules by vm.rules.collectAsState()
    val messages by vm.messages.collectAsState()
    val simPreview by vm.simulatorPreview.collectAsState()
    val simLoading by vm.simulatorLoading.collectAsState()
    val feedback by vm.actionFeedback.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddRuleDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!feedback.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { vm.clearFeedback() },
            title = { Text("Auto-Reply Engine", color = colors.textPrimary) },
            text = { Text(feedback.orEmpty(), color = colors.textSecondary) },
            confirmButton = {
                TextButton(onClick = { vm.clearFeedback() }) {
                    Text("OK", color = colors.accent)
                }
            },
            containerColor = colors.surfaceRaised
        )
    }

    if (showAddRuleDialog) {
        AddAutoReplyRuleDialog(
            initialInstruction = defaultInstruction,
            onDismiss = { showAddRuleDialog = false },
            onSave = { platform, contact, instruction, tone, allowGroups, maxTurns ->
                vm.saveRule(platform, contact, instruction, tone, allowGroups, maxTurns)
                showAddRuleDialog = false
            }
        )
    }

    val sentCount = remember(messages) {
        messages.count { it.direction == AutoReplyDirection.OUTGOING_AI && it.status == AutoReplyStatus.SENT }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Social Auto-Reply", onBack = onBack)

            // Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    0 to "Overview",
                    1 to "Rules (${rules.size})",
                    2 to "Activity (${messages.size})"
                )
                tabs.forEach { (idx, title) ->
                    val selected = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) colors.accent else colors.surfaceGlass)
                            .clickable { selectedTab = idx }
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .testTag("auto_reply_tab_$idx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) colors.onAccent else colors.textPrimary
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
            ) {
                when (selectedTab) {
                    0 -> AutoReplyOverviewTab(
                        masterEnabled = masterEnabled,
                        notifConnected = notifConnected,
                        defaultInstruction = defaultInstruction,
                        defaultTone = defaultTone,
                        rulesCount = rules.size,
                        sentCount = sentCount,
                        simulatorPreview = simPreview,
                        simulatorLoading = simLoading,
                        onToggleMaster = vm::setMasterEnabled,
                        onSaveDefaultInstruction = vm::saveDefaultInstruction,
                        onRunSimulation = vm::runPreviewSimulation
                    )
                    1 -> AutoReplyRulesTab(
                        rules = rules,
                        onAddRuleClick = { showAddRuleDialog = true },
                        onToggleRule = vm::toggleRule,
                        onDeleteRule = vm::deleteRule
                    )
                    else -> AutoReplyActivityTab(
                        messages = messages,
                        onQuickReply = { platform, sender ->
                            vm.quickReplyToThread(platform, sender)
                        },
                        onClearHistory = vm::clearHistory
                    )
                }
            }
        }
    }
}

@Composable
private fun AddAutoReplyRuleDialog(
    initialInstruction: String,
    onDismiss: () -> Unit,
    onSave: (
        platform: SocialPlatform,
        contactFilter: String,
        instruction: String,
        tone: AutoReplyTone,
        allowGroups: Boolean,
        maxTurns: Int
    ) -> Unit
) {
    val colors = LocalNovaColors.current
    var platform by remember { mutableStateOf(SocialPlatform.INSTAGRAM) }
    var contactFilter by remember { mutableStateOf("*") }
    var instruction by remember { mutableStateOf(initialInstruction) }
    var tone by remember { mutableStateOf(AutoReplyTone.NATURAL_HINGLISH) }
    var allowGroups by remember { mutableStateOf(false) }
    var maxTurns by remember { mutableIntStateOf(10) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Auto-Reply Rule", color = colors.textPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Platform", fontSize = 12.sp, color = colors.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        SocialPlatform.INSTAGRAM,
                        SocialPlatform.FACEBOOK,
                        SocialPlatform.WHATSAPP,
                        SocialPlatform.ALL
                    ).forEach { p ->
                        FilterChip(
                            selected = platform == p,
                            onClick = { platform = p },
                            label = { Text(p.displayName, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = contactFilter,
                    onValueChange = { contactFilter = it },
                    label = { Text("Contact / Handle ('*' for everyone)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Custom Instruction (Kaise baat karni hai)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Tone", fontSize = 12.sp, color = colors.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutoReplyTone.entries.forEach { t ->
                        FilterChip(
                            selected = tone == t,
                            onClick = { tone = t },
                            label = { Text(t.displayName, fontSize = 11.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Allow Group Chats", fontSize = 13.sp, color = colors.textPrimary)
                    Switch(checked = allowGroups, onCheckedChange = { allowGroups = it })
                }

                Column {
                    Text("Max AI replies per chat: $maxTurns", fontSize = 12.sp, color = colors.textSecondary)
                    Slider(
                        value = maxTurns.toFloat(),
                        onValueChange = { maxTurns = it.roundToInt().coerceIn(2, 30) },
                        valueRange = 2f..30f
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(platform, contactFilter, instruction, tone, allowGroups, maxTurns)
            }) {
                Text("Save Rule", color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textTertiary)
            }
        },
        containerColor = colors.surfaceRaised
    )
}
