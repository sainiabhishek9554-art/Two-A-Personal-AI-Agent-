package com.Two.assistant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.BuildStamp
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val colors = LocalNovaColors.current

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
            NovaTopBar(title = "About Two AI", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TwoOrb(
                    style = OrbStyle.PEARL,
                    size = 140.dp
                )

                Text(
                    text = "Two AI",
                    fontFamily = InstrumentSerif,
                    fontSize = 32.sp,
                    color = colors.textPrimary
                )

                Text(
                    text = "“A pearl of light in the night”",
                    fontSize = 14.sp,
                    color = colors.accent
                )

                NovaGlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Architecture & Principles", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            text = "• Dual-Engine Design: Groq keys run lightning-fast typed chat with multi-step tool reasoning. Gemini keys power voice (Live WebSocket & REST pipeline) and Website Forge.\n\n" +
                                    "• Absolute Banking & UPI Block: Two AI strictly refuses to interact with banking apps, UPI PIN pads, card numbers, or OTPs. All financial operations stay firmly in user control.\n\n" +
                                    "• 100% On-Device Memory: Room encrypted storage wrapped with hardware-backed Android Keystore. Zero cloud memory syncing.\n\n" +
                                    "• Two Flavors, One Codebase: Direct mode supports accessibility screen automation; Play mode replaces automation with safe Android system intents.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 20.sp
                        )
                    }
                }

                NovaGlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Build Stamp", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(BuildStamp.summary, color = colors.textPrimary, fontSize = 12.sp)
                        Text("Build Timestamp: ${BuildStamp.BUILD_TIME}", color = colors.textSecondary, fontSize = 11.sp)
                    }
                }

                Spacer(modifier = Modifier.height(30.dp))
            }
        }
    }
}
