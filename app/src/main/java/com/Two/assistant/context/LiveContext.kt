package com.Two.assistant.context

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import com.Two.assistant.BuildStamp
import com.Two.assistant.agent.TwoAccessibilityService
import com.Two.assistant.agent.TwoNotificationListenerService
import com.Two.assistant.autoreply.AutoReplyThreadStore
import com.Two.assistant.sentiment.SentimentStateManager
import com.Two.assistant.vision.VisionStateManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object LiveContext {
    fun getInternetStatusSummary(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "UNKNOWN"
            val network = cm.activeNetwork ?: return "OFFLINE (No active network)"
            val caps = cm.getNetworkCapabilities(network) ?: return "OFFLINE"
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (!hasInternet) return "OFFLINE"
            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Network"
            }
            "ONLINE via $transport"
        } catch (_: Exception) {
            "ONLINE"
        }
    }

    fun isInternetOnline(context: Context): Boolean {
        return getInternetStatusSummary(context).startsWith("ONLINE")
    }

    fun buildContextBlock(
        context: Context,
        personaName: String = "Pearl",
        userName: String = "",
        liveInternetEnabled: Boolean = true
    ): String {
        val now = Date()
        val timeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())
        val dateFormat = SimpleDateFormat("EEEE, MMMM dd, yyyy", Locale.getDefault())
        val tz = TimeZone.getDefault().displayName

        val currentTime = timeFormat.format(now)
        val currentDate = dateFormat.format(now)

        val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { filter ->
            context.registerReceiver(null, filter)
        }
        val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else 100

        val internetStatus = getInternetStatusSummary(context)
        val webGroundingStatus = if (liveInternetEnabled && internetStatus.startsWith("ONLINE")) {
            "CONNECTED & READY (web_search, get_live_updates, fetch_page available for real-time info)"
        } else if (!liveInternetEnabled) {
            "PAUSED IN SETTINGS"
        } else {
            "DEVICE OFFLINE"
        }

        val a11yConnected = TwoAccessibilityService.isConnected()
        val a11yEnabled = try { TwoAccessibilityService.isServiceEnabled(context) } catch (_: Exception) { false }
        val a11yStatus = when {
            a11yConnected -> "CONNECTED (read_screen, click_on_screen, type_on_screen, scroll_screen, tap_coordinates, navigate_phone READY)"
            a11yEnabled -> "ENABLED_RECONNECTING (try check_permissions_status or ask user to toggle Accessibility)"
            else -> "DISABLED (call open_device_settings('accessibility') if screen control is needed)"
        }
        val notifStatus = if (TwoNotificationListenerService.isConnected) "CONNECTED" else "DISABLED"
        val capturedSocialCount = AutoReplyThreadStore.listThreads(limit = 20).size
        val currentPkg = TwoAccessibilityService.lastActivePackage ?: "unknown"
        val visionSummary = VisionStateManager.buildVisionContextSummary(context)
        val sentimentSnap = SentimentStateManager.snapshot.value
        val empathySnap = SentimentStateManager.empathyDirective.value

        val userLine = if (userName.isNotBlank()) "\n        User Name: $userName" else ""

        return """
        Current Time: $currentTime
        Current Date: $currentDate
        Timezone: $tz
        Locale: ${Locale.getDefault().displayName}
        Device Battery: $batteryPct%
        Internet Connection: $internetStatus
        Live Web Grounding: $webGroundingStatus
        Active Persona: $personaName$userLine
        Conversation Emotional Tone: ${sentimentSnap.tone.displayName} (${empathySnap.responseGoal} — ${empathySnap.subtextNote})
        Voice Pacing Cue: ${empathySnap.voiceDeliveryNote}
        $visionSummary
        Automation Flavor: ${BuildStamp.currentFlavor.uppercase(Locale.ROOT)}
        Accessibility Automation: $a11yStatus
        Notification Access: $notifStatus ($capturedSocialCount captured Instagram/Facebook/WhatsApp thread(s) ready)
        Last Foreground Package: $currentPkg
        """.trimIndent()
    }
}
