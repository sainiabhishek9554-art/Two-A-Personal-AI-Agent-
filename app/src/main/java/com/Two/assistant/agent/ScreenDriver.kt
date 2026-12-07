package com.Two.assistant.agent

enum class ScreenActionResult {
    OK,
    FAILED,
    STALE,
    NOT_FOUND,
    BLOCKED_BY_SAFETY,
    UNSUPPORTED
}

data class ScreenObservation(
    val packageName: String,
    val visibleLabels: List<String>,
    val isEditablePresent: Boolean
)

interface ScreenDriver {
    suspend fun waitForWindow(targetPackage: String, timeoutMs: Long = 6000L): Boolean
    suspend fun typeText(text: String, targetFragment: String? = null, submit: Boolean = false): ScreenActionResult
    suspend fun clickText(text: String): ScreenActionResult
    suspend fun clickById(idFragment: String): ScreenActionResult
    suspend fun gestureTap(x: Float, y: Float): ScreenActionResult
    suspend fun scroll(directionDown: Boolean): ScreenActionResult
    suspend fun pressBack(): Boolean
    suspend fun pressHome(): Boolean
    fun getObservation(): ScreenObservation?
}
