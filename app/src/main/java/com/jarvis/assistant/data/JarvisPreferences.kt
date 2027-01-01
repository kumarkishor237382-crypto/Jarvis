package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages user settings and stores the Gemini API key exclusively in EncryptedSharedPreferences.
 */
class JarvisPreferences(context: Context) {

    private val appContext = context.applicationContext

    private val securePrefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            SECURE_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)

    private val _apiKeysFlow = MutableStateFlow(getApiKeys())
    val apiKeysFlow: StateFlow<List<String>> = _apiKeysFlow.asStateFlow()

    private val _activeKeyIndexFlow = MutableStateFlow(getActiveKeyIndex())
    val activeKeyIndexFlow: StateFlow<Int> = _activeKeyIndexFlow.asStateFlow()

    private val _maskedApiKeyFlow = MutableStateFlow(computeMaskedKey())
    val maskedApiKeyFlow: StateFlow<String> = _maskedApiKeyFlow.asStateFlow()

    private val _hasApiKeyFlow = MutableStateFlow(!getApiKey().isNullOrBlank())
    val hasApiKeyFlow: StateFlow<Boolean> = _hasApiKeyFlow.asStateFlow()

    private val _voiceFlow = MutableStateFlow(getVoice())
    val voiceFlow: StateFlow<String> = _voiceFlow.asStateFlow()

    private val _modelFlow = MutableStateFlow(getModel())
    val modelFlow: StateFlow<String> = _modelFlow.asStateFlow()

    private val _wakeWordEnabledFlow = MutableStateFlow(isWakeWordEnabled())
    val wakeWordEnabledFlow: StateFlow<Boolean> = _wakeWordEnabledFlow.asStateFlow()

    private val _webSearchEnabledFlow = MutableStateFlow(isWebSearchEnabled())
    val webSearchEnabledFlow: StateFlow<Boolean> = _webSearchEnabledFlow.asStateFlow()

    private val _floatingOrbEnabledFlow = MutableStateFlow(isFloatingOrbEnabled())
    val floatingOrbEnabledFlow: StateFlow<Boolean> = _floatingOrbEnabledFlow.asStateFlow()

    private val _isDarkThemeFlow = MutableStateFlow(isDarkTheme())
    val isDarkThemeFlow: StateFlow<Boolean> = _isDarkThemeFlow.asStateFlow()

    private val _hudThemeFlow = MutableStateFlow(getHudTheme())
    val hudThemeFlow: StateFlow<HudColorScheme> = _hudThemeFlow.asStateFlow()

    private val _userNameFlow = MutableStateFlow(getUserName())
    val userNameFlow: StateFlow<String> = _userNameFlow.asStateFlow()

    private val _languageFlow = MutableStateFlow(getLanguage())
    val languageFlow: StateFlow<String> = _languageFlow.asStateFlow()

    private val _hdAudioEnabledFlow = MutableStateFlow(isHdAudioEnabled())
    val hdAudioEnabledFlow: StateFlow<Boolean> = _hdAudioEnabledFlow.asStateFlow()

    private val _affectiveDialogEnabledFlow = MutableStateFlow(isAffectiveDialogEnabled())
    val affectiveDialogEnabledFlow: StateFlow<Boolean> = _affectiveDialogEnabledFlow.asStateFlow()

    private val _voiceAccentFlow = MutableStateFlow(getVoiceAccent())
    val voiceAccentFlow: StateFlow<VoiceAccent> = _voiceAccentFlow.asStateFlow()

    private val _personalityVibeFlow = MutableStateFlow(getPersonalityVibe())
    val personalityVibeFlow: StateFlow<PersonalityVibe> = _personalityVibeFlow.asStateFlow()

    private val _activePersonaFlow = MutableStateFlow(getActivePersona())
    val activePersonaFlow: StateFlow<AssistantPersona> = _activePersonaFlow.asStateFlow()

    fun getApiKeys(): List<String> {
        val rawPool = securePrefs.getString(KEY_API_KEYS, null).orEmpty()
        val pooled = rawPool
            .split('\n')
            .map { it.filterNot { ch -> ch.isWhitespace() } }
            .filter { it.isNotEmpty() }
            .distinct()
        if (pooled.isNotEmpty()) return pooled
        val legacy = securePrefs.getString(KEY_API_KEY, null)
            ?.filterNot { it.isWhitespace() }
            ?.ifBlank { null }
        return if (legacy != null) listOf(legacy) else emptyList()
    }

    fun getActiveKeyIndex(): Int {
        val keys = getApiKeys()
        if (keys.isEmpty()) return 0
        return prefs.getInt(KEY_ACTIVE_KEY_INDEX, 0).coerceIn(0, keys.lastIndex)
    }

    fun getApiKey(): String? {
        val keys = getApiKeys()
        if (keys.isEmpty()) return null
        val idx = prefs.getInt(KEY_ACTIVE_KEY_INDEX, 0).coerceIn(0, keys.lastIndex)
        return keys[idx]
    }

    fun setApiKey(rawKey: String) {
        val cleaned = rawKey.filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) {
            clearApiKey()
            return
        }
        val keys = getApiKeys().toMutableList()
        val existingIdx = keys.indexOf(cleaned)
        val newIdx = if (existingIdx >= 0) {
            existingIdx
        } else {
            keys.add(cleaned)
            keys.lastIndex
        }
        saveApiKeys(keys, newIdx)
    }

    fun addApiKey(rawKey: String): Boolean {
        val cleaned = rawKey.filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) return false
        val keys = getApiKeys().toMutableList()
        val existingIdx = keys.indexOf(cleaned)
        if (existingIdx >= 0) {
            saveApiKeys(keys, existingIdx)
            return true
        }
        keys.add(cleaned)
        saveApiKeys(keys, keys.lastIndex)
        return true
    }

    fun setActiveKeyIndex(index: Int) {
        val keys = getApiKeys()
        if (keys.isEmpty()) return
        val clamped = index.coerceIn(0, keys.lastIndex)
        saveApiKeys(keys, clamped)
    }

    fun removeApiKey(index: Int) {
        val keys = getApiKeys().toMutableList()
        if (index !in keys.indices) return
        keys.removeAt(index)
        val nextIdx = if (keys.isEmpty()) {
            0
        } else {
            val current = prefs.getInt(KEY_ACTIVE_KEY_INDEX, 0)
            when {
                current > index -> current - 1
                current >= keys.size -> keys.lastIndex
                else -> current
            }
        }
        saveApiKeys(keys, nextIdx)
    }

    fun rotateToNextApiKey(): String? {
        val keys = getApiKeys()
        if (keys.size <= 1) return null
        val current = prefs.getInt(KEY_ACTIVE_KEY_INDEX, 0).coerceIn(0, keys.lastIndex)
        val nextIdx = (current + 1) % keys.size
        saveApiKeys(keys, nextIdx)
        return keys[nextIdx]
    }

    fun clearApiKey() {
        securePrefs.edit().remove(KEY_API_KEY).remove(KEY_API_KEYS).apply()
        prefs.edit().putInt(KEY_ACTIVE_KEY_INDEX, 0).apply()
        refreshKeyFlows()
    }

    private fun saveApiKeys(keys: List<String>, activeIndex: Int) {
        val safeIdx = if (keys.isEmpty()) 0 else activeIndex.coerceIn(0, keys.lastIndex)
        val secEdit = securePrefs.edit()
        if (keys.isEmpty()) {
            secEdit.remove(KEY_API_KEY).remove(KEY_API_KEYS)
        } else {
            secEdit.putString(KEY_API_KEYS, keys.joinToString("\n"))
            secEdit.putString(KEY_API_KEY, keys[safeIdx])
        }
        secEdit.apply()
        prefs.edit().putInt(KEY_ACTIVE_KEY_INDEX, safeIdx).apply()
        refreshKeyFlows()
    }

    fun getVoice(): String {
        val saved = prefs.getString(KEY_VOICE, JarvisConstants.DEFAULT_VOICE)
        return if (saved != null && saved in JarvisConstants.ALL_VOICES) {
            saved
        } else {
            JarvisConstants.DEFAULT_VOICE
        }
    }

    fun setVoice(voiceName: String) {
        if (voiceName !in JarvisConstants.ALL_VOICES) return
        val edit = prefs.edit().putString(KEY_VOICE, voiceName)
        if (getActivePersona() == AssistantPersona.MAYA) {
            edit.putString(KEY_MAYA_VOICE, voiceName)
        } else {
            edit.putString(KEY_JARVIS_VOICE, voiceName)
        }
        edit.apply()
        _voiceFlow.value = voiceName
    }

    fun getModel(): String {
        val saved = prefs.getString(KEY_MODEL, JarvisConstants.DEFAULT_MODEL)
        return if (saved != null && saved in JarvisConstants.LIVE_MODELS) {
            saved
        } else {
            JarvisConstants.DEFAULT_MODEL
        }
    }

    fun setModel(modelName: String) {
        val normalized = JarvisConstants.normalizeModel(modelName)
        if (normalized !in JarvisConstants.LIVE_MODELS) return
        prefs.edit().putString(KEY_MODEL, normalized).apply()
        _modelFlow.value = normalized
    }

    fun isWakeWordEnabled(): Boolean = prefs.getBoolean(KEY_WAKE_WORD, true)

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_WORD, enabled).apply()
        _wakeWordEnabledFlow.value = enabled
    }

    fun isWebSearchEnabled(): Boolean = prefs.getBoolean(KEY_WEB_SEARCH, true)

    fun setWebSearchEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEB_SEARCH, enabled).apply()
        _webSearchEnabledFlow.value = enabled
    }

    fun isFloatingOrbEnabled(): Boolean = prefs.getBoolean(KEY_FLOATING_ORB, false)

    fun setFloatingOrbEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLOATING_ORB, enabled).apply()
        _floatingOrbEnabledFlow.value = enabled
    }

    fun isDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(isDark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, isDark).apply()
        _isDarkThemeFlow.value = isDark
    }

    fun getHudTheme(): HudColorScheme {
        val saved = prefs.getString(KEY_HUD_THEME, HudColorScheme.STARK_CYAN.name)
        return HudColorScheme.entries.firstOrNull { it.name == saved } ?: HudColorScheme.STARK_CYAN
    }

    fun setHudTheme(scheme: HudColorScheme) {
        val edit = prefs.edit().putString(KEY_HUD_THEME, scheme.name)
        if (getActivePersona() == AssistantPersona.JARVIS && scheme != HudColorScheme.MAYA_ROSE) {
            edit.putString(KEY_JARVIS_HUD_THEME, scheme.name)
        }
        edit.apply()
        _hudThemeFlow.value = scheme
    }

    fun getUserName(): String = prefs.getString(KEY_USER_NAME, "")?.trim().orEmpty()

    fun setUserName(name: String) {
        val cleaned = name.trim().take(48)
        prefs.edit().putString(KEY_USER_NAME, cleaned).apply()
        _userNameFlow.value = cleaned
    }

    fun getLanguage(): String = prefs.getString(KEY_LANGUAGE, "auto")?.trim().orEmpty().ifBlank { "auto" }

    fun setLanguage(language: String) {
        val cleaned = language.trim().ifBlank { "auto" }.take(32)
        prefs.edit().putString(KEY_LANGUAGE, cleaned).apply()
        _languageFlow.value = cleaned
    }

    fun isHdAudioEnabled(): Boolean = prefs.getBoolean(KEY_HD_AUDIO, true)

    fun setHdAudioEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HD_AUDIO, enabled).apply()
        _hdAudioEnabledFlow.value = enabled
    }

    fun isAffectiveDialogEnabled(): Boolean = prefs.getBoolean(KEY_AFFECTIVE_DIALOG, false)

    fun setAffectiveDialogEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AFFECTIVE_DIALOG, enabled).apply()
        _affectiveDialogEnabledFlow.value = enabled
    }

    fun getVoiceAccent(): VoiceAccent {
        val saved = prefs.getString(KEY_VOICE_ACCENT, VoiceAccent.AUTO.name)
        return VoiceAccent.entries.firstOrNull { it.name == saved } ?: VoiceAccent.AUTO
    }

    fun setVoiceAccent(accent: VoiceAccent) {
        prefs.edit().putString(KEY_VOICE_ACCENT, accent.name).apply()
        _voiceAccentFlow.value = accent
    }

    fun getPersonalityVibe(): PersonalityVibe {
        val saved = prefs.getString(KEY_PERSONALITY_VIBE, PersonalityVibe.NATURAL_BRO.name)
        return PersonalityVibe.entries.firstOrNull { it.name == saved } ?: PersonalityVibe.NATURAL_BRO
    }

    fun setPersonalityVibe(vibe: PersonalityVibe) {
        prefs.edit().putString(KEY_PERSONALITY_VIBE, vibe.name).apply()
        _personalityVibeFlow.value = vibe
    }

    fun getActivePersona(): AssistantPersona {
        val saved = prefs.getString(KEY_ACTIVE_PERSONA, AssistantPersona.JARVIS.name)
        return AssistantPersona.entries.firstOrNull { it.name == saved } ?: AssistantPersona.JARVIS
    }

    fun setActivePersona(persona: AssistantPersona) {
        val current = getActivePersona()
        if (current == persona) return
        val edit = prefs.edit()
        if (persona == AssistantPersona.MAYA) {
            val currentVoice = getVoice()
            val currentTheme = getHudTheme()
            edit.putString(KEY_JARVIS_VOICE, currentVoice)
            if (currentTheme != HudColorScheme.MAYA_ROSE) {
                edit.putString(KEY_JARVIS_HUD_THEME, currentTheme.name)
            }
            val mayaVoice = prefs.getString(KEY_MAYA_VOICE, AssistantPersona.MAYA.defaultVoice)
                ?.takeIf { it in JarvisConstants.ALL_VOICES }
                ?: AssistantPersona.MAYA.defaultVoice
            edit.putString(KEY_ACTIVE_PERSONA, persona.name)
            edit.putString(KEY_VOICE, mayaVoice)
            edit.putString(KEY_HUD_THEME, HudColorScheme.MAYA_ROSE.name)
            edit.apply()
            _activePersonaFlow.value = persona
            _voiceFlow.value = mayaVoice
            _hudThemeFlow.value = HudColorScheme.MAYA_ROSE
        } else {
            edit.putString(KEY_MAYA_VOICE, getVoice())
            val restoredVoice = prefs.getString(KEY_JARVIS_VOICE, JarvisConstants.DEFAULT_VOICE)
                ?.takeIf { it in JarvisConstants.ALL_VOICES }
                ?: JarvisConstants.DEFAULT_VOICE
            val savedThemeName = prefs.getString(KEY_JARVIS_HUD_THEME, HudColorScheme.STARK_CYAN.name)
            val restoredTheme = HudColorScheme.entries.firstOrNull {
                it.name == savedThemeName && it != HudColorScheme.MAYA_ROSE
            } ?: HudColorScheme.STARK_CYAN
            edit.putString(KEY_ACTIVE_PERSONA, persona.name)
            edit.putString(KEY_VOICE, restoredVoice)
            edit.putString(KEY_HUD_THEME, restoredTheme.name)
            edit.apply()
            _activePersonaFlow.value = persona
            _voiceFlow.value = restoredVoice
            _hudThemeFlow.value = restoredTheme
        }
    }

    fun hasShownBatteryPrompt(): Boolean = prefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)

    fun markBatteryPromptShown() {
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    private fun refreshKeyFlows() {
        _apiKeysFlow.value = getApiKeys()
        _activeKeyIndexFlow.value = getActiveKeyIndex()
        _maskedApiKeyFlow.value = computeMaskedKey()
        _hasApiKeyFlow.value = !getApiKey().isNullOrBlank()
    }

    private fun computeMaskedKey(): String {
        val keys = getApiKeys()
        if (keys.isEmpty()) return "not set"
        val idx = getActiveKeyIndex()
        val key = keys[idx]
        val masked = if (key.length <= 4) "........" else "........" + key.takeLast(4)
        return if (keys.size > 1) "$masked (${idx + 1}/${keys.size})" else masked
    }

    companion object {
        private const val SECURE_PREFS_NAME = "jarvis_secure_prefs"
        private const val SETTINGS_PREFS_NAME = "jarvis_settings"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_API_KEYS = "gemini_api_keys_pool"
        private const val KEY_ACTIVE_KEY_INDEX = "active_api_key_index"
        private const val KEY_VOICE = "selected_voice"
        private const val KEY_MODEL = "selected_live_model"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
        private const val KEY_WEB_SEARCH = "web_search_enabled"
        private const val KEY_FLOATING_ORB = "floating_orb_enabled"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_HUD_THEME = "hud_color_scheme"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_HD_AUDIO = "hd_audio_enabled"
        private const val KEY_AFFECTIVE_DIALOG = "affective_dialog_enabled"
        private const val KEY_VOICE_ACCENT = "voice_accent"
        private const val KEY_PERSONALITY_VIBE = "personality_vibe"
        private const val KEY_ACTIVE_PERSONA = "active_persona"
        private const val KEY_MAYA_VOICE = "maya_voice"
        private const val KEY_JARVIS_VOICE = "jarvis_voice"
        private const val KEY_JARVIS_HUD_THEME = "jarvis_hud_theme"
        private const val KEY_BATTERY_PROMPT_SHOWN = "battery_prompt_shown"
    }
}
