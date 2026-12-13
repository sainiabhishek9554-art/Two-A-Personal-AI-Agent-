package com.Two.assistant.ui.screens.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.Two.assistant.call.CallAssistantConfig
import com.Two.assistant.call.CallMission
import com.Two.assistant.call.TwoCallStateManager
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.TwoTheme
import com.Two.assistant.ui.theme.nightSky

/**
 * Dialer activity handling ACTION_DIAL / tel: intents so Two AI qualifies for RoleManager.ROLE_DIALER.
 * Supports both Direct Normal Calling and AI Mission Calling directly from the dialpad.
 */
class TwoDialerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefill = intent?.data?.schemeSpecificPart?.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.orEmpty()

        setContent {
            val themeMode by NovaPreferences.getFlow(
                this,
                NovaPreferences.KEY_THEME_MODE,
                NovaPreferences.DEFAULT_THEME
            ).collectAsState(initial = NovaPreferences.DEFAULT_THEME)

            val useDarkTheme = when (themeMode) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }

            TwoTheme(darkTheme = useDarkTheme) {
                val colors = LocalNovaColors.current
                var digits by remember { mutableStateOf(prefill) }
                var missionText by remember { mutableStateOf("") }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .nightSky()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        NovaTopBar(title = "Two Dialer", onBack = { finish() })

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = digits.ifBlank { "Enter number" },
                                    fontFamily = InstrumentSerif,
                                    fontSize = 32.sp,
                                    color = if (digits.isBlank()) colors.textTertiary else colors.textPrimary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.weight(1f)
                                )
                                if (digits.isNotEmpty()) {
                                    IconButton(
                                        onClick = { digits = digits.dropLast(1) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Backspace,
                                            contentDescription = "Backspace",
                                            tint = colors.textSecondary
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            OutlinedTextField(
                                value = missionText,
                                onValueChange = { missionText = it },
                                label = { Text("Optional AI Call Mission (e.g., Ask if coming tonight)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("dialer_mission_input")
                            )
                        }

                        // Dialpad
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val pad = listOf(
                                listOf('1', '2', '3'),
                                listOf('4', '5', '6'),
                                listOf('7', '8', '9'),
                                listOf('*', '0', '#')
                            )
                            pad.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    row.forEach { ch ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 56.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(colors.surfaceRaised)
                                                .border(1.dp, colors.rimLight, RoundedCornerShape(16.dp))
                                                .clickable { digits += ch },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = ch.toString(),
                                                fontSize = 22.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.textPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            NovaButton(
                                text = "Call",
                                leadingIcon = Icons.Default.Call,
                                onClick = {
                                    if (digits.isNotBlank()) {
                                        placeDialerCall(digits, asAi = false, mission = "")
                                    }
                                },
                                type = NovaButtonType.SECONDARY,
                                modifier = Modifier.weight(1f),
                                testTag = "dialer_call_normal_button"
                            )
                            NovaButton(
                                text = "Two AI Call",
                                leadingIcon = Icons.Default.AutoAwesome,
                                onClick = {
                                    if (digits.isNotBlank()) {
                                        placeDialerCall(
                                            digits,
                                            asAi = true,
                                            mission = missionText.ifBlank { "Speak politely on behalf of Boss and take their message." }
                                        )
                                    }
                                },
                                type = NovaButtonType.PRIMARY,
                                modifier = Modifier.weight(1f),
                                testTag = "dialer_call_ai_button"
                            )
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun placeDialerCall(number: String, asAi: Boolean, mission: String) {
        if (asAi) {
            TwoCallStateManager.stopConflictingVoiceCapture(this)
            val settings = CallAssistantConfig.getFastSnapshot(this)
            TwoCallStateManager.registerPendingMission(
                CallMission(
                    targetNumber = number,
                    contactName = TwoCallStateManager.resolveContactName(this, number),
                    missionPrompt = mission,
                    bossName = settings.bossName,
                    introLine = settings.introLine,
                    language = settings.language
                )
            )
        }

        val hasCallPhone = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val telUri = Uri.fromParts("tel", number, null)
        if (hasCallPhone) {
            val telecom = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val ok = runCatching {
                telecom?.placeCall(telUri, Bundle())
                telecom != null
            }.getOrDefault(false)
            if (ok) {
                finish()
                return
            }
        }
        runCatching {
            startActivity(Intent(Intent.ACTION_CALL, telUri))
        }
        finish()
    }
}
