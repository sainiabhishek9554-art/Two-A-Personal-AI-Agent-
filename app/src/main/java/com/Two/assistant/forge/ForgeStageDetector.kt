package com.Two.assistant.forge

data class StageInfo(
    val stageNumber: Int,
    val stageName: String,
    val stageFloorPct: Int,
    val accentHex: String
)

object ForgeStageDetector {
    val STAGES = listOf(
        StageInfo(1, "Reading your idea", 0, "#3FE0D0"),
        StageInfo(2, "Laying out structure", 17, "#7C8CFF"),
        StageInfo(3, "Styling sections", 33, "#FF6FAE"),
        StageInfo(4, "Sourcing imagery", 50, "#FF8A3D"),
        StageInfo(5, "Adding motion", 67, "#FFC85A"),
        StageInfo(6, "Final polish", 83, "#7CF0B0")
    )

    fun detect(partialHtml: String, currentMaxStage: Int = 1): StageInfo {
        val lower = partialHtml.lowercase()

        var detectedNum = 1
        when {
            lower.contains("</html>") -> detectedNum = 6
            lower.contains("gsap") || lower.contains("scrolltrigger") ||
                    lower.contains("@keyframes") || lower.contains("intersectionobserver") -> detectedNum = 5
            lower.contains("<img") || lower.contains("picsum") ||
                    lower.contains("pravatar") || lower.contains("three.") -> detectedNum = 4
            lower.contains("</style>") || lower.contains("class=") -> detectedNum = 3
            lower.contains("<body") || lower.contains("<nav") ||
                    lower.contains("<header") || lower.contains("<section") -> detectedNum = 2
            else -> detectedNum = 1
        }

        // Monotonic rule: stage never regresses
        val finalStageNum = maxOf(detectedNum, currentMaxStage)
        return STAGES[finalStageNum - 1]
    }

    fun calculatePercent(stage: StageInfo, bytesWritten: Long, isDone: Boolean): Int {
        if (isDone) return 100
        val kbWritten = bytesWritten / 1024
        val estimatedFromKb = (kbWritten * 100 / 35).toInt()
        val computed = maxOf(stage.stageFloorPct, estimatedFromKb)
        return computed.coerceIn(stage.stageFloorPct, 98)
    }

    fun detectSections(partialHtml: String): List<String> {
        val regex = Regex("""<section[^>]*id=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val matches = regex.findAll(partialHtml).map { it.groupValues[1].capitalize() }.toList()
        return if (matches.isNotEmpty()) matches else listOf("Hero", "Features", "Showcase", "Contact")
    }
}
