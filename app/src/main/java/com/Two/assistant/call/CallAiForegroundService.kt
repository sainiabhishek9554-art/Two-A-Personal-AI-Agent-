package com.Two.assistant.call

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.Two.assistant.ui.screens.call.LiveCallActivity
import com.example.R

/**
 * Keeps a microphone-type Foreground Service alive while Two handles an active phone call,
 * ensuring Android 11–15 does not silence AudioRecord or SpeechRecognizer if the screen locks
 * or LiveCallActivity loses focus during carrier call handoffs.
 */
class CallAiForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val callerLabel = intent?.getStringExtra(EXTRA_CALLER_LABEL).orEmpty().ifBlank { "Active Call" }
        val notification = buildNotification(callerLabel)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(callerLabel: String): Notification {
        CallNotificationHelper.ensureChannels(this)
        val liveIntent = Intent(this, LiveCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            liveIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CallNotificationHelper.CHANNEL_NORMAL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Two AI Call Active")
            .setContentText("Conversing on call with $callerLabel")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()
    }

    companion object {
        private const val EXTRA_CALLER_LABEL = "caller_label"
        private const val NOTIFICATION_ID = 94831

        fun start(context: Context, callerLabel: String) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, CallAiForegroundService::class.java).apply {
                putExtra(EXTRA_CALLER_LABEL, callerLabel)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, CallAiForegroundService::class.java))
            }
        }
    }
}
