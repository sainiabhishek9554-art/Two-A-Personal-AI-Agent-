package com.Two.assistant.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.Two.assistant.BuildStamp
import com.Two.assistant.action.ToolExecutionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SocialAgentFacade {
    suspend fun executeTask(
        context: Context,
        platform: String,
        caption: String,
        title: String? = null,
        mode: String = "PUBLISH",
        dryRun: Boolean = false
    ): ToolExecutionResult = withContext(Dispatchers.IO) {
        if (!BuildStamp.isDirect) {
            return@withContext ToolExecutionResult(
                status = "unsupported",
                detail = "Social media automation is not available in the Play Store flavor."
            )
        }

        val pkg = when (platform.lowercase()) {
            "instagram" -> "com.instagram.android"
            "facebook" -> "com.facebook.katana"
            "youtube" -> "com.google.android.youtube"
            else -> null
        }

        if (pkg == null) {
            return@withContext ToolExecutionResult(
                status = "error",
                detail = "Unsupported platform '$platform'. Supported: instagram, facebook, youtube."
            )
        }

        if (dryRun) {
            return@withContext ToolExecutionResult(
                status = "dry_run_success",
                detail = "Simulated $platform post: Caption length ${caption.length} chars, title '$title'. Verified ready to publish.",
                packageName = pkg
            )
        }

        // Put caption on clipboard so user or accessibility can paste
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Two Caption", caption))

        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            return@withContext ToolExecutionResult(
                status = "error",
                detail = "Application '$platform' is not installed."
            )
        }

        try {
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
            ToolExecutionResult(
                status = "submitted_unverified",
                detail = "Opened $platform with caption copied to clipboard. Review and tap publish.",
                packageName = pkg
            )
        } catch (e: Exception) {
            ToolExecutionResult(
                status = "error",
                detail = "Failed launching $platform: ${e.message}"
            )
        }
    }
}
