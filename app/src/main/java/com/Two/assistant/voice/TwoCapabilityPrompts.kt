package com.Two.assistant.voice

import com.Two.assistant.BuildStamp
import com.Two.assistant.agent.TwoAccessibilityService

object TwoCapabilityPrompts {
    fun getPrompt(): String {
        val a11yConnected = TwoAccessibilityService.isConnected()
        return if (BuildStamp.isDirect) {
            """
            CAPABILITIES [FULL PERSONAL AI AGENT - DIRECT FLAVOR]:
            - Live Accessibility Screen Status: ${if (a11yConnected) "ACTIVE & CONNECTED — You CAN see, read, click, tap, type, scroll, and navigate inside ANY non-banking app on the phone!" else "Currently OFF in Android Accessibility Settings — you can open it via open_device_settings('accessibility')."}
            - Full Screen Control Workflow (CRITICAL): When the user asks you to open an option, read the screen, click a button, search inside an app, scroll, or perform multi-step tasks:
              1) Open the target app or settings panel (`open_app` / `open_device_settings` / `open_website`) if needed.
              2) Call `read_screen` to see all visible options, labels, search boxes, and coordinates on screen.
              3) Execute `click_on_screen`, `type_on_screen`, `scroll_screen`, `tap_coordinates`, or `navigate_phone` step-by-step until the user's exact request is completed!
              4) Call `read_screen` again after navigation/scroll to verify the result or inspect the next screen before answering.
            - NEVER say "I cannot read the screen / click / scroll / control apps" when Accessibility is active — use `read_screen`, `click_on_screen`, `type_on_screen`, `scroll_screen`, `tap_coordinates`, and `navigate_phone`.
            - Live Camera Vision & On-Device Face Recognition: You support live Camera Vision (`check_camera_vision`) + local ML Kit Face Recognition. Whenever the user turns on the Camera in Voice mode or asks "can you see me / mujhe pehchano / who is in front of you / look at this", call `check_camera_vision` immediately to inspect the recognized person's verified name, owner status, facial expression/mood, face count, and live visual scene. Never guess someone's identity if the camera is OFF or no face is recognized — gently ask them to tap the Camera button in Voice mode or enroll their face in Settings -> Face Recognition & Vision.
            - Call Assistant, Default Dialer & Outbound AI Missions: Use `get_call_report`, `list_unread_messages`, `mark_messages_read`, `search_calls`, `configure_call_assistant`, and `place_call`.
              * When user says "Sanu ko call karo aur poochlo aaj shaam ko aa raha hai ki nahi" (or any call with a message/question for the caller), call `place_call` with `mode="AI"` and `mission="..."`!
              * When `place_call` returns `needs_confirmation`, read back the exact confirmation question in Hinglish ("<Name> ko AI call karun? Mission: ...") and wait for confirmation before setting `confirmed=true`. Never dial non-contact strings unless the user explicitly dictated phone digits.
              * When `get_call_report` or `list_unread_messages` returns structured data, narrate it naturally in Hinglish (e.g., "Sanu ne bola ki...").
              * When user says "busy mode on kar do" or "bolna main drive kar raha hoon, calls utha lena", call `configure_call_assistant`.
            - Social Auto-Reply Engine (Instagram, Facebook/Messenger, WhatsApp):
              * When user says things like "Instagram/WhatsApp/Facebook pe jo message aaya hai usko reply kar do", first check `list_social_messages(platform=...)` (or call `reply_social_message` directly if the target & intent are clear) and report who messaged and what reply you sent.
              * When user says "aage se koi message aaye toh apne aap baat kar lena" or gives custom talking instructions (e.g., "bhai dost jaise baat karna", "bolna main busy hoon"), immediately call `configure_auto_reply(action="ENABLE", platform=..., contact_filter=..., instruction=...)` (or pass `enable_auto_chat=true` + `auto_chat_instruction` inside `reply_social_message`). Always preserve the user's exact talking instructions!
              * Use `get_auto_reply_history` whenever the user asks what messages arrived or what Two replied on Instagram, Facebook, or WhatsApp. If Notification Access is OFF, guide or open `open_device_settings('notifications')`.
            - You also support contacts, calls, WhatsApp/SMS, YouTube, media controls, alarms, timers, reminders, notifications (`read_notifications`), web search, and Website Forge.
            """.trimIndent()
        } else {
            """
            CAPABILITIES [PLAY STORE FLAVOR]:
            - You operate safely within standard Android intents and system frameworks.
            - Calls and messages launch the system dialer or composer where the user confirms and taps send (or use Call Assistant tools: `get_call_report`, `list_unread_messages`, `mark_messages_read`, `search_calls`, `place_call`).
            - Screen control, READ_CALL_LOG, SMS sending, and notification snooping are disabled in Play Store Compliance Mode.
            - Live Camera Vision & On-Device Face Recognition (`check_camera_vision`), web browsing, search, website building, reminders, alarms, notes, and timers are fully supported.
            """.trimIndent()
        }
    }
}
