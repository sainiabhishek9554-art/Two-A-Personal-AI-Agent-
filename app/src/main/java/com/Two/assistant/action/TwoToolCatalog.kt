package com.Two.assistant.action

import com.Two.assistant.BuildStamp
import org.json.JSONArray
import org.json.JSONObject

object TwoToolCatalog {
    val ALL_TOOLS: List<ToolDefinition> by lazy {
        val list = mutableListOf(
            ToolDefinition(
                name = "web_search",
                description = "Search the live internet using Google Grounding for fresh facts, news, scores, weather, or prices. Call this whenever the user asks for current or time-sensitive information.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("query", JSONObject().apply {
                            put("type", "string")
                            put("description", "The specific search query")
                        })
                    })
                    put("required", JSONArray().put("query"))
                }
            ),
            ToolDefinition(
                name = "get_live_updates",
                description = "Fetch real-time live news headlines and current updates from the internet by topic or category (top, tech, sports, business, entertainment, world).",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("topic", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional specific topic like 'cricket', 'AI', 'gold price', or 'India news'")
                        })
                        put("category", JSONObject().apply {
                            put("type", "string")
                            put("description", "Category: top, tech, sports, business, entertainment, world")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "open_url",
                description = "Open an HTTP/HTTPS web address in the system browser.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("url", JSONObject().apply {
                            put("type", "string")
                            put("description", "The web URL starting with https:// or http://")
                        })
                    })
                    put("required", JSONArray().put("url"))
                }
            ),
            ToolDefinition(
                name = "open_website",
                description = "Open a website by common name (e.g., 'YouTube', 'Amazon', 'Wikipedia') or a saved site from user settings.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("name_or_domain", JSONObject().apply {
                            put("type", "string")
                            put("description", "The name of the site or domain to open")
                        })
                    })
                    put("required", JSONArray().put("name_or_domain"))
                }
            ),
            ToolDefinition(
                name = "fetch_page",
                description = "Download and read readable text from a web page to summarize or answer questions.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("url", JSONObject().apply {
                            put("type", "string")
                            put("description", "The URL of the webpage to fetch")
                        })
                    })
                    put("required", JSONArray().put("url"))
                }
            ),
            ToolDefinition(
                name = "open_app",
                description = "Launch an installed Android application by name.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("app_name", JSONObject().apply {
                            put("type", "string")
                            put("description", "The name of the application to launch")
                        })
                    })
                    put("required", JSONArray().put("app_name"))
                }
            ),
            ToolDefinition(
                name = "find_contact",
                description = "Search device contacts by name with fuzzy and phonetic matching.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("name", JSONObject().apply {
                            put("type", "string")
                            put("description", "The name of the contact to search for")
                        })
                    })
                    put("required", JSONArray().put("name"))
                }
            ),
            ToolDefinition(
                name = "call_contact",
                description = "Place a phone call. CRITICAL: If the user asks Two to speak, ask a question, or deliver ANY message on the call (e.g. '... ko call karo aur poocho ...'), you MUST pass `mission` and `mode='AI'` (or use `place_call`). Never call with empty mission when user gave a speaking/asking instruction!",
                riskLevel = ToolRiskLevel.HIGH,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("name", JSONObject().apply {
                            put("type", "string")
                            put("description", "The contact name")
                        })
                        put("phone_number", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional explicit phone number")
                        })
                        put("mission", JSONObject().apply {
                            put("type", "string")
                            put("description", "Required whenever user wants Two to say/ask anything on the call (e.g. 'kya banaya hai khane mein aaj')")
                        })
                        put("mode", JSONObject().apply {
                            put("type", "string")
                            put("description", "NORMAL or AI (set AI whenever mission is present)")
                        })
                        put("confirmed", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Set true after user confirms AI call readback")
                        })
                    })
                    put("required", JSONArray().put("name"))
                }
            ),
            ToolDefinition(
                name = "message_contact",
                description = "Send a WhatsApp or chat message to a contact. Requires explicit confirmation before sending.",
                riskLevel = ToolRiskLevel.HIGH,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("name", JSONObject().apply {
                            put("type", "string")
                            put("description", "Contact name as heard")
                        })
                        put("message_text", JSONObject().apply {
                            put("type", "string")
                            put("description", "The exact message to send")
                        })
                        put("platform", JSONObject().apply {
                            put("type", "string")
                            put("description", "Platform: whatsapp or default")
                        })
                    })
                    put("required", JSONArray().put("name").put("message_text"))
                }
            ),
            ToolDefinition(
                name = "play_on_youtube",
                description = "Search and immediately play a song, video, or trailer on YouTube.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("query", JSONObject().apply {
                            put("type", "string")
                            put("description", "Song or video search query")
                        })
                    })
                    put("required", JSONArray().put("query"))
                }
            ),
            ToolDefinition(
                name = "media_control",
                description = "Control media playback (pause, play, next, previous, volume_up, volume_down).",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("action", JSONObject().apply {
                            put("type", "string")
                            put("description", "Action: pause, play, next, previous, volume_up, volume_down")
                        })
                    })
                    put("required", JSONArray().put("action"))
                }
            ),
            ToolDefinition(
                name = "set_alarm",
                description = "Set an alarm on the phone for a specific time.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("time", JSONObject().apply {
                            put("type", "string")
                            put("description", "Time for the alarm, e.g. '07:00' or '7:30 AM'")
                        })
                        put("label", JSONObject().apply {
                            put("type", "string")
                            put("description", "Label for the alarm")
                        })
                    })
                    put("required", JSONArray().put("time"))
                }
            ),
            ToolDefinition(
                name = "set_timer",
                description = "Set a countdown timer on the phone.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("seconds", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Number of seconds")
                        })
                        put("label", JSONObject().apply {
                            put("type", "string")
                            put("description", "Label for timer")
                        })
                    })
                    put("required", JSONArray().put("seconds"))
                }
            ),
            ToolDefinition(
                name = "set_reminder",
                description = "Set a scheduled notification reminder.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("text", JSONObject().apply {
                            put("type", "string")
                            put("description", "The reminder content")
                        })
                        put("due_time", JSONObject().apply {
                            put("type", "string")
                            put("description", "When to remind")
                        })
                    })
                    put("required", JSONArray().put("text"))
                }
            ),
            ToolDefinition(
                name = "build_website",
                description = "Launch Website Forge to generate a complete interactive 3D website from a user prompt. Returns immediately.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("prompt", JSONObject().apply {
                            put("type", "string")
                            put("description", "Website topic or business idea")
                        })
                    })
                    put("required", JSONArray().put("prompt"))
                }
            ),
            ToolDefinition(
                name = "convert_photo_to_sketch",
                description = "Convert an image attachment to an artistic pencil, line art, charcoal, or ink sketch.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("style", JSONObject().apply {
                            put("type", "string")
                            put("description", "Sketch style: pencil, fine_line, charcoal, ink, colored_pencil")
                        })
                        put("attachment_id", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional attachment ID (defaults to latest photo)")
                        })
                    })
                    put("required", JSONArray().put("style"))
                }
            ),
            ToolDefinition(
                name = "remember",
                description = "Save an important fact or preference to the user's permanent encrypted local memory.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("fact", JSONObject().apply {
                            put("type", "string")
                            put("description", "The fact to remember")
                        })
                    })
                    put("required", JSONArray().put("fact"))
                }
            ),
            ToolDefinition(
                name = "recall",
                description = "Retrieve stored memories or past conversation facts matching a query.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("query", JSONObject().apply {
                            put("type", "string")
                            put("description", "Topic or question to recall")
                        })
                    })
                    put("required", JSONArray().put("query"))
                }
            ),
            ToolDefinition(
                name = "forget",
                description = "Delete a specific memory from permanent local storage.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("query", JSONObject().apply {
                            put("type", "string")
                            put("description", "The memory or topic to delete")
                        })
                    })
                    put("required", JSONArray().put("query"))
                }
            ),
            ToolDefinition(
                name = "set_orb_style",
                description = "Change the 3D living orb appearance style (SOLARIS, PEARL, ARCHER, ENERGY, MINIMAL, GLASS, AURORA, PLASMA).",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("style", JSONObject().apply {
                            put("type", "string")
                            put("description", "The orb style name")
                        })
                    })
                    put("required", JSONArray().put("style"))
                }
            ),
            ToolDefinition(
                name = "resume_task",
                description = "Answer a pending clarification question or confirm/cancel a pending task card.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("task_id", JSONObject().apply {
                            put("type", "string")
                            put("description", "ID of the pending task")
                        })
                        put("choice_or_confirmation", JSONObject().apply {
                            put("type", "string")
                            put("description", "User's selection or 'confirm'/'cancel'")
                        })
                    })
                    put("required", JSONArray().put("task_id").put("choice_or_confirmation"))
                }
            ),
            ToolDefinition(
                name = "read_screen",
                description = "Read and inspect everything currently visible on the phone screen via Accessibility (foreground app, clickable buttons, tabs, text items, input fields, and coordinates). Call this before clicking or whenever checking what is on screen.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("include_visual_analysis", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Set true if you also need a visual AI description of images/layout from a screenshot")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "click_on_screen",
                description = "Click, tap, or long-press any button, option, menu item, video, tab, chat, toggle, or link visible on the phone screen by its text, icon description, view ID, or #index from read_screen.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("target", JSONObject().apply {
                            put("type", "string")
                            put("description", "Visible text, content description, button label, or '#index' from read_screen")
                        })
                        put("long_press", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Set true for long-press instead of normal tap")
                        })
                    })
                    put("required", JSONArray().put("target"))
                }
            ),
            ToolDefinition(
                name = "tap_coordinates",
                description = "Tap or long-press an exact (x, y) pixel coordinate on the screen returned by read_screen.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("x", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Horizontal X coordinate in pixels")
                        })
                        put("y", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Vertical Y coordinate in pixels")
                        })
                        put("long_press", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Set true for long press")
                        })
                    })
                    put("required", JSONArray().put("x").put("y"))
                }
            ),
            ToolDefinition(
                name = "type_on_screen",
                description = "Type text into a search bar, message box, comment box, or editable field on screen and optionally submit/search.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("text", JSONObject().apply {
                            put("type", "string")
                            put("description", "Exact text to enter into the input field")
                        })
                        put("target_field", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional field hint/label/button like 'Search' or 'Message' to focus first")
                        })
                        put("submit", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Whether to press Enter/Search/Send after typing (default true)")
                        })
                    })
                    put("required", JSONArray().put("text"))
                }
            ),
            ToolDefinition(
                name = "scroll_screen",
                description = "Scroll or swipe the current screen in any direction (down, up, left, right).",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("direction", JSONObject().apply {
                            put("type", "string")
                            put("description", "Scroll direction: down, up, left, or right")
                        })
                        put("times", JSONObject().apply {
                            put("type", "integer")
                            put("description", "How many times to scroll (1 to 5, default 1)")
                        })
                    })
                    put("required", JSONArray().put("direction"))
                }
            ),
            ToolDefinition(
                name = "navigate_phone",
                description = "Perform system-wide navigation actions using Accessibility: back, home, recents, notifications, or quick_settings.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("action", JSONObject().apply {
                            put("type", "string")
                            put("description", "Navigation action: back, home, recents, notifications, quick_settings")
                        })
                    })
                    put("required", JSONArray().put("action"))
                }
            ),
            ToolDefinition(
                name = "open_device_settings",
                description = "Open an Android device settings screen directly (wifi, bluetooth, accessibility, display, sound, battery, apps, location, notifications, or main).",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("panel", JSONObject().apply {
                            put("type", "string")
                            put("description", "Settings panel: main, accessibility, wifi, bluetooth, display, sound, battery, apps, location, notifications")
                        })
                    })
                    put("required", JSONArray().put("panel"))
                }
            ),
            ToolDefinition(
                name = "read_notifications",
                description = "Read recent non-financial phone notifications captured by Notification Listener.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("limit", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Maximum notifications to return (default 10)")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "check_permissions_status",
                description = "Check live status of Accessibility Service, Notification Access, Camera, Contacts, Phone, SMS, and Microphone permissions.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject())
                }
            ),
            ToolDefinition(
                name = "check_camera_vision",
                description = "Look through the active live camera right now: returns who is recognized via on-device Face Recognition (name, primary owner status, confidence, facial mood/expression, face count) AND visual scene description using the latest camera frame.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("question", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional specific question about what the camera sees right now, e.g., 'Who is in front of me?', 'What am I wearing?', 'What am I holding?'")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "get_call_report",
                description = "Retrieve structured Call Assistant call reports, summaries, transcripts, and notes filtered optionally by contact, time ('today', 'yesterday', '2 hours', 'yyyy-MM-dd'), and limit. Narrate the result naturally in Hinglish (e.g., 'Sanu ne bola ki...').",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("contact", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional contact name or phone number to filter by")
                        })
                        put("since", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional time range like 'today', 'yesterday', '2 hours', 'week', or 'YYYY-MM-DD'")
                        })
                        put("limit", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Maximum number of call sessions to return (default 5)")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "list_unread_messages",
                description = "List all unread call notes, tasks, and messages taken by Two Call Assistant while you were busy.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject())
                }
            ),
            ToolDefinition(
                name = "mark_messages_read",
                description = "Mark Call Assistant unread messages/notes as read, either for a specific session_id or all unread notes.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("session_id", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional call session ID; omit to mark all unread call messages as read")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "search_calls",
                description = "Full-text search across Call Assistant call summaries, transcripts, notes, contact names, and phone numbers.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("query", JSONObject().apply {
                            put("type", "string")
                            put("description", "Keyword, topic, contact name, or phone number to search in call history")
                        })
                    })
                    put("required", JSONArray().put("query"))
                }
            ),
            ToolDefinition(
                name = "place_call",
                description = "Place a phone call in NORMAL mode or autonomous AI MISSION mode (e.g., 'Sanu ko call karo aur poochlo aaj shaam ko aa raha hai ki nahi'). Whenever a mission/message for the caller is provided, use mode='AI'. Exact contact match first, then fuzzy; asks which contact if ambiguous; reads back before dialing AI calls when confirmation is ON.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("contact", JSONObject().apply {
                            put("type", "string")
                            put("description", "Saved contact name (or explicitly dictated phone digits)")
                        })
                        put("mode", JSONObject().apply {
                            put("type", "string")
                            put("description", "NORMAL (direct device call) or AI (Two calls and speaks the mission to caller). Use AI whenever user wants Two to ask/tell something on the call.")
                        })
                        put("mission", JSONObject().apply {
                            put("type", "string")
                            put("description", "Exact message or question Two should convey/ask the caller, e.g. 'Poocho aaj shaam ko aa rahe ho ya nahi'")
                        })
                        put("max_turns", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Max conversational turns for AI mission call (default 8)")
                        })
                        put("confirmed", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Set true ONLY after user explicitly confirms the AI call readback")
                        })
                    })
                    put("required", JSONArray().put("contact"))
                }
            ),
            ToolDefinition(
                name = "configure_call_assistant",
                description = "Enable or configure Two's Call Assistant, Busy/Driving Mode, Custom Busy Message, and Auto-Answer Rules (OFF, BUSY_MODE, AFTER_DELAY, UNKNOWN_ONLY, ALL) via voice/chat command.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("master_enabled", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Turn Call Assistant ON or OFF")
                        })
                        put("busy_active", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Turn Boss Busy/Meeting/Driving mode ON or OFF")
                        })
                        put("busy_status", JSONObject().apply {
                            put("type", "string")
                            put("description", "What Two should tell callers when busy (e.g., 'Abhishek abhi drive kar rahe hain')")
                        })
                        put("auto_answer_mode", JSONObject().apply {
                            put("type", "string")
                            put("description", "OFF, BUSY_MODE, AFTER_DELAY, UNKNOWN_ONLY, or ALL")
                        })
                        put("auto_answer_delay_sec", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Seconds to ring before Two auto-answers (2..30)")
                        })
                        put("screen_unknown_with_ai", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Whether Two automatically screens unknown callers")
                        })
                        put("ignore_unknown_calls", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "If true, Two will NOT answer or react to unknown callers at all")
                        })
                        put("auto_cut_spam", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "If true, immediately reject/disconnect calls detected as spam")
                        })
                        put("add_special_number", JSONObject().apply {
                            put("type", "string")
                            put("description", "Phone number or contact name to save as a Special (VIP) number that Two will NEVER auto-answer")
                        })
                        put("remove_special_number", JSONObject().apply {
                            put("type", "string")
                            put("description", "Phone number or contact name to remove from Special (VIP) numbers")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "list_social_messages",
                description = "List recent incoming messages captured from Instagram, Facebook/Messenger, or WhatsApp notifications along with sender name, message text, and whether direct quick reply is ready.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("platform", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional filter: INSTAGRAM, FACEBOOK, WHATSAPP, or ALL")
                        })
                        put("unread_only", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "If true, only list unread messages (default false)")
                        })
                        put("limit", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Max messages to return (default 10)")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "reply_social_message",
                description = "Reply directly to an incoming Instagram, Facebook/Messenger, or WhatsApp message via notification inline reply. Can send explicit reply_text OR automatically craft an intelligent human-like reply from the user's instruction, AND optionally turn on autonomous auto-chat for future messages from that sender.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("platform", JSONObject().apply {
                            put("type", "string")
                            put("description", "Platform: INSTAGRAM, FACEBOOK, WHATSAPP, or omit for latest")
                        })
                        put("sender", JSONObject().apply {
                            put("type", "string")
                            put("description", "Sender name or handle (or omit/'latest' to reply to the most recent message on that platform)")
                        })
                        put("reply_text", JSONObject().apply {
                            put("type", "string")
                            put("description", "Exact reply text to send (optional if instruction is provided so Two drafts the reply smartly)")
                        })
                        put("instruction", JSONObject().apply {
                            put("type", "string")
                            put("description", "User guidance on what/how to reply (e.g. 'Bolna main gym mein hoon shaam ko call karunga, chill Hinglish mein')")
                        })
                        put("enable_auto_chat", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Set true if the user said 'aage se koi message aaye toh apne aap baat kar lena' so Two handles subsequent replies automatically")
                        })
                        put("auto_chat_instruction", JSONObject().apply {
                            put("type", "string")
                            put("description", "Custom ongoing conversation rules/persona/facts for future auto-replies to this sender")
                        })
                        put("max_auto_turns", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Max automatic replies allowed for this thread (default 10)")
                        })
                    })
                }
            ),
            ToolDefinition(
                name = "configure_auto_reply",
                description = "Enable, disable, update, pause, resume, or list Auto-Reply Engine rules for Instagram, Facebook, and WhatsApp with custom talking instructions, tone, and contact filters.",
                riskLevel = ToolRiskLevel.MEDIUM,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("action", JSONObject().apply {
                            put("type", "string")
                            put("description", "Action: ENABLE, DISABLE, UPDATE, LIST_RULES, STATUS, DELETE_RULE, PAUSE_ALL, RESUME_ALL")
                        })
                        put("platform", JSONObject().apply {
                            put("type", "string")
                            put("description", "INSTAGRAM, FACEBOOK, WHATSAPP, or ALL")
                        })
                        put("contact_filter", JSONObject().apply {
                            put("type", "string")
                            put("description", "Specific contact/username or '*' for everyone on that platform")
                        })
                        put("instruction", JSONObject().apply {
                            put("type", "string")
                            put("description", "User's exact instructions on how Two should talk and what to say/not say")
                        })
                        put("tone", JSONObject().apply {
                            put("type", "string")
                            put("description", "NATURAL_HINGLISH, FRIENDLY, PROFESSIONAL, CONCISE, WARM_CARING, or CUSTOM")
                        })
                        put("allow_groups", JSONObject().apply {
                            put("type", "boolean")
                            put("description", "Whether to auto-reply in group chats too (default false)")
                        })
                        put("max_turns", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Max consecutive AI replies per chat (default 10)")
                        })
                    })
                    put("required", JSONArray().put("action"))
                }
            ),
            ToolDefinition(
                name = "get_auto_reply_history",
                description = "Retrieve recent Instagram, Facebook, and WhatsApp auto-reply conversations and sent replies so Two can summarize who messaged and what Two replied.",
                riskLevel = ToolRiskLevel.LOW,
                parametersJson = JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject().apply {
                        put("platform", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional platform filter: INSTAGRAM, FACEBOOK, WHATSAPP, or ALL")
                        })
                        put("sender", JSONObject().apply {
                            put("type", "string")
                            put("description", "Optional sender name filter")
                        })
                        put("limit", JSONObject().apply {
                            put("type", "integer")
                            put("description", "Max log entries to return (default 15)")
                        })
                    })
                }
            )
        )

        if (BuildStamp.isDirect) {
            list.add(
                ToolDefinition(
                    name = "send_sms",
                    description = "Directly send an SMS text message to a phone number.",
                    riskLevel = ToolRiskLevel.HIGH,
                    parametersJson = JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().apply {
                            put("phone_number", JSONObject().apply {
                                put("type", "string")
                                put("description", "Recipient phone number")
                            })
                            put("text", JSONObject().apply {
                                put("type", "string")
                                put("description", "SMS text body")
                            })
                        })
                        put("required", JSONArray().put("phone_number").put("text"))
                    }
                )
            )
            list.add(
                ToolDefinition(
                    name = "execute_social_media_task",
                    description = "Post media to Instagram, Facebook, or YouTube. HIGH RISK: requires user confirmation before final publishing.",
                    riskLevel = ToolRiskLevel.HIGH,
                    parametersJson = JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().apply {
                            put("platform", JSONObject().apply {
                                put("type", "string")
                                put("description", "instagram, facebook, or youtube")
                            })
                            put("caption", JSONObject().apply {
                                put("type", "string")
                                put("description", "Post caption or video description")
                            })
                            put("title", JSONObject().apply {
                                put("type", "string")
                                put("description", "Title (for YouTube)")
                            })
                            put("mode", JSONObject().apply {
                                put("type", "string")
                                put("description", "PUBLISH or DRAFT")
                            })
                            put("dry_run", JSONObject().apply {
                                put("type", "boolean")
                                put("description", "If true, simulates without publishing")
                            })
                        })
                        put("required", JSONArray().put("platform").put("caption"))
                    }
                )
            )
        }

        list
    }

    /**
     * Formats tools for OpenAI/Groq /chat/completions API
     */
    fun getGroqToolsJson(): JSONArray {
        val arr = JSONArray()
        for (tool in ALL_TOOLS) {
            val toolObj = JSONObject().apply {
                put("type", "function")
                put("function", JSONObject().apply {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", tool.parametersJson)
                })
            }
            arr.put(toolObj)
        }
        return arr
    }

    /**
     * Formats tool declarations for Gemini Live and REST functionDeclarations
     */
    fun getGeminiFunctionDeclarations(): JSONArray {
        val arr = JSONArray()
        for (tool in ALL_TOOLS) {
            val func = JSONObject().apply {
                put("name", tool.name)
                put("description", tool.description)
                put("parameters", tool.parametersJson)
            }
            arr.put(func)
        }
        return arr
    }
}
