package com.jarvis.assistant.data

enum class HudColorScheme(val label: String) {
    STARK_CYAN("Stark Cyan"),
    JARVIS_GOLD("Jarvis Gold"),
    SHADOW_MONARCH("Shadow Monarch"),
    MARK_85_CRIMSON("Mark 85 Crimson"),
    MAYA_ROSE("Maya Rose")
}

enum class AssistantPersona(
    val displayName: String,
    val headerTag: String,
    val defaultVoice: String
) {
    JARVIS("Jarvis", "JARVIS", "Orus"),
    MAYA("Maya", "MAYA", "Aoede")
}

enum class InputMode(val label: String) {
    VOICE("VOICE"),
    TEXT("TEXT")
}

enum class VoiceAccent(val label: String, val languageCode: String?) {
    AUTO("Auto", null),
    BRITISH("British (en-GB)", "en-GB"),
    AMERICAN("American (en-US)", "en-US"),
    INDIAN("Indian (en-IN)", "en-IN")
}

enum class PersonalityVibe(val label: String) {
    NATURAL_BRO("Natural Bro"),
    CLASSIC_JARVIS("Classic Jarvis"),
    CHILL_DIRECT("Chill & Direct")
}

/**
 * Core app-wide constants for wake phrases, HUD themes, Gemini Live models, and voices.
 */
object JarvisConstants {
    const val WAKE_DISPLAY_PHRASE = "Wake up Jarvis"
    val WAKE_PHRASES: Set<String> = setOf(
        "wake up jarvis",
        "wakeup jarvis",
        "wake up jarves",
        "wake up jarvish"
    )

    const val MODEL_GEMINI_4_LIVE = "models/gemini-4-live"
    const val MODEL_GEMINI_LIVE_1 = "models/gemini-live-1"
    const val MODEL_GEMINI_31_FLASH_PREVIEW = "models/gemini-3.1-flash-live-preview"
    const val DEFAULT_MODEL = MODEL_GEMINI_LIVE_1
    val LIVE_MODELS: List<String> = listOf(
        MODEL_GEMINI_4_LIVE,
        MODEL_GEMINI_LIVE_1,
        MODEL_GEMINI_31_FLASH_PREVIEW
    )

    const val GEMINI_WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    const val GEMINI_REST_BASE =
        "https://generativelanguage.googleapis.com/v1beta/models"
    const val GITHUB_REPO = "kumarkishor237382-crypto/Jarvis"
    const val UPDATE_VERSION_JSON_URL =
        "https://github.com/$GITHUB_REPO/releases/latest/download/version.json"
    const val UPDATE_APK_FALLBACK_URL =
        "https://github.com/$GITHUB_REPO/releases/download/latest/Jarvis-debug.apk"
    const val TASK_VISION_MODEL = "gemini-3.5-flash-lite"
    val REST_MODEL_FALLBACKS: List<String> = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-2.5-flash"
    )

    const val DEFAULT_VOICE = "Kore"
    val FEMALE_VOICES: Set<String> = setOf("Kore", "Aoede", "Leda", "Fola", "Zephyr")
    val ALL_VOICES: List<String> = listOf(
        "Charon",
        "Fenrir",
        "Puck",
        "Orus",
        "Aoede",
        "Kore",
        "Fola",
        "Zephyr"
    )

    fun modelDisplayName(model: String): String = model.removePrefix("models/")

    fun modelShortTag(model: String): String {
        return when (normalizeModel(model)) {
            MODEL_GEMINI_4_LIVE -> "GEMINI-4"
            MODEL_GEMINI_LIVE_1 -> "LIVE-1"
            MODEL_GEMINI_31_FLASH_PREVIEW -> "3.1-FLASH"
            else -> modelDisplayName(model).uppercase().take(10)
        }
    }

    fun normalizeModel(model: String): String {
        val trimmed = model.trim()
        if (trimmed.isEmpty()) return DEFAULT_MODEL
        return if (trimmed.startsWith("models/")) trimmed else "models/$trimmed"
    }
}
