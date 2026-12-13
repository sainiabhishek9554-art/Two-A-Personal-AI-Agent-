package com.Two.assistant.ui.screens.call

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsPhone
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.Two.assistant.call.AutoAnswerMode
import com.Two.assistant.call.CallDirection
import com.Two.assistant.call.CallForwardingHelper
import com.Two.assistant.call.CallHandledBy
import com.Two.assistant.call.CallMemoryRepository
import com.Two.assistant.call.CallSessionEntity
import com.Two.assistant.call.CallUrgency
import com.Two.assistant.call.TwoCallStateManager
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaSectionHeader
import com.Two.assistant.ui.components.NovaSettingsDivider
import com.Two.assistant.ui.components.NovaSettingsRow
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.components.StatusChip
import com.Two.assistant.ui.components.StatusLight
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlin.math.roundToInt

@Composable
fun CallAssistantScreen(
    onBack: () -> Unit,
    onOpenTranscript: (String) -> Unit,
    vm: CallAssistantViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalNovaColors.current

    val settings by vm.settings.collectAsState()
    val perms by vm.permissionStatus.collectAsState()
    val sessions by vm.filteredSessions.collectAsState()
    val allSessions by vm.allSessions.collectAsState()
    val unreadNotes by vm.unreadNotes.collectAsState()
    val todayAiCount by vm.todayAiCount.collectAsState()
    val todayBlockedCount by vm.todayBlockedCount.collectAsState()
    val selectedSimSubId by vm.selectedSimSubId.collectAsState()
    val ussdMessage by vm.ussdStatusMessage.collectAsState()
    val pendingRationale by vm.pendingRationale.collectAsState()
    val historyFilter by vm.historyFilter.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val bridgeSpam by vm.bridgeSpamNumbers.collectAsState()
    val bridgeStatusMessage by vm.bridgeStatusMessage.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Home", "Setup & Fwd", "History", "Rules")

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        vm.refreshPermissions()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK || result.resultCode == Activity.RESULT_CANCELED) {
            vm.refreshPermissions()
        }
    }

    val specialContactLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickContact()
    ) { uri ->
        if (uri != null) {
            vm.addSpecialFromContactUri(uri)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    pendingRationale?.let { rationale ->
        AlertDialog(
            onDismissRequest = { vm.dismissRationale() },
            containerColor = colors.surfaceRaised,
            title = { Text(rationale.title, color = colors.textPrimary, fontWeight = FontWeight.SemiBold) },
            text = { Text(rationale.description, color = colors.textSecondary, fontSize = 14.sp) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("rationale_confirm_button"),
                    onClick = {
                        vm.dismissRationale()
                        when {
                            rationale.isRoleRequest -> {
                                vm.buildCallScreeningRoleIntent()?.let { roleLauncher.launch(it) }
                            }
                            rationale.isDialerRoleRequest -> {
                                vm.buildDialerRoleIntent()?.let { roleLauncher.launch(it) }
                            }
                            rationale.isBatteryExemption -> {
                                vm.openBatteryOptimizationExemption()
                            }
                            rationale.androidPermission != null -> {
                                permissionLauncher.launch(rationale.androidPermission)
                            }
                        }
                    }
                ) { Text("Continue", color = colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissRationale() }) {
                    Text("Not Now", color = colors.textTertiary)
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(
                title = "Call Assistant",
                onBack = onBack,
                actions = {
                    StatusChip(
                        label = if (settings.masterEnabled) "ON" else "OFF",
                        light = if (settings.masterEnabled) StatusLight.GREEN else StatusLight.AMBER,
                        onClick = { vm.toggleMasterEnabled(!settings.masterEnabled) }
                    )
                }
            )

            // Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    val active = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (active) colors.accent else colors.surfaceRaised)
                            .border(
                                1.dp,
                                if (active) colors.accent else colors.rimLight,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { selectedTab = idx }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                            .testTag("call_tab_$idx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (active) colors.onAccent else colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> CallHomeTab(
                        settings = settings,
                        perms = perms,
                        todayAiCount = todayAiCount,
                        todayBlockedCount = todayBlockedCount,
                        unreadNotes = unreadNotes,
                        recentSessions = allSessions.take(8),
                        onToggleMaster = { enable ->
                            if (enable && perms.callScreeningSupported && !perms.callScreeningRoleHeld) {
                                selectedTab = 1
                            }
                            vm.toggleMasterEnabled(enable)
                        },
                        onToggleBusy = { vm.toggleOwnerBusy(it) },
                        onOpenLiveCall = {
                            context.startActivity(Intent(context, LiveCallActivity::class.java))
                        },
                        onOpenDialer = {
                            context.startActivity(Intent(context, TwoDialerActivity::class.java))
                        },
                        onOpenSetup = { selectedTab = 1 },
                        onOpenRules = { selectedTab = 3 },
                        onMarkAllRead = { vm.markAllNotesRead() },
                        onOpenTranscript = onOpenTranscript
                    )

                    1 -> CallSetupAndForwardingTab(
                        settings = settings,
                        perms = perms,
                        selectedSimSubId = selectedSimSubId,
                        ussdMessage = ussdMessage,
                        onSelectSim = { vm.selectSim(it) },
                        onRequestRole = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "role_screening",
                                    title = "Allow Two to Screen Unknown Spam Calls?",
                                    description = "Android calls Two ONLY for numbers not saved in your Contacts. Saved contacts ring you normally.",
                                    isRoleRequest = true
                                )
                            )
                        },
                        onRequestDialerRole = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "role_dialer",
                                    title = "Set Two as Default Phone / Dialer?",
                                    description = "Setting Two as Default Dialer activates InCallService so Two can answer incoming calls, place AI mission calls, control speakerphone, and show the live Take Over screen.",
                                    isDialerRoleRequest = true
                                )
                            )
                        },
                        onRequestMic = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "record_audio",
                                    title = "Microphone Access for AI Voice Calls",
                                    description = "Used so Two can listen to the caller on speakerphone during AI-answered calls.",
                                    androidPermission = Manifest.permission.RECORD_AUDIO
                                )
                            )
                        },
                        onRequestPhoneState = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "read_phone_state",
                                    title = "Call State & Dual-SIM Permission",
                                    description = "Detects incoming/outgoing calls in Fallback mode and lists active SIM cards (SIM 1 / SIM 2).",
                                    androidPermission = Manifest.permission.READ_PHONE_STATE
                                )
                            )
                        },
                        onRequestAnswerCalls = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                vm.requestRationale(
                                    PermissionRationale(
                                        key = "answer_phone_calls",
                                        title = "Auto-Answer Calls Permission",
                                        description = "Allows Two to automatically pick up or hang up calls when Busy/Auto-Answer mode is ON, even if Two is not Default Dialer.",
                                        androidPermission = Manifest.permission.ANSWER_PHONE_CALLS
                                    )
                                )
                            }
                        },
                        onRequestCallPhone = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "call_phone",
                                    title = "Call & USSD Forwarding Permission",
                                    description = "Needed to send **61* conditional forwarding MMI codes and place normal calls you ask Two to dial. If declined, Two opens the phone dialer instead.",
                                    androidPermission = Manifest.permission.CALL_PHONE
                                )
                            )
                        },
                        onRequestContacts = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "read_contacts",
                                    title = "Contacts Lookup Permission",
                                    description = "Lets Two match contact names accurately before dialing or narrating who called you.",
                                    androidPermission = Manifest.permission.READ_CONTACTS
                                )
                            )
                        },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                vm.requestRationale(
                                    PermissionRationale(
                                        key = "post_notif",
                                        title = "Call Summary & Urgent Alerts",
                                        description = "Shows summaries and [Call back] / [Mark read] / [Transcript] notifications after Two handles a forwarded call.",
                                        androidPermission = Manifest.permission.POST_NOTIFICATIONS
                                    )
                                )
                            }
                        },
                        onRequestBattery = {
                            vm.requestRationale(
                                PermissionRationale(
                                    key = "battery",
                                    title = "Keep Call Screener Ready in Background",
                                    description = "Prevents aggressive battery savers from delaying CallScreeningService startup on incoming unknown calls.",
                                    isBatteryExemption = true
                                )
                            )
                        },
                        onBridgeNumberChange = { vm.updateBridgeNumber(it) },
                        onDelayChange = { vm.updateRingDelay(it) },
                        onToggleNoAnswer = { vm.toggleForwardNoAnswer(it) },
                        onToggleBusy = { vm.toggleForwardBusy(it) },
                        onToggleUnreachable = { vm.toggleForwardUnreachable(it) },
                        onEnableForwarding = { preferDialer -> vm.runEnableSelectedForwarding(preferDialer) },
                        onCheckStatus = { vm.runCheckForwardingStatus(preferDialer = false) },
                        onDisableAll = { vm.runDisableAllForwarding(preferDialer = false) },
                        onConfirmPickedUp = { vm.confirmTwoPickedUpTest(true) },
                        onResetConfirmation = { vm.confirmTwoPickedUpTest(false) }
                    )

                    2 -> CallHistoryTab(
                        sessions = sessions,
                        filter = historyFilter,
                        searchQuery = searchQuery,
                        onSelectFilter = { vm.setHistoryFilter(it) },
                        onSearchQueryChange = { vm.setSearchQuery(it) },
                        onOpenTranscript = onOpenTranscript
                    )

                    3 -> CallRulesTab(
                        settings = settings,
                        isPlayRestricted = perms.isPlayRestricted,
                        bridgeSpam = bridgeSpam,
                        bridgeStatusMessage = bridgeStatusMessage,
                        hasContactsPermission = perms.readContactsGranted,
                        onUpdateBossName = { vm.updateBossName(it) },
                        onUpdateIntroLine = { vm.updateIntroLine(it) },
                        onUpdateLanguage = { vm.updateLanguage(it) },
                        onToggleConfirmAi = { vm.toggleConfirmBeforeAi(it) },
                        onUpdateAutoAnswerMode = { vm.updateAutoAnswerMode(it) },
                        onUpdateAutoAnswerDelay = { vm.updateAutoAnswerDelay(it) },
                        onToggleOwnerBusy = { vm.toggleOwnerBusy(it) },
                        onUpdateOwnerBusyStatus = { vm.updateOwnerBusyStatus(it) },
                        onToggleSpeakerAi = { vm.toggleSpeakerAi(it) },
                        onToggleScreenUnknown = { vm.toggleScreenUnknownWithAi(it) },
                        onToggleIgnoreUnknown = { vm.toggleIgnoreUnknownCalls(it) },
                        onToggleAutoCutSpam = { vm.toggleAutoCutSpam(it) },
                        onAddSpecial = { vm.addSpecialNumber(it) },
                        onRemoveSpecial = { vm.removeSpecialNumber(it) },
                        onPickSpecialContact = {
                            if (perms.readContactsGranted) {
                                specialContactLauncher.launch(null)
                            } else {
                                vm.requestRationale(
                                    PermissionRationale(
                                        key = "read_contacts",
                                        title = "Contacts Permission for Special Numbers",
                                        description = "Grant Contacts permission so you can pick a VIP/Special number directly from Contacts.",
                                        androidPermission = Manifest.permission.READ_CONTACTS
                                    )
                                )
                            }
                        },
                        onUpdateBridgeWsUrl = { vm.updateBridgeWsUrl(it) },
                        onTestBridge = { vm.testBridgeConnection(it) },
                        onToggleBlockHidden = { vm.toggleBlockHidden(it) },
                        onUpdateRepeat = { threshold, win -> vm.updateRepeatThreshold(threshold, win) },
                        onAddAllow = { vm.addAllowNumber(it) },
                        onRemoveAllow = { vm.removeAllowNumber(it) },
                        onAddBlock = { vm.addBlockNumber(it) },
                        onRemoveBlock = { vm.removeBlockNumber(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CallHomeTab(
    settings: com.Two.assistant.call.CallAssistantSettings,
    perms: CallPermissionStatus,
    todayAiCount: Int,
    todayBlockedCount: Int,
    unreadNotes: List<com.Two.assistant.call.CallNoteEntity>,
    recentSessions: List<CallSessionEntity>,
    onToggleMaster: (Boolean) -> Unit,
    onToggleBusy: (Boolean) -> Unit,
    onOpenLiveCall: () -> Unit,
    onOpenDialer: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenRules: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenTranscript: (String) -> Unit
) {
    val colors = LocalNovaColors.current
    val activeLiveCall by TwoCallStateManager.liveCall.collectAsState()

    activeLiveCall?.let { live ->
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenLiveCall() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LIVE CALL: ${live.displayTitle}",
                        color = colors.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${live.statusNote} • Tap to view transcript & Take Over",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                Icon(Icons.Default.Call, contentDescription = "Open Live Call", tint = colors.accent)
            }
        }
    }

    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (settings.masterEnabled) "Call Assistant Active" else "Call Assistant Paused",
                        fontFamily = InstrumentSerif,
                        fontSize = 22.sp,
                        color = colors.textPrimary
                    )
                    Text(
                        text = when {
                            perms.dialerRoleHeld -> "Default Dialer Ready • Mode: ${AutoAnswerMode.parse(settings.autoAnswerMode).displayName}"
                            perms.fallbackMonitorActive && perms.answerPhoneCallsGranted ->
                                "Fallback Engine Ready • Mode: ${AutoAnswerMode.parse(settings.autoAnswerMode).displayName}"
                            settings.forwardingConfirmed -> "Forwarding verified after ${settings.ringDelaySeconds}s (${settings.bossName})"
                            else -> "Set Default Dialer or grant Phone + Auto-Answer in Setup tab"
                        },
                        fontSize = 12.sp,
                        color = if (perms.dialerRoleHeld || (perms.fallbackMonitorActive && perms.answerPhoneCallsGranted) || settings.forwardingConfirmed) {
                            colors.success
                        } else {
                            colors.warning
                        }
                    )
                }
                Switch(
                    checked = settings.masterEnabled,
                    onCheckedChange = onToggleMaster,
                    modifier = Modifier.testTag("call_master_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Busy / Meeting Mode", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (settings.ownerBusyActive) settings.ownerBusyStatus else "Turn ON so Two picks up calls automatically",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = settings.ownerBusyActive,
                    onCheckedChange = onToggleBusy,
                    modifier = Modifier.testTag("call_busy_mode_switch")
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusChip(
                    label = when {
                        perms.dialerRoleHeld -> "Default Dialer: Active"
                        perms.fallbackMonitorActive -> "Fallback Monitor: Active"
                        else -> "Call Engine: Setup"
                    },
                    light = if (perms.dialerRoleHeld || perms.fallbackMonitorActive) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onOpenSetup
                )
                StatusChip(
                    label = when {
                        !perms.callScreeningSupported -> "Screener: Android 10+ Only"
                        perms.callScreeningRoleHeld -> "Screener Role: Active"
                        else -> "Screener Role: Required"
                    },
                    light = if (perms.callScreeningRoleHeld) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onOpenSetup
                )
                StatusChip(
                    label = if (perms.speechRecognizerReady) "Speech STT: Ready" else "Speech STT: Missing",
                    light = if (perms.speechRecognizerReady) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onOpenSetup
                )
                StatusChip(
                    label = if (perms.hasAiKey) "AI Brain: Cloud Ready" else "AI Brain: Local Fallback",
                    light = StatusLight.GREEN,
                    onClick = onOpenSetup
                )
                StatusChip(
                    label = "Special VIP: ${settings.specialNumbers.size}",
                    light = StatusLight.GREEN,
                    onClick = onOpenRules
                )
                StatusChip(
                    label = if (settings.ignoreUnknownCalls) "Unknown: Ignored" else "Unknown: Screen AI",
                    light = if (settings.ignoreUnknownCalls) StatusLight.AMBER else StatusLight.GREEN,
                    onClick = onOpenRules
                )
                StatusChip(
                    label = if (settings.autoCutSpam) "Spam Cut: ON" else "Spam Cut: OFF",
                    light = if (settings.autoCutSpam) StatusLight.GREEN else StatusLight.AMBER,
                    onClick = onOpenRules
                )
                StatusChip(
                    label = "Open Two Dialer",
                    light = StatusLight.GREEN,
                    onClick = onOpenDialer
                )
            }
        }
    }

    // Today's metrics
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricCard("AI Calls Today", todayAiCount.toString(), Modifier.weight(1f))
        MetricCard("Spam Blocked", todayBlockedCount.toString(), Modifier.weight(1f))
        MetricCard("Unread Notes", unreadNotes.size.toString(), Modifier.weight(1f))
    }

    if (unreadNotes.isNotEmpty()) {
        NovaSectionHeader("Unread Caller Messages")
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                unreadNotes.take(5).forEach { note ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceRaised)
                            .clickable { onOpenTranscript(note.sessionId) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.NotificationsActive, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(note.type, color = colors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(note.text, color = colors.textPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                NovaButton(
                    text = "Mark All Read",
                    leadingIcon = Icons.Default.MarkEmailRead,
                    onClick = onMarkAllRead,
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "mark_all_notes_read_button"
                )
            }
        }
    }

    NovaSectionHeader("Recent Call Activity")
    if (recentSessions.isEmpty()) {
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "No calls screened or handled yet.",
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Complete the Setup & Forwarding Wizard so Two blocks unknown spam callers and catches calls forwarded to your Part 2 cloud bridge.",
                    color = colors.textSecondary,
                    fontSize = 12.sp
                )
                NovaButton(
                    text = "Open Setup & Forwarding",
                    onClick = onOpenSetup,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "open_setup_from_home_button"
                )
            }
        }
    } else {
        recentSessions.forEach { session ->
            CallSessionCard(session = session, onClick = { onOpenTranscript(session.id) })
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = LocalNovaColors.current
    NovaGlassCard(modifier = modifier, contentPadding = 12.dp) {
        Column(horizontalAlignment = Alignment.Start) {
            Text(value, fontFamily = InstrumentSerif, fontSize = 26.sp, color = colors.accent)
            Text(label, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CallSetupAndForwardingTab(
    settings: com.Two.assistant.call.CallAssistantSettings,
    perms: CallPermissionStatus,
    selectedSimSubId: Int?,
    ussdMessage: String?,
    onSelectSim: (Int) -> Unit,
    onRequestRole: () -> Unit,
    onRequestDialerRole: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestPhoneState: () -> Unit,
    onRequestAnswerCalls: () -> Unit,
    onRequestCallPhone: () -> Unit,
    onRequestContacts: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBattery: () -> Unit,
    onBridgeNumberChange: (String) -> Unit,
    onDelayChange: (Int) -> Unit,
    onToggleNoAnswer: (Boolean) -> Unit,
    onToggleBusy: (Boolean) -> Unit,
    onToggleUnreachable: (Boolean) -> Unit,
    onEnableForwarding: (Boolean) -> Unit,
    onCheckStatus: () -> Unit,
    onDisableAll: () -> Unit,
    onConfirmPickedUp: () -> Unit,
    onResetConfirmation: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    var bridgeDraft by remember(settings.bridgeNumber) { mutableStateOf(settings.bridgeNumber) }
    var showOemGuide by remember { mutableStateOf(false) }
    var showCarrierTips by remember { mutableStateOf(false) }

    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "2-Way Call Audio: Speakerphone vs Voice Bridge",
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Most Android phones use Hardware Echo Cancellation (AEC) on cellular calls, which can mute app TTS & block app mic recording. For 100% reliable HD two-way AI calls, connect the free Voice Bridge server in Rules -> Bridge URL + enter your Bridge Number below.",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
        }
    }

    NovaSectionHeader("1. Permission & Role Checklist")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 6.dp) {
        Column {
            if (perms.callScreeningSupported) {
                NovaSettingsRow(
                    title = "Default Phone / Dialer Role (InCallService)",
                    subtitle = if (perms.dialerRoleHeld) "Active — Two can answer & talk on calls directly" else "Tap to set Two as Default Dialer for AI answering & Take Over UI",
                    leadingIcon = Icons.Default.Call,
                    trailingBadge = if (perms.dialerRoleHeld) "READY" else "SETUP",
                    onClick = onRequestDialerRole
                )
                NovaSettingsDivider()
                NovaSettingsRow(
                    title = "Caller ID & Spam Screening Role",
                    subtitle = if (perms.callScreeningRoleHeld) "Active — screens unknown callers only" else "Tap to set Two as Call Screening app",
                    leadingIcon = Icons.Default.Shield,
                    trailingBadge = if (perms.callScreeningRoleHeld) "READY" else "SETUP",
                    onClick = onRequestRole
                )
                NovaSettingsDivider()
            }
            NovaSettingsRow(
                title = "Microphone (RECORD_AUDIO)",
                subtitle = if (perms.recordAudioGranted) "Granted — Two listens to caller on Speaker AI" else "Tap to allow AI call voice listening",
                leadingIcon = Icons.Default.NotificationsActive,
                trailingBadge = if (perms.recordAudioGranted) "GRANTED" else "ASK",
                onClick = onRequestMic
            )
            NovaSettingsDivider()
            NovaSettingsRow(
                title = "Call State & Dual-SIM (READ_PHONE_STATE)",
                subtitle = if (perms.readPhoneStateGranted) {
                    "${perms.simSlots.size.coerceAtLeast(1)} SIM slot(s) • Fallback Monitor ${if (perms.fallbackMonitorActive) "Active" else "Ready"}"
                } else "Required for Fallback call detection & dual-SIM selection",
                leadingIcon = Icons.Default.SettingsPhone,
                trailingBadge = if (perms.readPhoneStateGranted) "GRANTED" else "ASK",
                onClick = onRequestPhoneState
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NovaSettingsDivider()
                NovaSettingsRow(
                    title = "Auto-Answer Calls (ANSWER_PHONE_CALLS)",
                    subtitle = if (perms.answerPhoneCallsGranted) "Granted — Fallback auto-answer & hangup ready" else "Tap so Two can answer/hang up calls without Default Dialer",
                    leadingIcon = Icons.Default.Call,
                    trailingBadge = if (perms.answerPhoneCallsGranted) "GRANTED" else "ASK",
                    onClick = onRequestAnswerCalls
                )
            }
            NovaSettingsDivider()
            NovaSettingsRow(
                title = "Phone Calls & USSD (CALL_PHONE)",
                subtitle = if (perms.callPhoneGranted) "Granted — direct USSD & normal calling" else "Tap to grant (or Two falls back to Dialer)",
                leadingIcon = Icons.Default.Call,
                trailingBadge = if (perms.callPhoneGranted) "GRANTED" else "ASK",
                onClick = onRequestCallPhone
            )
            NovaSettingsDivider()
            NovaSettingsRow(
                title = "Contacts Lookup (READ_CONTACTS)",
                subtitle = if (perms.readContactsGranted) "Granted — resolves contacts safely" else "Tap to grant contact matching",
                leadingIcon = Icons.Default.Security,
                trailingBadge = if (perms.readContactsGranted) "GRANTED" else "ASK",
                onClick = onRequestContacts
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                NovaSettingsDivider()
                NovaSettingsRow(
                    title = "Notifications (API 33+)",
                    subtitle = if (perms.postNotificationsGranted) "Enabled for URGENT & summary alerts" else "Tap to allow call report alerts",
                    leadingIcon = Icons.Default.NotificationsActive,
                    trailingBadge = if (perms.postNotificationsGranted) "GRANTED" else "ASK",
                    onClick = onRequestNotifications
                )
            }
            NovaSettingsDivider()
            NovaSettingsRow(
                title = "Battery Optimization Exemption",
                subtitle = if (perms.batteryOptimizationIgnored) "Unrestricted background screening" else "Tap to exempt Two from Doze killing",
                leadingIcon = Icons.Default.CheckCircle,
                trailingBadge = if (perms.batteryOptimizationIgnored) "OK" else "FIX",
                onClick = onRequestBattery
            )
            NovaSettingsDivider()
            NovaSettingsRow(
                title = "OEM Auto-Start Guide (Xiaomi / Samsung / Vivo)",
                subtitle = if (showOemGuide) "Tap to collapse" else "Tap for manufacturer background checklist",
                onClick = { showOemGuide = !showOemGuide }
            )
            AnimatedVisibility(visible = showOemGuide) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("• Xiaomi/POCO/Redmi: App info -> Autostart ON + Battery saver -> No restrictions.", color = colors.textSecondary, fontSize = 12.sp)
                    Text("• Samsung OneUI: Settings -> Battery -> Background usage limits -> Never sleeping apps -> add Two AI.", color = colors.textSecondary, fontSize = 12.sp)
                    Text("• Oppo/Realme/OnePlus: App info -> Battery usage -> Allow background activity + Auto-launch.", color = colors.textSecondary, fontSize = 12.sp)
                    Text("• Vivo/iQOO: iManager -> App manager -> Autostart -> Two AI ON.", color = colors.textSecondary, fontSize = 12.sp)
                }
            }
        }
    }

    NovaSectionHeader("2. Conditional Forwarding Wizard")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "If you don't answer within ${settings.ringDelaySeconds}s (or are busy/unreachable), your carrier forwards the call to your Cloud Voice Bridge (Part 2).",
                color = colors.textSecondary,
                fontSize = 12.sp
            )

            OutlinedTextField(
                value = bridgeDraft,
                onValueChange = { bridgeDraft = it },
                label = { Text("Bridge Virtual Number (from Part 2 / Remote Config)") },
                placeholder = { Text("+91XXXXXXXXXX") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bridge_number_input")
            )
            if (bridgeDraft.trim() != settings.bridgeNumber) {
                NovaButton(
                    text = "Save Bridge Number",
                    onClick = { onBridgeNumberChange(bridgeDraft) },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "save_bridge_number_button"
                )
            }

            // Ring delay slider: 5..30 step 5
            Text(
                text = "Ring Delay Before Two Answers: ${settings.ringDelaySeconds}s",
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = settings.ringDelaySeconds.toFloat(),
                onValueChange = { raw ->
                    val stepped = (((raw / 5f).roundToInt()) * 5).coerceIn(5, 30)
                    onDelayChange(stepped)
                },
                valueRange = 5f..30f,
                steps = 4
            )

            // Dual-SIM Selector
            if (perms.simSlots.isNotEmpty()) {
                Text("Select SIM Card:", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    perms.simSlots.forEach { sim ->
                        val active = selectedSimSubId == sim.subscriptionId
                        StatusChip(
                            label = "SIM ${sim.slotIndex}: ${sim.carrierName}",
                            light = if (active) StatusLight.GREEN else StatusLight.AMBER,
                            onClick = { onSelectSim(sim.subscriptionId) }
                        )
                    }
                }
            }

            val previewBridge = CallForwardingHelper.cleanBridgeNumber(bridgeDraft).ifBlank { "<bridge>" }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("When unanswered (${settings.ringDelaySeconds}s)", color = colors.textPrimary, fontSize = 13.sp)
                    Text("**61*$previewBridge**${settings.ringDelaySeconds}#", color = colors.textTertiary, fontSize = 11.sp)
                }
                Switch(checked = settings.forwardNoAnswer, onCheckedChange = onToggleNoAnswer)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("When busy", color = colors.textPrimary, fontSize = 13.sp)
                    Text("**67*$previewBridge#", color = colors.textTertiary, fontSize = 11.sp)
                }
                Switch(checked = settings.forwardBusy, onCheckedChange = onToggleBusy)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("When unreachable / switched off", color = colors.textPrimary, fontSize = 13.sp)
                    Text("**62*$previewBridge#", color = colors.textTertiary, fontSize = 11.sp)
                }
                Switch(checked = settings.forwardUnreachable, onCheckedChange = onToggleUnreachable)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NovaButton(
                    text = "Activate (USSD)",
                    leadingIcon = Icons.Default.PhoneForwarded,
                    onClick = { onEnableForwarding(false) },
                    modifier = Modifier.weight(1f),
                    testTag = "activate_forwarding_ussd_button"
                )
                NovaButton(
                    text = "Dialer Fallback",
                    onClick = { onEnableForwarding(true) },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.weight(1f),
                    testTag = "activate_forwarding_dialer_button"
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NovaButton(
                    text = "Status (*#61#)",
                    onClick = onCheckStatus,
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.weight(1f),
                    testTag = "check_forwarding_status_button"
                )
                NovaButton(
                    text = "Disable All",
                    onClick = onDisableAll,
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.weight(1f),
                    testTag = "disable_forwarding_button"
                )
            }

            if (!ussdMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceRaised)
                        .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(ussdMessage, color = colors.textPrimary, fontSize = 12.sp)
                }
            }

            // Carrier fallback accordion
            TextButton(onClick = { showCarrierTips = !showCarrierTips }) {
                Text(
                    if (showCarrierTips) "Hide Carrier-Specific Instructions ▲" else "Carrier USSD Troubleshooting (Jio / Airtel / Vi) ▼",
                    color = colors.accent,
                    fontSize = 12.sp
                )
            }
            AnimatedVisibility(visible = showCarrierTips) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CallForwardingHelper.carrierFallbackTips().forEach { tip ->
                        Text("${tip.carrier}: ${tip.instructions}", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    // Guided Test Step — NEVER shows "Enabled" until user confirms "Two Picked Up"
    NovaSectionHeader("3. Guided Verification Test")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (settings.forwardingConfirmed) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = if (settings.forwardingConfirmed) colors.success else colors.warning,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (settings.forwardingConfirmed) {
                        "Forwarding Status: Enabled & Verified"
                    } else {
                        "Forwarding Status: Pending Live Test Confirmation"
                    },
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
            Text(
                text = "Step 1: Activate conditional forwarding above.\nStep 2: Call your phone from another number and wait ${settings.ringDelaySeconds}s without answering.\nStep 3: Confirm below only after Two picks up on your Bridge.",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NovaButton(
                    text = "Confirm: Two Picked Up",
                    onClick = onConfirmPickedUp,
                    modifier = Modifier.weight(1f),
                    testTag = "confirm_two_picked_up_button"
                )
                if (settings.forwardingConfirmed) {
                    NovaButton(
                        text = "Reset",
                        onClick = onResetConfirmation,
                        type = NovaButtonType.SECONDARY,
                        testTag = "reset_forwarding_confirm_button"
                    )
                }
            }
        }
    }
}

@Composable
private fun CallHistoryTab(
    sessions: List<CallSessionEntity>,
    filter: CallHistoryFilter,
    searchQuery: String,
    onSelectFilter: (CallHistoryFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenTranscript: (String) -> Unit
) {
    val colors = LocalNovaColors.current

    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchQueryChange,
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search calls") },
        placeholder = { Text("Search name, number, or transcript...") },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("call_history_search_input")
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CallHistoryFilter.entries.forEach { f ->
            val active = f == filter
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (active) colors.accent else colors.surfaceRaised)
                    .border(1.dp, if (active) colors.accent else colors.rimLight, RoundedCornerShape(16.dp))
                    .clickable { onSelectFilter(f) }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("call_filter_${f.name.lowercase()}")
            ) {
                Text(
                    text = f.label,
                    color = if (active) colors.onAccent else colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }

    if (sessions.isEmpty()) {
        NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
            Text(
                text = "No matching calls in encrypted history.",
                color = colors.textSecondary,
                fontSize = 13.sp
            )
        }
    } else {
        sessions.forEach { session ->
            CallSessionCard(session = session, onClick = { onOpenTranscript(session.id) })
        }
    }
}

@Composable
private fun CallSessionCard(
    session: CallSessionEntity,
    onClick: () -> Unit
) {
    val colors = LocalNovaColors.current
    val callerLabel = session.contactName?.takeIf { it.isNotBlank() } ?: session.number
    val isUrgent = session.urgency == CallUrgency.URGENT
    val isBlocked = session.handledBy == CallHandledBy.BLOCKED

    NovaGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("call_session_card_${session.id}"),
        contentPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when {
                    isBlocked -> Icons.Default.Block
                    session.direction == CallDirection.OUT -> Icons.Default.CallMade
                    else -> Icons.Default.CallReceived
                },
                contentDescription = session.direction,
                tint = when {
                    isUrgent -> colors.error
                    isBlocked -> colors.warning
                    else -> colors.accent
                },
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = callerLabel,
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${session.handledBy} • ${session.urgency}",
                        color = if (isUrgent) colors.error else colors.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = CallMemoryRepository.formatTime(session.startedAt),
                    color = colors.textTertiary,
                    fontSize = 11.sp
                )
                if (session.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = session.summary,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CallRulesTab(
    settings: com.Two.assistant.call.CallAssistantSettings,
    isPlayRestricted: Boolean,
    bridgeSpam: Set<String>,
    bridgeStatusMessage: String?,
    hasContactsPermission: Boolean,
    onUpdateBossName: (String) -> Unit,
    onUpdateIntroLine: (String) -> Unit,
    onUpdateLanguage: (String) -> Unit,
    onToggleConfirmAi: (Boolean) -> Unit,
    onUpdateAutoAnswerMode: (String) -> Unit,
    onUpdateAutoAnswerDelay: (Int) -> Unit,
    onToggleOwnerBusy: (Boolean) -> Unit,
    onUpdateOwnerBusyStatus: (String) -> Unit,
    onToggleSpeakerAi: (Boolean) -> Unit,
    onToggleScreenUnknown: (Boolean) -> Unit,
    onToggleIgnoreUnknown: (Boolean) -> Unit,
    onToggleAutoCutSpam: (Boolean) -> Unit,
    onAddSpecial: (String) -> Unit,
    onRemoveSpecial: (String) -> Unit,
    onPickSpecialContact: () -> Unit,
    onUpdateBridgeWsUrl: (String) -> Unit,
    onTestBridge: (String) -> Unit,
    onToggleBlockHidden: (Boolean) -> Unit,
    onUpdateRepeat: (Int, Int) -> Unit,
    onAddAllow: (String) -> Unit,
    onRemoveAllow: (String) -> Unit,
    onAddBlock: (String) -> Unit,
    onRemoveBlock: (String) -> Unit
) {
    val colors = LocalNovaColors.current
    var bossDraft by remember(settings.bossName) { mutableStateOf(settings.bossName) }
    var introDraft by remember(settings.introLine) { mutableStateOf(settings.introLine) }
    var busyStatusDraft by remember(settings.ownerBusyStatus) { mutableStateOf(settings.ownerBusyStatus) }
    var wsUrlDraft by remember(settings.bridgeWsUrl) { mutableStateOf(settings.bridgeWsUrl) }
    var specialInput by remember { mutableStateOf("") }
    var numberInput by remember { mutableStateOf("") }

    NovaSectionHeader("Special Numbers (VIP — Two Never Answers)")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Save VIP/Special numbers here. When they call, Two NEVER auto-answers or blocks — the call rings straight through so you pick it up yourself.",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            OutlinedTextField(
                value = specialInput,
                onValueChange = { specialInput = it },
                label = { Text("Special Phone Number") },
                placeholder = { Text("+9198XXXXXXXX") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("special_number_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NovaButton(
                    text = "Save Special",
                    onClick = {
                        if (specialInput.isNotBlank()) {
                            onAddSpecial(specialInput)
                            specialInput = ""
                        }
                    },
                    modifier = Modifier.weight(1f),
                    testTag = "add_special_number_button"
                )
                NovaButton(
                    text = if (hasContactsPermission) "Pick Contact" else "Allow & Pick",
                    onClick = onPickSpecialContact,
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.weight(1f),
                    testTag = "pick_special_contact_button"
                )
            }
            if (settings.specialNumbers.isNotEmpty()) {
                Text("Saved Special Numbers (${settings.specialNumbers.size})", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                settings.specialNumbers.forEach { num ->
                    NumberRuleRow(number = num, onDelete = { onRemoveSpecial(num) })
                }
            }
        }
    }

    NovaSectionHeader("Auto-Answer Rules & Busy Mode")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Choose when Two answers calls automatically (requires Default Dialer role):",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AutoAnswerMode.entries.forEach { mode ->
                    val active = AutoAnswerMode.parse(settings.autoAnswerMode) == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) colors.accent else colors.surfaceRaised)
                            .border(1.dp, if (active) colors.accent else colors.rimLight, RoundedCornerShape(16.dp))
                            .clickable { onUpdateAutoAnswerMode(mode.id) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("auto_answer_mode_${mode.id.lowercase()}")
                    ) {
                        Text(
                            text = mode.displayName,
                            color = if (active) colors.onAccent else colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Text(
                text = AutoAnswerMode.parse(settings.autoAnswerMode).description,
                color = colors.accent,
                fontSize = 11.sp
            )

            Text(
                text = "Auto-Answer Delay: ${settings.autoAnswerDelaySeconds}s",
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = settings.autoAnswerDelaySeconds.toFloat(),
                onValueChange = { onUpdateAutoAnswerDelay(it.roundToInt().coerceIn(2, 30)) },
                valueRange = 2f..30f
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Busy / Driving Mode", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Tell callers why you can't talk right now", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = settings.ownerBusyActive, onCheckedChange = onToggleOwnerBusy)
            }

            OutlinedTextField(
                value = busyStatusDraft,
                onValueChange = { busyStatusDraft = it },
                label = { Text("Busy Instruction / Status Message") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            if (busyStatusDraft.trim() != settings.ownerBusyStatus) {
                NovaButton(
                    text = "Save Busy Message",
                    onClick = { onUpdateOwnerBusyStatus(busyStatusDraft) },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ignore Unknown Callers (No AI React)", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Do not answer or react to unknown numbers (spam auto-cut still works)", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.ignoreUnknownCalls,
                    onCheckedChange = onToggleIgnoreUnknown,
                    modifier = Modifier.testTag("ignore_unknown_calls_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Screen Unknown Calls with AI", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (settings.ignoreUnknownCalls) "Paused while Ignore Unknown Callers is ON"
                        else "Ask unknown callers who they are & why they called",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = settings.screenUnknownWithAi && !settings.ignoreUnknownCalls,
                    onCheckedChange = onToggleScreenUnknown,
                    modifier = Modifier.testTag("screen_unknown_with_ai_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("On-Device Speakerphone AI", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Free zero-server voice AI via Speakerphone + Mic", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = settings.speakerAiEnabled, onCheckedChange = onToggleSpeakerAi)
            }

            OutlinedTextField(
                value = wsUrlDraft,
                onValueChange = { wsUrlDraft = it },
                label = { Text("Self-Hosted Cloud Voice Bridge URL (HD 2-Way Audio)") },
                placeholder = { Text("wss://your-bridge.onrender.com/ws") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bridge_ws_url_input")
            )
            Text(
                text = "Recommended for 100% clear two-way audio (bypasses Android modem AEC). Deploy the included /bridge-server folder free on Render/PC.",
                color = colors.textTertiary,
                fontSize = 11.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (wsUrlDraft.trim() != settings.bridgeWsUrl) {
                    NovaButton(
                        text = "Save Bridge URL",
                        onClick = { onUpdateBridgeWsUrl(wsUrlDraft) },
                        type = NovaButtonType.SECONDARY,
                        modifier = Modifier.weight(1f),
                        testTag = "save_bridge_ws_url_button"
                    )
                }
                NovaButton(
                    text = "Test Bridge",
                    onClick = { onTestBridge(wsUrlDraft) },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.weight(1f),
                    testTag = "test_bridge_connection_button"
                )
            }
            if (!bridgeStatusMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceRaised)
                        .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(bridgeStatusMessage, color = colors.textPrimary, fontSize = 12.sp)
                }
            }
        }
    }

    NovaSectionHeader("Assistant Persona & Outbound Safety")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (isPlayRestricted) {
                    "Flavor Policy: PLAY SAFE (no READ_CALL_LOG, no SMS, no Accessibility call control)"
                } else {
                    "Flavor Policy: DIRECT (full screening, USSD forwarding, AI bridge ready)"
                },
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )

            OutlinedTextField(
                value = bossDraft,
                onValueChange = { bossDraft = it },
                label = { Text("Your Name (BOSS)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = introDraft,
                onValueChange = { introDraft = it },
                label = { Text("Assistant Intro Line") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            if (bossDraft.trim() != settings.bossName || introDraft.trim() != settings.introLine) {
                NovaButton(
                    text = "Save Greeting & Boss Name",
                    onClick = {
                        onUpdateBossName(bossDraft)
                        onUpdateIntroLine(introDraft)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Call Assistant Language: ${settings.language}", color = colors.textPrimary, fontSize = 13.sp)
                TextButton(onClick = {
                    val next = when (settings.language) {
                        "Hinglish" -> "Hindi"
                        "Hindi" -> "English"
                        else -> "Hinglish"
                    }
                    onUpdateLanguage(next)
                }) {
                    Text("Switch", color = colors.accent)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Confirm before AI calls", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Read back recipient & mission before dialing", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.confirmBeforeAiCalls,
                    onCheckedChange = onToggleConfirmAi,
                    modifier = Modifier.testTag("confirm_before_ai_calls_switch")
                )
            }
        }
    }

    NovaSectionHeader("Spam Screening Rules")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Cut Spam Calls Immediately", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Instantly reject/disconnect spam, telemarketer, & blocked callers", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.autoCutSpam,
                    onCheckedChange = onToggleAutoCutSpam,
                    modifier = Modifier.testTag("auto_cut_spam_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Block hidden / private numbers", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Automatically reject withheld caller IDs", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = settings.blockHiddenNumbers, onCheckedChange = onToggleBlockHidden)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Repeat unknown burst: ${settings.repeatThreshold} calls in ${settings.repeatWindowMinutes} min",
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    val nextThreshold = if (settings.repeatThreshold >= 5) 2 else settings.repeatThreshold + 1
                    onUpdateRepeat(nextThreshold, settings.repeatWindowMinutes)
                }) {
                    Text("Adjust", color = colors.accent)
                }
            }
        }
    }

    NovaSectionHeader("Allow & Block List Manager")
    NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = numberInput,
                onValueChange = { numberInput = it },
                label = { Text("Phone number to Allow or Block") },
                placeholder = { Text("+9198XXXXXXXX") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("allow_block_number_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NovaButton(
                    text = "Add to Allow",
                    onClick = {
                        if (numberInput.isNotBlank()) {
                            onAddAllow(numberInput)
                            numberInput = ""
                        }
                    },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.weight(1f),
                    testTag = "add_allow_number_button"
                )
                NovaButton(
                    text = "Add to Block",
                    onClick = {
                        if (numberInput.isNotBlank()) {
                            onAddBlock(numberInput)
                            numberInput = ""
                        }
                    },
                    modifier = Modifier.weight(1f),
                    testTag = "add_block_number_button"
                )
            }

            if (settings.allowList.isNotEmpty()) {
                Text("Allowed Numbers", color = colors.success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                settings.allowList.forEach { num ->
                    NumberRuleRow(number = num, onDelete = { onRemoveAllow(num) })
                }
            }

            val combinedBlocked = (settings.blockList + bridgeSpam).distinct()
            if (combinedBlocked.isNotEmpty()) {
                Text("Blocked Numbers (User + Bridge mark_spam)", color = colors.error, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                combinedBlocked.forEach { num ->
                    NumberRuleRow(number = num, onDelete = { onRemoveBlock(num) })
                }
            }
        }
    }
}

@Composable
private fun NumberRuleRow(number: String, onDelete: () -> Unit) {
    val colors = LocalNovaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceRaised)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(number, color = colors.textPrimary, fontSize = 13.sp)
        IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove $number", tint = colors.textTertiary, modifier = Modifier.size(18.dp))
        }
    }
}
