package com.Two.assistant.task

import java.util.UUID

enum class TaskState {
    RESOLVING,
    WAITING_CLARIFICATION,
    WAITING_CONFIRMATION,
    EXECUTING,
    VERIFYING,
    DONE_VERIFIED,
    SUBMITTED_UNVERIFIED,
    NEEDS_YOU,
    FAILED,
    CANCELLED
}

data class TaskCard(
    val taskId: String = UUID.randomUUID().toString(),
    val action: String, // "message", "call", "sms", "youtube", "reminder", etc.
    val platform: String = "default", // "whatsapp", "sms", "phone"
    val recipientAsHeard: String? = null,
    val resolvedRecipientName: String? = null,
    val resolvedNumber: String? = null,
    val messageText: String? = null,
    val language: String = "hinglish",
    val confidence: Float = 1.0f,
    var state: TaskState = TaskState.RESOLVING,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun isTerminal(): Boolean {
        return state in listOf(
            TaskState.DONE_VERIFIED,
            TaskState.SUBMITTED_UNVERIFIED,
            TaskState.NEEDS_YOU,
            TaskState.FAILED,
            TaskState.CANCELLED
        )
    }

    fun transitionTo(newState: TaskState) {
        if (isTerminal()) {
            throw IllegalStateException("Cannot transition from terminal state $state to $newState")
        }
        state = newState
    }
}
