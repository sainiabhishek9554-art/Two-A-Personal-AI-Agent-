package com.Two.assistant

import com.Two.assistant.data.KeyTypeDetector
import com.Two.assistant.data.LanguagePreference
import com.Two.assistant.engine.ModelNormalizer
import com.Two.assistant.forge.ForgeHtml
import com.Two.assistant.forge.ForgeIntent
import com.Two.assistant.forge.ForgeStageDetector
import com.Two.assistant.safety.MoneyBlock
import com.Two.assistant.voice.ConversationMemory
import com.Two.assistant.voice.LanguageDetector
import com.Two.assistant.voice.Personality
import com.Two.assistant.voice.PersonalityPromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoAssistantUnitTests {

    @Test
    fun testKeyTypeDetection() {
        assertEquals(KeyTypeDetector.KeyType.GROQ, KeyTypeDetector.detectType("gsk_test_1234567890"))
        assertEquals(KeyTypeDetector.KeyType.GEMINI, KeyTypeDetector.detectType("AIzaSyD-sample-gemini-key"))
        assertEquals(KeyTypeDetector.KeyType.GEMINI, KeyTypeDetector.detectType("AQ.sample-gemini-key-123"))
        assertEquals(KeyTypeDetector.KeyType.EMPTY, KeyTypeDetector.detectType("   "))

        // Mismatched check: Gemini key in Groq slot
        val mismatchGroq = KeyTypeDetector.validateForSlot("key_groq", "AIzaSyD-sample")
        assertTrue(mismatchGroq is KeyTypeDetector.ValidationResult.Mismatched)

        // Valid Groq key in Groq slot
        val validGroq = KeyTypeDetector.validateForSlot("key_groq", "gsk_valid_key_123")
        assertTrue(validGroq is KeyTypeDetector.ValidationResult.Valid)
    }

    @Test
    fun testLanguageDetection() {
        // Devanagari Hindi
        assertEquals(LanguageDetector.DetectedLanguage.HINDI, LanguageDetector.detect("नमस्ते आप कैसे हैं"))
        assertEquals(LanguageDetector.DetectedLanguage.HINDI, LanguageDetector.detect("आज क्या मौसम है"))

        // Hinglish short phrases (<= 4 words with marker)
        assertEquals(LanguageDetector.DetectedLanguage.HINGLISH, LanguageDetector.detect("kya haal hai"))
        assertEquals(LanguageDetector.DetectedLanguage.HINGLISH, LanguageDetector.detect("batao yaar"))
        assertEquals(LanguageDetector.DetectedLanguage.HINGLISH, LanguageDetector.detect("kuch karo"))

        // Hinglish longer text with ratio
        assertEquals(LanguageDetector.DetectedLanguage.HINGLISH, LanguageDetector.detect("bhai mujhe ek badhiya cafe ki website chahiye jisme menu ho"))

        // English
        assertEquals(LanguageDetector.DetectedLanguage.ENGLISH, LanguageDetector.detect("what is the current weather today"))
        assertEquals(LanguageDetector.DetectedLanguage.ENGLISH, LanguageDetector.detect("play the latest music playlist"))

        // Blank
        assertEquals(LanguageDetector.DetectedLanguage.UNKNOWN, LanguageDetector.detect("   "))
    }

    @Test
    fun testPersonalityPromptBuilder() {
        // Verify every Personality x LanguagePreference builds without crashing
        for (p in Personality.entries) {
            for (l in LanguagePreference.entries) {
                val prompt = PersonalityPromptBuilder.build(
                    personality = p,
                    languagePreference = l,
                    assistantName = "Two"
                )
                assertTrue(prompt.contains("Two"))
                assertTrue(prompt.contains(p.systemInstruction))
                assertTrue(prompt.contains("ASSISTANT CONDUCT"))
            }
        }

        // Verify recap appears ONLY when non-blank
        val noRecap = PersonalityPromptBuilder.build(Personality.NORMAL, LanguagePreference.AUTO, recap = "")
        assertFalse(noRecap.contains("Recap of recent turns"))

        val withRecap = PersonalityPromptBuilder.build(Personality.NORMAL, LanguagePreference.AUTO, recap = "User: hi\nYou: hello")
        assertTrue(withRecap.contains("Recap of recent turns"))
    }

    @Test
    fun testConversationMemory() {
        val memory = ConversationMemory(maxTurns = 4)
        memory.addTurn("user", "Hello")
        memory.addTurn("assistant", "Hi there")
        memory.addTurn("user", "How are you?")
        memory.addTurn("assistant", "Doing great")
        memory.addTurn("user", "What can you do?")

        val recap = memory.recap()
        assertTrue(recap.contains("What can you do?"))
        // Oldest turn dropped
        assertFalse(recap.contains("User: Hello\n"))
    }

    @Test
    fun testForgeIntentMultilingual() {
        val testPhrases = listOf(
            "ek cafe ki website banao",
            "make a portfolio website for a photographer",
            "ek landing page design kar do",
            "build a modern website for a sneaker store",
            "ek bakery ki site tayyar kar do",
            "create a website for my law firm",
            "vebsite bana do salon ke liye",
            "generate a webpage for yoga classes",
            "ek restaurant ka web page banao",
            "mujhe ek website chahiye",
            "make a site for real estate",
            "luxury perfume brand website design karo",
            "ek gym ki website bana do",
            "create a landing page for my mobile app",
            "ek travel agency ki site banao",
            "design a website for pet care",
            "ek coffee shop ki website chahiye",
            "build me a portfolio webpage",
            "art gallery ke liye ek website bana",
            "architect portfolio website banao",
            "ek clothing brand ki website banaiye",
            "music producer ki landing page bana de",
            "car rental service website create karo",
            "wedding planner website bana do",
            "flower shop ki site design kar do"
        )

        for (phrase in testPhrases) {
            val res = ForgeIntent.extract(phrase)
            assertTrue("Expected forge intent for: $phrase", res.isForgeIntent)
            assertNotNull(res.extractedPrompt)
            assertNull(res.rejectionReason)
        }

        // Informational questions must be ignored
        assertFalse(ForgeIntent.extract("website kaise banate hain").isForgeIntent)
        assertFalse(ForgeIntent.extract("what is a website").isForgeIntent)

        // Phishing / fake banks must be rejected with reason
        val fakeBank = ForgeIntent.extract("sbi login fake bank website banao")
        assertTrue(fakeBank.isForgeIntent)
        assertNotNull(fakeBank.rejectionReason)
    }

    @Test
    fun testForgeStageDetectorMonotonic() {
        val stage1 = ForgeStageDetector.detect("<html><head><title>Test</title></head>", 1)
        assertEquals(1, stage1.stageNumber)

        val stage2 = ForgeStageDetector.detect("<html><body><nav>Menu</nav>", 1)
        assertEquals(2, stage2.stageNumber)

        val stage3 = ForgeStageDetector.detect("<html><body><div class='bg-black'>", 2)
        assertEquals(3, stage3.stageNumber)

        val stage4 = ForgeStageDetector.detect("<html><body><img src='picsum.photos'>", 3)
        assertEquals(4, stage4.stageNumber)

        val stage5 = ForgeStageDetector.detect("<html><body><script>gsap.to()</script>", 4)
        assertEquals(5, stage5.stageNumber)

        val stage6 = ForgeStageDetector.detect("<html><body>Done</body></html>", 5)
        assertEquals(6, stage6.stageNumber)

        // Monotonic rule: cannot drop from 5 to 2
        val monotonic = ForgeStageDetector.detect("<body", currentMaxStage = 5)
        assertEquals(5, monotonic.stageNumber)
    }

    @Test
    fun testForgeHtmlHelpers() {
        val fenced = "```html\n<!DOCTYPE html><html><body>Hi</body></html>\n```"
        val stripped = ForgeHtml.stripFences(fenced)
        assertFalse(stripped.startsWith("```"))
        assertTrue(stripped.startsWith("<!DOCTYPE html>"))

        assertTrue(ForgeHtml.looksLikeHtml(stripped))
        assertFalse(ForgeHtml.looksLikeHtml("just some normal text"))

        val truncated = "<html><body><h1>Incomplete"
        val repaired = ForgeHtml.repairTruncated(truncated)
        assertTrue(repaired.endsWith("</html>"))

        val withNet = ForgeHtml.withSafetyNet("<html><head></head><body><h1>Hello</h1></body></html>")
        assertTrue(withNet.contains("opacity"))
    }

    @Test
    fun testMoneyBlockRules() {
        // Financial apps must be blocked
        assertTrue(MoneyBlock.isBlockedPackage("com.google.android.apps.nbu.paisa.user"))
        assertTrue(MoneyBlock.isBlockedPackage("com.phonepe.app"))
        assertTrue(MoneyBlock.isBlockedPackage("net.one97.paytm"))
        assertTrue(MoneyBlock.isBlockedPackage("in.org.npci.upiapp"))
        assertTrue(MoneyBlock.isBlockedPackage("com.dreamplug.androidapp"))

        // Common social/utility apps must NEVER be blocked
        assertFalse(MoneyBlock.isBlockedPackage("com.whatsapp"))
        assertFalse(MoneyBlock.isBlockedPackage("com.google.android.youtube"))
        assertFalse(MoneyBlock.isBlockedPackage("com.instagram.android"))
        assertFalse(MoneyBlock.isBlockedPackage("com.facebook.katana"))
        assertFalse(MoneyBlock.isBlockedPackage("com.android.chrome"))

        // Action check
        assertTrue(MoneyBlock.isBlockedAction("Please enter UPI PIN to continue"))
        assertFalse(MoneyBlock.isBlockedAction("Share photos with Rahul"))
    }

    @Test
    fun testModelNormalizer() {
        assertEquals("gemini-3.8-flash", ModelNormalizer.cleanName("models/gemini-3.8-flash"))
        assertEquals("gemini-3.8-flash", ModelNormalizer.cleanName("models/models/gemini-3.8-flash"))
        assertEquals("gemini-3.8-flash", ModelNormalizer.cleanName("gemini-3.8-flash"))

        assertEquals("models/gemini-3.8-flash", ModelNormalizer.forGeminiApi("models/gemini-3.8-flash"))
        assertEquals("models/gemini-3.8-flash", ModelNormalizer.forGeminiApi("gemini-3.8-flash"))

        assertEquals(3.8, ModelNormalizer.parseGeminiVersion("gemini-3.8-flash")!!, 0.01)
        assertEquals(2.5, ModelNormalizer.parseGeminiVersion("gemini-2.5-flash")!!, 0.01)
        assertNull(ModelNormalizer.parseGeminiVersion("gpt-4o"))
    }

    @Test
    fun testGeminiLiveSeedsAndDefaults() {
        assertEquals(
            listOf(
                "gemini-3.8-live",
                "gemini-3.1-flash-live-preview",
                "gemini-2.5-flash-native-audio"
            ),
            com.Two.assistant.engine.ModelManager.SEEDS_GEMINI_LIVE
        )
        assertEquals("gemini-3.8-live", com.Two.assistant.engine.ModelManager.getSelectedModel(com.Two.assistant.engine.ModelManager.Role.GEMINI_LIVE))
        assertEquals("v1beta", com.Two.assistant.engine.ModelManager.getLiveApiVersion("gemini-3.8-live"))
    }

    @Test
    fun testEchoGuardAndHeadsetPassThrough() {
        var bargeIns = 0
        var headsetConnected = false
        var liveAecEnabled = false
        val guard = com.Two.assistant.voice.EchoGuard(
            isAecActive = false,
            isLiveAecEnabled = { liveAecEnabled },
            isHeadsetActive = { headsetConnected },
            onBargeInTriggered = { bargeIns++ }
        )

        // When playing on speaker without AEC, mic is muted (processMicRms returns true)
        guard.onPlaybackStart()
        assertTrue(guard.processMicRms(0.01f))
        guard.onPlaybackFinished()
        // Wait past 450ms tail -> mic unmutes (processMicRms returns false)
        assertFalse(guard.processMicRms(0.01f, now = System.currentTimeMillis() + 500L))

        // Speaker bleed (~0.06 RMS) is still suppressed even when hardware AEC reports enabled,
        // while sustained loud near-field speech (>0.32 RMS for >=260ms) can barge in.
        liveAecEnabled = true
        val t1 = System.currentTimeMillis()
        guard.onPlaybackStart()
        assertTrue(guard.processMicRms(0.06f, now = t1))
        assertTrue(guard.processMicRms(0.35f, now = t1 + 50L))
        assertFalse(guard.processMicRms(0.35f, now = t1 + 330L))
        assertEquals(1, bargeIns)

        // Auto-release after 1500ms idle even if onPlaybackFinished() was never called
        liveAecEnabled = false
        guard.onPlaybackStart()
        assertTrue(guard.processMicRms(0.01f))
        assertFalse(guard.processMicRms(0.01f, now = System.currentTimeMillis() + 1600L))

        // On headset, playback never mutes mic, and sustained loud speech (>=150ms) triggers barge-in
        headsetConnected = true
        val t0 = System.currentTimeMillis()
        guard.onPlaybackStart()
        assertFalse(guard.processMicRms(0.01f, now = t0))
        assertFalse(guard.processMicRms(0.20f, now = t0 + 10L))
        assertFalse(guard.processMicRms(0.20f, now = t0 + 180L))
        assertEquals(2, bargeIns)
    }

    @Test
    fun testWakeEngineSustainedTrigger() {
        var detectedCount = 0
        val engine = com.Two.assistant.wake.SimpleOnDeviceWakeEngine()
        engine.setSensitivity(0.7f)
        engine.start { detectedCount++ }

        val dummyChunk = ByteArray(1024)
        // Single transient loud frame must not false-trigger
        engine.processPcmChunk(dummyChunk, 0.30f)
        assertEquals(0, detectedCount)

        // Silence resets counter
        engine.processPcmChunk(dummyChunk, 0.005f)

        // Sustained 4 loud frames trigger wake
        repeat(4) { engine.processPcmChunk(dummyChunk, 0.30f) }
        assertEquals(1, detectedCount)
        engine.stop()
    }

    @Test
    fun testCapabilityPromptsAndConductRules() {
        val conduct = PersonalityPromptBuilder.CONDUCT_BLOCK
        assertTrue(conduct.contains("COMPLETE SPOKEN ANSWERS ONLY"))
        assertTrue(conduct.contains("EXECUTE COMMANDS FIRST"))
        assertTrue(conduct.contains("read_screen"))
        assertTrue(conduct.contains("click_on_screen"))
        assertTrue(conduct.contains("scroll_screen"))

        val capPrompt = com.Two.assistant.voice.TwoCapabilityPrompts.getPrompt()
        assertTrue(capPrompt.contains("read_screen"))
        assertTrue(capPrompt.contains("click_on_screen"))
        assertTrue(capPrompt.contains("type_on_screen"))
        assertTrue(capPrompt.contains("scroll_screen"))
    }

    @Test
    fun testRiyaGfModeAndLiveInternetPrompt() {
        val gfPrompt = PersonalityPromptBuilder.build(
            personality = Personality.GF_MODE,
            languagePreference = LanguagePreference.AUTO,
            assistantName = "Two",
            userName = "Abhishek",
            liveInternetEnabled = true
        )
        assertTrue(gfPrompt.contains("Riya"))
        assertTrue(gfPrompt.contains("Abhishek"))
        assertTrue(gfPrompt.contains("JEALOUSY"))
        assertTrue(gfPrompt.contains("OWN FEELINGS"))
        assertTrue(gfPrompt.contains("LOYALTY"))
        assertTrue(gfPrompt.contains("web_search"))
        assertTrue(gfPrompt.contains("get_live_updates"))
    }

    @Test
    fun testFaceEmbeddingUtilsMathAndMatching() {
        val raw = floatArrayOf(3f, 4f, 0f, 0f)
        val norm = com.Two.assistant.vision.FaceEmbeddingUtils.l2Normalize(raw)
        assertEquals(0.6f, norm[0], 0.001f)
        assertEquals(0.8f, norm[1], 0.001f)

        assertEquals(1.0f, com.Two.assistant.vision.FaceEmbeddingUtils.cosineSimilarity(norm, norm), 0.001f)
        assertEquals(0.0f, com.Two.assistant.vision.FaceEmbeddingUtils.cosineSimilarity(norm, floatArrayOf(0f, 0f, 1f, 0f)), 0.001f)

        val ownerVec1 = floatArrayOf(0.9f, 0.2f, 0.1f, 0.0f)
        val ownerVec2 = floatArrayOf(0.88f, 0.24f, 0.12f, 0.0f)
        val centroid = com.Two.assistant.vision.FaceEmbeddingUtils.averageAndNormalize(listOf(ownerVec1, ownerVec2))
        val ownerProfile = com.Two.assistant.vision.FaceProfile(
            id = "owner-1",
            name = "Abhishek",
            isOwner = true,
            embeddings = listOf(
                com.Two.assistant.vision.FaceEmbeddingUtils.l2Normalize(ownerVec1),
                com.Two.assistant.vision.FaceEmbeddingUtils.l2Normalize(ownerVec2)
            ),
            centroid = centroid,
            enrolledAt = 1000L
        )

        val match = com.Two.assistant.vision.FaceEmbeddingUtils.findBestMatch(
            probe = floatArrayOf(0.89f, 0.22f, 0.11f, 0.0f),
            profiles = listOf(ownerProfile),
            threshold = 0.78f
        )
        assertNotNull(match)
        assertEquals("Abhishek", match!!.profile.name)
        assertTrue(match.profile.isOwner)
        assertTrue(match.confidencePercent in 70..99)

        val unknownMatch = com.Two.assistant.vision.FaceEmbeddingUtils.findBestMatch(
            probe = floatArrayOf(0.0f, 0.0f, 0.1f, 0.99f),
            profiles = listOf(ownerProfile),
            threshold = 0.78f
        )
        assertNull(unknownMatch)

        assertEquals("smiling happily", com.Two.assistant.vision.FaceEmbeddingUtils.computeMoodHint(0.82f, 0.9f, 0.9f))
        assertEquals("eyes closed / sleepy", com.Two.assistant.vision.FaceEmbeddingUtils.computeMoodHint(0.2f, 0.1f, 0.15f))
    }

    @Test
    fun testVisionPromptsIncludeCameraAndRecognition() {
        val capPrompt = com.Two.assistant.voice.TwoCapabilityPrompts.getPrompt()
        assertTrue(capPrompt.contains("check_camera_vision"))

        val gfPrompt = PersonalityPromptBuilder.build(
            personality = Personality.GF_MODE,
            languagePreference = LanguagePreference.AUTO,
            assistantName = "Two",
            userName = "Abhishek"
        )
        assertTrue(gfPrompt.contains("CAMERA VISION & FACE RECOGNITION"))
        assertTrue(gfPrompt.contains("check_camera_vision"))
    }

    @Test
    fun testChatSentimentAnalyzerTonesAndNegation() {
        val loveHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "Miss you jaan, I love you so much ❤️"),
            com.Two.assistant.engine.ChatMessage(role = "assistant", content = "Main bhi tumhe bahut pyar karti hoon meri jaan")
        )
        val loveSnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(loveHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.AFFECTIONATE, loveSnap.tone)
        assertTrue(loveSnap.valence > 0.4f)

        val jealousHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "Wait, who is she? Us ladki se kiske saath baat kar rahe the?")
        )
        val jealousSnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(jealousHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.JEALOUS, jealousSnap.tone)

        val happyHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "Yay! Aaj bahut maza aaya, awesome work! 🎉")
        )
        val happySnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(happyHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.HAPPY, happySnap.tone)

        // Negated positive + sad cue should yield SAD
        val sadHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "I am not happy today, bahut udaas aur mood off hai 😔")
        )
        val sadSnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(sadHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.SAD, sadSnap.tone)
        assertTrue(sadSnap.valence < 0f)

        val angryHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "Shut up! Yeh sab bakwas hai, bahut gussa aa raha hai")
        )
        val angrySnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(angryHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.ANGRY, angrySnap.tone)

        val curiousHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "How does Android Compose recomposition work? Please explain.")
        )
        val curiousSnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(curiousHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.CURIOUS, curiousSnap.tone)

        // Recency weighting: earlier curious turn overridden by strong recent affectionate turns
        val shiftedHistory = listOf(
            com.Two.assistant.engine.ChatMessage(role = "user", content = "Explain HTTP status codes?"),
            com.Two.assistant.engine.ChatMessage(role = "assistant", content = "200 means OK."),
            com.Two.assistant.engine.ChatMessage(role = "user", content = "Accha chhodo, love you baby, miss you ❤️")
        )
        val shiftedSnap = com.Two.assistant.sentiment.ChatSentimentAnalyzer.analyzeHistory(shiftedHistory)
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.AFFECTIONATE, shiftedSnap.tone)
    }

    @Test
    fun testSentimentPaletteDynamicShifting() {
        val baseDark = com.Two.assistant.ui.theme.DarkNovaColors
        val lovePalette = com.Two.assistant.sentiment.SentimentPalette.applyTo(
            base = baseDark,
            tone = com.Two.assistant.sentiment.EmotionalTone.AFFECTIONATE,
            darkTheme = true,
            intensity = 0.9f
        )
        val sadPalette = com.Two.assistant.sentiment.SentimentPalette.applyTo(
            base = baseDark,
            tone = com.Two.assistant.sentiment.EmotionalTone.SAD,
            darkTheme = true,
            intensity = 0.9f
        )
        val calmPalette = com.Two.assistant.sentiment.SentimentPalette.applyTo(
            base = baseDark,
            tone = com.Two.assistant.sentiment.EmotionalTone.CALM,
            darkTheme = true,
            intensity = 0.3f
        )

        assertEquals(baseDark.accent, calmPalette.accent)
        assertFalse(lovePalette.accent == baseDark.accent)
        assertFalse(sadPalette.accent == lovePalette.accent)
        assertFalse(sadPalette.backgroundGradientTop == lovePalette.backgroundGradientTop)
    }

    @Test
    fun testSpamClassifierRulesAndPrecedence() {
        val defaultConfig = com.Two.assistant.call.SpamClassifierConfig(
            allowList = listOf("+919811112222"),
            blockList = listOf("+919899998888"),
            bridgeSpamNumbers = setOf("7777666655"),
            blockHiddenNumbers = true,
            repeatWindowMinutes = 10,
            repeatThreshold = 3,
            prefixRules = com.Two.assistant.call.SpamClassifier.parsePrefixRules(
                com.Two.assistant.call.CallAssistantConfig.DEFAULT_SPAM_PREFIX_RULES_JSON
            )
        )

        // 1. Allow list overrides even telemarketer prefix
        val allowedEvenIfTelemarketer = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(
                rawNumber = "+91 98111-12222",
                verificationStatus = com.Two.assistant.call.CallerVerificationStatus.FAILED
            ),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.ALLOW, allowedEvenIfTelemarketer.decision)
        assertEquals(0, allowedEvenIfTelemarketer.score)

        // 2. Block list rejects immediately
        val blockedUser = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(rawNumber = "9899998888"),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.REJECT, blockedUser.decision)
        assertEquals(100, blockedUser.score)

        // 3. Bridge mark_spam rejects immediately
        val bridgeBlocked = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(rawNumber = "+917777666655"),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.REJECT, bridgeBlocked.decision)
        assertTrue(bridgeBlocked.matchedRules.contains("bridge_mark_spam"))

        // 4. Hidden / private number blocked when toggle ON
        val hiddenBlocked = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(rawNumber = "", isHiddenOrPrivate = true),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.REJECT, hiddenBlocked.decision)

        // 5. Prefix 140 rule rejects telemarketer
        val prefixBlocked = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(rawNumber = "+911408881234"),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.REJECT, prefixBlocked.decision)
        assertTrue(prefixBlocked.score >= 65)

        // 6. Repeated unknown caller burst within N minutes rejects
        com.Two.assistant.call.RecentUnknownCallerTracker.clearForTests()
        val t0 = 1_700_000_000_000L
        assertEquals(1, com.Two.assistant.call.RecentUnknownCallerTracker.recordAndCountWithinWindow("+919000011111", 10, t0))
        assertEquals(2, com.Two.assistant.call.RecentUnknownCallerTracker.recordAndCountWithinWindow("+919000011111", 10, t0 + 60_000L))
        val count3 = com.Two.assistant.call.RecentUnknownCallerTracker.recordAndCountWithinWindow("+919000011111", 10, t0 + 120_000L)
        assertEquals(3, count3)
        val repeatVerdict = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(
                rawNumber = "+919000011111",
                recentUnknownCallsInWindow = count3
            ),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.REJECT, repeatVerdict.decision)
        assertTrue(repeatVerdict.matchedRules.contains("repeat_unknown_burst"))

        // 7. Normal unknown number passes
        val cleanUnknown = com.Two.assistant.call.SpamClassifier.evaluate(
            input = com.Two.assistant.call.SpamEvaluationInput(
                rawNumber = "+919820012345",
                recentUnknownCallsInWindow = 1
            ),
            config = defaultConfig
        )
        assertEquals(com.Two.assistant.call.SpamDecision.ALLOW, cleanUnknown.decision)
    }

    @Test
    fun testCallForwardingCodeBuilders() {
        val noAnswer = com.Two.assistant.call.CallForwardingHelper.buildConditionalNoAnswerCode("+91 98765-43210", 10)
        assertEquals("**61*+919876543210**10#", noAnswer)

        // Step/clamp check: 2s -> 5s, 45s -> 30s
        assertEquals("**61*1234567890**5#", com.Two.assistant.call.CallForwardingHelper.buildConditionalNoAnswerCode("1234567890", 2))
        assertEquals("**61*1234567890**30#", com.Two.assistant.call.CallForwardingHelper.buildConditionalNoAnswerCode("1234567890", 45))

        assertEquals("**67*+919876543210#", com.Two.assistant.call.CallForwardingHelper.buildBusyCode("+919876543210"))
        assertEquals("**62*+919876543210#", com.Two.assistant.call.CallForwardingHelper.buildUnreachableCode("+919876543210"))
        assertEquals("*#61#", com.Two.assistant.call.CallForwardingHelper.buildStatusCheckCode())
        assertEquals("##61#", com.Two.assistant.call.CallForwardingHelper.buildDisableNoAnswerCode())
        assertEquals("##67#", com.Two.assistant.call.CallForwardingHelper.buildDisableBusyCode())
        assertEquals("##62#", com.Two.assistant.call.CallForwardingHelper.buildDisableUnreachableCode())
    }

    @Test
    fun testContactResolverCallMatchingAndDictatedDigits() {
        val contacts = listOf(
            com.Two.assistant.action.ResolvedContact("1", "Sanu", "+919811100001", "9811100001", 0.0),
            com.Two.assistant.action.ResolvedContact("2", "Sanu Sharma", "+919811100002", "9811100002", 0.0),
            com.Two.assistant.action.ResolvedContact("3", "Sanu Bhaiya", "+919811100003", "9811100003", 0.0),
            com.Two.assistant.action.ResolvedContact("4", "Rahul Verma", "+919822200004", "9822200004", 0.0)
        )

        // Exact match wins immediately even though Sanu Sharma & Sanu Bhaiya exist
        val exact = com.Two.assistant.action.ContactResolverV2.matchContacts("Sanu", contacts)
        assertTrue(exact is com.Two.assistant.action.ContactResolverV2.ResolutionResult.SingleMatch)
        assertEquals("+919811100001", (exact as com.Two.assistant.action.ContactResolverV2.ResolutionResult.SingleMatch).contact.phoneNumber)

        // Fuzzy/partial ambiguous match when exact contact absent
        val withoutExact = contacts.drop(1)
        val ambiguous = com.Two.assistant.action.ContactResolverV2.matchContacts("Sanu", withoutExact)
        assertTrue(ambiguous is com.Two.assistant.action.ContactResolverV2.ResolutionResult.Ambiguous)
        val opts = (ambiguous as com.Two.assistant.action.ContactResolverV2.ResolutionResult.Ambiguous).options
        assertTrue(opts.any { it.contains("Sanu Sharma") })
        assertTrue(opts.any { it.contains("Sanu Bhaiya") })

        // Unknown contact name must NOT return dictated digits
        assertTrue(com.Two.assistant.action.ContactResolverV2.matchContacts("Unknown Pizza Shop", contacts) is com.Two.assistant.action.ContactResolverV2.ResolutionResult.NoneFound)
        assertNull(com.Two.assistant.action.ContactResolverV2.extractDictatedDigits("Pizza Hut"))

        // Explicit dictated digits (>= 7 digits) succeed
        assertNotNull(com.Two.assistant.action.ContactResolverV2.extractDictatedDigits("+91 98765 43210"))
    }
}
