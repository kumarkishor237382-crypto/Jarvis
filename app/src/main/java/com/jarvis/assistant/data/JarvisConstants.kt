package com.jarvis.assistant.data

/**
 * Core app-wide constants for wake phrases, Gemini Live model/endpoint, and voices.
 */
object JarvisConstants {
    val WAKE_PHRASES: List<String> = listOf("hey jarvis", "ok jarvis", "jarvis")

    const val MODEL_GEMINI_LIVE_1 = "models/gemini-live-1"
    const val MODEL_GEMINI_31_FLASH_PREVIEW = "models/gemini-3.1-flash-live-preview"
    const val DEFAULT_MODEL = MODEL_GEMINI_LIVE_1
    val LIVE_MODELS: List<String> = listOf(
        MODEL_GEMINI_LIVE_1,
        MODEL_GEMINI_31_FLASH_PREVIEW
    )

    const val GEMINI_WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    const val DEFAULT_VOICE = "Kore"
    val FEMALE_VOICES: Set<String> = setOf("Kore", "Aoede", "Leda", "Zephyr")
    val ALL_VOICES: List<String> = listOf(
        "Aoede",
        "Charon",
        "Kore",
        "Fenrir",
        "Puck",
        "Leda",
        "Orus",
        "Zephyr"
    )

    fun modelDisplayName(model: String): String = model.removePrefix("models/")

    fun normalizeModel(model: String): String {
        val trimmed = model.trim()
        if (trimmed.isEmpty()) return DEFAULT_MODEL
        return if (trimmed.startsWith("models/")) trimmed else "models/$trimmed"
    }
}
