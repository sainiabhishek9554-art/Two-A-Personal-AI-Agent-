package com.Two.assistant.autoreply

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.Two.assistant.BuildStamp
import com.Two.assistant.data.NovaPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object AutoReplyEngine {
    private const val TAG = "AutoReplyEngine"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val debounceJobs = ConcurrentHashMap<String, Job>()
    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    data class ExtractedNotification(
        val platform: SocialPlatform,
        val packageName: String,
        val senderName: String,
        val text: String,
        val isGroup: Boolean,
        val timestamp: Long,
        val replyAction: Notification.Action?,
        val remoteInputs: Array<android.app.RemoteInput>?
    )

    /**
     * Called from TwoNotificationListenerService.onNotificationPosted.
     * Extracts notification data synchronously and dispatches heavy work on Dispatchers.IO.
     */
    fun onIncomingNotification(context: Context, sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        val platform = SocialPlatform.fromPackage(pkg) ?: return
        val notification = sbn.notification ?: return

        // Never process ongoing/progress or group summary notifications ("3 new messages")
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extracted = extractNotification(platform, pkg, notification, sbn.postTime) ?: return
        val senderKey = AutoReplySafetyGuard.normalizeSenderKey(platform, extracted.senderName)

        // Ignore system noise, OTPs, banking alerts, and self-echoes immediately
        if (AutoReplySafetyGuard.isSystemOrSummaryText(extracted.senderName, extracted.text)) return
        if (AutoReplySafetyGuard.isSensitiveOrFinancial(extracted.text)) {
            Log.i(TAG, "Skipped sensitive/OTP notification on ${platform.id} from ${extracted.senderName}")
            return
        }
        val recentSent = AutoReplyThreadStore.getRecentSentReplies(senderKey)
        if (AutoReplySafetyGuard.isSelfEcho(extracted.senderName, extracted.text, recentSent)) {
            return
        }

        // Deduplicate rapid duplicate notification reposts of the exact same message
        val fingerprint = "$senderKey|${extracted.text.trim()}"
        val now = System.currentTimeMillis()
        val prevSeen = recentFingerprints[fingerprint]
        if (prevSeen != null && now - prevSeen < 8_000L) {
            // Still refresh the live RemoteInput handle in case Android updated the PendingIntent
            AutoReplyThreadStore.putThread(
                CapturedSocialThread(
                    senderKey = senderKey,
                    platform = platform,
                    packageName = pkg,
                    senderName = extracted.senderName,
                    lastIncomingText = extracted.text,
                    timestamp = now,
                    isGroup = extracted.isGroup,
                    replyAction = extracted.replyAction,
                    remoteInputs = extracted.remoteInputs
                )
            )
            return
        }
        recentFingerprints[fingerprint] = now
        if (recentFingerprints.size > 150) {
            recentFingerprints.entries.removeIf { now - it.value > 120_000L }
        }

        AutoReplyThreadStore.putThread(
            CapturedSocialThread(
                senderKey = senderKey,
                platform = platform,
                packageName = pkg,
                senderName = extracted.senderName,
                lastIncomingText = extracted.text,
                timestamp = now,
                isGroup = extracted.isGroup,
                replyAction = extracted.replyAction,
                remoteInputs = extracted.remoteInputs
            )
        )

        val appCtx = context.applicationContext
        scope.launch {
            handleCapturedMessageAsync(appCtx, senderKey, extracted, now)
        }
    }

    private suspend fun handleCapturedMessageAsync(
        context: Context,
        senderKey: String,
        extracted: ExtractedNotification,
        capturedAt: Long
    ) {
        val repo = AutoReplyRepository.getInstance(context)
        repo.logMessage(
            AutoReplyMessageEntity(
                platform = extracted.platform.id,
                senderKey = senderKey,
                senderName = extracted.senderName,
                direction = AutoReplyDirection.INCOMING,
                text = extracted.text,
                status = AutoReplyStatus.CAPTURED,
                timestamp = capturedAt,
                isRead = false
            )
        )

        if (!BuildStamp.isDirect) return
        val masterEnabled = NovaPreferences.getFlow(
            context,
            NovaPreferences.KEY_AUTOREPLY_ENABLED,
            false
        ).first()
        if (!masterEnabled) return

        val enabledRules = repo.getEnabledRules()
        val matchedRule = AutoReplyRuleMatcher.findBestRule(
            rules = enabledRules,
            platform = extracted.platform,
            senderName = extracted.senderName
        ) ?: return

        if (extracted.isGroup && !matchedRule.allowGroups) {
            return
        }

        // Debounce rapid burst messages from the same sender so we reply once with full context
        val debounceSec = matchedRule.cooldownSec.coerceIn(1, 15)
        debounceJobs[senderKey]?.cancel()
        debounceJobs[senderKey] = scope.launch {
            delay(debounceSec * 1000L)
            executeAutoReplyTurn(context, repo, senderKey, extracted.platform, extracted.senderName, extracted.isGroup, matchedRule)
        }
    }

    private suspend fun executeAutoReplyTurn(
        context: Context,
        repo: AutoReplyRepository,
        senderKey: String,
        platform: SocialPlatform,
        senderName: String,
        isGroup: Boolean,
        rule: AutoReplyRuleEntity
    ) {
        val liveThread = AutoReplyThreadStore.getThread(senderKey)
        if (liveThread == null || !liveThread.canInlineReply) {
            repo.logMessage(
                AutoReplyMessageEntity(
                    platform = platform.id,
                    senderKey = senderKey,
                    senderName = senderName,
                    direction = AutoReplyDirection.SYSTEM,
                    text = "Notification does not expose direct inline reply action.",
                    ruleId = rule.id,
                    status = AutoReplyStatus.SKIPPED
                )
            )
            return
        }

        val repliesToday = repo.countAiRepliesLast12Hours(senderKey)
        if (repliesToday >= rule.maxTurnsPerChat) {
            repo.logMessage(
                AutoReplyMessageEntity(
                    platform = platform.id,
                    senderKey = senderKey,
                    senderName = senderName,
                    direction = AutoReplyDirection.SYSTEM,
                    text = "Paused auto-chat for $senderName after reaching ${rule.maxTurnsPerChat} turns limit.",
                    ruleId = rule.id,
                    status = AutoReplyStatus.SKIPPED
                )
            )
            return
        }

        val history = repo.getThreadHistory(senderKey, limit = 16)
        val latestIncoming = liveThread.lastIncomingText
        val ownerName = NovaPreferences.getFlow(
            context,
            NovaPreferences.KEY_USER_NAME,
            ""
        ).first().ifBlank {
            NovaPreferences.getFlow(context, NovaPreferences.KEY_CALL_BOSS_NAME, "Boss").first()
        }
        val defaultInstruction = NovaPreferences.getFlow(
            context,
            NovaPreferences.KEY_AUTOREPLY_DEFAULT_INSTRUCTION,
            NovaPreferences.DEFAULT_AUTOREPLY_INSTRUCTION
        ).first()
        val effectiveInstruction = rule.instruction.ifBlank { defaultInstruction }
        val tone = AutoReplyTone.fromString(rule.tone)

        val aiReply = AutoReplyLlmBrain.generateReply(
            ownerName = ownerName,
            platform = platform,
            senderName = senderName,
            incomingMessage = latestIncoming,
            recentHistory = history.dropLast(1),
            customInstruction = effectiveInstruction,
            tone = tone,
            isGroup = isGroup
        )

        if (aiReply.isFailure) {
            repo.logMessage(
                AutoReplyMessageEntity(
                    platform = platform.id,
                    senderKey = senderKey,
                    senderName = senderName,
                    direction = AutoReplyDirection.OUTGOING_AI,
                    text = "AI generation failed: ${aiReply.exceptionOrNull()?.message}",
                    ruleId = rule.id,
                    status = AutoReplyStatus.FAILED
                )
            )
            return
        }

        val replyText = aiReply.getOrThrow()
        val sendRes = AutoReplyThreadStore.sendInlineReply(context, liveThread, replyText)
        if (sendRes.isSuccess) {
            repo.markSenderRead(senderKey)
            repo.logMessage(
                AutoReplyMessageEntity(
                    platform = platform.id,
                    senderKey = senderKey,
                    senderName = senderName,
                    direction = AutoReplyDirection.OUTGOING_AI,
                    text = replyText,
                    ruleId = rule.id,
                    status = AutoReplyStatus.SENT,
                    isRead = true
                )
            )
        } else {
            repo.logMessage(
                AutoReplyMessageEntity(
                    platform = platform.id,
                    senderKey = senderKey,
                    senderName = senderName,
                    direction = AutoReplyDirection.OUTGOING_AI,
                    text = replyText,
                    ruleId = rule.id,
                    status = AutoReplyStatus.FAILED
                )
            )
        }
    }

    private fun extractNotification(
        platform: SocialPlatform,
        pkg: String,
        notification: Notification,
        postTime: Long
    ): ExtractedNotification? {
        val extras = notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val plainText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val isGroupExtra = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        var resolvedSender = convTitle?.takeIf { it.isNotBlank() } ?: title
        var resolvedText = bigText?.takeIf { it.isNotBlank() } ?: plainText.orEmpty()

        runCatching {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            val messages = style?.messages
            if (messages != null && messages.isNotEmpty()) {
                val last = messages.last()
                val senderChar = last.person?.name?.toString()?.trim()
                val msgText = last.text?.toString()?.trim().orEmpty()
                if (msgText.isNotBlank()) resolvedText = msgText
                if (!senderChar.isNullOrBlank() && !isGroupExtra) {
                    resolvedSender = senderChar
                } else if (!style.conversationTitle.isNullOrBlank()) {
                    resolvedSender = style.conversationTitle.toString().trim()
                }
            }
        }

        if (resolvedSender.isBlank() || resolvedText.isBlank()) return null

        val isGroup = AutoReplySafetyGuard.isGroupConversation(
            senderName = resolvedSender,
            conversationTitle = convTitle,
            isGroupExtra = isGroupExtra
        )
        val replyPair = AutoReplyThreadStore.extractReplyAction(notification)

        return ExtractedNotification(
            platform = platform,
            packageName = pkg,
            senderName = resolvedSender,
            text = resolvedText,
            isGroup = isGroup,
            timestamp = postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            replyAction = replyPair?.first,
            remoteInputs = replyPair?.second
        )
    }

    // -------------------------------------------------------------------------
    // Voice / Chat Tool Methods
    // -------------------------------------------------------------------------

    suspend fun listMessagesForTool(
        context: Context,
        platformRaw: String?,
        unreadOnly: Boolean,
        limit: Int
    ): JSONObject {
        val platform = platformRaw?.takeIf { it.isNotBlank() }?.let { SocialPlatform.parse(it) }
        val repo = AutoReplyRepository.getInstance(context)
        val dbItems = repo.getRecentMessages(platform, limit = (limit * 3).coerceIn(10, 60))
            .filter { it.direction == AutoReplyDirection.INCOMING }
            .filter { !unreadOnly || !it.isRead }
            .take(limit)

        val liveThreads = AutoReplyThreadStore.listThreads(platform, limit = limit)
        val arr = JSONArray()

        // Prefer live threads first, supplemented by DB messages
        val seenKeys = mutableSetOf<String>()
        for (thread in liveThreads) {
            seenKeys.add(thread.senderKey)
            arr.put(JSONObject().apply {
                put("platform", thread.platform.id)
                put("sender", thread.senderName)
                put("message", thread.lastIncomingText)
                put("time", formatTime(thread.timestamp))
                put("is_group", thread.isGroup)
                put("can_quick_reply", thread.canInlineReply)
                put("source", "live_notification")
            })
        }

        for (msg in dbItems) {
            if (arr.length() >= limit) break
            if (msg.senderKey in seenKeys) continue
            seenKeys.add(msg.senderKey)
            arr.put(JSONObject().apply {
                put("platform", msg.platform)
                put("sender", msg.senderName)
                put("message", msg.text)
                put("time", formatTime(msg.timestamp))
                put("is_read", msg.isRead)
                put("can_quick_reply", AutoReplyThreadStore.getThread(msg.senderKey)?.canInlineReply == true)
                put("source", "history")
            })
        }

        return JSONObject().apply {
            put("notification_access_connected", com.Two.assistant.agent.TwoNotificationListenerService.isConnected)
            put("platform_filter", platform?.id ?: "ALL")
            put("count", arr.length())
            put("messages", arr)
        }
    }

    suspend fun replyToMessageForTool(
        context: Context,
        platformRaw: String?,
        senderQuery: String?,
        explicitReplyText: String?,
        instruction: String?,
        enableAutoChat: Boolean,
        autoChatInstruction: String?,
        maxAutoTurns: Int
    ): Pair<String, String> {
        if (!BuildStamp.isDirect) {
            return "blocked" to "Social auto-reply is disabled in Play Store Compliance Mode."
        }
        val platformFilter = platformRaw?.takeIf { it.isNotBlank() }?.let { SocialPlatform.parse(it) }
        val thread = AutoReplyThreadStore.findBestThread(platformFilter, senderQuery)

        val repo = AutoReplyRepository.getInstance(context)
        if (thread == null) {
            val notifOk = com.Two.assistant.agent.TwoNotificationListenerService.isConnected
            val msg = if (!notifOk) {
                "Notification Access is OFF, so Two cannot read or reply to incoming Instagram/Facebook/WhatsApp messages yet. Open Notification Settings first."
            } else {
                "Abhi ${platformFilter?.displayName ?: "Instagram/Facebook/WhatsApp"} par koi recent replyable message capture nahi hua hai. Jab naya message aayega tab Two turant pakad lega."
            }
            return "error" to msg
        }

        val effectiveInstruction = autoChatInstruction?.trim().takeIf { !it.isNullOrBlank() }
            ?: instruction?.trim().orEmpty()

        val ownerName = NovaPreferences.getFlow(context, NovaPreferences.KEY_USER_NAME, "").first()
            .ifBlank { NovaPreferences.getFlow(context, NovaPreferences.KEY_CALL_BOSS_NAME, "Boss").first() }
        val defaultInstruction = NovaPreferences.getFlow(
            context,
            NovaPreferences.KEY_AUTOREPLY_DEFAULT_INSTRUCTION,
            NovaPreferences.DEFAULT_AUTOREPLY_INSTRUCTION
        ).first()

        val finalReplyText = if (!explicitReplyText.isNullOrBlank()) {
            explicitReplyText.trim()
        } else {
            val history = repo.getThreadHistory(thread.senderKey, limit = 14)
            val aiRes = AutoReplyLlmBrain.generateReply(
                ownerName = ownerName,
                platform = thread.platform,
                senderName = thread.senderName,
                incomingMessage = thread.lastIncomingText,
                recentHistory = history,
                customInstruction = effectiveInstruction.ifBlank { defaultInstruction },
                tone = AutoReplyTone.NATURAL_HINGLISH,
                isGroup = thread.isGroup
            )
            if (aiRes.isFailure) {
                return "error" to "Could not draft AI reply: ${aiRes.exceptionOrNull()?.message}"
            }
            aiRes.getOrThrow()
        }

        if (!thread.canInlineReply) {
            return "needs_app_open" to JSONObject().apply {
                put("platform", thread.platform.id)
                put("sender", thread.senderName)
                put("incoming_message", thread.lastIncomingText)
                put("suggested_reply", finalReplyText)
                put("detail", "This notification does not allow background inline reply. Open ${thread.platform.displayName} or paste/send this drafted reply.")
            }.toString()
        }

        val sendRes = AutoReplyThreadStore.sendInlineReply(context, thread, finalReplyText)
        if (sendRes.isFailure) {
            return "error" to "Failed sending reply to ${thread.senderName}: ${sendRes.exceptionOrNull()?.message}"
        }

        repo.markSenderRead(thread.senderKey)
        repo.logMessage(
            AutoReplyMessageEntity(
                platform = thread.platform.id,
                senderKey = thread.senderKey,
                senderName = thread.senderName,
                direction = if (explicitReplyText.isNullOrBlank()) AutoReplyDirection.OUTGOING_AI else AutoReplyDirection.OUTGOING_MANUAL,
                text = finalReplyText,
                status = AutoReplyStatus.SENT,
                isRead = true
            )
        )

        var autoRuleSummary = ""
        if (enableAutoChat) {
            NovaPreferences.set(context, NovaPreferences.KEY_AUTOREPLY_ENABLED, true)
            val rule = repo.createOrUpdateRule(
                platform = thread.platform,
                contactFilter = thread.senderName,
                instruction = effectiveInstruction.ifBlank { defaultInstruction },
                tone = AutoReplyTone.NATURAL_HINGLISH,
                enabled = true,
                allowGroups = thread.isGroup,
                maxTurnsPerChat = maxAutoTurns.coerceIn(1, 30)
            )
            autoRuleSummary = " Auto-chat rule (${rule.id.take(6)}) is now ACTIVE for ${thread.senderName} on ${thread.platform.displayName}."
        }

        return "done_verified" to JSONObject().apply {
            put("platform", thread.platform.displayName)
            put("sender", thread.senderName)
            put("incoming_message", thread.lastIncomingText)
            put("sent_reply", finalReplyText)
            put("auto_chat_enabled", enableAutoChat)
            put("summary", "Sent reply to ${thread.senderName} on ${thread.platform.displayName}: \"$finalReplyText\".$autoRuleSummary")
        }.toString()
    }

    suspend fun configureAutoReplyForTool(
        context: Context,
        actionRaw: String,
        platformRaw: String?,
        contactFilter: String?,
        instruction: String?,
        toneRaw: String?,
        allowGroups: Boolean?,
        maxTurns: Int?
    ): JSONObject {
        val repo = AutoReplyRepository.getInstance(context)
        val action = actionRaw.trim().uppercase(Locale.ROOT)
        val platform = SocialPlatform.parse(platformRaw)
        val tone = AutoReplyTone.fromString(toneRaw)

        when (action) {
            "ENABLE", "UPDATE" -> {
                NovaPreferences.set(context, NovaPreferences.KEY_AUTOREPLY_ENABLED, true)
                val cleanInstr = instruction?.trim().orEmpty()
                if (cleanInstr.isNotBlank() && (contactFilter.isNullOrBlank() || contactFilter == "*")) {
                    NovaPreferences.set(context, NovaPreferences.KEY_AUTOREPLY_DEFAULT_INSTRUCTION, cleanInstr)
                }
                val rule = repo.createOrUpdateRule(
                    platform = platform,
                    contactFilter = contactFilter?.trim()?.ifBlank { "*" } ?: "*",
                    instruction = cleanInstr.ifBlank {
                        NovaPreferences.getFlow(
                            context,
                            NovaPreferences.KEY_AUTOREPLY_DEFAULT_INSTRUCTION,
                            NovaPreferences.DEFAULT_AUTOREPLY_INSTRUCTION
                        ).first()
                    },
                    tone = tone,
                    enabled = true,
                    allowGroups = allowGroups ?: false,
                    maxTurnsPerChat = maxTurns ?: 10
                )
                return JSONObject().apply {
                    put("status", "enabled")
                    put("notification_access_connected", com.Two.assistant.agent.TwoNotificationListenerService.isConnected)
                    put("rule_id", rule.id)
                    put("platform", rule.platform)
                    put("contact_filter", rule.contactFilter)
                    put("instruction", rule.instruction)
                    put("tone", rule.tone)
                    put("max_turns_per_chat", rule.maxTurnsPerChat)
                }
            }
            "DISABLE", "PAUSE_ALL" -> {
                if (platform == SocialPlatform.ALL && contactFilter.isNullOrBlank()) {
                    NovaPreferences.set(context, NovaPreferences.KEY_AUTOREPLY_ENABLED, false)
                    repo.setAllRulesEnabled(false)
                } else {
                    val rules = repo.getAllRules().filter {
                        (platform == SocialPlatform.ALL || it.platform == platform.id) &&
                            (contactFilter.isNullOrBlank() || it.contactFilter.equals(contactFilter, ignoreCase = true))
                    }
                    rules.forEach { repo.setRuleEnabled(it.id, false) }
                }
                return JSONObject().apply {
                    put("status", "disabled")
                    put("platform", platform.id)
                    put("contact_filter", contactFilter ?: "*")
                }
            }
            "RESUME_ALL" -> {
                NovaPreferences.set(context, NovaPreferences.KEY_AUTOREPLY_ENABLED, true)
                repo.setAllRulesEnabled(true)
                return JSONObject().put("status", "resumed")
            }
            "DELETE_RULE" -> {
                val rules = repo.getAllRules().filter {
                    (platform == SocialPlatform.ALL || it.platform == platform.id) &&
                        (contactFilter.isNullOrBlank() || it.contactFilter.equals(contactFilter, ignoreCase = true))
                }
                rules.forEach { repo.deleteRule(it.id) }
                return JSONObject().put("status", "deleted").put("deleted_count", rules.size)
            }
            else -> {
                val master = NovaPreferences.getFlow(context, NovaPreferences.KEY_AUTOREPLY_ENABLED, false).first()
                val rules = repo.getAllRules()
                val arr = JSONArray()
                for (r in rules) {
                    arr.put(JSONObject().apply {
                        put("id", r.id)
                        put("platform", r.platform)
                        put("contact_filter", r.contactFilter)
                        put("instruction", r.instruction)
                        put("tone", r.tone)
                        put("enabled", r.enabled)
                        put("allow_groups", r.allowGroups)
                        put("max_turns", r.maxTurnsPerChat)
                    })
                }
                return JSONObject().apply {
                    put("master_enabled", master)
                    put("notification_access_connected", com.Two.assistant.agent.TwoNotificationListenerService.isConnected)
                    put("rules_count", rules.size)
                    put("rules", arr)
                }
            }
        }
    }

    suspend fun getHistoryForTool(
        context: Context,
        platformRaw: String?,
        senderQuery: String?,
        limit: Int
    ): JSONObject {
        val repo = AutoReplyRepository.getInstance(context)
        val platform = platformRaw?.takeIf { it.isNotBlank() }?.let { SocialPlatform.parse(it) }
        val items = repo.getRecentMessages(platform, limit = 60)
            .filter { senderQuery.isNullOrBlank() || it.senderName.contains(senderQuery.trim(), ignoreCase = true) }
            .take(limit)

        val arr = JSONArray()
        for (m in items) {
            arr.put(JSONObject().apply {
                put("platform", m.platform)
                put("sender", m.senderName)
                put("direction", m.direction)
                put("text", m.text)
                put("status", m.status)
                put("time", formatTime(m.timestamp))
            })
        }
        return JSONObject().apply {
            put("count", arr.length())
            put("history", arr)
        }
    }

    fun formatTime(epochMs: Long): String {
        return SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(epochMs))
    }
}
