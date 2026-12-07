package com.Two.assistant.task

import java.util.concurrent.ConcurrentHashMap

object TaskManager {
    private val activeTasks = ConcurrentHashMap<String, TaskCard>()
    private val taskTraceHistory = mutableListOf<TaskCard>()

    fun startTask(action: String, recipient: String? = null, text: String? = null, platform: String = "default"): TaskCard {
        val task = TaskCard(
            action = action,
            recipientAsHeard = recipient,
            messageText = text,
            platform = platform
        )
        activeTasks[task.taskId] = task
        synchronized(taskTraceHistory) {
            taskTraceHistory.add(0, task)
            if (taskTraceHistory.size > 20) {
                taskTraceHistory.removeLast()
            }
        }
        return task
    }

    fun getTask(taskId: String): TaskCard? {
        return activeTasks[taskId]
    }

    fun completeTask(taskId: String, state: TaskState) {
        val task = activeTasks[taskId] ?: return
        task.state = state
        activeTasks.remove(taskId)
    }

    fun getRecentTraces(): List<TaskCard> {
        synchronized(taskTraceHistory) {
            return taskTraceHistory.toList()
        }
    }
}
