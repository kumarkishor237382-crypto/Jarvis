package com.jarvis.assistant.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.InputMode
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.memory.MemoryRepository
import com.jarvis.assistant.live.LiveVoiceSession
import com.jarvis.assistant.live.TranscriptEntry
import com.jarvis.assistant.live.TranscriptSpeaker
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.wake.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Serializes all microphone transitions so only WakeWordEngine OR LiveVoiceSession owns the mic.
 */
class JarvisController private constructor(context: Context) {

    private val appContext = context.applicationContext
    val prefs = JarvisPreferences(appContext)
    val memoryRepository = MemoryRepository(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val micExecutor = Executors.newSingleThreadExecutor()

    private val wakeWordEngine = WakeWordEngine(appContext)
    private val _hudToolStatus = MutableStateFlow<String?>(null)
    val hudToolStatus: StateFlow<String?> = _hudToolStatus.asStateFlow()

    private val toolDispatcher = ToolDispatcher(
        context = appContext,
        prefs = prefs,
        memoryRepository = memoryRepository,
        onVoiceSwitched = {
            activeSession?.requestVoiceReconnect()
        },
        onSendImageFrame = { b64 ->
            activeSession?.sendImageFrame(b64)
        },
        onToolStatusChanged = { status ->
            _hudToolStatus.value = status
        }
    )

    private val _orbState = MutableStateFlow(OrbState.STANDBY)
    val orbState: StateFlow<OrbState> = _orbState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _transientError = MutableStateFlow<String?>(null)
    val transientError: StateFlow<String?> = _transientError.asStateFlow()

    private val _phoneTaskRunning = MutableStateFlow(false)
    val phoneTaskRunning: StateFlow<Boolean> = _phoneTaskRunning.asStateFlow()

    private val _inputMode = MutableStateFlow(InputMode.VOICE)
    val inputMode: StateFlow<InputMode> = _inputMode.asStateFlow()

    private val _silentOutput = MutableStateFlow(false)
    val silentOutput: StateFlow<Boolean> = _silentOutput.asStateFlow()

    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<TranscriptEntry>> = _transcript.asStateFlow()

    private val nextTranscriptId = AtomicLong(1L)
    private val transcriptLock = Any()
    @Volatile
    private var openTranscriptSpeaker: TranscriptSpeaker? = null

    private val overlayManager = JarvisOverlayManager(appContext) {
        toggleManualSession()
    }
    @Volatile
    private var appInForeground: Boolean = false

    @Volatile
    private var activeSession: LiveVoiceSession? = null
    private var errorClearJob: Job? = null

    init {
        scope.launch {
            prefs.hudThemeFlow.collect { scheme ->
                overlayManager.updateVisuals(_orbState.value, _audioLevel.value, scheme)
            }
        }
    }

    fun setAppInForeground(inForeground: Boolean) {
        appInForeground = inForeground
        syncOverlayState()
    }

    fun syncOverlayState() {
        val shouldShow = !appInForeground &&
            prefs.isFloatingOrbEnabled() &&
            Settings.canDrawOverlays(appContext)
        if (shouldShow) {
            overlayManager.updateVisuals(_orbState.value, _audioLevel.value, prefs.getHudTheme())
            overlayManager.show()
        } else {
            overlayManager.hide()
        }
    }

    fun hideOverlay() {
        overlayManager.hide()
    }

    fun syncWakeWordServiceState() {
        val shouldRun = prefs.isWakeWordEnabled() && hasRecordAudioPermission()
        if (shouldRun) {
            val intent = Intent(appContext, JarvisForegroundService::class.java)
            ContextCompat.startForegroundService(appContext, intent)
            ensureWakeListeningIfStandby()
        } else {
            stopWakeWordOnly()
            if (activeSession == null) {
                appContext.stopService(Intent(appContext, JarvisForegroundService::class.java))
            }
        }
    }

    fun ensureWakeListeningIfStandby() {
        micExecutor.execute {
            if (activeSession != null) return@execute
            if (!prefs.isWakeWordEnabled() || !hasRecordAudioPermission()) {
                wakeWordEngine.stopSync()
                return@execute
            }
            if (!wakeWordEngine.isRunning()) {
                wakeWordEngine.start(
                    onWakeDetected = { onWakePhraseDetected() },
                    onError = { err -> showTransientError(err) }
                )
            }
        }
    }

    fun stopWakeWordOnly() {
        micExecutor.execute {
            wakeWordEngine.stopSync()
        }
    }

    fun isSessionActive(): Boolean = activeSession != null

    fun toggleInputMode() {
        val next = if (_inputMode.value == InputMode.VOICE) InputMode.TEXT else InputMode.VOICE
        _inputMode.value = next
        micExecutor.execute {
            activeSession?.setInputMode(next)
        }
    }

    fun toggleSilentOutput() {
        val next = !_silentOutput.value
        _silentOutput.value = next
        activeSession?.setSilentOutput(next)
    }

    fun sendTypedCommand(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        if (prefs.getApiKey().isNullOrBlank()) {
            showTransientError("add your api key in settings")
            return
        }
        micExecutor.execute {
            val running = activeSession
            if (running != null) {
                running.sendTextMessage(text)
                return@execute
            }
            if (_inputMode.value != InputMode.TEXT) {
                _inputMode.value = InputMode.TEXT
            }
            wakeWordEngine.stopSync()
            startLiveSessionInternal(initialMode = InputMode.TEXT)
            activeSession?.sendTextMessage(text)
        }
    }

    fun clearTranscript() {
        synchronized(transcriptLock) {
            openTranscriptSpeaker = null
            _transcript.value = emptyList()
        }
    }

    fun toggleManualSession() {
        micExecutor.execute {
            val running = activeSession
            if (running != null) {
                running.stop()
                return@execute
            }
            if (_inputMode.value == InputMode.VOICE && !hasRecordAudioPermission()) {
                showTransientError("mic permission needed")
                return@execute
            }
            if (prefs.getApiKey().isNullOrBlank()) {
                showTransientError("add your api key in settings")
                return@execute
            }
            wakeWordEngine.stopSync()
            startLiveSessionInternal(initialMode = _inputMode.value)
        }
    }

    fun cancelActiveTask() {
        toolDispatcher.cancel()
        _phoneTaskRunning.value = false
        JarvisForegroundService.updateNotificationState(appContext, taskRunning = false)
    }

    fun stopAll() {
        micExecutor.execute {
            activeSession?.stop()
            activeSession = null
            wakeWordEngine.stopSync()
            _orbState.value = OrbState.STANDBY
            _audioLevel.value = 0f
            _phoneTaskRunning.value = false
            _hudToolStatus.value = null
        }
    }

    private fun onWakePhraseDetected() {
        micExecutor.execute {
            wakeWordEngine.stopSync()
            if (prefs.getApiKey().isNullOrBlank()) {
                showTransientError("add your api key in settings")
                if (prefs.isWakeWordEnabled() && hasRecordAudioPermission()) {
                    wakeWordEngine.start(
                        onWakeDetected = { onWakePhraseDetected() },
                        onError = { err -> showTransientError(err) }
                    )
                }
                return@execute
            }
            startLiveSessionInternal()
        }
    }

    private fun startLiveSessionInternal(initialMode: InputMode = _inputMode.value) {
        if (activeSession != null) return
        val session = LiveVoiceSession(
            context = appContext,
            prefs = prefs,
            memoryRepository = memoryRepository,
            toolDispatcher = toolDispatcher,
            initialInputMode = initialMode,
            initialSilentOutput = _silentOutput.value,
            onStateChanged = { state ->
                _orbState.value = state
                overlayManager.updateVisuals(state, _audioLevel.value, prefs.getHudTheme())
            },
            onAudioLevel = { level ->
                _audioLevel.value = level
                overlayManager.updateVisuals(_orbState.value, level, prefs.getHudTheme())
            },
            onPhoneTaskRunning = { running ->
                _phoneTaskRunning.value = running
                if (prefs.isWakeWordEnabled()) {
                    JarvisForegroundService.updateNotificationState(appContext, taskRunning = running)
                }
            },
            onTranscriptDelta = { speaker, text, isNewTurn ->
                appendTranscript(speaker, text, isNewTurn)
            },
            onTurnFinished = {
                synchronized(transcriptLock) {
                    openTranscriptSpeaker = null
                }
            },
            onError = { err -> showTransientError(err) },
            onSessionFinished = { handleSessionFinished() }
        )
        activeSession = session
        session.start()
    }

    private fun appendTranscript(speaker: TranscriptSpeaker, rawText: String, isNewTurn: Boolean) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        synchronized(transcriptLock) {
            val current = _transcript.value.toMutableList()
            val canAppend = !isNewTurn && openTranscriptSpeaker == speaker && current.isNotEmpty()
            if (canAppend) {
                val last = current.removeAt(current.lastIndex)
                val needsSpace = last.text.isNotEmpty() &&
                    !last.text.endsWith(' ') &&
                    !text.startsWith(' ') &&
                    text.first() !in listOf('.', ',', '!', '?', ':', ';', '\'')
                val merged = if (needsSpace) "${last.text} $text" else "${last.text}$text"
                current.add(last.copy(text = merged.takeLast(MAX_ENTRY_CHARS)))
            } else {
                current.add(
                    TranscriptEntry(
                        id = nextTranscriptId.getAndIncrement(),
                        speaker = speaker,
                        text = text.takeLast(MAX_ENTRY_CHARS)
                    )
                )
                openTranscriptSpeaker = if (isNewTurn) null else speaker
            }
            while (current.size > MAX_TRANSCRIPT_ENTRIES) {
                current.removeAt(0)
            }
            _transcript.value = current
        }
    }

    private fun handleSessionFinished() {
        micExecutor.execute {
            activeSession = null
            _orbState.value = OrbState.STANDBY
            _audioLevel.value = 0f
            _phoneTaskRunning.value = false
            _hudToolStatus.value = null
            overlayManager.updateVisuals(OrbState.STANDBY, 0f, prefs.getHudTheme())
            if (prefs.isWakeWordEnabled() && hasRecordAudioPermission()) {
                JarvisForegroundService.updateNotificationState(appContext, taskRunning = false)
                wakeWordEngine.start(
                    onWakeDetected = { onWakePhraseDetected() },
                    onError = { err -> showTransientError(err) }
                )
            }
        }
    }

    private fun showTransientError(message: String) {
        scope.launch {
            errorClearJob?.cancel()
            _transientError.value = message.lowercase()
            errorClearJob = launch {
                delay(4_500L)
                _transientError.value = null
            }
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val MAX_TRANSCRIPT_ENTRIES = 30
        private const val MAX_ENTRY_CHARS = 500

        @Volatile
        private var instance: JarvisController? = null

        fun getInstance(context: Context): JarvisController {
            return instance ?: synchronized(this) {
                instance ?: JarvisController(context.applicationContext).also { instance = it }
            }
        }
    }
}
