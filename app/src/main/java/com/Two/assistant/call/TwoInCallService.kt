package com.Two.assistant.call

import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.util.Log
import com.Two.assistant.ui.screens.call.LiveCallActivity

/**
 * Full Android Telecom InCallService enabling Two AI to serve as Default Dialer (ROLE_DIALER),
 * answer/manage incoming & outgoing calls, route speakerphone audio, and drive the LiveCallActivity UI.
 */
class TwoInCallService : InCallService() {

    private val callCallbacks = mutableMapOf<Call, Call.Callback>()

    override fun onCreate() {
        super.onCreate()
        TwoCallStateManager.attachInCallService(this)
    }

    override fun onDestroy() {
        TwoCallStateManager.attachInCallService(null)
        callCallbacks.forEach { (call, cb) ->
            runCatching { call.unregisterCallback(cb) }
        }
        callCallbacks.clear()
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        TwoCallStateManager.attachInCallService(this)
        TwoCallStateManager.onCallAdded(applicationContext, call)

        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                super.onStateChanged(call, state)
                TwoCallStateManager.onCallStateChanged(applicationContext, call, state)
                if (state != Call.STATE_RINGING) {
                    CallNotificationHelper.cancelIncomingCallNotification(applicationContext)
                }
            }

            override fun onDetailsChanged(call: Call, details: Call.Details) {
                super.onDetailsChanged(call, details)
                val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    details.state
                } else {
                    @Suppress("DEPRECATION")
                    call.state
                }
                TwoCallStateManager.onCallStateChanged(applicationContext, call, state)
            }
        }
        callCallbacks[call] = callback
        call.registerCallback(callback)

        val currentState = TwoCallStateManager.liveCall.value
        if (currentState != null) {
            if (currentState.phase == LiveCallPhase.RINGING) {
                CallNotificationHelper.notifyIncomingCall(applicationContext, currentState)
            } else {
                CallNotificationHelper.notifyOngoingCall(applicationContext, currentState)
            }
        }

        // Launch LiveCallActivity so the user immediately sees live transcript & Take Over controls
        runCatching {
            val intent = Intent(this, LiveCallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Could not auto-launch LiveCallActivity: ${err.message}")
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        callCallbacks.remove(call)?.let { cb ->
            runCatching { call.unregisterCallback(cb) }
        }
        CallNotificationHelper.cancelIncomingCallNotification(applicationContext)
        CallNotificationHelper.cancelOngoingCallNotification(applicationContext)
        TwoCallStateManager.onCallRemoved(applicationContext, call)
    }

    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        TwoCallStateManager.onAudioStateChanged(audioState)
    }

    companion object {
        private const val TAG = "TwoInCallService"
    }
}
