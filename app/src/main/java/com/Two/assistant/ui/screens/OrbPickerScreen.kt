package com.Two.assistant.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.voice.VoiceState
import kotlinx.coroutines.launch

@Composable
fun OrbPickerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val savedStyleName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ORB_STYLE,
        NovaPreferences.DEFAULT_ORB_STYLE
    ).collectAsState(initial = NovaPreferences.DEFAULT_ORB_STYLE)

    var selectedStyle by remember { mutableStateOf(OrbStyle.SOLARIS) }
    LaunchedEffect(savedStyleName) {
        selectedStyle = OrbStyle.entries.firstOrNull {
            it.name.equals(savedStyleName, ignoreCase = true)
        } ?: OrbStyle.SOLARIS
    }

    var simulatedState by remember { mutableStateOf(VoiceState.IDLE) }
    var confirmedMessage by remember { mutableStateOf("") }

    val states = listOf(
        "Idle" to VoiceState.IDLE,
        "Listening" to VoiceState.LISTENING,
        "Thinking" to VoiceState.THINKING,
        "Speaking" to VoiceState.SPEAKING,
        "Acting" to VoiceState.ACTING,
        "Error" to VoiceState.ERROR
    )

    fun saveStyle(style: OrbStyle) {
        selectedStyle = style
        scope.launch {
            NovaPreferences.set(context, NovaPreferences.KEY_ORB_STYLE, style.name)
            confirmedMessage = "Saved ${style.displayName} as primary 3D orb!"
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
        ) {
            NovaTopBar(title = "3D Living Orb Style", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Interactive Preview
                Box(
                    modifier = Modifier.padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TwoOrb(
                        state = simulatedState,
                        style = selectedStyle,
                        amplitude = if (simulatedState == VoiceState.SPEAKING) 0.6f else 0.1f,
                        size = 220.dp
                    )
                }

                Text(
                    text = selectedStyle.displayName,
                    fontFamily = InstrumentSerif,
                    fontSize = 24.sp,
                    color = colors.accent
                )
                Text(
                    text = selectedStyle.description,
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                // State Simulation Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((label, st) in states) {
                        val isSim = simulatedState == st
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isSim) colors.accent else colors.surfaceRaised)
                                .clickable { simulatedState = st }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (isSim) colors.onAccent else colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                NovaButton(
                    text = "Use this Orb Style",
                    onClick = { saveStyle(selectedStyle) },
                    type = NovaButtonType.PRIMARY,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "save_orb_style_button"
                )

                if (confirmedMessage.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(confirmedMessage, color = colors.success, fontSize = 13.sp)
                }

                Spacer(modifier = Modifier.height(24.dp))

                // List of 8 styles with live mini orb previews
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (st in OrbStyle.entries) {
                        val isCurr = selectedStyle == st
                        NovaGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { saveStyle(st) }
                                .testTag("orb_style_option_${st.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TwoOrb(
                                    state = simulatedState,
                                    style = st,
                                    amplitude = if (simulatedState == VoiceState.SPEAKING) 0.55f else 0.1f,
                                    size = 56.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = st.displayName,
                                            fontFamily = InstrumentSerif,
                                            fontSize = 18.sp,
                                            color = if (isCurr) colors.accent else colors.textPrimary
                                        )
                                        if (st == OrbStyle.SOLARIS) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(colors.accent.copy(alpha = 0.2f))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "3D HOLO",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.accent
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = st.description,
                                        fontSize = 12.sp,
                                        color = colors.textSecondary
                                    )
                                }
                                if (isCurr) {
                                    Text("Selected", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }
}

