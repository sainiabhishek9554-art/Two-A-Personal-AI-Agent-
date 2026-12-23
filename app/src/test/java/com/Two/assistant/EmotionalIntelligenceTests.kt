package com.Two.assistant

import com.Two.assistant.engine.ChatMessage
import com.Two.assistant.memory.EmotionalMemoryEngine
import com.Two.assistant.sentiment.ChatSentimentAnalyzer
import com.Two.assistant.sentiment.EmotionalTone
import com.Two.assistant.sentiment.EmpathyPacingEngine
import com.Two.assistant.sentiment.StyleAdaptationEngine
import com.Two.assistant.sentiment.StyleAdaptationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EmotionalIntelligenceTests {

    @Test
    fun emotionalMemory_extractsEventFollowUpAndPeople() {
        val now = 1_700_000_000_000L
        val extracted = EmotionalMemoryEngine.extractHeuristic(
            "Kal mera interview hai aur bahut tension ho rahi hai, Mom se bhi baat ki",
            nowMs = now
        )
        assertNotNull(extracted)
        assertEquals("followup", extracted!!.category)
        assertTrue(extracted.peopleTag.contains("Mom"))
        assertTrue(extracted.followUpPrompt.contains("interview", ignoreCase = true))
        assertNotNull(extracted.followUpDueAt)
        assertTrue(extracted.importance >= 4)
    }

    @Test
    fun emotionalMemory_skipsPlainUtilityCommandAndSecrets() {
        assertNull(EmotionalMemoryEngine.extractHeuristic("open youtube"))
        assertNull(EmotionalMemoryEngine.extractHeuristic("Mera OTP 482913 hai kal yaad rakhna"))
    }

    @Test
    fun emotionalMemory_parsesLlmJsonSafely() {
        val json = """
            {
              "should_save": true,
              "category": "milestone",
              "summary": "User passed their driving test and felt proud",
              "mood": "HAPPY",
              "intensity": 0.85,
              "people": ["Dad", "Sanu"],
              "followup_prompt": "Congratulate them again later",
              "followup_hours": 12,
              "importance": 5
            }
        """.trimIndent()
        val parsed = EmotionalMemoryEngine.parseLlmMemoryJson(json, 1000L)
        assertNotNull(parsed)
        assertEquals("milestone", parsed!!.category)
        assertEquals(EmotionalTone.HAPPY, parsed.mood)
        assertEquals("Dad, Sanu", parsed.peopleTag)
        assertEquals(5, parsed.importance)
        assertNotNull(parsed.followUpDueAt)
    }

    @Test
    fun styleAdaptation_learnsShortHinglishSlangAndEmoji() {
        var profile = StyleAdaptationProfile()
        profile = StyleAdaptationEngine.updateProfile(profile, "arre yaar mast din tha 😂", hourOfDay = 23)
        profile = StyleAdaptationEngine.updateProfile(profile, "bhai chill scene hai 😄", hourOfDay = 0)
        profile = StyleAdaptationEngine.updateProfile(profile, "ha yaar sahi bola", hourOfDay = 1)

        assertEquals(3, profile.sampleCount)
        assertTrue(profile.slangMarkers.contains("yaar"))
        assertTrue(profile.emojiRate > 0.25f)
        assertEquals(3, profile.lateNightCount)

        val directive = StyleAdaptationEngine.buildPromptDirective(profile, hourOfDay = 1)
        assertTrue(directive.contains("short", ignoreCase = true) || directive.contains("balanced", ignoreCase = true))
        assertTrue(directive.contains("late night", ignoreCase = true))
    }

    @Test
    fun sentimentAndEmpathy_detectsSarcasmAndAdjustsVoicePacing() {
        val sarcasticText = "wah bahut accha din tha 🙄..."
        val scores = ChatSentimentAnalyzer.analyzeMessage(sarcasticText, role = "user")
        assertTrue((scores[EmotionalTone.HAPPY] ?: 0f) == 0f)
        assertTrue((scores[EmotionalTone.ANGRY] ?: 0f) > 1.5f)

        val snap = ChatSentimentAnalyzer.analyzeHistory(
            listOf(ChatMessage(role = "user", content = sarcasticText))
        )
        val directive = EmpathyPacingEngine.buildDirective(
            snapshot = snap,
            latestUserText = sarcasticText,
            hourOfDay = 23
        )
        assertEquals("READ_BETWEEN_LINES", directive.responseGoal)
        assertTrue(directive.subtextNote.contains("sarcasm", ignoreCase = true))

        val sadSnap = ChatSentimentAnalyzer.analyzeHistory(
            listOf(ChatMessage(role = "user", content = "Bahut udaas aur akela lag raha hai aaj 😢"))
        )
        val sadDirective = EmpathyPacingEngine.buildDirective(
            snapshot = sadSnap,
            latestUserText = "Bahut udaas aur akela lag raha hai aaj 😢",
            hourOfDay = 2
        )
        assertEquals("COMFORT_SOFTLY", sadDirective.responseGoal)
        val effectiveRate = EmpathyPacingEngine.computeEffectiveSpeechRate(1.0f, sadDirective)
        assertTrue(effectiveRate < 0.92f)
        assertTrue(EmpathyPacingEngine.computeEffectivePitch(sadDirective) < 1.0f)
    }
}
