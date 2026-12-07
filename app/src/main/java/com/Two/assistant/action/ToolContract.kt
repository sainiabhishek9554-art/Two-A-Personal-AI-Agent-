package com.Two.assistant.action

import org.json.JSONObject

enum class ToolRiskLevel {
    LOW,        // Runs directly
    MEDIUM,     // Runs and announces what it did
    HIGH,       // Needs explicit confirmation / readback
    FORBIDDEN   // Refused with short spoken reason
}

data class ToolDefinition(
    val name: String,
    val description: String,
    val riskLevel: ToolRiskLevel,
    val parametersJson: JSONObject
)

data class ToolExecutionResult(
    val status: String, // "success", "needs_choice", "needs_confirmation", "error", "done_verified"
    val detail: String,
    val packageName: String? = null,
    val visibleLabels: List<String> = emptyList(),
    val taskId: String? = null,
    val options: List<String> = emptyList()
) {
    fun toJsonString(): String {
        val obj = JSONObject()
        obj.put("status", status)
        obj.put("detail", detail)
        packageName?.let { obj.put("package", it) }
        taskId?.let { obj.put("task_id", it) }
        if (visibleLabels.isNotEmpty()) {
            val arr = org.json.JSONArray()
            visibleLabels.forEach { arr.put(it) }
            obj.put("visible_labels", arr)
        }
        if (options.isNotEmpty()) {
            val arr = org.json.JSONArray()
            options.forEach { arr.put(it) }
            obj.put("options", arr)
        }
        return obj.toString()
    }
}
