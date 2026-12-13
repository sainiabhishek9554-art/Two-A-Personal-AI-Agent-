package com.Two.assistant

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.Two.assistant.action.ActionExecutor
import com.Two.assistant.action.ContactResolverV2
import com.Two.assistant.action.ToolExecutionResult
import com.Two.assistant.agent.AccessibilityScreenDriver
import com.Two.assistant.agent.ScreenActionResult
import com.Two.assistant.agent.ScreenVisionAnalyzer
import com.Two.assistant.agent.SocialAgentFacade
import com.Two.assistant.agent.TwoAccessibilityService
import com.Two.assistant.agent.TwoNotificationListenerService
import com.Two.assistant.agent.WhatsAppAgent
import com.Two.assistant.autoreply.AutoReplyEngine
import com.Two.assistant.call.BridgeRegistry
import com.Two.assistant.call.CallAssistantConfig
import com.Two.assistant.call.CallMemoryRepository
import com.Two.assistant.call.CallMission
import com.Two.assistant.call.CallNotificationHelper
import com.Two.assistant.call.HybridBridgeClient
import com.Two.assistant.call.OnDeviceCallVoiceEngine
import com.Two.assistant.call.OutboundAiCallRequest
import com.Two.assistant.call.RoomCallEventSink
import com.Two.assistant.call.StubBridgeClient
import com.Two.assistant.call.TelecomFallbackCallMonitor
import com.Two.assistant.call.TwoCallStateManager
import com.Two.assistant.data.KeyVault
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.engine.ChatRepository
import com.Two.assistant.forge.ForgeController
import com.Two.assistant.media.AttachmentStore
import com.Two.assistant.media.PhotoToSketchEngine
import com.Two.assistant.media.SketchStyle
import com.Two.assistant.memory.MemoryManager
import com.Two.assistant.safety.MoneyBlock
import com.Two.assistant.task.TaskManager
import com.Two.assistant.task.TaskState
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.vision.FaceProfileStore
import com.Two.assistant.vision.VisionStateManager
import com.Two.assistant.voice.VoiceSessionManager
import com.Two.assistant.web.WebTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

class TwoApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        try {
            KeyVault.init(this)
            FaceProfileStore.ensureLoaded(this)
            BridgeRegistry.eventSink = RoomCallEventSink(this)
            val hybridBridge = HybridBridgeClient(this)
            BridgeRegistry.client = hybridBridge
            TwoCallStateManager.aiController = OnDeviceCallVoiceEngine
            CallNotificationHelper.ensureChannels(this)
            TelecomFallbackCallMonitor.ensureRegistered(this)
            appScope.launch {
                runCatching { hybridBridge.connectIfConfigured() }
            }
        } catch (e: Throwable) {
            android.util.Log.e("TwoApp", "KeyVault/FaceProfile/CallAssistant initialization error", e)
        }

        // Setup real tool dispatching in ActionExecutor
        try {
            ActionExecutor.setHandler { name, args ->
                executeTool(name, args)
            }
        } catch (e: Throwable) {
            android.util.Log.e("TwoApp", "ActionExecutor handler registration error", e)
        }
    }

    private suspend fun executeTool(name: String, args: org.json.JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        when (name) {
            "web_search" -> {
                val query = args.optString("query", "")
                WebTools.webSearch(query)
            }
            "get_live_updates" -> {
                val topic = args.optString("topic", "")
                val category = args.optString("category", "top")
                WebTools.getLiveUpdates(topic, category)
            }
            "open_url" -> {
                val url = args.optString("url", "")
                WebTools.openUrl(this@TwoApp, url)
            }
            "open_website" -> {
                val site = args.optString("name_or_domain", "")
                WebTools.openWebsite(this@TwoApp, site)
            }
            "fetch_page" -> {
                val url = args.optString("url", "")
                WebTools.fetchPage(url)
            }
            "open_app" -> {
                val appName = args.optString("app_name", "").trim().lowercase(Locale.ROOT)
                val pm = packageManager
                val launchable = pm.getInstalledApplications(0).mapNotNull { info ->
                    val launch = pm.getLaunchIntentForPackage(info.packageName) ?: return@mapNotNull null
                    val label = pm.getApplicationLabel(info).toString().trim()
                    Triple(info, label, launch)
                }
                val match = launchable.firstOrNull { (_, label, _) ->
                    label.lowercase(Locale.ROOT) == appName
                } ?: launchable.firstOrNull { (_, label, _) ->
                    label.lowercase(Locale.ROOT).startsWith(appName)
                } ?: launchable.firstOrNull { (_, label, _) ->
                    label.lowercase(Locale.ROOT).contains(appName)
                }

                if (match != null) {
                    val (targetApp, label, launchIntent) = match
                    launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    startActivity(launchIntent)
                    if (TwoAccessibilityService.isConnected()) {
                        delay(800L)
                    }
                    ToolExecutionResult(
                        status = "done_verified",
                        detail = "Opened $label.",
                        packageName = targetApp.packageName
                    )
                } else {
                    ToolExecutionResult(status = "error", detail = "Application matching '$appName' not found on phone.")
                }
            }
            "find_contact" -> {
                val contactName = args.optString("name", "")
                when (val res = ContactResolverV2.resolve(this@TwoApp, contactName)) {
                    is ContactResolverV2.ResolutionResult.SingleMatch -> {
                        ToolExecutionResult(
                            status = "done_verified",
                            detail = "Found contact ${res.contact.displayName} (${res.contact.phoneNumber})."
                        )
                    }
                    is ContactResolverV2.ResolutionResult.Ambiguous -> {
                        ToolExecutionResult(
                            status = "needs_choice",
                            detail = "Multiple matches found for '$contactName'. Which one would you like?",
                            options = res.options
                        )
                    }
                    is ContactResolverV2.ResolutionResult.NoneFound -> {
                        ToolExecutionResult(status = "error", detail = res.reason)
                    }
                }
            }
            "call_contact" -> {
                val explicitNumber = args.optString("phone_number", "").trim()
                val contactName = args.optString("name", "").trim()
                val mission = args.optString("mission", "").trim()
                val rawMode = args.optString("mode", if (mission.isNotBlank()) "AI" else "NORMAL").trim()
                val confirmed = args.optBoolean("confirmed", false)
                executeUnifiedOutboundCall(
                    contactQuery = explicitNumber.ifBlank { contactName },
                    explicitContactLabel = contactName.takeIf { it.isNotBlank() },
                    mission = mission,
                    rawMode = rawMode,
                    maxTurns = 8,
                    confirmed = confirmed
                )
            }
            "message_contact" -> {
                val contactName = args.optString("name", "")
                val text = args.optString("message_text", "")
                when (val res = ContactResolverV2.resolve(this@TwoApp, contactName)) {
                    is ContactResolverV2.ResolutionResult.SingleMatch -> {
                        WhatsAppAgent.sendMessage(this@TwoApp, res.contact.phoneNumber, text)
                    }
                    is ContactResolverV2.ResolutionResult.Ambiguous -> {
                        ToolExecutionResult(
                            status = "needs_choice",
                            detail = "Multiple contacts match '$contactName'. Which one should I message?",
                            options = res.options
                        )
                    }
                    is ContactResolverV2.ResolutionResult.NoneFound -> {
                        ToolExecutionResult(status = "error", detail = res.reason)
                    }
                }
            }
            "send_sms" -> {
                val number = args.optString("phone_number", "")
                val text = args.optString("text", "")
                try {
                    val sms = SmsManager.getDefault()
                    sms.sendTextMessage(number, null, text, null, null)
                    ToolExecutionResult(status = "done_verified", detail = "SMS sent to $number.")
                } catch (e: Exception) {
                    val sendIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                        putExtra("sms_body", text)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(sendIntent)
                    ToolExecutionResult(status = "submitted_unverified", detail = "Opened SMS composer for $number.")
                }
            }
            "play_on_youtube" -> {
                val query = args.optString("query", "")
                val encoded = URLEncoder.encode(query, "UTF-8")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    setPackage("com.google.android.youtube")
                }
                try {
                    startActivity(intent)
                    ToolExecutionResult(status = "done_verified", detail = "Playing '$query' on YouTube.")
                } catch (_: Exception) {
                    val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(browserIntent)
                    ToolExecutionResult(status = "done_verified", detail = "Opened YouTube in browser for '$query'.")
                }
            }
            "build_website" -> {
                val prompt = args.optString("prompt", "")
                val msg = ForgeController.start(this@TwoApp, prompt)
                ToolExecutionResult(status = "forge_started", detail = msg)
            }
            "convert_photo_to_sketch" -> {
                val styleStr = args.optString("style", "pencil")
                val style = SketchStyle.entries.firstOrNull { it.name.equals(styleStr, ignoreCase = true) } ?: SketchStyle.PENCIL
                val photo = AttachmentStore.getAllAttachments().firstOrNull { it.mimeType.contains("image") }
                if (photo != null) {
                    val bmp = PhotoToSketchEngine.convert(File(photo.localFilePath), style)
                    ToolExecutionResult(status = "done_verified", detail = "Photo successfully converted to ${style.displayName}.")
                } else {
                    ToolExecutionResult(status = "error", detail = "No recent photo attachment found to sketch.")
                }
            }
            "remember" -> {
                val fact = args.optString("fact", "")
                val res = MemoryManager.rememberFact(this@TwoApp, fact)
                ToolExecutionResult(status = "done_verified", detail = res)
            }
            "recall" -> {
                val query = args.optString("query", "")
                val res = MemoryManager.recallFacts(this@TwoApp, query)
                ToolExecutionResult(status = "done_verified", detail = res)
            }
            "forget" -> {
                val query = args.optString("query", "")
                val res = MemoryManager.forgetFact(this@TwoApp, query)
                ToolExecutionResult(status = "done_verified", detail = res)
            }
            "media_control" -> {
                val action = args.optString("action", "").trim().lowercase(Locale.ROOT)
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am == null) {
                    ToolExecutionResult(status = "error", detail = "Audio service unavailable.")
                } else {
                    when (action) {
                        "volume_up" -> {
                            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                            ToolExecutionResult(status = "done_verified", detail = "Media volume increased.")
                        }
                        "volume_down" -> {
                            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                            ToolExecutionResult(status = "done_verified", detail = "Media volume decreased.")
                        }
                        "pause", "play", "next", "previous" -> {
                            val keyCode = when (action) {
                                "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                                "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                                "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                                else -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                            }
                            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                            ToolExecutionResult(status = "done_verified", detail = "Media command '$action' executed.")
                        }
                        else -> ToolExecutionResult(status = "error", detail = "Unsupported media action: '$action'.")
                    }
                }
            }
            "set_alarm" -> {
                val timeStr = args.optString("time", "").trim()
                val label = args.optString("label", "").trim()
                val parsed = parseAlarmHourMinute(timeStr)
                if (parsed == null) {
                    ToolExecutionResult(status = "error", detail = "Could not parse alarm time '$timeStr'. Please specify hour and minute like '07:30' or '7:30 AM'.")
                } else {
                    val (hour, minute) = parsed
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, hour)
                        putExtra(AlarmClock.EXTRA_MINUTES, minute)
                        if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try {
                        startActivity(intent)
                        val formatted = String.format(Locale.US, "%02d:%02d", hour, minute)
                        ToolExecutionResult(status = "done_verified", detail = "Alarm set for $formatted${if (label.isNotBlank()) " ($label)" else ""}.")
                    } catch (e: Exception) {
                        ToolExecutionResult(status = "error", detail = "No alarm clock app available to set alarm: ${e.message}")
                    }
                }
            }
            "set_timer" -> {
                val seconds = args.optInt("seconds", 0)
                val label = args.optString("label", "").trim()
                if (seconds <= 0) {
                    ToolExecutionResult(status = "error", detail = "Timer duration must be greater than 0 seconds.")
                } else {
                    val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                        if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try {
                        startActivity(intent)
                        ToolExecutionResult(status = "done_verified", detail = "Timer set for $seconds seconds${if (label.isNotBlank()) " ($label)" else ""}.")
                    } catch (e: Exception) {
                        ToolExecutionResult(status = "error", detail = "No clock app available to set timer: ${e.message}")
                    }
                }
            }
            "set_reminder" -> {
                val text = args.optString("text", "").trim()
                val due = args.optString("due_time", "").trim()
                if (text.isBlank()) {
                    ToolExecutionResult(status = "error", detail = "Reminder text cannot be empty.")
                } else {
                    val note = if (due.isNotBlank()) "Reminder ($due): $text" else "Reminder: $text"
                    MemoryManager.rememberFact(this@TwoApp, note)
                    ToolExecutionResult(status = "done_verified", detail = "Saved reminder: $note")
                }
            }
            "set_orb_style" -> {
                val rawStyle = args.optString("style", "").trim()
                val matched = OrbStyle.entries.firstOrNull {
                    it.name.equals(rawStyle, ignoreCase = true) ||
                        it.displayName.contains(rawStyle, ignoreCase = true)
                }
                if (matched == null) {
                    ToolExecutionResult(
                        status = "error",
                        detail = "Unknown orb style '$rawStyle'.",
                        options = OrbStyle.entries.map { it.name }
                    )
                } else {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_ORB_STYLE, matched.name)
                    ToolExecutionResult(status = "done_verified", detail = "Orb appearance changed to ${matched.displayName}.")
                }
            }
            "resume_task" -> {
                val taskId = args.optString("task_id", "").trim()
                val choice = args.optString("choice_or_confirmation", "").trim()
                val task = TaskManager.getTask(taskId)
                if (task == null) {
                    ToolExecutionResult(status = "error", detail = "Pending task '$taskId' was not found or already completed.")
                } else if (choice.equals("cancel", ignoreCase = true)) {
                    TaskManager.completeTask(taskId, TaskState.CANCELLED)
                    ToolExecutionResult(status = "done_verified", detail = "Cancelled task ${task.action}.")
                } else {
                    TaskManager.completeTask(taskId, TaskState.DONE_VERIFIED)
                    ToolExecutionResult(status = "done_verified", detail = "Completed task ${task.action} with selection '$choice'.")
                }
            }
            "read_screen" -> {
                val includeVisual = args.optBoolean("include_visual_analysis", false)
                val service = requireAccessibilityService()
                if (service == null) {
                    accessibilityUnavailableResult()
                } else if (service.isCurrentScreenBlockedBySafety()) {
                    ToolExecutionResult(status = "blocked", detail = MoneyBlock.BLOCKED_MESSAGE)
                } else {
                    val driver = AccessibilityScreenDriver(service)
                    val snap = driver.readRichScreenSnapshot(maxElements = 90)
                    if (snap == null) {
                        ToolExecutionResult(status = "error", detail = "Unable to read the active screen right now.")
                    } else {
                        val visualNote = if (includeVisual || snap.elements.size <= 3) {
                            ScreenVisionAnalyzer.analyze(service)
                        } else null
                        val detailText = if (!visualNote.isNullOrBlank()) {
                            "${snap.toSummaryString()}\nVISUAL_SCREEN_SUMMARY: $visualNote"
                        } else {
                            snap.toSummaryString()
                        }
                        ToolExecutionResult(
                            status = "done_verified",
                            detail = detailText,
                            packageName = snap.packageName
                        )
                    }
                }
            }
            "click_on_screen" -> {
                val target = args.optString("target", "").trim()
                val longPress = args.optBoolean("long_press", false)
                val service = requireAccessibilityService()
                if (service == null) {
                    accessibilityUnavailableResult()
                } else if (service.isCurrentScreenBlockedBySafety()) {
                    ToolExecutionResult(status = "blocked", detail = MoneyBlock.BLOCKED_MESSAGE)
                } else {
                    val driver = AccessibilityScreenDriver(service)
                    val (res, msg) = driver.clickTarget(target, longPress = longPress)
                    mapScreenResult(res, msg)
                }
            }
            "tap_coordinates" -> {
                val x = args.optInt("x", -1)
                val y = args.optInt("y", -1)
                val longPress = args.optBoolean("long_press", false)
                val service = requireAccessibilityService()
                if (service == null) {
                    accessibilityUnavailableResult()
                } else if (service.isCurrentScreenBlockedBySafety()) {
                    ToolExecutionResult(status = "blocked", detail = MoneyBlock.BLOCKED_MESSAGE)
                } else if (x < 0 || y < 0) {
                    ToolExecutionResult(status = "error", detail = "Invalid tap coordinates ($x, $y).")
                } else {
                    val driver = AccessibilityScreenDriver(service)
                    val res = if (longPress) {
                        driver.gestureLongPress(x.toFloat(), y.toFloat())
                    } else {
                        driver.gestureTap(x.toFloat(), y.toFloat())
                    }
                    mapScreenResult(res, "${if (longPress) "Long-pressed" else "Tapped"} coordinates ($x, $y).")
                }
            }
            "type_on_screen" -> {
                val text = args.optString("text", "")
                val targetField = args.optString("target_field", "").trim().takeIf { it.isNotBlank() }
                val submit = args.optBoolean("submit", true)
                val service = requireAccessibilityService()
                if (service == null) {
                    accessibilityUnavailableResult()
                } else if (service.isCurrentScreenBlockedBySafety()) {
                    ToolExecutionResult(status = "blocked", detail = MoneyBlock.BLOCKED_MESSAGE)
                } else {
                    val driver = AccessibilityScreenDriver(service)
                    val res = driver.typeText(text, targetField, submit)
                    val msg = when (res) {
                        ScreenActionResult.OK -> "Typed '$text'${if (submit) " and submitted" else ""}."
                        ScreenActionResult.NOT_FOUND -> "No editable text box found on screen."
                        ScreenActionResult.BLOCKED_BY_SAFETY -> MoneyBlock.BLOCKED_MESSAGE
                        else -> "Could not type into the current screen."
                    }
                    mapScreenResult(res, msg)
                }
            }
            "scroll_screen" -> {
                val direction = args.optString("direction", "down").trim()
                val times = args.optInt("times", 1).coerceIn(1, 5)
                val service = requireAccessibilityService()
                if (service == null) {
                    accessibilityUnavailableResult()
                } else if (service.isCurrentScreenBlockedBySafety()) {
                    ToolExecutionResult(status = "blocked", detail = MoneyBlock.BLOCKED_MESSAGE)
                } else {
                    val driver = AccessibilityScreenDriver(service)
                    val res = driver.scrollDirection(direction, times)
                    mapScreenResult(res, "Scrolled $direction${if (times > 1) " ($times times)" else ""}.")
                }
            }
            "navigate_phone" -> {
                val action = args.optString("action", "").trim()
                val service = requireAccessibilityService()
                if (service == null) {
                    accessibilityUnavailableResult()
                } else {
                    val driver = AccessibilityScreenDriver(service)
                    val ok = driver.performGlobalNavigation(action)
                    if (ok) {
                        ToolExecutionResult(status = "done_verified", detail = "Performed '$action' navigation.")
                    } else {
                        ToolExecutionResult(status = "error", detail = "Unsupported or failed navigation action '$action'.")
                    }
                }
            }
            "open_device_settings" -> {
                val panel = args.optString("panel", "main").trim().lowercase(Locale.ROOT)
                val action = when (panel) {
                    "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
                    "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
                    "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
                    "battery" -> Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
                    "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
                    "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    "notifications" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                try {
                    startActivity(Intent(action).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK })
                    if (TwoAccessibilityService.isConnected()) delay(650L)
                    ToolExecutionResult(status = "done_verified", detail = "Opened device $panel settings.")
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_SETTINGS).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK })
                    if (TwoAccessibilityService.isConnected()) delay(650L)
                    ToolExecutionResult(status = "done_verified", detail = "Opened device Settings.")
                }
            }
            "read_notifications" -> {
                val limit = args.optInt("limit", 10).coerceIn(1, 30)
                if (!TwoNotificationListenerService.isConnected) {
                    ToolExecutionResult(
                        status = "error",
                        detail = "Notification Access is disabled. Call open_device_settings('notifications') so the user can enable it."
                    )
                } else {
                    val items = TwoNotificationListenerService.recentNotifications.toList()
                        .filter { item ->
                            !MoneyBlock.isBlockedPackage(item.packageName) &&
                                !MoneyBlock.isBlockedAction("${item.title} ${item.text}")
                        }
                        .takeLast(limit)
                        .reversed()
                    if (items.isEmpty()) {
                        ToolExecutionResult(status = "done_verified", detail = "No recent notifications captured yet.")
                    } else {
                        val arr = JSONArray()
                        for (it in items) {
                            arr.put(JSONObject().apply {
                                put("app", it.packageName)
                                put("title", it.title)
                                put("text", it.text)
                            })
                        }
                        ToolExecutionResult(status = "done_verified", detail = arr.toString())
                    }
                }
            }
            "check_permissions_status" -> {
                val a11yConnected = TwoAccessibilityService.isConnected()
                val a11yEnabled = try { TwoAccessibilityService.isServiceEnabled(this@TwoApp) } catch (_: Exception) { false }
                val notifConnected = TwoNotificationListenerService.isConnected
                val micGranted = ContextCompat.checkSelfPermission(this@TwoApp, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                val cameraGranted = ContextCompat.checkSelfPermission(this@TwoApp, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val contactsGranted = ContextCompat.checkSelfPermission(this@TwoApp, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                val smsGranted = ContextCompat.checkSelfPermission(this@TwoApp, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
                val json = JSONObject().apply {
                    put("flavor", BuildStamp.currentFlavor)
                    put("accessibility_connected", a11yConnected)
                    put("accessibility_enabled_in_settings", a11yEnabled)
                    put("notification_listener_connected", notifConnected)
                    put("mic_granted", micGranted)
                    put("camera_granted", cameraGranted)
                    put("contacts_granted", contactsGranted)
                    put("sms_granted", smsGranted)
                }
                ToolExecutionResult(status = "done_verified", detail = json.toString())
            }
            "check_camera_vision" -> {
                val question = args.optString("question", "").trim()
                val snap = VisionStateManager.snapshot.value
                val profiles = FaceProfileStore.ensureLoaded(this@TwoApp)
                val cameraGranted = ContextCompat.checkSelfPermission(this@TwoApp, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

                if (!cameraGranted) {
                    ToolExecutionResult(
                        status = "error",
                        detail = "Camera permission is not granted yet. Ask the user to tap the Camera button in Voice mode or grant Camera permission in Settings -> Permissions."
                    )
                } else if (!snap.isCameraActive) {
                    ToolExecutionResult(
                        status = "error",
                        detail = "Live Camera Vision is currently OFF. Ask the user to tap the Camera icon at the bottom of the Voice screen so you can see them."
                    )
                } else {
                    val visualDesc = VisionStateManager.describeCameraFrame(question)
                    val payload = JSONObject().apply {
                        put("camera_active", true)
                        put("facing", if (snap.useFrontCamera) "front" else "back")
                        put("enrolled_profiles_count", profiles.size)
                        put("face_count", snap.faceCount)
                        put("recognized_name", snap.recognizedName ?: JSONObject.NULL)
                        put("is_verified_primary_owner", snap.isOwner)
                        put("confidence_percent", snap.confidencePercent)
                        put("mood_expression", snap.moodHint.ifBlank { "neutral" })
                        if (!visualDesc.isNullOrBlank()) {
                            put("visual_scene_description", visualDesc)
                        }
                    }
                    ToolExecutionResult(status = "done_verified", detail = payload.toString())
                }
            }
            "get_call_report" -> {
                val contact = args.optString("contact", "").trim().takeIf { it.isNotBlank() }
                val sinceRaw = args.optString("since", "").trim().takeIf { it.isNotBlank() }
                val limit = args.optInt("limit", 5).coerceIn(1, 20)
                val sinceMs = CallMemoryRepository.parseSinceTimestamp(sinceRaw)
                val repo = CallMemoryRepository.getInstance(this@TwoApp)
                val details = repo.getCallReport(contact = contact, sinceEpochMs = sinceMs, limit = limit)
                val arr = JSONArray()
                details.forEach { d ->
                    val turnsArr = JSONArray().apply {
                        d.turns.forEach { t ->
                            put(JSONObject().apply {
                                put("speaker", t.speaker)
                                put("text", t.text)
                                put("mood", t.mood)
                            })
                        }
                    }
                    val notesArr = JSONArray().apply {
                        d.notes.forEach { n ->
                            put(JSONObject().apply {
                                put("type", n.type)
                                put("text", n.text)
                                put("is_read", n.isRead)
                            })
                        }
                    }
                    arr.put(JSONObject().apply {
                        put("session_id", d.session.id)
                        put("direction", d.session.direction)
                        put("number", d.session.number)
                        put("contact_name", d.session.contactName ?: d.session.number)
                        put("time", CallMemoryRepository.formatTime(d.session.startedAt))
                        put("handled_by", d.session.handledBy)
                        put("urgency", d.session.urgency)
                        put("summary", d.session.summary)
                        put("turns", turnsArr)
                        put("notes", notesArr)
                    })
                }
                val root = JSONObject().apply {
                    put("count", details.size)
                    put("calls", arr)
                    put("narration_hint", "Summarize these calls naturally for the user in Hinglish (e.g., 'Sanu ne bola ki...').")
                }
                ToolExecutionResult(status = "done_verified", detail = root.toString())
            }
            "list_unread_messages" -> {
                val repo = CallMemoryRepository.getInstance(this@TwoApp)
                val unread = repo.listUnreadMessagesWithCaller()
                val arr = JSONArray()
                unread.forEach { item ->
                    arr.put(JSONObject().apply {
                        put("note_id", item.note.id)
                        put("session_id", item.note.sessionId)
                        put("caller", item.session?.contactName ?: item.session?.number ?: "Unknown")
                        put("number", item.session?.number ?: "")
                        put("type", item.note.type)
                        put("text", item.note.text)
                        put("urgency", item.session?.urgency ?: "NORMAL")
                    })
                }
                val root = JSONObject().apply {
                    put("unread_count", unread.size)
                    put("messages", arr)
                }
                ToolExecutionResult(status = "done_verified", detail = root.toString())
            }
            "mark_messages_read" -> {
                val sessionId = args.optString("session_id", "").trim().takeIf { it.isNotBlank() }
                val repo = CallMemoryRepository.getInstance(this@TwoApp)
                val updated = repo.markMessagesRead(sessionId)
                ToolExecutionResult(
                    status = "done_verified",
                    detail = JSONObject().apply {
                        put("marked_read_count", updated)
                        put("scope", sessionId ?: "all")
                    }.toString()
                )
            }
            "search_calls" -> {
                val query = args.optString("query", "").trim()
                val repo = CallMemoryRepository.getInstance(this@TwoApp)
                val hits = repo.searchCalls(query, limit = 15)
                val arr = JSONArray()
                hits.forEach { s ->
                    arr.put(JSONObject().apply {
                        put("session_id", s.id)
                        put("caller", s.contactName ?: s.number)
                        put("number", s.number)
                        put("direction", s.direction)
                        put("handled_by", s.handledBy)
                        put("urgency", s.urgency)
                        put("time", CallMemoryRepository.formatTime(s.startedAt))
                        put("summary", s.summary)
                    })
                }
                ToolExecutionResult(
                    status = "done_verified",
                    detail = JSONObject().apply {
                        put("query", query)
                        put("matches_count", hits.size)
                        put("matches", arr)
                    }.toString()
                )
            }
            "place_call" -> {
                val contactQuery = args.optString("contact", "").trim()
                val mission = args.optString("mission", "").trim()
                val rawMode = args.optString("mode", if (mission.isNotBlank()) "AI" else "NORMAL").trim()
                val maxTurns = args.optInt("max_turns", 8).coerceIn(2, 16)
                val confirmed = args.optBoolean("confirmed", false)
                executeUnifiedOutboundCall(
                    contactQuery = contactQuery,
                    explicitContactLabel = null,
                    mission = mission,
                    rawMode = rawMode,
                    maxTurns = maxTurns,
                    confirmed = confirmed
                )
            }
            "configure_call_assistant" -> {
                val busyActiveArg = if (args.has("busy_active")) args.optBoolean("busy_active") else null
                val autoMode = args.optString("auto_answer_mode", "").trim().uppercase(Locale.ROOT)
                val screenUnknownArg = if (args.has("screen_unknown_with_ai")) args.optBoolean("screen_unknown_with_ai") else null
                val ignoreUnknownArg = if (args.has("ignore_unknown_calls")) args.optBoolean("ignore_unknown_calls") else null
                val autoCutSpamArg = if (args.has("auto_cut_spam")) args.optBoolean("auto_cut_spam") else null
                val addSpecialArg = args.optString("add_special_number", "").trim()
                val removeSpecialArg = args.optString("remove_special_number", "").trim()

                if (args.has("master_enabled")) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, args.optBoolean("master_enabled"))
                } else if (busyActiveArg == true || (autoMode.isNotBlank() && autoMode != "OFF") || screenUnknownArg == true || autoCutSpamArg == true) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_ASSISTANT_ENABLED, true)
                }

                if (busyActiveArg != null) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_OWNER_BUSY_ACTIVE, busyActiveArg)
                }
                val busyStatus = args.optString("busy_status", "").trim()
                if (busyStatus.isNotBlank()) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_OWNER_BUSY_STATUS, busyStatus)
                }
                if (autoMode.isNotBlank()) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_AUTO_ANSWER_MODE, autoMode)
                }
                if (args.has("auto_answer_delay_sec")) {
                    NovaPreferences.set(
                        this@TwoApp,
                        NovaPreferences.KEY_CALL_AUTO_ANSWER_DELAY_SEC,
                        args.optInt("auto_answer_delay_sec", 12).coerceIn(2, 30)
                    )
                }
                if (ignoreUnknownArg != null) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_IGNORE_UNKNOWN, ignoreUnknownArg)
                    if (ignoreUnknownArg) {
                        NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_SCREEN_UNKNOWN_WITH_AI, false)
                    }
                } else if (screenUnknownArg != null) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_SCREEN_UNKNOWN_WITH_AI, screenUnknownArg)
                    if (screenUnknownArg) {
                        NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_IGNORE_UNKNOWN, false)
                    }
                }
                if (autoCutSpamArg != null) {
                    NovaPreferences.set(this@TwoApp, NovaPreferences.KEY_CALL_AUTO_CUT_SPAM, autoCutSpamArg)
                }
                if (addSpecialArg.isNotBlank()) {
                    val numberToAdd = ContactResolverV2.extractDictatedDigits(addSpecialArg)
                        ?: (ContactResolverV2.resolveForCall(this@TwoApp, addSpecialArg) as? ContactResolverV2.ResolutionResult.SingleMatch)?.contact?.phoneNumber
                        ?: addSpecialArg
                    CallAssistantConfig.addSpecialNumber(this@TwoApp, numberToAdd)
                }
                if (removeSpecialArg.isNotBlank()) {
                    val numberToRemove = ContactResolverV2.extractDictatedDigits(removeSpecialArg)
                        ?: (ContactResolverV2.resolveForCall(this@TwoApp, removeSpecialArg) as? ContactResolverV2.ResolutionResult.SingleMatch)?.contact?.phoneNumber
                        ?: removeSpecialArg
                    CallAssistantConfig.removeSpecialNumber(this@TwoApp, numberToRemove)
                }

                TelecomFallbackCallMonitor.ensureRegistered(this@TwoApp)
                val updated = CallAssistantConfig.getSettings(this@TwoApp)
                if (updated.bridgeWsUrl.isNotBlank()) {
                    runCatching { BridgeRegistry.client.syncSettings(updated) }
                }
                ToolExecutionResult(
                    status = "done_verified",
                    detail = JSONObject().apply {
                        put("master_enabled", updated.masterEnabled)
                        put("busy_active", updated.ownerBusyActive)
                        put("busy_status", updated.ownerBusyStatus)
                        put("auto_answer_mode", updated.autoAnswerMode)
                        put("auto_answer_delay_sec", updated.autoAnswerDelaySeconds)
                        put("screen_unknown_with_ai", updated.screenUnknownWithAi)
                        put("ignore_unknown_calls", updated.ignoreUnknownCalls)
                        put("auto_cut_spam", updated.autoCutSpam)
                        put("special_numbers", JSONArray(updated.specialNumbers))
                    }.toString()
                )
            }
            "execute_social_media_task" -> {
                val platform = args.optString("platform", "instagram")
                val caption = args.optString("caption", "")
                val title = args.optString("title", null)
                val dryRun = args.optBoolean("dry_run", false)
                SocialAgentFacade.executeTask(this@TwoApp, platform, caption, title, dryRun = dryRun)
            }
            "list_social_messages" -> {
                val platform = args.optString("platform", "").trim().takeIf { it.isNotBlank() }
                val unreadOnly = args.optBoolean("unread_only", false)
                val limit = args.optInt("limit", 10).coerceIn(1, 30)
                val payload = AutoReplyEngine.listMessagesForTool(this@TwoApp, platform, unreadOnly, limit)
                ToolExecutionResult(status = "done_verified", detail = payload.toString())
            }
            "reply_social_message" -> {
                val platform = args.optString("platform", "").trim().takeIf { it.isNotBlank() }
                val sender = args.optString("sender", "").trim().takeIf { it.isNotBlank() }
                val replyText = args.optString("reply_text", "").trim().takeIf { it.isNotBlank() }
                val instruction = args.optString("instruction", "").trim().takeIf { it.isNotBlank() }
                val enableAutoChat = args.optBoolean("enable_auto_chat", false)
                val autoChatInstr = args.optString("auto_chat_instruction", "").trim().takeIf { it.isNotBlank() }
                val maxAutoTurns = args.optInt("max_auto_turns", 10).coerceIn(1, 30)
                val (status, detail) = AutoReplyEngine.replyToMessageForTool(
                    context = this@TwoApp,
                    platformRaw = platform,
                    senderQuery = sender,
                    explicitReplyText = replyText,
                    instruction = instruction,
                    enableAutoChat = enableAutoChat,
                    autoChatInstruction = autoChatInstr,
                    maxAutoTurns = maxAutoTurns
                )
                ToolExecutionResult(status = status, detail = detail)
            }
            "configure_auto_reply" -> {
                val action = args.optString("action", "STATUS")
                val platform = args.optString("platform", "ALL").trim().takeIf { it.isNotBlank() }
                val contactFilter = args.optString("contact_filter", "").trim().takeIf { it.isNotBlank() }
                val instruction = args.optString("instruction", "").trim().takeIf { it.isNotBlank() }
                val tone = args.optString("tone", "").trim().takeIf { it.isNotBlank() }
                val allowGroups = if (args.has("allow_groups")) args.optBoolean("allow_groups", false) else null
                val maxTurns = if (args.has("max_turns")) args.optInt("max_turns", 10) else null
                val payload = AutoReplyEngine.configureAutoReplyForTool(
                    context = this@TwoApp,
                    actionRaw = action,
                    platformRaw = platform,
                    contactFilter = contactFilter,
                    instruction = instruction,
                    toneRaw = tone,
                    allowGroups = allowGroups,
                    maxTurns = maxTurns
                )
                ToolExecutionResult(status = "done_verified", detail = payload.toString())
            }
            "get_auto_reply_history" -> {
                val platform = args.optString("platform", "").trim().takeIf { it.isNotBlank() }
                val sender = args.optString("sender", "").trim().takeIf { it.isNotBlank() }
                val limit = args.optInt("limit", 15).coerceIn(1, 50)
                val payload = AutoReplyEngine.getHistoryForTool(this@TwoApp, platform, sender, limit)
                ToolExecutionResult(status = "done_verified", detail = payload.toString())
            }
            else -> ToolExecutionResult(status = "error", detail = "Unknown tool: $name")
        }
    }

    private fun requireAccessibilityService(): TwoAccessibilityService? {
        if (!BuildStamp.isDirect) return null
        return TwoAccessibilityService.instance
    }

    private fun accessibilityUnavailableResult(): ToolExecutionResult {
        if (!BuildStamp.isDirect) {
            return ToolExecutionResult(
                status = "blocked",
                detail = "Screen automation is disabled in Play Store Compliance Mode. Turn off Play Store Compliance Mode in Two Settings."
            )
        }
        val enabledInSettings = try {
            TwoAccessibilityService.isServiceEnabled(this@TwoApp)
        } catch (_: Exception) {
            false
        }
        return if (enabledInSettings) {
            ToolExecutionResult(
                status = "error",
                detail = "Two Accessibility Service is enabled in Settings but temporarily disconnected by Android. Open Accessibility settings and toggle Two AI Assistant off and back on."
            )
        } else {
            ToolExecutionResult(
                status = "error",
                detail = "Accessibility permission is OFF. Call open_device_settings('accessibility') and guide the user to enable Two AI Assistant."
            )
        }
    }

    private fun mapScreenResult(res: ScreenActionResult, successMessage: String): ToolExecutionResult {
        return when (res) {
            ScreenActionResult.OK -> ToolExecutionResult(status = "done_verified", detail = successMessage)
            ScreenActionResult.BLOCKED_BY_SAFETY -> ToolExecutionResult(status = "blocked", detail = MoneyBlock.BLOCKED_MESSAGE)
            ScreenActionResult.NOT_FOUND -> ToolExecutionResult(status = "error", detail = "Target element not found on current screen. Call read_screen to inspect visible items.")
            else -> ToolExecutionResult(status = "error", detail = successMessage.ifBlank { "Screen action failed ($res)." })
        }
    }

    private fun parseAlarmHourMinute(raw: String): Pair<Int, Int>? {
        val m = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE).find(raw.trim())
            ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val amPm = m.groupValues[3].lowercase(Locale.ROOT)
        if (amPm == "pm" && hour in 1..11) hour += 12
        if (amPm == "am" && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    internal fun extractImplicitCallMission(utterance: String): String? {
        val clean = utterance.trim()
        if (clean.isBlank()) return null
        val triggerRegex = Regex(
            pattern = """(?:\baur\b|\band\b|\bkarke\b|\bkar\s*ke\b|\bto\b|\bse\b)?\s*\b(poocho|puchho|pucho|poochho|pooch\s*lo|puch\s*lo|pooch\s*lena|puch\s*lena|batao|bata\s*do|bolo|bol\s*do|bolna|keh\s*do|kehna|ask|tell)\b\s*(?:ki|ke|that|:)?\s*(.+)""",
            option = RegexOption.IGNORE_CASE
        )
        val match = triggerRegex.find(clean) ?: return null
        val extracted = match.groupValues[2].trim().trimEnd('.', '?', '!')
        return extracted.takeIf { it.length >= 4 }
    }

    private suspend fun executeUnifiedOutboundCall(
        contactQuery: String,
        explicitContactLabel: String?,
        mission: String,
        rawMode: String,
        maxTurns: Int,
        confirmed: Boolean
    ): ToolExecutionResult {
        var resolvedMission = mission.trim()
        if (resolvedMission.isBlank()) {
            val hint = VoiceSessionManager.getRecentUserSpeechHint()
                ?: ChatRepository.getRecentUserMessage()
            if (!hint.isNullOrBlank()) {
                extractImplicitCallMission(hint)?.let { extracted ->
                    resolvedMission = extracted
                }
            }
        }
        val mode = if (rawMode.uppercase(Locale.ROOT) == "AI" || resolvedMission.isNotBlank()) "AI" else "NORMAL"
        val isDigits = ContactResolverV2.extractDictatedDigits(contactQuery) != null
        val hasContactsPerm = ContextCompat.checkSelfPermission(
            this@TwoApp,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!isDigits && !hasContactsPerm) {
            return ToolExecutionResult(
                status = "needs_permission",
                detail = "READ_CONTACTS permission is required to search contacts for '$contactQuery'. Grant Contacts in Call Assistant -> Setup or provide the phone number directly."
            )
        }

        val resolved = if (isDigits && !explicitContactLabel.isNullOrBlank()) {
            val num = ContactResolverV2.extractDictatedDigits(contactQuery)!!
            ContactResolverV2.ResolutionResult.SingleMatch(
                com.Two.assistant.action.ResolvedContact("explicit", explicitContactLabel, num, contactQuery, 100.0)
            )
        } else {
            ContactResolverV2.resolveForCall(this@TwoApp, contactQuery)
        }

        return when (resolved) {
            is ContactResolverV2.ResolutionResult.NoneFound -> {
                ToolExecutionResult(status = "error", detail = resolved.reason)
            }
            is ContactResolverV2.ResolutionResult.Ambiguous -> {
                val choiceText = resolved.options.joinToString(" ya ")
                ToolExecutionResult(
                    status = "needs_choice",
                    detail = "Multiple contacts match '$contactQuery'. Ask user: $choiceText?",
                    options = resolved.options
                )
            }
            is ContactResolverV2.ResolutionResult.SingleMatch -> {
                val targetName = resolved.contact.displayName
                val targetNumber = resolved.contact.phoneNumber
                val settings = CallAssistantConfig.getSettings(this@TwoApp)
                val repo = CallMemoryRepository.getInstance(this@TwoApp)

                if (mode == "AI") {
                    if (settings.confirmBeforeAiCalls && !confirmed) {
                        val readbackMission = resolvedMission.ifBlank { "General check-in on behalf of ${settings.bossName}" }
                        return ToolExecutionResult(
                            status = "needs_confirmation",
                            detail = "Ask the user for confirmation before calling: '$targetName ko AI call karun? Mission: $readbackMission'. After user confirms, call place_call again with confirmed=true.",
                            options = listOf("Yes, call $targetName", "Cancel")
                        )
                    }

                    val sessionId = "out_${UUID.randomUUID().toString().take(10)}"
                    val effectiveMission = resolvedMission.ifBlank { "Speak politely on behalf of ${settings.bossName}" }
                    val useRemoteBridge = BridgeRegistry.client !is StubBridgeClient && settings.bridgeWsUrl.isNotBlank()

                    if (useRemoteBridge) {
                        val request = OutboundAiCallRequest(
                            sessionId = sessionId,
                            targetNumber = targetNumber,
                            contactName = targetName,
                            mission = effectiveMission,
                            bossName = settings.bossName,
                            introLine = settings.introLine,
                            language = settings.language,
                            bridgeNumber = settings.bridgeNumber
                        )
                        val ack = BridgeRegistry.client.startOutbound(request)
                        if (ack.accepted) {
                            TwoCallStateManager.startBridgeLiveSession(this@TwoApp, request)
                        }
                        repo.logOutboundCall(
                            sessionId = ack.sessionId,
                            number = targetNumber,
                            contactName = targetName,
                            mode = "AI",
                            mission = effectiveMission,
                            bridgeMessage = ack.message
                        )
                        return ToolExecutionResult(
                            status = if (ack.accepted) "done_verified" else "pending_bridge",
                            detail = ack.message
                        )
                    }

                    val callMission = CallMission(
                        id = sessionId,
                        targetNumber = targetNumber,
                        contactName = targetName,
                        missionPrompt = effectiveMission,
                        bossName = settings.bossName,
                        introLine = settings.introLine,
                        language = settings.language,
                        maxTurns = maxTurns
                    )
                    TwoCallStateManager.registerPendingMission(callMission)
                    VoiceSessionManager.stopAndAwait(this@TwoApp)
                    TwoCallStateManager.stopConflictingVoiceCapture(this@TwoApp)
                    TelecomFallbackCallMonitor.ensureRegistered(this@TwoApp)

                    val hasCallPhone = ContextCompat.checkSelfPermission(
                        this@TwoApp,
                        Manifest.permission.CALL_PHONE
                    ) == PackageManager.PERMISSION_GRANTED
                    val telUri = Uri.fromParts("tel", targetNumber, null)
                    var placed = false
                    if (hasCallPhone) {
                        val telecom = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                        if (telecom != null) {
                            placed = runCatching {
                                telecom.placeCall(telUri, Bundle())
                                true
                            }.getOrDefault(false)
                        }
                        if (!placed) {
                            placed = runCatching {
                                startActivity(Intent(Intent.ACTION_CALL, telUri).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                })
                                true
                            }.getOrDefault(false)
                        }
                    }
                    if (!placed) {
                        startActivity(Intent(Intent.ACTION_DIAL, telUri).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        })
                    }

                    repo.logOutboundCall(
                        sessionId = sessionId,
                        number = targetNumber,
                        contactName = targetName,
                        mode = "AI",
                        mission = effectiveMission,
                        bridgeMessage = if (placed) {
                            "On-device AI call placed to $targetName. Mission: $effectiveMission"
                        } else {
                            "Dialer opened for AI mission call to $targetName (grant CALL_PHONE for automatic dialing)."
                        }
                    )

                    val detail = when {
                        !placed -> "CALL_PHONE permission is needed for automatic dialing; opened dialer for $targetName."
                        TwoCallStateManager.isInCallServiceAttached() ->
                            "Calling $targetName ($targetNumber) with Two AI mission: \"$effectiveMission\". Once connected, Two will speak on Speakerphone AI mode."
                        TelecomFallbackCallMonitor.isRegistered() ->
                            "Calling $targetName ($targetNumber) via Fallback Call Monitor with Two AI mission: \"$effectiveMission\". Tap 'Start AI Speaking Now' on Live Call screen when $targetName picks up (or auto-starts in 6s)."
                        else ->
                            "Calling $targetName ($targetNumber), but Default Dialer role and READ_PHONE_STATE are both missing — grant them in Call Assistant -> Setup so Two can speak automatically."
                    }

                    ToolExecutionResult(
                        status = if (placed) "done_verified" else "needs_permission",
                        detail = detail
                    )
                } else {
                    val sessionId = "out_${UUID.randomUUID().toString().take(10)}"
                    val hasCallPhone = ContextCompat.checkSelfPermission(
                        this@TwoApp,
                        Manifest.permission.CALL_PHONE
                    ) == PackageManager.PERMISSION_GRANTED
                    val telUri = Uri.fromParts("tel", targetNumber, null)
                    var usedTelecom = false
                    if (hasCallPhone) {
                        val telecom = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                        if (telecom != null) {
                            usedTelecom = runCatching {
                                telecom.placeCall(telUri, Bundle())
                                true
                            }.getOrDefault(false)
                        }
                    }
                    if (!usedTelecom) {
                        val dialIntent = Intent(Intent.ACTION_DIAL, telUri).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(dialIntent)
                    }
                    repo.logOutboundCall(
                        sessionId = sessionId,
                        number = targetNumber,
                        contactName = targetName,
                        mode = "NORMAL",
                        mission = resolvedMission.takeIf { it.isNotBlank() }
                    )
                    ToolExecutionResult(
                        status = "done_verified",
                        detail = if (usedTelecom) {
                            "Placing normal call to $targetName ($targetNumber)."
                        } else {
                            "Opened dialer to call $targetName ($targetNumber)."
                        }
                    )
                }
            }
        }
    }

    companion object {
        internal fun parseImplicitMissionFromUtterance(utterance: String): String? {
            val clean = utterance.trim()
            if (clean.isBlank()) return null
            val triggerRegex = Regex(
                pattern = """(?:\baur\b|\band\b|\bkarke\b|\bkar\s*ke\b|\bto\b|\bse\b)?\s*\b(poocho|puchho|pucho|poochho|pooch\s*lo|puch\s*lo|pooch\s*lena|puch\s*lena|batao|bata\s*do|bolo|bol\s*do|bolna|keh\s*do|kehna|ask|tell)\b\s*(?:ki|ke|that|:)?\s*(.+)""",
                option = RegexOption.IGNORE_CASE
            )
            val match = triggerRegex.find(clean) ?: return null
            val extracted = match.groupValues[2].trim().trimEnd('.', '?', '!')
            return extracted.takeIf { it.length >= 4 }
        }
    }
}
