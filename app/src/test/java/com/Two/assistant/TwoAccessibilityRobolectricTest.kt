package com.Two.assistant

import com.Two.assistant.action.TwoToolCatalog
import com.Two.assistant.safety.RiskGate
import com.Two.assistant.vision.FaceEmbeddingUtils
import com.Two.assistant.vision.FaceProfileStore
import com.Two.assistant.vision.VisionStateManager
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TwoAccessibilityRobolectricTest {

    @Test
    fun accessibilityToolsRegisteredAndSafeByRiskGate() {
        val toolNames = TwoToolCatalog.ALL_TOOLS.map { it.name }.toSet()
        val expectedScreenTools = listOf(
            "read_screen",
            "click_on_screen",
            "tap_coordinates",
            "type_on_screen",
            "scroll_screen",
            "navigate_phone",
            "open_device_settings",
            "read_notifications",
            "check_permissions_status",
            "check_camera_vision",
            "web_search",
            "get_live_updates"
        )
        for (name in expectedScreenTools) {
            assertTrue("Expected tool $name in TwoToolCatalog", toolNames.contains(name))
        }

        val clickDef = TwoToolCatalog.ALL_TOOLS.first { it.name == "click_on_screen" }
        val okDecision = RiskGate.checkRisk(
            clickDef,
            JSONObject().put("target", "Dark theme")
        )
        assertTrue(okDecision.isAllowed)
        assertFalse(okDecision.requiresConfirmation)

        val blockedDecision = RiskGate.checkRisk(
            clickDef,
            JSONObject().put("target", "Pay via Google Pay UPI PIN")
        )
        assertFalse(blockedDecision.isAllowed)

        val visionDef = TwoToolCatalog.ALL_TOOLS.first { it.name == "check_camera_vision" }
        assertTrue(RiskGate.checkRisk(visionDef, JSONObject().put("question", "Who is in front of me?")).isAllowed)
    }

    @Test
    fun faceProfileStoreAndVisionStateManagerTest() {
        val context = RuntimeEnvironment.getApplication()
        FaceProfileStore.clearAll(context)
        VisionStateManager.clear()

        assertFalse(FaceProfileStore.hasEnrolledOwner(context))

        val vec = FaceEmbeddingUtils.l2Normalize(floatArrayOf(0.8f, 0.5f, 0.2f, 0.1f))
        val saved = FaceProfileStore.saveProfile(
            context = context,
            name = "Abhishek",
            isOwner = true,
            embeddings = listOf(vec)
        )
        assertTrue(saved.isOwner)
        assertTrue(FaceProfileStore.hasEnrolledOwner(context))
        assertEquals("Abhishek", FaceProfileStore.getOwnerName(context))

        VisionStateManager.setCameraActive(true, useFrontCamera = true)
        VisionStateManager.updateRecognition(
            faceCount = 1,
            recognizedName = "Abhishek",
            isOwner = true,
            confidencePercent = 94,
            moodHint = "smiling happily"
        )
        val summary = VisionStateManager.buildVisionContextSummary(context)
        assertTrue(summary.contains("Abhishek"))
        assertTrue(summary.contains("VERIFIED PRIMARY OWNER"))
        assertTrue(summary.contains("94%"))

        VisionStateManager.clear()
        assertFalse(VisionStateManager.snapshot.value.isCameraActive)

        FaceProfileStore.deleteProfile(context, saved.id)
        assertNull(FaceProfileStore.getOwnerName(context))
    }

    @Test
    fun sentimentStateManagerAndLiveContextTest() {
        val context = RuntimeEnvironment.getApplication()
        com.Two.assistant.sentiment.SentimentStateManager.reset()

        val snap = com.Two.assistant.sentiment.SentimentStateManager.updateFromMessages(
            listOf(
                com.Two.assistant.engine.ChatMessage(role = "user", content = "Jaan miss you so much ❤️"),
                com.Two.assistant.engine.ChatMessage(role = "assistant", content = "Main bhi tumhe bahut yaad kar rahi hoon")
            )
        )
        assertEquals(com.Two.assistant.sentiment.EmotionalTone.AFFECTIONATE, snap.tone)

        val liveCtx = com.Two.assistant.context.LiveContext.buildContextBlock(
            context = context,
            personaName = "Riya (GF Mode)",
            userName = "Abhishek"
        )
        assertTrue(liveCtx.contains("Conversation Emotional Tone: Affectionate"))
        com.Two.assistant.sentiment.SentimentStateManager.reset()
    }

    @Test
    fun callToolsAndForwardingUriRegistered() {
        val toolNames = TwoToolCatalog.ALL_TOOLS.map { it.name }.toSet()
        listOf(
            "get_call_report",
            "list_unread_messages",
            "mark_messages_read",
            "search_calls",
            "place_call"
        ).forEach { name ->
            assertTrue("Expected Call Assistant tool $name", toolNames.contains(name))
        }

        // RiskGate allows Call Assistant tools
        val placeCallDef = TwoToolCatalog.ALL_TOOLS.first { it.name == "place_call" }
        assertTrue(RiskGate.checkRisk(placeCallDef, JSONObject().put("contact", "Sanu")).isAllowed)

        // Verify Android Uri encoding preserves **61* and encodes # -> %23
        val code = com.Two.assistant.call.CallForwardingHelper.buildConditionalNoAnswerCode("+919876543210", 10)
        val encodedUri = com.Two.assistant.call.CallForwardingHelper.toTelUriString(code)
        assertTrue(encodedUri.startsWith("tel:**61*"))
        assertTrue(encodedUri.endsWith("%23"))
    }

    @Test
    fun callMemoryRoomFtsAndEventSinkTest() = kotlinx.coroutines.runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = com.Two.assistant.memory.TwoDatabase.getInstance(context)
        val dao = db.callMemoryDao()
        dao.clearAllCallMemory()
        val repo = com.Two.assistant.call.CallMemoryRepository(dao)
        val sink = com.Two.assistant.call.RoomCallEventSink(context)

        val now = System.currentTimeMillis()
        sink.onBridgeCallResult(
            com.Two.assistant.call.BridgeCallResult(
                sessionId = "sess_sanu_1",
                direction = com.Two.assistant.call.CallDirection.IN,
                number = "+919811100001",
                contactName = "Sanu Sharma",
                startedAt = now - 5_000L,
                endedAt = now,
                handledBy = com.Two.assistant.call.CallHandledBy.TWO_AI,
                urgency = com.Two.assistant.call.CallUrgency.URGENT,
                summary = "Sanu ne bola ki parcel gate par rakha hai.",
                turns = listOf(
                    com.Two.assistant.call.BridgeTurnPayload(
                        ts = now - 4_000L,
                        speaker = com.Two.assistant.call.CallSpeaker.CALLER,
                        text = "Bhai parcel gate par rakh diya hai.",
                        mood = "neutral"
                    ),
                    com.Two.assistant.call.BridgeTurnPayload(
                        ts = now - 2_000L,
                        speaker = com.Two.assistant.call.CallSpeaker.TWO,
                        text = "Ji noted, main Boss ko bata dungi.",
                        mood = "helpful"
                    )
                ),
                notes = listOf(
                    com.Two.assistant.call.BridgeNotePayload(
                        text = "Collect Amazon parcel from security gate",
                        type = com.Two.assistant.call.CallNoteType.REMINDER,
                        isRead = false
                    )
                ),
                spamFlag = false
            )
        )

        val report = repo.getCallReport(contact = "Sanu", limit = 5)
        assertEquals(1, report.size)
        assertEquals("URGENT", report[0].session.urgency)
        assertEquals(2, report[0].turns.size)
        assertEquals(1, report[0].notes.size)

        // FTS + deep search
        val hitsByNote = repo.searchCalls("parcel")
        assertEquals(1, hitsByNote.size)
        assertEquals("sess_sanu_1", hitsByNote[0].id)

        // Unread messages + mark read
        val unreadBefore = repo.listUnreadMessagesWithCaller()
        assertEquals(1, unreadBefore.size)
        assertEquals("Sanu Sharma", unreadBefore[0].session?.contactName)

        val marked = repo.markMessagesRead("sess_sanu_1")
        assertEquals(1, marked)
        assertTrue(repo.listUnreadMessagesWithCaller().isEmpty())

        // Mark spam via sink updates fast cache for TwoCallScreeningService
        sink.onMarkSpam("+911409998888", isSpam = true, reason = "Telemarketer detected")
        val spamSet = com.Two.assistant.call.CallAssistantConfig.getBridgeSpamSetFast(context)
        assertTrue(spamSet.contains("1409998888"))
        dao.clearAllCallMemory()
    }
}

