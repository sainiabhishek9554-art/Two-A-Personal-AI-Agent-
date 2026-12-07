# Google Play Store Listing & Compliance Guide

## App Information
- **App Name:** Two AI
- **Category:** Productivity / Assistant
- **Target Audience:** 18+ (Adult content confirmed for emotional companion modes)
- **Distribution:** Google Play Store (Play flavor compliant)

## Store Listing Copy
### Short Description (up to 80 chars)
Voice-first, internet-connected personal AI assistant for tasks, chat, and creation.

### Full Description
Two AI is a voice-first, internet-connected personal assistant that lives on your phone like a capable human partner.

**Key Features:**
- **Natural Voice & Chat:** Speaks real-time Hindi, Hinglish, and English with zero beeps or delays.
- **Dual AI Engine:** Groq powers lightning-fast typed reasoning and tool execution; Gemini powers voice streaming, vision, and Website Forge.
- **Private & Safe:** All long-term memories and conversation notes are stored in an encrypted database strictly on your phone.
- **Absolute Financial Safety:** Two AI strictly forbids touching banking apps, UPI PIN pads, card details, or passwords. Your money stays entirely in your hands.
- **Website Forge:** Speak an idea like "build a cafe website", and watch Two design, code, and deploy an interactive 3D web page live.

## Play Store Compliance Statement
The Google Play version (`play` flavor) of Two AI complies strictly with all Google Play Developer Program Policies:
1. **No AccessibilityService Abuse:** The Play release replaces all AccessibilityService automations with standard Android system intents (`ACTION_SENDTO`, `ACTION_DIAL`, `ACTION_VIEW`).
2. **No SMS Permissions:** `SEND_SMS` and `READ_SMS` permissions are completely removed from the Play build.
3. **No Dynamic Code Loading:** All libraries and code are bundled at compile time.

## Permission Justifications
- **RECORD_AUDIO & FOREGROUND_SERVICE_MICROPHONE:** Essential for real-time bidirectional voice conversations and hands-free wake word detection when initiated by the user.
- **READ_CONTACTS:** Required solely to match spoken recipient names (e.g., "call Rahul") with fuzzy phonetic resolution. Contact data never leaves the device.
- **CALL_PHONE:** Initiates verified phone calls directly upon user voice or tap confirmation.
