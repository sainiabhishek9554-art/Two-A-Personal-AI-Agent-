package com.Two.assistant.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String
)

data class CarrierFallbackTip(
    val carrier: String,
    val instructions: String
)

sealed class UssdDispatchResult {
    data class UssdResponse(val code: String, val responseText: String) : UssdDispatchResult()
    data class FallbackDialerOpened(val code: String, val reason: String, val usedActionCall: Boolean) : UssdDispatchResult()
    data class Error(val code: String, val message: String) : UssdDispatchResult()
}

/**
 * Pure-Kotlin GSM MMI conditional call forwarding code builder + dual-SIM USSD / dialer executor.
 */
object CallForwardingHelper {

    fun cleanBridgeNumber(raw: String): String {
        return raw.trim().filter { it.isDigit() || it == '+' }
    }

    fun normalizeDelaySeconds(seconds: Int): Int {
        val clamped = seconds.coerceIn(5, 30)
        // GSM **61* supports 5-second increments: 5, 10, 15, 20, 25, 30
        val rounded = ((clamped + 2) / 5) * 5
        return rounded.coerceIn(5, 30)
    }

    fun buildConditionalNoAnswerCode(bridgeNumber: String, delaySeconds: Int): String {
        val clean = cleanBridgeNumber(bridgeNumber)
        val delay = normalizeDelaySeconds(delaySeconds)
        require(clean.isNotEmpty()) { "Bridge number cannot be blank" }
        return "**61*$clean**$delay#"
    }

    fun buildBusyCode(bridgeNumber: String): String {
        val clean = cleanBridgeNumber(bridgeNumber)
        require(clean.isNotEmpty()) { "Bridge number cannot be blank" }
        return "**67*$clean#"
    }

    fun buildUnreachableCode(bridgeNumber: String): String {
        val clean = cleanBridgeNumber(bridgeNumber)
        require(clean.isNotEmpty()) { "Bridge number cannot be blank" }
        return "**62*$clean#"
    }

    fun buildStatusCheckCode(): String = "*#61#"

    fun buildDisableNoAnswerCode(): String = "##61#"

    fun buildDisableBusyCode(): String = "##67#"

    fun buildDisableUnreachableCode(): String = "##62#"

    fun toTelUriString(mmiCode: String): String {
        return "tel:${Uri.encode(mmiCode)}"
    }

    fun carrierFallbackTips(): List<CarrierFallbackTip> = listOf(
        CarrierFallbackTip(
            carrier = "Jio (VoLTE)",
            instructions = "Jio often blocks USSD conditional codes from apps. Open the Phone dialer directly and dial **61*<Bridge># or enable Call Forwarding -> When unanswered in Phone app -> Settings -> Calling accounts -> Jio."
        ),
        CarrierFallbackTip(
            carrier = "Airtel",
            instructions = "If *#61# fails via USSD API, use 'Dial in Phone App' or go to Phone -> Settings -> Calling accounts -> Airtel -> Call forwarding."
        ),
        CarrierFallbackTip(
            carrier = "Vi / Vodafone Idea",
            instructions = "Ensure VoLTE/4G calling is active. If USSD returns MMI connection error, dial **61*<Bridge>**<sec># manually from the native dialer."
        ),
        CarrierFallbackTip(
            carrier = "BSNL / Global GSM",
            instructions = "Use **61*<Bridge>**<sec># directly in the Phone dialer. Dual-SIM devices must choose the primary SIM before pressing Call."
        )
    )

    @SuppressLint("MissingPermission")
    fun getActiveSimSlots(context: Context): List<SimSlotInfo> {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return emptyList()

        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return emptyList()

        return runCatching {
            val activeList = subManager.activeSubscriptionInfoList.orEmpty()
            activeList.sortedBy { it.simSlotIndex }.map { info ->
                SimSlotInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex + 1,
                    displayName = info.displayName?.toString()?.takeIf { it.isNotBlank() }
                        ?: "SIM ${info.simSlotIndex + 1}",
                    carrierName = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Mobile Carrier"
                )
            }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun sendUssdOrFallback(
        context: Context,
        subscriptionId: Int?,
        mmiCode: String,
        preferDialerFallback: Boolean = false,
        onResult: (UssdDispatchResult) -> Unit
    ) {
        val hasCallPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (preferDialerFallback || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !hasCallPhone) {
            val reason = when {
                preferDialerFallback -> "Opened native dialer as requested."
                !hasCallPhone -> "CALL_PHONE not granted; opened Phone dialer with pre-filled MMI code."
                else -> "Android < 8.0 uses Phone dialer for MMI codes."
            }
            openDialerWithCode(context, mmiCode, useActionCall = false)
            onResult(UssdDispatchResult.FallbackDialerOpened(mmiCode, reason, usedActionCall = false))
            return
        }

        val baseTelephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (baseTelephony == null) {
            openDialerWithCode(context, mmiCode, useActionCall = true)
            onResult(
                UssdDispatchResult.FallbackDialerOpened(
                    code = mmiCode,
                    reason = "TelephonyManager unavailable; triggered dialer fallback.",
                    usedActionCall = true
                )
            )
            return
        }

        val scopedTelephony = if (subscriptionId != null && subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            baseTelephony.createForSubscriptionId(subscriptionId)
        } else {
            baseTelephony
        }

        val mainHandler = Handler(Looper.getMainLooper())
        try {
            scopedTelephony.sendUssdRequest(
                mmiCode,
                object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(
                        telephonyManager: TelephonyManager,
                        request: String,
                        response: CharSequence
                    ) {
                        onResult(UssdDispatchResult.UssdResponse(mmiCode, response.toString()))
                    }

                    override fun onReceiveUssdResponseFailed(
                        telephonyManager: TelephonyManager,
                        request: String,
                        failureCode: Int
                    ) {
                        val opened = openDialerWithCode(context, mmiCode, useActionCall = hasCallPhone)
                        if (opened) {
                            onResult(
                                UssdDispatchResult.FallbackDialerOpened(
                                    code = mmiCode,
                                    reason = "Carrier USSD error ($failureCode). Opened dialer fallback for SIM.",
                                    usedActionCall = hasCallPhone
                                )
                            )
                        } else {
                            onResult(
                                UssdDispatchResult.Error(
                                    code = mmiCode,
                                    message = "USSD failed with code $failureCode. Please dial $mmiCode manually."
                                )
                            )
                        }
                    }
                },
                mainHandler
            )
        } catch (t: Throwable) {
            val opened = openDialerWithCode(context, mmiCode, useActionCall = false)
            if (opened) {
                onResult(
                    UssdDispatchResult.FallbackDialerOpened(
                        code = mmiCode,
                        reason = "USSD API threw ${t.javaClass.simpleName}; opened Phone dialer.",
                        usedActionCall = false
                    )
                )
            } else {
                onResult(
                    UssdDispatchResult.Error(
                        code = mmiCode,
                        message = t.message ?: "Unable to run MMI code $mmiCode"
                    )
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun openDialerWithCode(
        context: Context,
        mmiCode: String,
        useActionCall: Boolean
    ): Boolean {
        val hasCallPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val action = if (useActionCall && hasCallPhone) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse(toTelUriString(mmiCode))).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            if (action == Intent.ACTION_CALL) {
                val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse(toTelUriString(mmiCode))).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    context.startActivity(dialIntent)
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        }
    }
}
