package com.jarvis.assistant.live

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.JarvisConstants

/**
 * Builds Gemini Live functionDeclarations for vision, screen automation, notifications,
 * device system controls, and long-term memory tools.
 */
object ToolDeclarations {

    fun buildFunctionDeclarations(
        model: String = JarvisConstants.DEFAULT_MODEL,
        allowNonBlocking: Boolean = true
    ): JsonArray {
        val normalized = JarvisConstants.normalizeModel(model)
        val useNonBlocking = allowNonBlocking && (
            normalized == JarvisConstants.MODEL_GEMINI_LIVE_1 ||
                normalized == JarvisConstants.MODEL_GEMINI_4_LIVE
            )
        return JsonArray().apply {
            add(
                decl(
                    "get_system_stats",
                    "Get the user's Solo Leveling / Stark System RPG stats: level, rank, XP, daily streak, and active quests."
                )
            )

            add(
                decl(
                    "add_quest",
                    "Add a new custom real-life quest to the user's System HUD.",
                    props = mapOf(
                        "title" to prop("string", "Short quest title (e.g. Finish math homework)"),
                        "xp_reward" to prop("integer", "Optional XP reward (10..500, default 40)")
                    ),
                    required = listOf("title")
                )
            )

            add(
                decl(
                    "complete_quest",
                    "Mark an active quest complete, awarding XP and triggering a holographic popup.",
                    props = mapOf(
                        "title" to prop("string", "Quest title or ID to complete")
                    ),
                    required = listOf("title")
                )
            )

            add(
                decl(
                    "convene_council",
                    "Summon The Council: 3 distinct colored AI mini-orbs (Logic/Cyan, Devil's Advocate/Crimson, Strategist/Gold) that inspect the screen and debate the decision out loud in different voices before giving a final verdict.",
                    props = mapOf(
                        "topic" to prop("string", "The question, decision, or dilemma to debate")
                    ),
                    required = listOf("topic")
                )
            )

            add(
                decl(
                    "run_autonomous_task",
                    "Autonomously complete a multi-step task on the phone (open apps, tap, type, scroll, verify) until finished. Use this whenever the user asks to perform an action on the phone.",
                    props = mapOf(
                        "goal" to prop("string", "Full plain-English goal to accomplish on the phone")
                    ),
                    required = listOf("goal"),
                    nonBlocking = useNonBlocking
                )
            )

            add(decl("inspect_screen", "Inspect labeled interactive elements on the current screen."))

            add(
                decl(
                    "look_at_screen",
                    "Capture a live screenshot of the screen and send it for visual inspection when accessibility elements are missing or unlabeled.",
                    props = mapOf(
                        "reason" to prop("string", "Optional short reason for inspecting visually")
                    ),
                    nonBlocking = useNonBlocking
                )
            )

            add(
                decl(
                    "highlight_screen",
                    "Point at a UI element visually with a glowing pass-through targeting reticle and callout label instead of tapping it.",
                    props = mapOf(
                        "x" to prop("integer", "Normalized horizontal coordinate 0..1000"),
                        "y" to prop("integer", "Normalized vertical coordinate 0..1000"),
                        "label" to prop("string", "Short instruction label (e.g. Tap Dark Mode)"),
                        "duration_ms" to prop("integer", "Optional display duration in ms (default 5000)")
                    ),
                    required = listOf("x", "y", "label")
                )
            )

            add(
                decl(
                    "clear_highlights",
                    "Dismiss any active screen pointer annotations immediately."
                )
            )

            add(
                decl(
                    "set_screen_watch",
                    "Start or stop continuous live screen streaming (Skydive Mode).",
                    props = mapOf(
                        "enabled" to prop("boolean", "True to start watching the screen, false to stop")
                    ),
                    required = listOf("enabled")
                )
            )

            add(
                decl(
                    "tap_coordinates",
                    "Tap normalized screen coordinates (0..1000) based on visual inspection.",
                    props = mapOf(
                        "x" to prop("integer", "Normalized horizontal coordinate 0..1000"),
                        "y" to prop("integer", "Normalized vertical coordinate 0..1000"),
                        "reason" to prop("string", "What UI element is being tapped"),
                        "user_confirmed" to prop("boolean", "True only after user confirms a risky action")
                    ),
                    required = listOf("x", "y", "reason")
                )
            )

            add(
                decl(
                    "tap",
                    "Tap or long-press an element from the latest inspect_screen list.",
                    props = mapOf(
                        "number" to prop("integer", "1-based element number from inspect_screen"),
                        "label" to prop("string", "Exact element label from inspect_screen"),
                        "mode" to prop("string", "tap or long_press", listOf("tap", "long_press")),
                        "user_confirmed" to prop("boolean", "True only after user confirms a risky action")
                    ),
                    required = listOf("number", "label")
                )
            )

            add(
                decl(
                    "type_text",
                    "Type text into an editable field from the latest inspect_screen list.",
                    props = mapOf(
                        "number" to prop("integer", "1-based element number"),
                        "label" to prop("string", "Exact element label"),
                        "text" to prop("string", "Text to type"),
                        "submit" to prop("boolean", "Whether to submit/enter after typing"),
                        "clear_first" to prop("boolean", "Whether to clear existing text first")
                    ),
                    required = listOf("number", "label", "text")
                )
            )

            add(
                decl(
                    "scroll",
                    "Scroll the current screen.",
                    props = mapOf(
                        "direction" to prop("string", "Scroll direction", listOf("down", "up", "left", "right")),
                        "amount" to prop("string", "step or page", listOf("step", "page"))
                    ),
                    required = listOf("direction")
                )
            )

            add(
                decl(
                    "press_key",
                    "Press a global navigation or IME key.",
                    props = mapOf(
                        "key" to prop("string", "Key name", listOf("back", "home", "recents", "notifications", "enter"))
                    ),
                    required = listOf("key")
                )
            )

            add(
                decl(
                    "wait",
                    "Wait briefly for a loading screen to settle and inspect it again.",
                    props = mapOf(
                        "ms" to prop("integer", "Milliseconds to wait (200..2500)")
                    ),
                    required = listOf("ms")
                )
            )

            add(
                decl(
                    "open_app",
                    "Launch an installed app by name.",
                    props = mapOf("app_name" to prop("string", "Display name of the app")),
                    required = listOf("app_name")
                )
            )

            add(
                decl(
                    "open_url",
                    "Open a web URL directly in the browser or target app.",
                    props = mapOf("url" to prop("string", "HTTP or HTTPS URL")),
                    required = listOf("url")
                )
            )

            add(
                decl(
                    "control_media",
                    "Control active media playback or volume.",
                    props = mapOf(
                        "action" to prop(
                            "string",
                            "Media or volume action",
                            listOf("play", "pause", "play_pause", "next", "previous", "stop", "volume_up", "volume_down", "mute", "unmute")
                        )
                    ),
                    required = listOf("action")
                )
            )

            add(
                decl(
                    "set_volume",
                    "Set or adjust media volume.",
                    props = mapOf(
                        "percent" to prop("integer", "Target volume 0..100"),
                        "direction" to prop("string", "up, down, mute, or unmute")
                    )
                )
            )

            add(
                decl(
                    "toggle_flashlight",
                    "Turn the device flashlight on or off.",
                    props = mapOf("enabled" to prop("boolean", "True for on, false for off")),
                    required = listOf("enabled")
                )
            )

            add(
                decl(
                    "get_device_status",
                    "Get live battery percentage, charging state, and Wi-Fi or cellular network status."
                )
            )

            add(
                decl(
                    "get_notifications",
                    "Read recent non-sensitive notifications such as WhatsApp or SMS messages.",
                    props = mapOf(
                        "app_filter" to prop("string", "Optional app or sender filter (e.g. whatsapp, messages)")
                    ),
                    nonBlocking = useNonBlocking
                )
            )

            add(
                decl(
                    "set_alarm",
                    "Set an alarm using the clock app.",
                    props = mapOf(
                        "hour" to prop("integer", "Hour 0..23"),
                        "minute" to prop("integer", "Minute 0..59"),
                        "label" to prop("string", "Optional alarm label")
                    ),
                    required = listOf("hour", "minute")
                )
            )

            add(
                decl(
                    "set_timer",
                    "Start a countdown timer.",
                    props = mapOf(
                        "seconds" to prop("integer", "Duration in seconds"),
                        "label" to prop("string", "Optional timer label")
                    ),
                    required = listOf("seconds")
                )
            )

            add(
                decl(
                    "call_contact",
                    "Call a contact by name or phone number.",
                    props = mapOf(
                        "name" to prop("string", "Contact name or phone number"),
                        "user_confirmed" to prop("boolean", "True after user confirms an uncalled contact")
                    ),
                    required = listOf("name")
                )
            )

            add(
                decl(
                    "switch_persona",
                    "Switch the active AI persona between Jarvis (assistant) and Maya (sweet, caring virtual girlfriend companion). Changes voice, theme, and personality live.",
                    props = mapOf(
                        "persona" to prop("string", "Target AI persona", listOf("jarvis", "maya"))
                    ),
                    required = listOf("persona")
                )
            )

            add(
                decl(
                    "set_voice",
                    "Switch Jarvis's voice to one of the 8 built-in voices.",
                    props = mapOf(
                        "name" to prop(
                            "string",
                            "Voice name",
                            listOf("Aoede", "Charon", "Kore", "Fenrir", "Puck", "Leda", "Orus", "Zephyr")
                        )
                    ),
                    required = listOf("name")
                )
            )

            add(
                decl(
                    "save_memory",
                    "Save a lasting user fact, preference, or task summary to long-term memory.",
                    props = mapOf(
                        "category" to prop("string", "Memory type", listOf("fact", "preference", "task")),
                        "key" to prop("string", "Short unique topic slug (e.g. preferred_music_app)"),
                        "content" to prop("string", "Concise summary to remember"),
                        "importance" to prop("integer", "Importance 1..3 (3 = highest)")
                    ),
                    required = listOf("category", "key", "content")
                )
            )

            add(
                decl(
                    "search_memory",
                    "Search saved long-term memories by keyword, or pass empty query for recent memories.",
                    props = mapOf(
                        "query" to prop("string", "Search keyword or empty string")
                    ),
                    required = listOf("query")
                )
            )

            add(
                decl(
                    "task_done",
                    "Mark the multi-step phone task complete and reset the step budget.",
                    props = mapOf("summary" to prop("string", "Short plain-English summary")),
                    required = listOf("summary")
                )
            )
        }
    }

    private fun decl(
        name: String,
        description: String,
        props: Map<String, JsonObject> = emptyMap(),
        required: List<String> = emptyList(),
        nonBlocking: Boolean = false
    ): JsonObject {
        return JsonObject().apply {
            addProperty("name", name)
            addProperty("description", description)
            if (nonBlocking) {
                addProperty("behavior", "NON_BLOCKING")
            }
            if (props.isNotEmpty()) {
                val params = JsonObject().apply {
                    addProperty("type", "object")
                    val propObj = JsonObject()
                    for ((k, v) in props) propObj.add(k, v)
                    add("properties", propObj)
                    if (required.isNotEmpty()) {
                        val reqArr = JsonArray()
                        required.forEach { reqArr.add(it) }
                        add("required", reqArr)
                    }
                }
                add("parameters", params)
            }
        }
    }

    private fun prop(
        type: String,
        description: String,
        enumValues: List<String>? = null
    ): JsonObject {
        return JsonObject().apply {
            addProperty("type", type)
            addProperty("description", description)
            if (!enumValues.isNullOrEmpty()) {
                val arr = JsonArray()
                enumValues.forEach { arr.add(it) }
                add("enum", arr)
            }
        }
    }
}
