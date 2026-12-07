package com.Two.assistant.action

import android.content.Context
import com.Two.assistant.safety.RiskGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object ActionExecutor {
    private var handler: (suspend (name: String, args: JSONObject) -> ToolExecutionResult)? = null

    fun setHandler(customHandler: suspend (name: String, args: JSONObject) -> ToolExecutionResult) {
        handler = customHandler
    }

    suspend fun execute(name: String, arguments: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        // Enforce RiskGate first
        val toolDef = TwoToolCatalog.ALL_TOOLS.firstOrNull { it.name == name }
        if (toolDef != null) {
            val gateDecision = RiskGate.checkRisk(toolDef, arguments)
            if (!gateDecision.isAllowed) {
                return@withContext ToolExecutionResult(
                    status = "blocked",
                    detail = gateDecision.reason ?: "Action is restricted by safety policy."
                )
            }
        }

        val custom = handler
        if (custom != null) {
            return@withContext custom(name, arguments)
        }

        ToolExecutionResult(
            status = "unhandled",
            detail = "Tool '$name' does not have an active handler registered."
        )
    }
}
