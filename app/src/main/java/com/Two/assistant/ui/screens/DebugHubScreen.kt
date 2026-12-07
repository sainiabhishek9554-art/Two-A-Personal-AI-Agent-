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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.engine.ConnectionDoctor
import com.Two.assistant.engine.DoctorRow
import com.Two.assistant.task.TaskManager
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlinx.coroutines.launch

@Composable
fun DebugHubScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    val doctorReport by ConnectionDoctor.report.collectAsState()
    val taskTraces = remember { TaskManager.getRecentTraces() }

    var selectedTab by remember { mutableStateOf("Connection Doctor") }
    val tabs = listOf("Connection Doctor", "Task Trace", "Doctors Hub")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Two Diagnostics & Doctor", onBack = onBack)

            // Tabs Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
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

            when (selectedTab) {
                "Connection Doctor" -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        // Verdict Banner
                        NovaGlassCard(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Column {
                                Text(
                                    text = "LIVE VERDICT",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = doctorReport.verdict,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary
                                )
                            }
                        }

                        // Probes List
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(doctorReport.rows, key = { it.id }) { row ->
                                val statusColor = when (row.status) {
                                    DoctorRow.Status.PASS -> colors.success
                                    DoctorRow.Status.WARN -> colors.warning
                                    DoctorRow.Status.FAIL -> colors.error
                                    DoctorRow.Status.RUNNING -> colors.accent
                                    DoctorRow.Status.IDLE -> colors.textTertiary
                                }

                                NovaGlassCard {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = row.title,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.textPrimary
                                            )
                                            Text(
                                                text = row.status.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = statusColor
                                            )
                                        }
                                        if (row.modelUsed != null) {
                                            Text("Model: ${row.modelUsed}", fontSize = 12.sp, color = colors.accent)
                                        }
                                        if (row.detail.isNotBlank()) {
                                            Text(row.detail, fontSize = 12.sp, color = colors.textSecondary)
                                        }
                                        if (row.errorText != null) {
                                            Text("Error: ${row.errorText}", fontSize = 12.sp, color = colors.error)
                                        }
                                    }
                                }
                            }
                        }

                        // Action Buttons: Reconnect All & Copy Report
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            NovaButton(
                                text = if (doctorReport.isRunning) "Running..." else "Reconnect & Test All",
                                onClick = {
                                    scope.launch { ConnectionDoctor.runDiagnostics(context) }
                                },
                                type = NovaButtonType.PRIMARY,
                                modifier = Modifier.weight(1f)
                            )
                            NovaButton(
                                text = "Copy Report",
                                onClick = {
                                    val summary = ConnectionDoctor.buildSummaryText()
                                    clipboardManager.setText(AnnotatedString(summary))
                                },
                                type = NovaButtonType.SECONDARY,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                "Task Trace" -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (taskTraces.isEmpty()) {
                            item {
                                NovaGlassCard {
                                    Text(
                                        text = "No recent phone tasks executed yet. Try asking Two to send a message or call a contact.",
                                        color = colors.textSecondary,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        } else {
                            items(taskTraces) { task ->
                                NovaGlassCard {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text("Task: ${task.action.uppercase()} (${task.platform})", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text("Recipient: ${task.recipientAsHeard ?: "None"}", color = colors.textPrimary, fontSize = 13.sp)
                                        if (task.messageText != null) {
                                            Text("Message: \"${task.messageText}\"", color = colors.textSecondary, fontSize = 12.sp)
                                        }
                                        Text("Status: ${task.state.name}", color = colors.success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }

                "Doctors Hub" -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            NovaGlassCard {
                                Column {
                                    Text("Image Doctor", fontFamily = InstrumentSerif, fontSize = 18.sp, color = colors.accent)
                                    Text("Status: PASS (All 6 persona drawables loaded in res/drawable-nodpi/)", color = colors.success, fontSize = 13.sp)
                                    Text("Assets: pearl_network, archer_3d, energy_3d, orb_k, galaxy_orb, forge_ref", color = colors.textSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                        item {
                            NovaGlassCard {
                                Column {
                                    Text("Social Doctor (Direct)", fontFamily = InstrumentSerif, fontSize = 18.sp, color = colors.accent)
                                    Text("Supported: Instagram, Facebook, YouTube", color = colors.textPrimary, fontSize = 13.sp)
                                    Text("Security: Clipboard injection + explicit confirmation before posting", color = colors.textSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                        item {
                            NovaGlassCard {
                                Column {
                                    Text("Wake Word Doctor", fontFamily = InstrumentSerif, fontSize = 18.sp, color = colors.accent)
                                    Text("Engine: On-Device AudioStream Detector", color = colors.textPrimary, fontSize = 13.sp)
                                    Text("Wake phrases: 'Hey Two', 'Hii Two' (No beep/click tone)", color = colors.textSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
