package com.Two.assistant.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.memory.EmotionalMemoryEngine
import com.Two.assistant.memory.EmotionalMemoryEntity
import com.Two.assistant.memory.MemoryManager
import com.Two.assistant.memory.TwoDatabase
import com.Two.assistant.sentiment.SentimentStateManager
import com.Two.assistant.sentiment.StyleAdaptationEngine
import com.Two.assistant.sentiment.StyleAdaptationProfile
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun MemoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val db = remember { TwoDatabase.getInstance(context) }
    val dao = remember { db.memoryDao() }
    val emotionalDao = remember { db.emotionalMemoryDao() }

    val facts by dao.getAllActiveFactsFlow().collectAsState(initial = emptyList())
    val emotionalMemories by emotionalDao.getAllFlow().collectAsState(initial = emptyList())
    val people by dao.getAllPeopleFlow().collectAsState(initial = emptyList())
    val tasks by dao.getRecentTasksFlow().collectAsState(initial = emptyList())
    val styleProfileJson by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_STYLE_PROFILE_JSON,
        ""
    ).collectAsState(initial = "")
    val styleProfile = remember(styleProfileJson) { StyleAdaptationProfile.fromJson(styleProfileJson) }

    var selectedTab by remember { mutableStateOf("Emotional") }
    val tabs = listOf("Emotional", "Facts", "People", "Style", "Tasks")

    val dueFollowUps = remember(emotionalMemories) {
        emotionalMemories.filter { !it.followUpDone && it.followUpPrompt.isNotBlank() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Local Encrypted Memory", onBack = onBack)

            Text(
                text = "Emotional experiences, people, style profile, and facts live strictly on your phone.",
                fontSize = 13.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            // Horizontally scrollable tabs with >= 48dp touch target
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (tab in tabs) {
                    val isSel = selectedTab == tab
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSel) colors.accent else colors.surfaceRaised)
                            .border(1.dp, if (isSel) colors.accent else colors.rimLight, RoundedCornerShape(16.dp))
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("memory_tab_${tab.lowercase(Locale.ROOT)}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (tab == "Emotional" && dueFollowUps.isNotEmpty()) {
                                "Emotional (${dueFollowUps.size})"
                            } else tab,
                            color = if (isSel) colors.onAccent else colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (selectedTab) {
                    "Emotional" -> {
                        if (dueFollowUps.isNotEmpty()) {
                            item {
                                Text(
                                    text = "GENTLE FOLLOW-UPS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    color = colors.accent,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            items(dueFollowUps, key = { "fu_${it.id}" }) { entry ->
                                EmotionalMemoryCard(
                                    entry = entry,
                                    isFollowUp = true,
                                    onMarkDone = {
                                        scope.launch { EmotionalMemoryEngine.markFollowUpDone(context, entry.id) }
                                    },
                                    onDelete = {
                                        scope.launch { EmotionalMemoryEngine.deleteMemory(context, entry.id) }
                                    }
                                )
                            }
                        }

                        if (emotionalMemories.isEmpty()) {
                            item {
                                NovaGlassCard {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Favorite,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = "No emotional memories captured yet. As you chat or talk naturally about your day, moods, events, or people, Two saves them here locally to remember & check in.",
                                            color = colors.textSecondary,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp
                                        )
                                    }
                                }
                            }
                        } else {
                            item {
                                Text(
                                    text = "EXPERIENCES & MOODS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    color = colors.textTertiary,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(emotionalMemories, key = { it.id }) { entry ->
                                EmotionalMemoryCard(
                                    entry = entry,
                                    isFollowUp = false,
                                    onMarkDone = {
                                        scope.launch { EmotionalMemoryEngine.markFollowUpDone(context, entry.id) }
                                    },
                                    onDelete = {
                                        scope.launch { EmotionalMemoryEngine.deleteMemory(context, entry.id) }
                                    }
                                )
                            }
                        }
                    }

                    "Facts" -> {
                        if (facts.isEmpty()) {
                            item {
                                NovaGlassCard {
                                    Text(
                                        text = "No saved memories yet. Say 'Two, yeh yaad rakhna...' in voice or chat to save important facts.",
                                        color = colors.textSecondary,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp
                                    )
                                }
                            }
                        } else {
                            items(facts, key = { it.id }) { fact ->
                                NovaGlassCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = fact.text,
                                                color = colors.textPrimary,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "Saved • Importance ${fact.importance}/5",
                                                color = colors.accent,
                                                fontSize = 11.sp
                                            )
                                        }
                                        IconButton(
                                            onClick = { scope.launch { dao.deleteFact(fact.id) } },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = colors.error)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "People" -> {
                        val peopleFromEmotional = emotionalMemories.filter { it.peopleTag.isNotBlank() }
                        if (people.isEmpty() && peopleFromEmotional.isEmpty()) {
                            item {
                                NovaGlassCard {
                                    Text(
                                        text = "People you mention naturally in chat or voice (friends, family, colleagues) appear here with emotional context.",
                                        color = colors.textSecondary,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp
                                    )
                                }
                            }
                        } else {
                            items(people, key = { "p_${it.id}" }) { person ->
                                NovaGlassCard {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Person, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(person.name, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            Text(person.relation ?: person.notes ?: "Saved person", color = colors.textSecondary, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            items(peopleFromEmotional, key = { "ep_${it.id}" }) { entry ->
                                NovaGlassCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "${entry.peopleTag} • ${entry.mood.lowercase(Locale.ROOT)}",
                                            color = colors.accent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                        Text(entry.summary, color = colors.textPrimary, fontSize = 13.sp)
                                        Text(
                                            text = EmotionalMemoryEngine.formatRelativeAge(entry.createdAt),
                                            color = colors.textTertiary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "Style" -> {
                        item {
                            NovaGlassCard {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Psychology, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Learned Style & Tone Profile",
                                            color = colors.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                    }
                                    Text(
                                        text = if (styleProfile.sampleCount < 2) {
                                            "Chat or speak a few messages so Two learns your natural rhythm, Hinglish blend, reply length, and vibe."
                                        } else {
                                            "Learned across ${styleProfile.sampleCount} turn(s) — Two automatically mirrors this in every reply."
                                        },
                                        color = colors.textSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp
                                    )
                                    StyleRow("Language Blend", styleProfile.languageBlendLabel)
                                    StyleRow("Reply Length", styleProfile.lengthPreference)
                                    StyleRow("Emoji Style", styleProfile.emojiPreference)
                                    StyleRow("Energy Level", "${(styleProfile.energyLevel * 100).toInt()}%")
                                    if (styleProfile.slangMarkers.isNotEmpty()) {
                                        StyleRow("Mirrored Words", styleProfile.slangMarkers.joinToString(", "))
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    NovaButton(
                                        text = "Reset Learned Style",
                                        leadingIcon = Icons.Default.Refresh,
                                        type = NovaButtonType.SECONDARY,
                                        onClick = {
                                            scope.launch {
                                                StyleAdaptationEngine.resetProfile(context)
                                                SentimentStateManager.updateStyleProfile(StyleAdaptationProfile())
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "reset_style_profile_button"
                                    )
                                }
                            }
                        }
                    }

                    "Tasks" -> {
                        if (tasks.isEmpty()) {
                            item {
                                NovaGlassCard {
                                    Text(
                                        text = "No recent task history yet.",
                                        color = colors.textSecondary,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        } else {
                            items(tasks, key = { it.taskId }) { task ->
                                NovaGlassCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "${task.action} • ${task.status}",
                                            color = colors.accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(task.detail, color = colors.textPrimary, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Wipe All button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                NovaButton(
                    text = "Wipe All Local Memory",
                    onClick = {
                        scope.launch {
                            MemoryManager.wipeAll(context)
                            StyleAdaptationEngine.resetProfile(context)
                            SentimentStateManager.reset()
                        }
                    },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "wipe_all_memory_button"
                )
            }
        }
    }
}

@Composable
private fun EmotionalMemoryCard(
    entry: EmotionalMemoryEntity,
    isFollowUp: Boolean,
    onMarkDone: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalNovaColors.current
    val ageLabel = remember(entry.createdAt) { EmotionalMemoryEngine.formatRelativeAge(entry.createdAt) }

    NovaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isFollowUp) "FOLLOW-UP" else entry.category.uppercase(Locale.ROOT),
                            color = colors.accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${entry.mood.lowercase(Locale.ROOT)} • $ageLabel",
                        color = colors.textTertiary,
                        fontSize = 11.sp
                    )
                }

                Text(
                    text = if (isFollowUp && entry.followUpPrompt.isNotBlank()) entry.followUpPrompt else entry.summary,
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )
                if (isFollowUp) {
                    Text(
                        text = "Context: ${entry.summary}",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                if (entry.peopleTag.isNotBlank()) {
                    Text(
                        text = "With: ${entry.peopleTag} • Importance ${entry.importance}/5",
                        color = colors.lagoon,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    Text(
                        text = "Importance ${entry.importance}/5 • via ${entry.sourceChannel}",
                        color = colors.textTertiary,
                        fontSize = 11.sp
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isFollowUp && !entry.followUpDone) {
                    IconButton(onClick = onMarkDone, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Mark follow-up done", tint = colors.success)
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete memory", tint = colors.error)
                }
            }
        }
    }
}

@Composable
private fun StyleRow(label: String, value: String) {
    val colors = LocalNovaColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = colors.textTertiary, fontSize = 12.sp)
        Text(value, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
