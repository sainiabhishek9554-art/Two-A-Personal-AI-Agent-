package com.Two.assistant

import androidx.room.Room
import com.Two.assistant.action.TwoToolCatalog
import com.Two.assistant.autoreply.AutoReplyDirection
import com.Two.assistant.autoreply.AutoReplyLlmBrain
import com.Two.assistant.autoreply.AutoReplyMessageEntity
import com.Two.assistant.autoreply.AutoReplyRepository
import com.Two.assistant.autoreply.AutoReplyRuleEntity
import com.Two.assistant.autoreply.AutoReplyRuleMatcher
import com.Two.assistant.autoreply.AutoReplySafetyGuard
import com.Two.assistant.autoreply.AutoReplyStatus
import com.Two.assistant.autoreply.AutoReplyTone
import com.Two.assistant.autoreply.SocialPlatform
import com.Two.assistant.memory.TwoDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoReplyEngineTests {

    @Test
    fun platformDetectionCoversInstagramFacebookAndWhatsApp() {
        assertEquals(SocialPlatform.INSTAGRAM, SocialPlatform.fromPackage("com.instagram.android"))
        assertEquals(SocialPlatform.FACEBOOK, SocialPlatform.fromPackage("com.facebook.orca"))
        assertEquals(SocialPlatform.FACEBOOK, SocialPlatform.fromPackage("com.facebook.katana"))
        assertEquals(SocialPlatform.FACEBOOK, SocialPlatform.fromPackage("com.facebook.mlite"))
        assertEquals(SocialPlatform.WHATSAPP, SocialPlatform.fromPackage("com.whatsapp"))
        assertEquals(SocialPlatform.WHATSAPP, SocialPlatform.fromPackage("com.whatsapp.w4b"))
        assertNull(SocialPlatform.fromPackage("com.google.android.gm"))
    }

    @Test
    fun ruleMatcherPrefersExactContactAndPlatformOverWildcards() {
        val globalRule = AutoReplyRuleEntity(
            id = "global",
            platform = SocialPlatform.ALL.id,
            contactFilter = "*",
            instruction = "Global default",
            enabled = true,
            updatedAt = 100L
        )
        val instaWildcard = AutoReplyRuleEntity(
            id = "insta_all",
            platform = SocialPlatform.INSTAGRAM.id,
            contactFilter = "*",
            instruction = "Instagram default",
            enabled = true,
            updatedAt = 200L
        )
        val instaExact = AutoReplyRuleEntity(
            id = "insta_aarav",
            platform = SocialPlatform.INSTAGRAM.id,
            contactFilter = "Aarav",
            instruction = "Talk like best friend",
            enabled = true,
            updatedAt = 150L
        )
        val disabledVip = AutoReplyRuleEntity(
            id = "disabled_vip",
            platform = SocialPlatform.WHATSAPP.id,
            contactFilter = "Riya",
            instruction = "Should be ignored",
            enabled = false,
            updatedAt = 999L
        )

        val rules = listOf(globalRule, instaWildcard, instaExact, disabledVip)

        assertEquals(
            "insta_aarav",
            AutoReplyRuleMatcher.findBestRule(rules, SocialPlatform.INSTAGRAM, "Aarav")?.id
        )
        assertEquals(
            "insta_all",
            AutoReplyRuleMatcher.findBestRule(rules, SocialPlatform.INSTAGRAM, "Neha")?.id
        )
        assertEquals(
            "global",
            AutoReplyRuleMatcher.findBestRule(rules, SocialPlatform.WHATSAPP, "Riya")?.id
        )
    }

    @Test
    fun safetyGuardBlocksOtpsSystemNoiseAndSelfEchoes() {
        assertTrue(AutoReplySafetyGuard.isSensitiveOrFinancial("Your OTP is 482910. Do not share."))
        assertTrue(AutoReplySafetyGuard.isSensitiveOrFinancial("Enter UPI PIN to proceed"))
        assertFalse(AutoReplySafetyGuard.isSensitiveOrFinancial("Hey bhai aaj shaam ko free ho?"))

        assertTrue(AutoReplySafetyGuard.isSystemOrSummaryText("WhatsApp", "Checking for new messages"))
        assertTrue(AutoReplySafetyGuard.isSystemOrSummaryText("Instagram", "3 new messages"))
        assertFalse(AutoReplySafetyGuard.isSystemOrSummaryText("Rohan Sharma", "Kal 5 baje milte hain"))

        assertTrue(
            AutoReplySafetyGuard.isSelfEcho(
                senderName = "Rohan",
                text = "Main gym mein hoon bhai, shaam ko call karta hoon",
                recentSentReplies = listOf("Main gym mein hoon bhai, shaam ko call karta hoon")
            )
        )
        assertTrue(AutoReplySafetyGuard.isSelfEcho("You", "Hi", emptyList()))
        assertFalse(
            AutoReplySafetyGuard.isSelfEcho(
                senderName = "Rohan",
                text = "Theek hai shaam ko milte hain",
                recentSentReplies = listOf("Main gym mein hoon bhai")
            )
        )

        assertTrue(AutoReplySafetyGuard.isGroupConversation("Rohan", "College Friends", false))
        assertFalse(AutoReplySafetyGuard.isGroupConversation("Rohan", "Rohan", false))
    }

    @Test
    fun promptBuilderIncludesCustomInstructionAndThreadHistory() {
        val sys = AutoReplyLlmBrain.buildSystemPrompt(
            ownerName = "Abhishek",
            platform = SocialPlatform.INSTAGRAM,
            senderName = "Karan",
            customInstruction = "Chill Hinglish mein bolna ki main editing mein busy hoon, raat 8 baje baat hogi",
            tone = AutoReplyTone.FRIENDLY,
            isGroup = false
        )
        assertTrue(sys.contains("Abhishek"))
        assertTrue(sys.contains("Instagram"))
        assertTrue(sys.contains("editing mein busy hoon"))

        val history = listOf(
            AutoReplyMessageEntity(
                platform = SocialPlatform.INSTAGRAM.id,
                senderKey = "INSTAGRAM:karan",
                senderName = "Karan",
                direction = AutoReplyDirection.INCOMING,
                text = "Bhai video edit hua?",
                timestamp = 1000L
            ),
            AutoReplyMessageEntity(
                platform = SocialPlatform.INSTAGRAM.id,
                senderKey = "INSTAGRAM:karan",
                senderName = "Karan",
                direction = AutoReplyDirection.OUTGOING_AI,
                text = "Bas chal raha hai bhai",
                timestamp = 2000L
            )
        )
        val ctx = AutoReplyLlmBrain.buildConversationContext("Karan", "Kab tak bhejega?", history)
        assertTrue(ctx.indexOf("Bhai video edit hua?") < ctx.indexOf("Bas chal raha hai bhai"))
        assertTrue(ctx.contains("Kab tak bhejega?"))
    }

    @Test
    fun roomDaoPersistsRulesMessagesAndCountsAiReplies() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, TwoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = AutoReplyRepository(db.autoReplyDao())

        val rule = repo.createOrUpdateRule(
            platform = SocialPlatform.INSTAGRAM,
            contactFilter = "Priya",
            instruction = "Polite Hinglish mein reply karna",
            tone = AutoReplyTone.FRIENDLY,
            enabled = true,
            allowGroups = false,
            maxTurnsPerChat = 8
        )
        assertNotNull(rule.id)
        assertEquals(1, repo.getEnabledRules().size)

        val senderKey = AutoReplySafetyGuard.normalizeSenderKey(SocialPlatform.INSTAGRAM, "Priya")
        repo.logMessage(
            AutoReplyMessageEntity(
                platform = SocialPlatform.INSTAGRAM.id,
                senderKey = senderKey,
                senderName = "Priya",
                direction = AutoReplyDirection.INCOMING,
                text = "Hi!",
                status = AutoReplyStatus.CAPTURED
            )
        )
        repo.logMessage(
            AutoReplyMessageEntity(
                platform = SocialPlatform.INSTAGRAM.id,
                senderKey = senderKey,
                senderName = "Priya",
                direction = AutoReplyDirection.OUTGOING_AI,
                text = "Hey Priya! Abhishek abhi busy hai, shaam ko reply karega.",
                ruleId = rule.id,
                status = AutoReplyStatus.SENT
            )
        )

        assertEquals(1, repo.countAiRepliesLast12Hours(senderKey))
        assertEquals(2, repo.getThreadHistory(senderKey, limit = 10).size)
        db.close()
    }

    @Test
    fun autoReplyToolsRegisteredInBothGroqAndGeminiSchemas() {
        val requiredTools = listOf(
            "list_social_messages",
            "reply_social_message",
            "configure_auto_reply",
            "get_auto_reply_history"
        )
        val catalogNames = TwoToolCatalog.ALL_TOOLS.map { it.name }.toSet()
        for (name in requiredTools) {
            assertTrue("Missing tool in catalog: $name", catalogNames.contains(name))
        }

        val groqArr = TwoToolCatalog.getGroqToolsJson()
        val groqNames = (0 until groqArr.length()).map {
            groqArr.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()

        val geminiArr = TwoToolCatalog.getGeminiFunctionDeclarations()
        val geminiNames = (0 until geminiArr.length()).map {
            geminiArr.getJSONObject(it).getString("name")
        }.toSet()

        for (name in requiredTools) {
            assertTrue("Missing in Groq tools: $name", groqNames.contains(name))
            assertTrue("Missing in Gemini tools: $name", geminiNames.contains(name))
        }
    }
}
