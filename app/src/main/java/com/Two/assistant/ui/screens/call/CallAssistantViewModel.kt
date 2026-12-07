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
import com.Two.assistant.call.SimSlotInfo
import com.Two.assistant.call.UssdDispatchResult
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
    val isBatteryExemption: Boolean = false
)

data class CallPermissionStatus(
    val readPhoneStateGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val readContactsGranted: Boolean = false,
    val postNotificationsGranted: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU,
    val callScreeningSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
    val callScreeningRoleHeld: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val simSlots: List<SimSlotInfo> = emptyList(),
    val isPlayRestricted: Boolean = false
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
        val roleHeld = if (screeningSupported) {
            val rm = appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            rm?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
        } else false

        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        } else true

        val sims = if (readPhone) CallForwardingHelper.getActiveSimSlots(appContext) else emptyList()
        if (_selectedSimSubId.value == null && sims.isNotEmpty()) {
            _selectedSimSubId.value = sims.first().subscriptionId
        }

        _permissionStatus.value = CallPermissionStatus(
            readPhoneStateGranted = readPhone,
            callPhoneGranted = callPhone,
            readContactsGranted = readContacts,
            postNotificationsGranted = postNotif,
            callScreeningSupported = screeningSupported,
            callScreeningRoleHeld = roleHeld,
            batteryOptimizationIgnored = batteryIgnored,
            simSlots = sims,
            isPlayRestricted = CallAssistantConfig.isPlayRestrictedMode()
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
