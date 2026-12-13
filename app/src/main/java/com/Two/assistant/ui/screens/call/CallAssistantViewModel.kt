package com.Two.assistant.ui.screens.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.Two.assistant.call.CallAssistantConfig
import com.Two.assistant.call.CallAssistantSettings
import com.Two.assistant.call.CallForwardingHelper
import com.Two.assistant.call.CallHandledBy
import com.Two.assistant.call.CallMemoryRepository
import com.Two.assistant.call.CallNoteEntity
import com.Two.assistant.call.CallSessionDetail
import com.Two.assistant.call.CallSessionEntity
import com.Two.assistant.call.CallUrgency
import android.speech.SpeechRecognizer
import com.Two.assistant.call.SimSlotInfo
import com.Two.assistant.call.TelecomFallbackCallMonitor
import com.Two.assistant.call.TwoCallStateManager
import com.Two.assistant.call.UssdDispatchResult
import com.Two.assistant.data.KeyVault
import com.Two.assistant.data.NovaPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

enum class CallHistoryFilter(val label: String) {
    ALL("All"),
    AI_HANDLED("AI-Handled"),
    BLOCKED("Blocked"),
    MISSED("Missed"),
    URGENT("Urgent")
}

data class PermissionRationale(
    val key: String,
    val title: String,
    val description: String,
    val androidPermission: String? = null,
    val isRoleRequest: Boolean = false,
    val isDialerRoleRequest: Boolean = false,
    val isBatteryExemption: Boolean = false
)

data class CallPermissionStatus(
    val readPhoneStateGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val answerPhoneCallsGranted: Boolean = false,
    val recordAudioGranted: Boolean = false,
    val readContactsGranted: Boolean = false,
    val postNotificationsGranted: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU,
    val callScreeningSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
    val callScreeningRoleHeld: Boolean = false,
    val dialerRoleHeld: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val simSlots: List<SimSlotInfo> = emptyList(),
    val isPlayRestricted: Boolean = false,
    val inCallServiceAttached: Boolean = false,
    val fallbackMonitorActive: Boolean = false,
    val speechRecognizerReady: Boolean = false,
    val hasAiKey: Boolean = false
)

class CallAssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repo = CallMemoryRepository.getInstance(appContext)

    val settings: StateFlow<CallAssistantSettings> = CallAssistantConfig.settingsFlow(appContext)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CallAssistantSettings())

    val bridgeSpamNumbers: StateFlow<Set<String>> = CallAssistantConfig.bridgeSpamNumbers

    private val _permissionStatus = MutableStateFlow(CallPermissionStatus())
    val permissionStatus: StateFlow<CallPermissionStatus> = _permissionStatus.asStateFlow()

    private val _selectedSimSubId = MutableStateFlow<Int?>(null)
    val selectedSimSubId: StateFlow<Int?> = _selectedSimSubId.asStateFlow()

    private val _ussdStatusMessage = MutableStateFlow<String?>(null)
    val ussdStatusMessage: StateFlow<String?> = _ussdStatusMessage.asStateFlow()

    private val _bridgeStatusMessage = MutableStateFlow<String?>(null)
    val bridgeStatusMessage: StateFlow<String?> = _bridgeStatusMessage.asStateFlow()

    private val _pendingRationale = MutableStateFlow<PermissionRationale?>(null)
    val pendingRationale: StateFlow<PermissionRationale?> = _pendingRationale.asStateFlow()

    private val _historyFilter = MutableStateFlow(CallHistoryFilter.ALL)
    val historyFilter: StateFlow<CallHistoryFilter> = _historyFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val allSessions: StateFlow<List<CallSessionEntity>> = repo.lastCallsFlow(150)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadNotes: StateFlow<List<CallNoteEntity>> = repo.unreadNotesFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val filteredSessions: StateFlow<List<CallSessionEntity>> = combine(
        allSessions,
        _historyFilter,
        _searchQuery
    ) { sessions, filter, query ->
        Triple(sessions, filter, query.trim())
    }.flatMapLatest { (sessions, filter, cleanQuery) ->
        kotlinx.coroutines.flow.flow {
            val searched = if (cleanQuery.isBlank()) {
                sessions
            } else {
                repo.searchCalls(cleanQuery, limit = 100)
            }
            val result = when (filter) {
                CallHistoryFilter.ALL -> searched
                CallHistoryFilter.AI_HANDLED -> searched.filter { it.handledBy == CallHandledBy.TWO_AI }
                CallHistoryFilter.BLOCKED -> searched.filter { it.handledBy == CallHandledBy.BLOCKED }
                CallHistoryFilter.MISSED -> searched.filter { it.handledBy == CallHandledBy.MISSED }
                CallHistoryFilter.URGENT -> searched.filter { it.urgency == CallUrgency.URGENT }
            }
            emit(result)
        }
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val todayAiCount: StateFlow<Int> = combine(allSessions) { arr ->
        val startOfDay = startOfTodayMs()
        arr[0].count { it.startedAt >= startOfDay && it.handledBy == CallHandledBy.TWO_AI }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val todayBlockedCount: StateFlow<Int> = combine(allSessions) { arr ->
        val startOfDay = startOfTodayMs()
        arr[0].count { it.startedAt >= startOfDay && it.handledBy == CallHandledBy.BLOCKED }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    init {
        refreshPermissions()
    }

    fun refreshPermissions() {
        val readPhone = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        val callPhone = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val answerCalls = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
        val recordAudio = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val readContacts = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val postNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true

        val screeningSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val rm = if (screeningSupported) appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager else null
        val roleHeld = rm?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
        val dialerRoleHeld = rm?.isRoleHeld(RoleManager.ROLE_DIALER) == true

        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        } else true

        val sims = if (readPhone) CallForwardingHelper.getActiveSimSlots(appContext) else emptyList()
        if (_selectedSimSubId.value == null && sims.isNotEmpty()) {
            _selectedSimSubId.value = sims.first().subscriptionId
        }
        if (readPhone) {
            TelecomFallbackCallMonitor.ensureRegistered(appContext)
        }
        val speechReady = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)
        val hasKey = KeyVault.has(KeyVault.SLOT_GROQ) || KeyVault.has(KeyVault.SLOT_GEMINI)

        _permissionStatus.value = CallPermissionStatus(
            readPhoneStateGranted = readPhone,
            callPhoneGranted = callPhone,
            answerPhoneCallsGranted = answerCalls,
            recordAudioGranted = recordAudio,
            readContactsGranted = readContacts,
            postNotificationsGranted = postNotif,
            callScreeningSupported = screeningSupported,
            callScreeningRoleHeld = roleHeld,
            dialerRoleHeld = dialerRoleHeld,
            batteryOptimizationIgnored = batteryIgnored,
            simSlots = sims,
            isPlayRestricted = CallAssistantConfig.isPlayRestrictedMode(),
            inCallServiceAttached = TwoCallStateManager.isInCallServiceAttached(),
            fallbackMonitorActive = TelecomFallbackCallMonitor.isRegistered(),
            speechRecognizerReady = speechReady,
            hasAiKey = hasKey
        )
    }

    fun requestRationale(rationale: PermissionRationale) {
        _pendingRationale.value = rationale
    }

    fun dismissRationale() {
        _pendingRationale.value = null
    }

    fun buildCallScreeningRoleIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val rm = appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager ?: return null
        return if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
        } else null
    }

    fun buildDialerRoleIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val rm = appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager ?: return null
        return if (rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        } else null
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationExemption() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${appContext.packageName}")
            ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        } else {
            Intent(Settings.ACTION_SETTINGS).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun setHistoryFilter(filter: CallHistoryFilter) {
        _historyFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectSim(subId: Int) {
        _selectedSimSubId.value = subId
    }

    fun toggleMasterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, enabled)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateRingDelay(seconds: Int) {
        val normalized = CallForwardingHelper.normalizeDelaySeconds(seconds)
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_RING_DELAY_SEC, normalized)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateBossName(name: String) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_BOSS_NAME, name.trim())
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateIntroLine(intro: String) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_INTRO_LINE, intro.trim())
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateLanguage(lang: String) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_LANGUAGE, lang)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleConfirmBeforeAi(confirm: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_CONFIRM_AI_CALLS, confirm)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateBridgeNumber(number: String) {
        val clean = CallForwardingHelper.cleanBridgeNumber(number)
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_BRIDGE_NUMBER, clean)
            // Any bridge number change requires re-testing forwarding before showing "Enabled"
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_CONFIRMED, false)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleForwardNoAnswer(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_NO_ANSWER, enabled)
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_CONFIRMED, false)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleForwardBusy(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_BUSY, enabled)
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_CONFIRMED, false)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleForwardUnreachable(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_UNREACHABLE, enabled)
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_CONFIRMED, false)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun confirmTwoPickedUpTest(confirmed: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_FWD_CONFIRMED, confirmed)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleBlockHidden(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_BLOCK_HIDDEN, enabled)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateRepeatThreshold(threshold: Int, windowMinutes: Int) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_REPEAT_THRESHOLD, threshold.coerceIn(2, 20))
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_REPEAT_WINDOW_MIN, windowMinutes.coerceIn(1, 60))
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateAutoAnswerMode(modeId: String) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_AUTO_ANSWER_MODE, modeId)
            if (modeId != "OFF") {
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, true)
            }
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateAutoAnswerDelay(seconds: Int) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_AUTO_ANSWER_DELAY_SEC, seconds.coerceIn(2, 30))
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleOwnerBusy(active: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_OWNER_BUSY_ACTIVE, active)
            if (active) {
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, true)
            }
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun updateOwnerBusyStatus(status: String) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_OWNER_BUSY_STATUS, status.trim())
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleSpeakerAi(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_SPEAKER_AI_ENABLED, enabled)
            CallAssistantConfig.getSettings(appContext)
        }
    }

    fun toggleScreenUnknownWithAi(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_SCREEN_UNKNOWN_WITH_AI, enabled)
            if (enabled) {
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_IGNORE_UNKNOWN, false)
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, true)
            }
            val updated = CallAssistantConfig.getSettings(appContext)
            if (updated.bridgeWsUrl.isNotBlank()) {
                runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
            }
        }
    }

    fun toggleIgnoreUnknownCalls(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_IGNORE_UNKNOWN, enabled)
            if (enabled) {
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_SCREEN_UNKNOWN_WITH_AI, false)
            }
            val updated = CallAssistantConfig.getSettings(appContext)
            if (updated.bridgeWsUrl.isNotBlank()) {
                runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
            }
        }
    }

    fun toggleAutoCutSpam(enabled: Boolean) {
        viewModelScope.launch {
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_AUTO_CUT_SPAM, enabled)
            if (enabled) {
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, true)
            }
            val updated = CallAssistantConfig.getSettings(appContext)
            if (updated.bridgeWsUrl.isNotBlank()) {
                runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
            }
        }
    }

    fun updateBridgeWsUrl(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = url.trim()
            NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_BRIDGE_WS_URL, clean)
            val updated = CallAssistantConfig.getSettings(appContext)
            if (updated.bridgeWsUrl.isNotBlank()) {
                val client = com.Two.assistant.call.BridgeRegistry.client as? com.Two.assistant.call.HybridBridgeClient
                if (client != null) {
                    val (_, msg) = client.testConnection(updated.bridgeWsUrl)
                    _bridgeStatusMessage.value = msg
                    runCatching { client.syncSettings(updated) }
                } else {
                    runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
                }
            } else {
                _bridgeStatusMessage.value = "Bridge URL cleared — using On-Device Speakerphone AI."
            }
        }
    }

    fun testBridgeConnection(urlInput: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = urlInput.trim()
            if (clean != settings.value.bridgeWsUrl) {
                NovaPreferences.set(appContext, NovaPreferences.KEY_CALL_BRIDGE_WS_URL, clean)
                CallAssistantConfig.getSettings(appContext)
            }
            _bridgeStatusMessage.value = "Checking bridge health..."
            val client = com.Two.assistant.call.BridgeRegistry.client as? com.Two.assistant.call.HybridBridgeClient
                ?: com.Two.assistant.call.HybridBridgeClient(appContext)
            val (ok, msg) = client.testConnection(clean)
            if (ok) {
                runCatching { client.syncSettings(CallAssistantConfig.getSettings(appContext)) }
            }
            _bridgeStatusMessage.value = msg
        }
    }

    fun addAllowNumber(number: String) {
        viewModelScope.launch { CallAssistantConfig.addAllowListNumber(appContext, number) }
    }

    fun removeAllowNumber(number: String) {
        viewModelScope.launch { CallAssistantConfig.removeAllowListNumber(appContext, number) }
    }

    fun addBlockNumber(number: String) {
        viewModelScope.launch { CallAssistantConfig.addBlockListNumber(appContext, number) }
    }

    fun removeBlockNumber(number: String) {
        viewModelScope.launch { CallAssistantConfig.removeBlockListNumber(appContext, number) }
    }

    fun addSpecialNumber(number: String) {
        viewModelScope.launch(Dispatchers.IO) {
            CallAssistantConfig.addSpecialNumber(appContext, number)
            val updated = CallAssistantConfig.getSettings(appContext)
            if (updated.bridgeWsUrl.isNotBlank()) {
                runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
            }
        }
    }

    fun removeSpecialNumber(number: String) {
        viewModelScope.launch(Dispatchers.IO) {
            CallAssistantConfig.removeSpecialNumber(appContext, number)
            val updated = CallAssistantConfig.getSettings(appContext)
            if (updated.bridgeWsUrl.isNotBlank()) {
                runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
            }
        }
    }

    fun addSpecialFromContactUri(contactUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val hasContacts = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasContacts) return@launch

            val phone = runCatching {
                var contactId: String? = null
                appContext.contentResolver.query(
                    contactUri,
                    arrayOf(ContactsContract.Contacts._ID),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) contactId = c.getString(0)
                }
                if (contactId.isNullOrBlank()) return@runCatching null

                appContext.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(contactId),
                    null
                )?.use { pc ->
                    if (pc.moveToFirst()) pc.getString(0)?.trim() else null
                }
            }.getOrNull()

            if (!phone.isNullOrBlank()) {
                CallAssistantConfig.addSpecialNumber(appContext, phone)
                val updated = CallAssistantConfig.getSettings(appContext)
                if (updated.bridgeWsUrl.isNotBlank()) {
                    runCatching { com.Two.assistant.call.BridgeRegistry.client.syncSettings(updated) }
                }
            }
        }
    }

    fun markAllNotesRead() {
        viewModelScope.launch(Dispatchers.IO) { repo.markMessagesRead(null) }
    }

    fun markSessionRead(sessionId: String) {
        viewModelScope.launch(Dispatchers.IO) { repo.markMessagesRead(sessionId) }
    }

    fun markNoteRead(noteId: String) {
        viewModelScope.launch(Dispatchers.IO) { repo.markSingleNoteRead(noteId) }
    }

    fun runEnableSelectedForwarding(preferDialer: Boolean = false) {
        val current = settings.value
        val bridge = CallForwardingHelper.cleanBridgeNumber(current.bridgeNumber)
        if (bridge.isBlank()) {
            _ussdStatusMessage.value = "Enter your Part 2 Bridge Number first before sending forwarding codes."
            return
        }
        val codes = buildList {
            if (current.forwardNoAnswer) add(CallForwardingHelper.buildConditionalNoAnswerCode(bridge, current.ringDelaySeconds))
            if (current.forwardBusy) add(CallForwardingHelper.buildBusyCode(bridge))
            if (current.forwardUnreachable) add(CallForwardingHelper.buildUnreachableCode(bridge))
        }
        if (codes.isEmpty()) {
            _ussdStatusMessage.value = "Enable at least one condition (No-answer, Busy, or Unreachable)."
            return
        }
        // Reset confirmation until user completes the live ring test
        confirmTwoPickedUpTest(false)
        dispatchCodeSequence(codes, preferDialer)
    }

    fun runCheckForwardingStatus(preferDialer: Boolean = false) {
        dispatchCodeSequence(listOf(CallForwardingHelper.buildStatusCheckCode()), preferDialer)
    }

    fun runDisableAllForwarding(preferDialer: Boolean = false) {
        confirmTwoPickedUpTest(false)
        val codes = listOf(
            CallForwardingHelper.buildDisableNoAnswerCode(),
            CallForwardingHelper.buildDisableBusyCode(),
            CallForwardingHelper.buildDisableUnreachableCode()
        )
        dispatchCodeSequence(codes, preferDialer)
    }

    private fun dispatchCodeSequence(codes: List<String>, preferDialer: Boolean) {
        val subId = _selectedSimSubId.value
        val primary = codes.first()
        _ussdStatusMessage.value = "Sending $primary..."
        CallForwardingHelper.sendUssdOrFallback(
            context = appContext,
            subscriptionId = subId,
            mmiCode = primary,
            preferDialerFallback = preferDialer
        ) { result ->
            val extraHint = if (codes.size > 1) {
                "\nRemaining codes to dial if needed: ${codes.drop(1).joinToString(", ")}"
            } else ""
            _ussdStatusMessage.value = when (result) {
                is UssdDispatchResult.UssdResponse ->
                    "${result.code} -> ${result.responseText}$extraHint"
                is UssdDispatchResult.FallbackDialerOpened ->
                    "${result.code} -> ${result.reason}$extraHint"
                is UssdDispatchResult.Error ->
                    "${result.code} -> ${result.message}$extraHint"
            }
        }
    }

    suspend fun loadSessionDetail(sessionId: String): CallSessionDetail? {
        return repo.getSessionDetail(sessionId)
    }

    private fun startOfTodayMs(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}
