package com.Two.assistant.wake

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.Two.assistant.MainActivity
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.data.dataStore
import com.Two.assistant.voice.VoiceSessionManager
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class WakeService : Service() {
    companion object {
        const val CHANNEL_ID = "two_wake_channel"
        const val NOTIFICATION_ID = 2002
        const val ACTION_STOP = "com.Two.assistant.ACTION_STOP_WAKE"
    }

    private val engine = SimpleOnDeviceWakeEngine()
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var listenJob: Job? = null
    @Volatile
    private var audioRecord: AudioRecord? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                try {
                    NovaPreferences.set(applicationContext, NovaPreferences.KEY_WAKE_WORD_ENABLED, false)
                } catch (_: Exception) {}
                stopCapture()
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startWakeLoop()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startWakeLoop() {
        listenJob?.cancel()
        stopCapture()

        engine.start {
            // Stop wake capture immediately so VoiceSessionManager owns the mic cleanly
            stopCapture()
            VoiceSessionManager.start(applicationContext)
            stopSelf()
        }

        listenJob = serviceScope.launch {
            try {
                val prefs = applicationContext.dataStore.data.first()
                val sensitivity = prefs[NovaPreferences.KEY_WAKE_SENSITIVITY] ?: 0.5f
                engine.setSensitivity(sensitivity)
            } catch (_: Exception) {}

            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                stopSelf()
                return@launch
            }
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 2048)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                stopSelf()
                return@launch
            }
            audioRecord = rec
            rec.startRecording()

            val buffer = ByteArray(1024)
            while (isActive && engine.isListening) {
                if (VoiceSessionManager.isActive.value) {
                    delay(250L)
                    continue
                }
                val read = rec.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val rms = computeRms(buffer, read)
                    engine.processPcmChunk(buffer.copyOfRange(0, read), rms)
                }
            }
        }
    }

    private fun computeRms(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        val shorts = ShortArray(length / 2)
        ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        var sum = 0.0
        for (s in shorts) {
            val v = s / 32768.0
            sum += v * v
        }
        return sqrt(sum / shorts.size).toFloat().coerceIn(0f, 1f)
    }

    private fun stopCapture() {
        engine.stop()
        listenJob?.cancel()
        listenJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {}
        try {
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null
    }

    override fun onDestroy() {
        stopCapture()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Two Wake Word Listener",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Listens for 'Hey Two' hands-free wake phrase"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, WakeService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Two is ready: say Hey Two")
            .setContentText("Hands-free voice wake active")
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Turn Off", stopPending)
            .setOngoing(true)
            .build()
    }
}

