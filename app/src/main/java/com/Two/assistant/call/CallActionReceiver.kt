package com.Two.assistant.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class CallActionReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        when (action) {
            ACTION_MARK_READ -> {
                if (notificationId != -1) nm?.cancel(notificationId)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        CallMemoryRepository.getInstance(context).markMessagesRead(sessionId.ifBlank { null })
                    } finally {
                        pending.finish()
                    }
                }
            }

            ACTION_CALL_BACK -> {
                if (notificationId != -1) nm?.cancel(notificationId)
                val number = intent.getStringExtra(EXTRA_NUMBER).orEmpty().trim()
                if (number.isBlank()) return

                val hasCallPhone = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CALL_PHONE
                ) == PackageManager.PERMISSION_GRANTED

                val uri = Uri.fromParts("tel", number, null)
                if (hasCallPhone) {
                    val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                    val placedViaTelecom = runCatching {
                        if (tm != null) {
                            tm.placeCall(uri, null)
                            true
                        } else false
                    }.getOrDefault(false)

                    if (!placedViaTelecom) {
                        val callIntent = Intent(Intent.ACTION_CALL, uri).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(callIntent) }
                    }
                } else {
                    val dialIntent = Intent(Intent.ACTION_DIAL, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(dialIntent) }
                }
            }
            ACTION_ANSWER_CALL -> {
                CallNotificationHelper.cancelIncomingCallNotification(context)
                TwoCallStateManager.answerCall(asAi = false, context = context.applicationContext)
            }

            ACTION_ANSWER_AI_CALL -> {
                CallNotificationHelper.cancelIncomingCallNotification(context)
                TwoCallStateManager.answerCall(asAi = true, context = context.applicationContext)
            }

            ACTION_DECLINE_CALL -> {
                CallNotificationHelper.cancelIncomingCallNotification(context)
                CallNotificationHelper.cancelOngoingCallNotification(context)
                TwoCallStateManager.rejectOrHangupCall(context.applicationContext)
            }

            ACTION_TAKE_OVER_CALL -> {
                TwoCallStateManager.takeOverCall(context.applicationContext)
            }

            ACTION_START_AI_NOW -> {
                TwoCallStateManager.startAiOnActiveCall(context.applicationContext)
            }
        }
    }

    companion object {
        const val ACTION_MARK_READ = "com.Two.assistant.call.ACTION_MARK_READ"
        const val ACTION_CALL_BACK = "com.Two.assistant.call.ACTION_CALL_BACK"
        const val ACTION_ANSWER_CALL = "com.Two.assistant.call.ACTION_ANSWER_CALL"
        const val ACTION_ANSWER_AI_CALL = "com.Two.assistant.call.ACTION_ANSWER_AI_CALL"
        const val ACTION_DECLINE_CALL = "com.Two.assistant.call.ACTION_DECLINE_CALL"
        const val ACTION_TAKE_OVER_CALL = "com.Two.assistant.call.ACTION_TAKE_OVER_CALL"
        const val ACTION_START_AI_NOW = "com.Two.assistant.call.ACTION_START_AI_NOW"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_NUMBER = "number"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
