package com.Two.assistant.call

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.Two.assistant.MainActivity
import com.Two.assistant.ui.screens.call.LiveCallActivity
import com.example.R

object CallNotificationHelper {
    const val CHANNEL_URGENT = "two_calls_urgent"
    const val CHANNEL_NORMAL = "two_calls_normal"
    const val CHANNEL_INCOMING_RING = "two_calls_incoming_ring"
    const val EXTRA_OPEN_ROUTE = "open_route"
    private const val INCOMING_NOTIFICATION_ID = 94810
    private const val ONGOING_NOTIFICATION_ID = 94819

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

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val ringChannel = NotificationChannel(
            CHANNEL_INCOMING_RING,
            "Incoming Phone Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Ringing alerts for Two AI Default Dialer incoming calls."
            enableVibration(true)
            setSound(
                ringtoneUri,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        nm.createNotificationChannel(urgentChannel)
        nm.createNotificationChannel(normalChannel)
        nm.createNotificationChannel(ringChannel)
    }

    fun notifyOngoingCall(context: Context, state: LiveCallUiState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val liveIntent = Intent(context, LiveCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        val livePending = PendingIntent.getActivity(
            context,
            ONGOING_NOTIFICATION_ID + 1,
            liveIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hangupPending = PendingIntent.getBroadcast(
            context,
            ONGOING_NOTIFICATION_ID + 2,
            Intent(context, CallActionReceiver::class.java).apply { action = CallActionReceiver.ACTION_DECLINE_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val takeoverPending = PendingIntent.getBroadcast(
            context,
            ONGOING_NOTIFICATION_ID + 3,
            Intent(context, CallActionReceiver::class.java).apply { action = CallActionReceiver.ACTION_TAKE_OVER_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (state.isAiControlling) {
            "Two AI Call: ${state.displayTitle}"
        } else {
            "Ongoing Call: ${state.displayTitle}"
        }
        val subtitle = state.mission?.missionPrompt ?: state.statusNote.ifBlank { state.number }

        val builder = NotificationCompat.Builder(context, CHANNEL_NORMAL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(livePending)
            .addAction(0, "End Call", hangupPending)

        if (state.isAiControlling) {
            builder.addAction(0, "Take Over", takeoverPending)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm.canUseFullScreenIntent()) {
            builder.setFullScreenIntent(livePending, true)
        }

        nm.notify(ONGOING_NOTIFICATION_ID, builder.build())
    }

    fun cancelOngoingCallNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(ONGOING_NOTIFICATION_ID)
    }

    fun notifyIncomingCall(context: Context, state: LiveCallUiState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val fullScreenIntent = Intent(context, LiveCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        val fullScreenPending = PendingIntent.getActivity(
            context,
            INCOMING_NOTIFICATION_ID + 1,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerPending = PendingIntent.getBroadcast(
            context,
            INCOMING_NOTIFICATION_ID + 2,
            Intent(context, CallActionReceiver::class.java).apply { action = CallActionReceiver.ACTION_ANSWER_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerAiPending = PendingIntent.getBroadcast(
            context,
            INCOMING_NOTIFICATION_ID + 3,
            Intent(context, CallActionReceiver::class.java).apply { action = CallActionReceiver.ACTION_ANSWER_AI_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declinePending = PendingIntent.getBroadcast(
            context,
            INCOMING_NOTIFICATION_ID + 4,
            Intent(context, CallActionReceiver::class.java).apply { action = CallActionReceiver.ACTION_DECLINE_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "Incoming Call: ${state.displayTitle}"
        val subtitle = state.statusNote.ifBlank { state.number }

        val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING_RING)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPending)
            .addAction(0, "Answer", answerPending)
            .addAction(0, "Let Two Answer", answerAiPending)
            .addAction(0, "Decline", declinePending)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm.canUseFullScreenIntent()) {
            builder.setFullScreenIntent(fullScreenPending, true)
        }

        nm.notify(INCOMING_NOTIFICATION_ID, builder.build())
    }

    fun cancelIncomingCallNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(INCOMING_NOTIFICATION_ID)
    }

    fun notifyUrgentTakeoverAlert(context: Context, state: LiveCallUiState, callerSpeech: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val liveIntent = Intent(context, LiveCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            INCOMING_NOTIFICATION_ID + 10,
            liveIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_URGENT)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("URGENT CALL: ${state.displayTitle}")
            .setContentText("Caller said: $callerSpeech — Tap to Take Over Call")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Caller said: \"$callerSpeech\". Tap to open Live Call & Take Over immediately."))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .addAction(0, "Take Over Call", pending)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm.canUseFullScreenIntent()) {
            builder.setFullScreenIntent(pending, true)
        }
        nm.notify(INCOMING_NOTIFICATION_ID + 10, builder.build())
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
