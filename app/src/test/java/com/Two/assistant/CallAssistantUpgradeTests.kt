package com.Two.assistant

import com.Two.assistant.call.BridgeRegistry
import com.Two.assistant.call.CallHandledBy
import com.Two.assistant.call.CallSpeaker
import com.Two.assistant.call.HybridBridgeClient
import com.Two.assistant.call.LiveCallUiState
import com.Two.assistant.call.OnDeviceCallVoiceEngine
import com.Two.assistant.call.OutboundAiCallRequest
import com.Two.assistant.call.SelfHostedWebSocketBridgeClient
import kotlinx.coroutines.runBlocking
import java.util.Locale
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.Two.assistant.call.CallAssistantConfig
import com.Two.assistant.call.CallerVerificationStatus
import com.Two.assistant.call.SpamClassifier
import com.Two.assistant.call.SpamClassifierConfig
import com.Two.assistant.call.SpamDecision
import com.Two.assistant.call.SpamEvaluationInput
import com.Two.assistant.call.SpamVerdict
import com.Two.assistant.action.TwoToolCatalog
import com.Two.assistant.call.AutoAnswerMode
import com.Two.assistant.call.AutoAnswerRuleEngine
import com.Two.assistant.call.CallAssistantSettings
import com.Two.assistant.call.CallConversationBrain
import com.Two.assistant.call.CallDirection
import com.Two.assistant.call.CallMission
import com.Two.assistant.call.CallUrgency
import com.Two.assistant.call.TwoCallStateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CallAssistantUpgradeTests {

    @Test
    fun phase1AutoAnswerRuleEngineCoversAllModesAndBlocksSpam() {
        val baseSettings = CallAssistantSettings(
            masterEnabled = true,
            autoAnswerMode = AutoAnswerMode.BUSY_MODE.id,
            autoAnswerDelaySeconds = 12,
            ownerBusyActive = false,
            screenUnknownWithAi = false,
            blockList = listOf("+919999888877")
        )

        // 1. Master OFF -> never auto answer
        val offMaster = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(masterEnabled = false, ownerBusyActive = true),
            isKnownContact = true,
            callerNumber = "+919811112222",
            isSpamOrBlocked = false
        )
        assertFalse(offMaster.shouldAutoAnswer)

        // 2. Spam or BlockList -> never auto answer
        val spamDecision = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(autoAnswerMode = AutoAnswerMode.ALL.id),
            isKnownContact = false,
            callerNumber = "+919811112222",
            isSpamOrBlocked = true
        )
        assertFalse(spamDecision.shouldAutoAnswer)

        val blockedListDecision = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(autoAnswerMode = AutoAnswerMode.ALL.id),
            isKnownContact = true,
            callerNumber = "9999888877",
            isSpamOrBlocked = false
        )
        assertFalse(blockedListDecision.shouldAutoAnswer)

        // 3. Busy Mode OFF for known contact -> rings normally
        val busyOffKnown = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings,
            isKnownContact = true,
            callerNumber = "+919811112222",
            isSpamOrBlocked = false
        )
        assertFalse(busyOffKnown.shouldAutoAnswer)

        // 4. Busy Mode ON -> answers quickly (2s)
        val busyOn = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(ownerBusyActive = true),
            isKnownContact = true,
            callerNumber = "+919811112222",
            isSpamOrBlocked = false
        )
        assertTrue(busyOn.shouldAutoAnswer)
        assertEquals(2, busyOn.delaySeconds)

        // 5. After Delay mode -> waits configured delay
        val afterDelay = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(autoAnswerMode = AutoAnswerMode.AFTER_DELAY.id, autoAnswerDelaySeconds = 15),
            isKnownContact = true,
            callerNumber = "+919811112222",
            isSpamOrBlocked = false
        )
        assertTrue(afterDelay.shouldAutoAnswer)
        assertEquals(15, afterDelay.delaySeconds)

        // 6. Unknown Only -> screens unknown, skips known contact
        val unknownOnlySaved = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(autoAnswerMode = AutoAnswerMode.UNKNOWN_ONLY.id),
            isKnownContact = true,
            callerNumber = "+919811112222",
            isSpamOrBlocked = false
        )
        assertFalse(unknownOnlySaved.shouldAutoAnswer)

        val unknownOnlyStranger = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(autoAnswerMode = AutoAnswerMode.UNKNOWN_ONLY.id),
            isKnownContact = false,
            callerNumber = "+919822223333",
            isSpamOrBlocked = false
        )
        assertTrue(unknownOnlyStranger.shouldAutoAnswer)

        // 7. Play Safe mode blocks auto-answer
        val playRestricted = AutoAnswerRuleEngine.evaluate(
            settings = baseSettings.copy(autoAnswerMode = AutoAnswerMode.ALL.id),
            isKnownContact = true,
            callerNumber = "+919811112222",
            isSpamOrBlocked = false,
            isPlayRestricted = true
        )
        assertFalse(playRestricted.shouldAutoAnswer)
    }

    @Test
    fun phase1PendingMissionQueueMatchesByNormalizedPhoneNumber() {
        val mission = CallMission(
            targetNumber = "+91 98765-43210",
            contactName = "Sanu",
            missionPrompt = "Poocho aaj shaam ko aa raha hai ki nahi",
            bossName = "Abhishek",
            introLine = "Hello main Two bol raha hoon"
        )
        TwoCallStateManager.registerPendingMission(mission)

        val consumed = TwoCallStateManager.consumePendingMission("09876543210")
        assertNotNull(consumed)
        assertEquals("Sanu", consumed?.contactName)
        assertEquals("Poocho aaj shaam ko aa raha hai ki nahi", consumed?.missionPrompt)

        // Consuming twice returns null
        assertNull(TwoCallStateManager.consumePendingMission("09876543210"))
    }

    @Test
    fun phase2OutboundMissionGreetingAndFollowUpBrain() {
        val settings = CallAssistantSettings(
            bossName = "Abhishek",
            language = "Hinglish",
            ownerBusyActive = true,
            ownerBusyStatus = "Abhishek abhi drive kar rahe hain"
        )
        val mission = CallMission(
            targetNumber = "+919811100001",
            contactName = "Sanu",
            missionPrompt = "Aaj shaam ko aa rahe ho ya nahi?",
            bossName = "Abhishek",
            introLine = settings.introLine
        )

        val outGreeting = CallConversationBrain.buildOpeningGreeting(
            mission = mission,
            settings = settings,
            callerNameOrNumber = "Sanu",
            isKnownContact = true,
            direction = CallDirection.OUT
        )
        assertTrue(outGreeting.contains("Sanu"))
        assertTrue(outGreeting.contains("Abhishek"))
        assertTrue(outGreeting.contains("shaam ko aa rahe ho"))

        // Partial answer without time triggers smart follow-up
        val followUp = CallConversationBrain.heuristicFallback(
            callerSpeech = "Haan aaunga par thoda late ho jaunga",
            mission = mission,
            settings = settings,
            turnCount = 1,
            maxTurns = 8
        )
        assertFalse(followUp.shouldHangUp)
        assertFalse(followUp.missionComplete)
        assertTrue(followUp.replyText.contains("kitne baje"))

        // Clear answer completes mission
        val jsonReply = """
            ```json
            {"reply_text":"Theek hai Sanu ji, main Abhishek ko bata deta hoon ki aap 7:30 baje aayenge.","should_hang_up":true,"mission_complete":true,"urgency":"NORMAL","caller_intent":"Confirmed Arrival","extracted_outcome":"Sanu shaam 7:30 baje aayega","is_spam":false}
            ```
        """.trimIndent()
        val parsed = CallConversationBrain.parseDecisionJson(
            raw = jsonReply,
            callerSpeech = "7:30 baje tak aaunga",
            mission = mission,
            settings = settings,
            turnCount = 2,
            maxTurns = 8
        )
        assertTrue(parsed.shouldHangUp)
        assertTrue(parsed.missionComplete)
        assertEquals("Sanu shaam 7:30 baje aayega", parsed.extractedOutcome)
        assertEquals(CallUrgency.NORMAL, parsed.urgency)
    }

    @Test
    fun phase2ToolsRegisteredInGroqAndGeminiSchemas() {
        val groqNames = (0 until TwoToolCatalog.getGroqToolsJson().length()).map {
            TwoToolCatalog.getGroqToolsJson().getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
        val geminiNames = (0 until TwoToolCatalog.getGeminiFunctionDeclarations().length()).map {
            TwoToolCatalog.getGeminiFunctionDeclarations().getJSONObject(it).getString("name")
        }.toSet()

        assertTrue(groqNames.contains("place_call"))
        assertTrue(groqNames.contains("configure_call_assistant"))
        assertTrue(geminiNames.contains("place_call"))
        assertTrue(geminiNames.contains("configure_call_assistant"))
    }

    @Test
    fun phase3ScreeningHintHandoffAndIncomingUrgentSpamFeedback() {
        // 1. Screening hint handoff normalizes phone numbers and consumes once
        val verdict = SpamVerdict(
            decision = SpamDecision.ALLOW,
            score = 45,
            reason = "STIR/SHAKEN failed",
            matchedRules = listOf("stir_shaken_failed")
        )
        TwoCallStateManager.recordScreeningHint("+91 98123-45678", verdict)
        val hint = TwoCallStateManager.consumeScreeningHint("09812345678")
        assertNotNull(hint)
        assertEquals(45, hint?.score)
        assertNull(TwoCallStateManager.consumeScreeningHint("+919812345678"))

        // 2. Incoming greetings honor Busy status and Unknown screening
        val settings = CallAssistantSettings(
            bossName = "Abhishek",
            language = "Hinglish",
            ownerBusyActive = true,
            ownerBusyStatus = "Abhishek abhi meeting mein hain"
        )
        val unknownGreeting = CallConversationBrain.buildOpeningGreeting(
            mission = null,
            settings = settings,
            callerNameOrNumber = "+919811122233",
            isKnownContact = false,
            direction = CallDirection.IN
        )
        assertTrue(unknownGreeting.contains("kaun bol rahe hain"))

        val busyKnownGreeting = CallConversationBrain.buildOpeningGreeting(
            mission = null,
            settings = settings,
            callerNameOrNumber = "Rohit Sharma",
            isKnownContact = true,
            direction = CallDirection.IN
        )
        assertTrue(busyKnownGreeting.contains("Rohit"))
        assertTrue(busyKnownGreeting.contains("meeting mein hain"))

        // 3. Urgent incoming detection -> URGENT urgency flag
        val urgentDecision = CallConversationBrain.heuristicFallback(
            callerSpeech = "Bhai hospital mein emergency hai turant baat karwao",
            mission = null,
            settings = settings,
            turnCount = 1,
            maxTurns = 7
        )
        assertEquals(CallUrgency.URGENT, urgentDecision.urgency)
        assertTrue(urgentDecision.replyText.contains("urgent", ignoreCase = true))

        // 4. Live spam detection -> isSpam=true + shouldHangUp=true + persisted spam feedback rejects future call
        val spamDecision = CallConversationBrain.heuristicFallback(
            callerSpeech = "Sir aapko personal loan aur credit card offer mil raha hai",
            mission = null,
            settings = settings,
            turnCount = 1,
            maxTurns = 7
        )
        assertTrue(spamDecision.isSpam)
        assertTrue(spamDecision.shouldHangUp)

        val context: Context = ApplicationProvider.getApplicationContext()
        CallAssistantConfig.markBridgeSpamFast(context, "+91 88001-12233", true)
        val spamSet = CallAssistantConfig.getBridgeSpamSetFast(context)
        val futureVerdict = SpamClassifier.evaluate(
            input = SpamEvaluationInput(
                rawNumber = "08800112233",
                verificationStatus = CallerVerificationStatus.UNKNOWN
            ),
            config = SpamClassifierConfig.fromSettings(settings, spamSet)
        )
        assertEquals(SpamDecision.REJECT, futureVerdict.decision)
    }

    @Test
    fun phase4SelfHostedWebSocketBridgeAndVoiceEngineSafety() = runBlocking {
        // 1. URL normalization + payload builders
        assertEquals("wss://bridge.two.local/ws", SelfHostedWebSocketBridgeClient.normalizeWsUrl("https://bridge.two.local/ws"))
        assertEquals("ws://192.168.1.50:8080/ws", SelfHostedWebSocketBridgeClient.normalizeWsUrl("http://192.168.1.50:8080/ws"))
        assertEquals("https://bridge.two.local/outbound", SelfHostedWebSocketBridgeClient.normalizeHttpEndpoint("wss://bridge.two.local/ws", "outbound"))

        val outboundReq = OutboundAiCallRequest(
            sessionId = "out_test_1",
            targetNumber = "+919811100001",
            contactName = "Sanu",
            mission = "Check evening arrival",
            bossName = "Abhishek",
            introLine = "Hello main Two bol raha hoon",
            language = "Hinglish",
            bridgeNumber = ""
        )
        val payload = SelfHostedWebSocketBridgeClient.buildOutboundPayload(outboundReq)
        assertEquals("start_outbound", payload.getString("type"))
        assertEquals("Sanu", payload.getString("contact_name"))
        assertEquals("Check evening arrival", payload.getString("mission"))

        // 2. Incoming bridge events parse cleanly
        val callResultJson = """
            {
              "type": "call_result",
              "session_id": "bridge_99",
              "direction": "OUT",
              "number": "+919811100001",
              "contact_name": "Sanu",
              "handled_by": "TWO_AI",
              "urgency": "NORMAL",
              "summary": "Sanu shaam 7 baje aayega",
              "turns": [{"speaker":"CALLER","text":"7 baje aaunga"}],
              "notes": [{"text":"Sanu at 7 PM","type":"MESSAGE"}]
            }
        """.trimIndent()
        val event = SelfHostedWebSocketBridgeClient.parseIncomingBridgeEvent(callResultJson)
        assertTrue(event is SelfHostedWebSocketBridgeClient.IncomingBridgeEvent.CallResult)
        val res = (event as SelfHostedWebSocketBridgeClient.IncomingBridgeEvent.CallResult).result
        assertEquals("bridge_99", res.sessionId)
        assertEquals(CallHandledBy.TWO_AI, res.handledBy)
        assertEquals(1, res.turns.size)
        assertEquals(1, res.notes.size)

        val liveTranscript = SelfHostedWebSocketBridgeClient.parseIncomingBridgeEvent(
            """{"type":"live_transcript","speaker":"CALLER","text":"Main 7 baje pahunchunga"}"""
        )
        assertTrue(liveTranscript is SelfHostedWebSocketBridgeClient.IncomingBridgeEvent.LiveTranscript)
        assertEquals(CallSpeaker.CALLER, (liveTranscript as SelfHostedWebSocketBridgeClient.IncomingBridgeEvent.LiveTranscript).speaker)

        // 3. HybridBridgeClient falls back cleanly when bridgeWsUrl is blank
        val context: Context = ApplicationProvider.getApplicationContext()
        val hybrid = HybridBridgeClient(context)
        val ack = hybrid.startOutbound(outboundReq)
        assertFalse(ack.accepted)
        assertTrue(ack.isStub)

        // 4. Voice engine locale + silence prompt + mic-missing safety
        assertEquals(Locale("en", "IN"), OnDeviceCallVoiceEngine.selectPreferredLocale("English"))
        assertEquals(Locale("hi", "IN"), OnDeviceCallVoiceEngine.selectPreferredLocale("Hinglish"))
        assertTrue(OnDeviceCallVoiceEngine.shouldPromptOnSilence(1))
        assertFalse(OnDeviceCallVoiceEngine.shouldPromptOnSilence(2))

        val dummyState = LiveCallUiState(
            sessionId = "voice_test_1",
            direction = CallDirection.OUT,
            number = "+919811100001",
            contactName = "Sanu",
            isKnownContact = true,
            phase = com.Two.assistant.call.LiveCallPhase.ACTIVE,
            startedAt = System.currentTimeMillis()
        )
        OnDeviceCallVoiceEngine.onCallConnectedForAi(context, dummyState)
        assertFalse(OnDeviceCallVoiceEngine.isActive())
        OnDeviceCallVoiceEngine.onBossTookOverCall()
        assertFalse(OnDeviceCallVoiceEngine.isActive())
    }

    @Test
    fun repairPassVerificationNormalizationFallbackLifecycleAndSpeechErrorCap() {
        val context: Context = ApplicationProvider.getApplicationContext()

        // 1. Phone number normalization strips '+' cleanly to match SpamClassifier
        assertEquals("9876543210", CallAssistantConfig.normalizeNumberKey("+91 98765-43210"))
        assertEquals("9876543210", CallAssistantConfig.normalizeNumberKey("09876543210"))
        assertEquals("1400912", CallAssistantConfig.normalizeNumberKey("+1400912"))

        // 2. Speech error retry bound & permission safety
        assertFalse(OnDeviceCallVoiceEngine.shouldRetrySpeechError(android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, 1))
        assertTrue(OnDeviceCallVoiceEngine.shouldRetrySpeechError(android.speech.SpeechRecognizer.ERROR_AUDIO, 1))
        assertTrue(OnDeviceCallVoiceEngine.shouldRetrySpeechError(android.speech.SpeechRecognizer.ERROR_AUDIO, 3))
        assertFalse(OnDeviceCallVoiceEngine.shouldRetrySpeechError(android.speech.SpeechRecognizer.ERROR_AUDIO, 4))

        // 3. call_contact supports mission & mode parameters so AI missions are never dropped
        val callContactTool = TwoToolCatalog.ALL_TOOLS.first { it.name == "call_contact" }
        val callContactProps = callContactTool.parametersJson.getJSONObject("properties")
        assertTrue(callContactProps.has("mission"))
        assertTrue(callContactProps.has("mode"))
        assertTrue(callContactProps.has("confirmed"))

        // 4. Non-ROLE_DIALER fallback incoming ringing -> startAiOnActiveCall -> takeOverCall -> end
        assertFalse(TwoCallStateManager.isInCallServiceAttached())
        TwoCallStateManager.onFallbackIncomingRinging(context, "+919876500111")
        val ringingState = TwoCallStateManager.liveCall.value
        assertNotNull(ringingState)
        assertEquals(com.Two.assistant.call.LiveCallPhase.RINGING, ringingState?.phase)

        TwoCallStateManager.startAiOnActiveCall(context)
        val aiActiveState = TwoCallStateManager.liveCall.value
        assertTrue(aiActiveState?.isAiControlling == true)

        TwoCallStateManager.takeOverCall(context)
        val takeoverState = TwoCallStateManager.liveCall.value
        assertFalse(takeoverState?.isAiControlling ?: true)
        assertEquals("Boss Active", takeoverState?.callerIntentBadge)

        TwoCallStateManager.onFallbackCallEnded(context)
        assertEquals(com.Two.assistant.call.LiveCallPhase.DISCONNECTED, TwoCallStateManager.liveCall.value?.phase)

        // 5. Fallback outbound mission OFFHOOK attaches LiveCallUiState automatically
        val outMission = CallMission(
            id = "fb_out_test",
            targetNumber = "+919811199988",
            contactName = "Sanu",
            missionPrompt = "Ask arrival time",
            bossName = "Abhishek",
            introLine = "Hello"
        )
        TwoCallStateManager.registerPendingMission(outMission)
        TwoCallStateManager.onFallbackCallOffhook(context)
        val outState = TwoCallStateManager.liveCall.value
        assertNotNull(outState)
        assertEquals("fb_out_test", outState?.sessionId)
        assertEquals(CallDirection.OUT, outState?.direction)
        assertTrue(outState?.isAiControlling == true)
        TwoCallStateManager.onFallbackCallEnded(context)
    }

    @Test
    fun smartCallSpeakAndListenRegressionTests() {
        // 1. Call.STATE_NEW (0) must map to DIALING (not premature ACTIVE)
        assertEquals(
            com.Two.assistant.call.LiveCallPhase.DIALING,
            TwoCallStateManager.mapTelecomState(android.telecom.Call.STATE_NEW)
        )
        assertEquals(
            com.Two.assistant.call.LiveCallPhase.DIALING,
            TwoCallStateManager.mapTelecomState(android.telecom.Call.STATE_DIALING)
        )

        // 2. Clean mission phrasing removes redundant "poocho ki" / "ask" prefix
        val settings = CallAssistantSettings(bossName = "Abhishek", language = "Hinglish")
        val rawMission = CallMission(
            targetNumber = "+919811122233",
            contactName = "Mummy",
            missionPrompt = "Poocho ki aaj khane mein kya banaya hai",
            bossName = "Abhishek",
            introLine = settings.introLine
        )
        val greeting = CallConversationBrain.buildOpeningGreeting(
            mission = rawMission,
            settings = settings,
            callerNameOrNumber = "Mummy",
            isKnownContact = true,
            direction = CallDirection.OUT
        )
        assertTrue(greeting.contains("Mummy ji"))
        assertTrue(greeting.contains("aaj khane mein kya banaya hai"))
        assertFalse(greeting.contains("Poocho ki"))

        // 3. Heuristic fallback must NOT hang up on caller saying "Hello kaun bol raha hai?"
        val probeDecision = CallConversationBrain.heuristicFallback(
            callerSpeech = "Hello kaun bol raha hai?",
            mission = rawMission,
            settings = settings,
            turnCount = 1,
            maxTurns = 8
        )
        assertFalse(probeDecision.shouldHangUp)
        assertFalse(probeDecision.missionComplete)
        assertTrue(probeDecision.replyText.contains("aaj khane mein kya banaya hai"))

        // 4. Implicit mission extraction catches call+ask Hinglish commands if LLM omits mission
        assertEquals(
            "kya banaya hai khane me aaj",
            TwoApp.parseImplicitMissionFromUtterance("Mummy ko call karo aur poocho ki kya banaya hai khane me aaj")
        )
        assertEquals(
            "what time he is coming tonight",
            TwoApp.parseImplicitMissionFromUtterance("Call Sanu and ask what time he is coming tonight?")
        )

        // 5. AudioRecord WAV & RMS helpers produce valid RIFF WAVE header and signal energy
        val silentPcm = ByteArray(640)
        assertEquals(0f, OnDeviceCallVoiceEngine.calculatePcmRms(silentPcm, silentPcm.size), 0.0001f)

        val tonePcm = ByteArray(640)
        var i = 0
        while (i < tonePcm.size) {
            val sample: Short = 4000
            tonePcm[i] = (sample.toInt() and 0xff).toByte()
            tonePcm[i + 1] = ((sample.toInt() shr 8) and 0xff).toByte()
            i += 2
        }
        assertTrue(OnDeviceCallVoiceEngine.calculatePcmRms(tonePcm, tonePcm.size) > 0.05f)
        val wav = OnDeviceCallVoiceEngine.buildWavBytes(tonePcm, 16000)
        assertEquals(44 + tonePcm.size, wav.size)
        assertEquals('R'.code.toByte(), wav[0])
        assertEquals('W'.code.toByte(), wav[8])
    }

    @Test
    fun voiceBridgeSessionAndHealthNormalizationTests() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()

        // 1. Health endpoint normalization handles bare domains, https, wss, and /ws suffix
        assertEquals(
            "https://two-bridge.onrender.com/health",
            SelfHostedWebSocketBridgeClient.normalizeHttpEndpoint("https://two-bridge.onrender.com/ws", "health")
        )
        assertEquals(
            "https://two-bridge.onrender.com/health",
            SelfHostedWebSocketBridgeClient.normalizeHttpEndpoint("two-bridge.onrender.com", "health")
        )
        assertEquals(
            "wss://two-bridge.onrender.com",
            SelfHostedWebSocketBridgeClient.normalizeWsUrl("two-bridge.onrender.com")
        )

        // 2. HybridBridgeClient.connectIfConfigured returns false gracefully when blank
        val hybrid = HybridBridgeClient(context)
        assertFalse(hybrid.connectIfConfigured())

        // 3. Bridge live session starts & completes cleanly in TwoCallStateManager
        val req = OutboundAiCallRequest(
            sessionId = "bridge_live_1",
            targetNumber = "+919811122244",
            contactName = "Sanu",
            mission = "Aaj shaam ko aa rahe ho ya nahi?",
            bossName = "Abhishek",
            introLine = "Hello main Two bol raha hoon",
            language = "Hinglish",
            bridgeNumber = "+15551234567"
        )
        TwoCallStateManager.startBridgeLiveSession(context, req)
        val live = TwoCallStateManager.liveCall.value
        assertNotNull(live)
        assertEquals("bridge_live_1", live?.sessionId)
        assertEquals("Voice Bridge • HD Audio", live?.callerIntentBadge)
        assertEquals(com.Two.assistant.call.LiveCallPhase.ACTIVE, live?.phase)

        TwoCallStateManager.appendTurn(CallSpeaker.CALLER, "Haan 7 baje aaunga", "BRIDGE_HD")
        assertTrue(TwoCallStateManager.liveCall.value?.turns?.any { it.text.contains("7 baje") } == true)

        TwoCallStateManager.completeBridgeLiveSession("bridge_live_1", "Sanu 7 baje aayega")
        val done = TwoCallStateManager.liveCall.value
        assertEquals(com.Two.assistant.call.LiveCallPhase.DISCONNECTED, done?.phase)
        assertEquals("Sanu 7 baje aayega", done?.statusNote)
    }

    @Test
    fun specialNumbersIgnoreUnknownAndAutoCutSpamTests() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()

        // 1. Special Number persistence + normalization
        CallAssistantConfig.addSpecialNumber(context, "+91 98111-77788")
        var stored = CallAssistantConfig.getSettings(context)
        assertTrue(CallAssistantConfig.isSpecialNumber("09811177788", stored.specialNumbers))

        // 2. Special Number is NEVER auto-answered even in ALL / BUSY_MODE / AFTER_DELAY
        val allModeBusy = stored.copy(
            masterEnabled = true,
            autoAnswerMode = AutoAnswerMode.ALL.id,
            ownerBusyActive = true,
            screenUnknownWithAi = true
        )
        val specialDecision = AutoAnswerRuleEngine.evaluate(
            settings = allModeBusy,
            isKnownContact = true,
            callerNumber = "09811177788",
            isSpamOrBlocked = false
        )
        assertFalse(specialDecision.shouldAutoAnswer)
        assertTrue(specialDecision.reason.contains("Special Number"))

        // 3. Special Number is ALWAYS allowed by SpamClassifier (never rejected)
        val specialSpamCheck = SpamClassifier.evaluate(
            input = SpamEvaluationInput(rawNumber = "+919811177788", recentUnknownCallsInWindow = 10),
            config = SpamClassifierConfig.fromSettings(allModeBusy)
        )
        assertEquals(SpamDecision.ALLOW, specialSpamCheck.decision)

        // 4. Ignore Unknown Callers stops auto-answer/AI reaction on unknown callers across ALL modes
        val ignoreUnknownSettings = allModeBusy.copy(
            ignoreUnknownCalls = true,
            autoAnswerMode = AutoAnswerMode.UNKNOWN_ONLY.id
        )
        val unknownDecision = AutoAnswerRuleEngine.evaluate(
            settings = ignoreUnknownSettings,
            isKnownContact = false,
            callerNumber = "+919822233445",
            isSpamOrBlocked = false
        )
        assertFalse(unknownDecision.shouldAutoAnswer)
        assertTrue(unknownDecision.reason.contains("ignored", ignoreCase = true))

        val unknownInAllMode = AutoAnswerRuleEngine.evaluate(
            settings = ignoreUnknownSettings.copy(autoAnswerMode = AutoAnswerMode.ALL.id),
            isKnownContact = false,
            callerNumber = "+919822233445",
            isSpamOrBlocked = false
        )
        assertFalse(unknownInAllMode.shouldAutoAnswer)

        // Non-special known contact still follows Busy/All rules
        val knownDecision = AutoAnswerRuleEngine.evaluate(
            settings = ignoreUnknownSettings.copy(autoAnswerMode = AutoAnswerMode.BUSY_MODE.id),
            isKnownContact = true,
            callerNumber = "+919833344556",
            isSpamOrBlocked = false
        )
        assertTrue(knownDecision.shouldAutoAnswer)

        // 5. Auto-Cut Spam immediately detects telemarketer / blocklist spam unless disabled or Special Number
        val spamCutSettings = allModeBusy.copy(autoCutSpam = true)
        val cutVerdict = TwoCallStateManager.evaluateAutoCutIncomingSpam(
            context = context,
            rawNumber = "+911409876543",
            isKnownContact = false,
            settings = spamCutSettings
        )
        assertNotNull(cutVerdict)
        assertEquals(SpamDecision.REJECT, cutVerdict?.decision)

        // Special number is never cut even if EvaluateAutoCut is checked
        assertNull(
            TwoCallStateManager.evaluateAutoCutIncomingSpam(
                context = context,
                rawNumber = "+919811177788",
                isKnownContact = false,
                settings = spamCutSettings
            )
        )

        // Auto-cut disabled -> returns null
        assertNull(
            TwoCallStateManager.evaluateAutoCutIncomingSpam(
                context = context,
                rawNumber = "+911409876543",
                isKnownContact = false,
                settings = spamCutSettings.copy(autoCutSpam = false)
            )
        )

        // 6. Tool schema exposes new call rule controls
        val cfgTool = TwoToolCatalog.ALL_TOOLS.first { it.name == "configure_call_assistant" }
        val props = cfgTool.parametersJson.getJSONObject("properties")
        assertTrue(props.has("ignore_unknown_calls"))
        assertTrue(props.has("auto_cut_spam"))
        assertTrue(props.has("add_special_number"))
        assertTrue(props.has("remove_special_number"))

        // Clean up Special Number
        CallAssistantConfig.removeSpecialNumber(context, "+919811177788")
        stored = CallAssistantConfig.getSettings(context)
        assertFalse(CallAssistantConfig.isSpecialNumber("9811177788", stored.specialNumbers))
    }
}
