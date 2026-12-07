package com.Two.assistant.engine

import kotlinx.coroutines.CancellationException

sealed class EngineError(
    val messageText: String,
    val statusCode: Int? = null,
    val isQuotaExhausted: Boolean = false,
    val retryDelaySeconds: Int? = null
) : Exception(messageText) {

    class RateLimit(delaySeconds: Int = 10, msg: String = "Rate limited. Waiting to retry...") :
        EngineError(msg, statusCode = 429, retryDelaySeconds = delaySeconds)

    class QuotaExhausted(msg: String = "Quota exhausted for this key. Check rate limits in AI Studio.") :
        EngineError(msg, statusCode = 429, isQuotaExhausted = true)

    class AuthError(msg: String = "Authentication failed. Please verify your API key.") :
        EngineError(msg, statusCode = 401)

    class NetworkTimeout(seconds: Int) :
        EngineError("Timed out after $seconds seconds. Please check your network connection.")

    class ServerError(code: Int, msg: String) :
        EngineError("Server error ($code): $msg", statusCode = code)

    class ParseError(msg: String) :
        EngineError("Failed parsing response: $msg")

    class ModelRejected(msg: String) :
        EngineError(msg)

    companion object {
        fun sanitize(text: String): String {
            // Remove API key patterns from error messages
            return text
                .replace("gsk_[a-zA-Z0-9_-]+".toRegex(), "gsk_••••")
                .replace("AIza[a-zA-Z0-9_-]+".toRegex(), "AIza••••")
                .replace("AQ\\.[a-zA-Z0-9_.-]+".toRegex(), "AQ.••••")
        }

        fun fromException(e: Throwable): EngineError {
            if (e is CancellationException) throw e
            if (e is EngineError) return e

            val cleanMsg = sanitize(e.message ?: "Unknown error")
            return when {
                e is java.net.SocketTimeoutException -> NetworkTimeout(15)
                e is java.net.UnknownHostException -> ServerError(0, "No internet access or DNS resolution failed")
                cleanMsg.contains("quota", ignoreCase = true) || cleanMsg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ->
                    QuotaExhausted(cleanMsg)
                cleanMsg.contains("rate", ignoreCase = true) ->
                    RateLimit(10, cleanMsg)
                else -> ServerError(500, "${e.javaClass.simpleName}: $cleanMsg")
            }
        }

        fun formatStackTrace(e: Throwable): String {
            val sb = StringBuilder()
            sb.append("${e.javaClass.name}: ${sanitize(e.message ?: "")}\n")
            val trace = e.stackTrace.take(3)
            for (element in trace) {
                sb.append("  at ${element.className}.${element.methodName}(${element.fileName}:${element.lineNumber})\n")
            }
            return sb.toString().trim()
        }
    }
}
