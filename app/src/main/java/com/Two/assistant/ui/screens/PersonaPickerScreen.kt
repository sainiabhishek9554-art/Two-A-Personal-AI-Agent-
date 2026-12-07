package com.Two.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.persona.PersonaAssets
import com.Two.assistant.persona.PersonaAvatar
import com.Two.assistant.persona.PersonaItem
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.Personality
import com.Two.assistant.voice.VoiceSessionManager
import kotlinx.coroutines.launch

@Composable
fun PersonaPickerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val selectedId by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONA_ID,
        NovaPreferences.DEFAULT_PERSONA_ID
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONA_ID)

    val selectedPersonalityName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_PERSONALITY,
        NovaPreferences.DEFAULT_PERSONALITY
    ).collectAsState(initial = NovaPreferences.DEFAULT_PERSONALITY)

    val adultConfirmed by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ADULT_CONFIRMED,
        false
    ).collectAsState(initial = false)

    var pendingAdultPersonality by remember { mutableStateOf<Personality?>(null) }
    var pendingPersonaItem by remember { mutableStateOf<PersonaItem?>(null) }

    val activePersonality = remember(selectedPersonalityName) {
        Personality.fromString(selectedPersonalityName)
    }

    fun selectPersonality(p: Personality, linkedPersonaId: String? = null) {
        if (p.requiresAdultConfirmation && !adultConfirmed) {
            pendingAdultPersonality = p
            pendingPersonaItem = linkedPersonaId?.let { PersonaAssets.getPersona(it) }
            return
        }
        scope.launch {
            if (linkedPersonaId != null) {
                NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, linkedPersonaId)
            } else if (p == Personality.GF_MODE) {
                NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, "two_gf_riya")
            } else if (p == Personality.COMPANION) {
                NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, "two_companion")
            }
            NovaPreferences.set(context, NovaPreferences.KEY_PERSONALITY, p.name)
            VoiceSessionManager.refreshInstructions()
        }
    }

    fun selectPersonaItem(item: PersonaItem) {
        val linkedPersonality = Personality.fromString(item.personalityName)
        if (linkedPersonality.requiresAdultConfirmation && !adultConfirmed) {
            pendingAdultPersonality = linkedPersonality
            pendingPersonaItem = item
            return
        }
        scope.launch {
            NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, item.id)
            NovaPreferences.set(context, NovaPreferences.KEY_PERSONALITY, linkedPersonality.name)
            VoiceSessionManager.refreshInstructions()
        }
    }

    pendingAdultPersonality?.let { targetP ->
        AlertDialog(
            onDismissRequest = {
                pendingAdultPersonality = null
                pendingPersonaItem = null
            },
            title = { Text("Enable ${targetP.displayName}?", color = colors.textPrimary) },
            text = {
                Text(
                    "Confirm that you are 18+ to activate ${targetP.displayName} with full emotional warmth, care, loyalty, and affectionate partner conversation (non-explicit).",
                    color = colors.textSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val itemToApply = pendingPersonaItem
                    pendingAdultPersonality = null
                    pendingPersonaItem = null
                    scope.launch {
                        NovaPreferences.set(context, NovaPreferences.KEY_ADULT_CONFIRMED, true)
                        if (itemToApply != null) {
                            NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, itemToApply.id)
                        } else if (targetP == Personality.GF_MODE) {
                            NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, "two_gf_riya")
                        } else if (targetP == Personality.COMPANION) {
                            NovaPreferences.set(context, NovaPreferences.KEY_PERSONA_ID, "two_companion")
                        }
                        NovaPreferences.set(context, NovaPreferences.KEY_PERSONALITY, targetP.name)
                        VoiceSessionManager.refreshInstructions()
                    }
                }) {
                    Text("Confirm (18+)", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingAdultPersonality = null
                    pendingPersonaItem = null
                }) {
                    Text("Cancel", color = colors.textTertiary)
                }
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
            NovaTopBar(title = "Choose Persona & Tone", onBack = onBack)

            // Active Personality Overview Card
            NovaGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "ACTIVE TONE: ${activePersonality.displayName.uppercase()}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = colors.accent
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = activePersonality.description,
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            // Personality tone selector chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (p in Personality.entries) {
                    val active = p == activePersonality
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (active) colors.accent else colors.surfaceGlass)
                            .border(1.dp, if (active) colors.accent else colors.rimLight, RoundedCornerShape(18.dp))
                            .clickable { selectPersonality(p) }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("personality_chip_${p.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = p.displayName,
                            color = if (active) colors.onAccent else colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(PersonaAssets.ALL_PERSONAS, key = { it.id }) { item ->
                    val linkedPersonality = Personality.fromString(item.personalityName)
                    val isSelected = item.id == selectedId && activePersonality == linkedPersonality

                    val border = if (isSelected) colors.accent else colors.rimLight
                    val bg = if (isSelected) colors.surfaceRaised else colors.surfaceGlass

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(bg)
                            .border(if (isSelected) 2.dp else 1.dp, border, RoundedCornerShape(20.dp))
                            .clickable { selectPersonaItem(item) }
                            .padding(16.dp)
                            .testTag("persona_card_${item.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PersonaAvatar(personaId = item.id, size = 56.dp)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = item.name,
                                        fontFamily = InstrumentSerif,
                                        fontSize = 20.sp,
                                        color = if (isSelected) colors.accent else colors.textPrimary
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.accent.copy(alpha = 0.16f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = linkedPersonality.displayName,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.accent
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.subtitle,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = colors.textSecondary
                                )
                            }
                            if (isSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Active", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
