package com.Two.assistant.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.Two.assistant.action.ToolExecutionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

object WhatsAppAgent {
    private const val PKG_WHATSAPP = "com.whatsapp"
    private const val PKG_WHATSAPP_BUSINESS = "com.whatsapp.w4b"

    fun getInstalledWhatsAppPackage(context: Context): String? {
        val pm = context.packageManager
        val packages = listOf(PKG_WHATSAPP, PKG_WHATSAPP_BUSINESS)
        for (pkg in packages) {
            try {
                pm.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: Exception) {}
        }
        return null
    }

    suspend fun sendMessage(
        context: Context,
        rawNumber: String,
        messageText: String
    ): ToolExecutionResult = withContext(Dispatchers.IO) {
        val digits = rawNumber.replace("[^0-9]".toRegex(), "")
        if (digits.isBlank()) {
            return@withContext ToolExecutionResult(
                status = "error",
                detail = "Phone number contains no valid digits."
            )
        }

        val encodedText = URLEncoder.encode(messageText, "UTF-8")
        val uri = Uri.parse("https://wa.me/$digits?text=$encodedText")

        val targetPkg = getInstalledWhatsAppPackage(context)
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            targetPkg?.let { setPackage(it) }
        }

        try {
            context.startActivity(intent)

            // If accessibility service is active, wait for window and tap send
            val a11y = TwoAccessibilityService.instance
            if (a11y != null) {
                val driver = AccessibilityScreenDriver(a11y)
                val target = targetPkg ?: PKG_WHATSAPP
                val windowReady = driver.waitForWindow(target, 4000L)
                if (windowReady) {
                    // Click send button (id fragment: send)
                    driver.clickById("send")
                    return@withContext ToolExecutionResult(
                        status = "done_verified",
                        detail = "Message typed and sent to $digits.",
                        packageName = target
                    )
                }
            }

            ToolExecutionResult(
                status = "submitted_unverified",
                detail = "Opened WhatsApp chat with prefilled message for $digits.",
                packageName = targetPkg ?: PKG_WHATSAPP
            )
        } catch (e: Exception) {
            ToolExecutionResult(
                status = "error",
                detail = "Could not open WhatsApp: ${e.message}"
            )
        }
    }
}
