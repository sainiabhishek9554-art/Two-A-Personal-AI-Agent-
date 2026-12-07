package com.Two.assistant.forge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.Two.assistant.MainActivity
import com.example.R

class ForgeBuildService : Service() {
    companion object {
        const val CHANNEL_ID = "two_forge_channel"
        const val NOTIFICATION_ID = 2003
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prompt = intent?.getStringExtra("prompt") ?: "Generating website"
        val notification = buildNotification(prompt)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Website Forge Builds",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows live progress while building interactive 3D websites"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(prompt: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra("route", "forge")
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Building your website")
            .setContentText(prompt)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentIntent(openPending)
            .setProgress(100, 45, true)
            .setOngoing(true)
            .build()
    }
}
