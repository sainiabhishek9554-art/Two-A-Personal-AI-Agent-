package com.Two.assistant.safety

import com.Two.assistant.action.ToolDefinition
import com.Two.assistant.action.ToolRiskLevel
import org.json.JSONObject

object RiskGate {
    data class Decision(
        val isAllowed: Boolean,
        val requiresConfirmation: Boolean = false,
        val reason: String? = null
    )

    fun checkRisk(tool: ToolDefinition, arguments: JSONObject): Decision {
        // Forbidden check: money, pin, system security
        val toolName = tool.name.lowercase()
        val argsStr = arguments.toString().lowercase()

        if (argsStr.contains("upi") || argsStr.contains("paytm") || argsStr.contains("gpay") ||
            argsStr.contains("google pay") || argsStr.contains("phonepe") ||
            argsStr.contains("credit card") || argsStr.contains("debit card") ||
            argsStr.contains("cvv") || argsStr.contains("atm pin")
        ) {
            return Decision(
                isAllowed = false,
                reason = MoneyBlock.BLOCKED_MESSAGE
            )
        }

        if (toolName.contains("factory_reset") || toolName.contains("uninstall_two")) {
            return Decision(
                isAllowed = false,
                reason = "This destructive action is strictly forbidden."
            )
        }

        return when (tool.riskLevel) {
            ToolRiskLevel.LOW -> Decision(isAllowed = true, requiresConfirmation = false)
            ToolRiskLevel.MEDIUM -> Decision(isAllowed = true, requiresConfirmation = false)
            ToolRiskLevel.HIGH -> Decision(isAllowed = true, requiresConfirmation = true)
            ToolRiskLevel.FORBIDDEN -> Decision(isAllowed = false, reason = "This tool is restricted by safety policy.")
        }
    }
}
