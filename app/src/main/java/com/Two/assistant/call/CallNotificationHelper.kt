package com.Two.assistant.call

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.Two.assistant.MainActivity
import com.example.R

object CallNotificationHelper {
    const val CHANNEL_URGENT = "two_calls_urgent"
    const val CHANNEL_NORMAL = "two_calls_normal"
    const val EXTRA_OPEN_ROUTE = "open_route"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val urgentChannel = NotificationChannel(
            CHANNEL_URGENT,
            "Urgent AI Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority alerts when Two handles an urgent call for you."
            enableVibration(true)
        }

        val normalChannel = NotificationChannel(
            CHANNEL_NORMAL,
            "AI Call Summaries",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Summaries and messages taken by Two when you miss or forward calls."
        }

        nm.createNotificationChannel(urgentChannel)
        nm.createNotificationChannel(normalChannel)
    }

    fun notifyCallResult(context: Context, detail: CallSessionDetail) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val session = detail.session
        val callerLabel = session.contactName?.takeIf { it.isNotBlank() } ?: session.number
        val isUrgent = session.urgency.equals(CallUrgency.URGENT, ignoreCase = true)
        val channelId = if (isUrgent) CHANNEL_URGENT else CHANNEL_NORMAL
        val notificationId = session.id.hashCode().let { if (it == 0) 4021 else kotlin.math.abs(it) }

        val transcriptRoute = "call_transcript/${session.id}"
        val transcriptIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_ROUTE, transcriptRoute)
        }
        val transcriptPending = PendingIntent.getActivity(
            context,
            notificationId + 1,
            transcriptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callBackIntent = Intent(context, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_CALL_BACK
            putExtra(CallActionReceiver.EXTRA_SESSION_ID, session.id)
            putExtra(CallActionReceiver.EXTRA_NUMBER, session.number)
            putExtra(CallActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val callBackPending = PendingIntent.getBroadcast(
            context,
            notificationId + 2,
            callBackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val markReadIntent = Intent(context, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_MARK_READ
            putExtra(CallActionReceiver.EXTRA_SESSION_ID, session.id)
            putExtra(CallActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val markReadPending = PendingIntent.getBroadcast(
            context,
            notificationId + 3,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isUrgent) {
            "URGENT Call: $callerLabel"
        } else {
            "Two answered: $callerLabel"
        }
        val summary = session.summary.ifBlank { "Tap to view call transcript & notes." }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(transcriptPending)
            .setAutoCancel(true)
            .setCategory(if (isUrgent) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (isUrgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .addAction(0, "Call back", callBackPending)
            .addAction(0, "Mark read", markReadPending)
            .addAction(0, "Transcript", transcriptPending)

        if (isUrgent) {
            val canFullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                nm.canUseFullScreenIntent()
            if (canFullScreen) {
                builder.setFullScreenIntent(transcriptPending, true)
            }
        }

        nm.notify(notificationId, builder.build())
    }
}
