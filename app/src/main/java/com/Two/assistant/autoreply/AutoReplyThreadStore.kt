package com.Two.assistant.autoreply

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class CapturedSocialThread(
    val senderKey: String,
    val platform: SocialPlatform,
    val packageName: String,
    val senderName: String,
    val lastIncomingText: String,
    val timestamp: Long,
    val isGroup: Boolean,
    val replyAction: Notification.Action?,
    val remoteInputs: Array<RemoteInput>?
) {
    val canInlineReply: Boolean
        get() = replyAction != null &&
            replyAction.actionIntent != null &&
            !remoteInputs.isNullOrEmpty()
}

object AutoReplyThreadStore {
    private const val MAX_THREADS = 60
    private val threads = ConcurrentHashMap<String, CapturedSocialThread>()
    // Tracks recent AI/manual replies per senderKey -> list of (text, sentAtMs) for echo suppression
    private val recentSentMap = ConcurrentHashMap<String, MutableList<Pair<String, Long>>>()

    fun putThread(thread: CapturedSocialThread) {
        threads[thread.senderKey] = thread
        if (threads.size > MAX_THREADS) {
            val oldest = threads.values.minByOrNull { it.timestamp }
            if (oldest != null) {
                threads.remove(oldest.senderKey)
            }
        }
    }

    fun getThread(senderKey: String): CapturedSocialThread? = threads[senderKey]

    fun listThreads(platformFilter: SocialPlatform? = null, limit: Int = 20): List<CapturedSocialThread> {
        return threads.values
            .asSequence()
            .filter { platformFilter == null || platformFilter == SocialPlatform.ALL || it.platform == platformFilter }
            .sortedByDescending { it.timestamp }
            .take(limit)
            .toList()
    }

    fun findBestThread(
        platformFilter: SocialPlatform? = null,
        senderQuery: String? = null
    ): CapturedSocialThread? {
        val candidates = listThreads(platformFilter, limit = MAX_THREADS)
        if (candidates.isEmpty()) return null

        val query = senderQuery?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (query.isBlank() || query == "latest" || query == "recent") {
            return candidates.firstOrNull { it.canInlineReply } ?: candidates.first()
        }

        return candidates.firstOrNull { it.senderName.equals(query, ignoreCase = true) }
            ?: candidates.firstOrNull { it.senderName.lowercase(Locale.ROOT).startsWith(query) }
            ?: candidates.firstOrNull { it.senderName.lowercase(Locale.ROOT).contains(query) }
            ?: candidates.firstOrNull { query.contains(it.senderName.lowercase(Locale.ROOT)) }
    }

    fun recordSentReply(senderKey: String, replyText: String) {
        val now = System.currentTimeMillis()
        val list = recentSentMap.getOrPut(senderKey) { mutableListOf() }
        synchronized(list) {
            list.removeAll { now - it.second > 90_000L }
            list.add(replyText to now)
        }
    }

    fun getRecentSentReplies(senderKey: String): List<String> {
        val now = System.currentTimeMillis()
        val list = recentSentMap[senderKey] ?: return emptyList()
        synchronized(list) {
            list.removeAll { now - it.second > 90_000L }
            return list.map { it.first }
        }
    }

    fun extractReplyAction(notification: Notification): Pair<Notification.Action, Array<RemoteInput>>? {
        val direct = notification.actions.orEmpty().firstNotNullOfOrNull { action ->
            val inputs = action.remoteInputs?.filter { it.allowFreeFormInput }?.toTypedArray()
            if (!inputs.isNullOrEmpty() && action.actionIntent != null) {
                action to inputs
            } else {
                null
            }
        }
        if (direct != null) return direct

        val wearableActions = Notification.WearableExtender(notification).actions
        return wearableActions.firstNotNullOfOrNull { action ->
            val inputs = action.remoteInputs?.filter { it.allowFreeFormInput }?.toTypedArray()
            if (!inputs.isNullOrEmpty() && action.actionIntent != null) {
                action to inputs
            } else {
                null
            }
        }
    }

    fun sendInlineReply(
        context: Context,
        thread: CapturedSocialThread,
        replyText: String
    ): Result<Unit> {
        val action = thread.replyAction
        val inputs = thread.remoteInputs
        val pendingIntent: PendingIntent? = action?.actionIntent
        if (action == null || inputs.isNullOrEmpty() || pendingIntent == null) {
            return Result.failure(IllegalStateException("No inline notification reply action available for ${thread.senderName}."))
        }

        return runCatching {
            val fillIntent = Intent()
            val bundle = Bundle()
            for (input in inputs) {
                bundle.putCharSequence(input.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(inputs, fillIntent, bundle)
            recordSentReply(thread.senderKey, replyText)
            pendingIntent.send(context, 0, fillIntent)
        }
    }
}
