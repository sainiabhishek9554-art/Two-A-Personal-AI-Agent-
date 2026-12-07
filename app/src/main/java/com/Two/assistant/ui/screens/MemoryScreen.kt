package com.Two.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.memory.MemoryManager
import com.Two.assistant.memory.TwoDatabase
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlinx.coroutines.launch

@Composable
fun MemoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val dao = remember { TwoDatabase.getInstance(context).memoryDao() }
    val facts by dao.getAllActiveFactsFlow().collectAsState(initial = emptyList())

    var selectedTab by remember { mutableStateOf("Facts") }
    val tabs = listOf("Facts", "People", "Conversations", "Tasks")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Local Encrypted Memory", onBack = onBack)

            Text(
                text = "Memory lives strictly on your phone in an encrypted database. Never synced to cloud.",
                fontSize = 13.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            // Tabs Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (tab in tabs) {
                    val isSel = selectedTab == tab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSel) colors.accent else colors.surfaceRaised)
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = tab,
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
                                    onClick = {
                                        scope.launch { dao.deleteFact(fact.id) }
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = colors.error)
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
                        scope.launch { MemoryManager.wipeAll(context) }
                    },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
