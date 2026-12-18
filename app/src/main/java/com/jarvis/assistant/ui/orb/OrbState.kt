package com.jarvis.assistant.ui.orb

/**
 * Visual and session states driving the holographic Jarvis orb.
 */
enum class OrbState {
    STANDBY,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR;

    fun statusLabel(): String = name.lowercase()
}
