package com.Two.assistant.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fallback telephony state monitor so Two's Auto-Answer, Outbound AI Missions,
 * LiveCallActivity UI, and Speakerphone AI work even when OEM restrictions or user choice
 * prevent Two from holding RoleManager.ROLE_DIALER (InCallService).
 *
 * When TwoInCallService IS attached (ROLE_DIALER held), this monitor stays passive so
 * TwoInCallService remains the single source of truth.
 */
object TelecomFallbackCallMonitor {
    private const val TAG = "TelecomFallbackMonitor"

    private val registered = AtomicBoolean(false)

    @Volatile
    private var api31Callback: Any? = null

    @Volatile
    private var legacyListener: Any? = null

    fun isRegistered(): Boolean = registered.get()

    @SuppressLint("MissingPermission")
    fun ensureRegistered(context: Context) {
        val appCtx = context.applicationContext
        val hasPhoneState = ContextCompat.checkSelfPermission(
            appCtx,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return
        if (registered.get()) return

        val tm = appCtx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleTelephonyState(appCtx, state, incomingNumber = null)
                    }
                }
                tm.registerTelephonyCallback(appCtx.mainExecutor, cb)
                api31Callback = cb
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleTelephonyState(appCtx, state, incomingNumber = phoneNumber)
                    }
                }
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                legacyListener = listener
            }
            registered.set(true)
            Log.i(TAG, "Registered fallback call state monitor")
        }.onFailure { err ->
            Log.w(TAG, "Failed registering fallback call state monitor: ${err.message}")
        }
    }

    private fun handleTelephonyState(context: Context, state: Int, incomingNumber: String?) {
        // If TwoInCallService is actively bound as Default Dialer, avoid duplicate handling.
        if (TwoCallStateManager.isInCallServiceAttached()) return

        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                TwoCallStateManager.onFallbackIncomingRinging(context, incomingNumber.orEmpty())
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                TwoCallStateManager.onFallbackCallOffhook(context)
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                TwoCallStateManager.onFallbackCallEnded(context)
            }
        }
    }
}
