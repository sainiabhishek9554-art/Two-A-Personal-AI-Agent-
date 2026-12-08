package com.Two.assistant.agent

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.Two.assistant.autoreply.AutoReplyEngine
import java.util.concurrent.ConcurrentLinkedQueue

class TwoNotificationListenerService : NotificationListenerService() {
    companion object {
        data class NotificationItem(
            val packageName: String,
            val title: String,
            val text: String,
            val timestamp: Long
        )

        val recentNotifications = ConcurrentLinkedQueue<NotificationItem>()
        @Volatile
        var isConnected: Boolean = false
            private set
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
    }

    override fun onListenerDisconnected() {
        isConnected = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn?.notification ?: return
        val extras = n.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString() ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        val pkg = sbn.packageName ?: ""

        if (title.isNotBlank() || text.isNotBlank()) {
            recentNotifications.add(NotificationItem(pkg, title, text, System.currentTimeMillis()))
            while (recentNotifications.size > 30) {
                recentNotifications.poll()
            }
        }

        try {
            AutoReplyEngine.onIncomingNotification(applicationContext, sbn)
        } catch (_: Throwable) {
        }
    }
}
