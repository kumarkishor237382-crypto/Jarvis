package com.jarvis.assistant.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.AssistantPersona
import com.jarvis.assistant.data.DiagnosticLog
import com.jarvis.assistant.data.InputMode
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.SystemRpgEngine
import com.jarvis.assistant.data.memory.MemoryRepository
import com.jarvis.assistant.live.LiveVoiceSession
import com.jarvis.assistant.live.TranscriptEntry
import com.jarvis.assistant.live.TranscriptSpeaker
import com.jarvis.assistant.tools.ScreenInspector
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
import kotlinx.coroutines.isActive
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

    private val systemHudOverlay = SystemHudOverlay(appContext)
    val systemRpg = SystemRpgEngine(appContext) { popup ->
        systemHudOverlay.showPopup(popup)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val micExecutor = Executors.newSingleThreadExecutor()

    private val wakeWordEngine = WakeWordEngine(appContext)
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val annotationOverlay = JarvisAnnotationOverlay(appContext)
    private val skydivePillOverlay = SkydivePillOverlay(appContext) {
        interruptAndStopAutomation()
    }
    private val councilOverlay = CouncilOverlayManager(appContext) {
        stopCouncil()
    }
    private val councilScreenInspector = ScreenInspector(appContext)

    private val _councilState = MutableStateFlow(CouncilUiState())
    val councilState: StateFlow<CouncilUiState> = _councilState.asStateFlow()

    private val councilSession = CouncilSession(
        context = appContext,
        prefs = prefs,
        screenInspector = councilScreenInspector,
        onState = { state ->
            _councilState.value = state
            councilOverlay.updateState(state)
        },
        onFinished = {
            systemRpg.recordEvent(SystemRpgEngine.EVENT_COUNCIL_DONE)
            if (activeSession == null) {
                ensureWakeListeningIfStandby()
            }
        }
    )

    private val _hudToolStatus = MutableStateFlow<String?>(null)
    val hudToolStatus: StateFlow<String?> = _hudToolStatus.asStateFlow()

    private val _liveScreenWatch = MutableStateFlow(false)
    val liveScreenWatch: StateFlow<Boolean> = _liveScreenWatch.asStateFlow()

    private var screenWatchJob: Job? = null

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
        },
        onShowPointer = { x, y, label, durationMs ->
            annotationOverlay.showPointer(x, y, label, durationMs)
        },
        onClearHighlights = {
            annotationOverlay.clearPointer()
        },
        onSetScreenWatch = { enabled ->
            setLiveScreenWatch(enabled)
        },
        onTapRipple = { px, py ->
            annotationOverlay.showTapRipple(px, py)
        },
        onConveneCouncil = { topic ->
            startCouncil(topic)
        },
        systemRpg = systemRpg,
        onSkydiveProgress = { step, maxSteps, thought ->
            skydivePillOverlay.showOrUpdate(step, maxSteps, thought)
        },
        onSkydiveEnded = {
            skydivePillOverlay.hide()
        },
        onSwitchPersona = { target ->
            switchPersona(target, reconnectIfActive = true, fromVoiceTool = true)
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
        if (_phoneTaskRunning.value || _liveScreenWatch.value) {
            interruptAndStopAutomation()
        } else {
            toggleManualSession()
        }
    }
    @Volatile
    private var appInForeground: Boolean = false

    @Volatile
    private var activeSession: LiveVoiceSession? = null
    private var errorClearJob: Job? = null

    init {
        scope.launch {
            prefs.hudThemeFlow.collect { scheme ->
                overlayManager.updateVisuals(
                    state = _orbState.value,
                    audioLevel = _audioLevel.value,
                    scheme = scheme,
                    automating = _phoneTaskRunning.value,
                    screenWatch = _liveScreenWatch.value
                )
                annotationOverlay.updateTheme(scheme)
                skydivePillOverlay.updateTheme(scheme)
                councilOverlay.updateTheme(scheme)
                systemHudOverlay.updateTheme(scheme)
            }
        }
    }

    private fun pushOverlayVisuals() {
        overlayManager.updateVisuals(
            state = _orbState.value,
            audioLevel = _audioLevel.value,
            scheme = prefs.getHudTheme(),
            automating = _phoneTaskRunning.value,
            screenWatch = _liveScreenWatch.value
        )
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
            pushOverlayVisuals()
            overlayManager.show()
        } else {
            overlayManager.hide()
        }
    }

    fun hideOverlay() {
        overlayManager.hide()
    }

    fun destroyOverlays() {
        overlayManager.hide()
        annotationOverlay.destroy()
        skydivePillOverlay.destroy()
        councilOverlay.destroy()
        systemHudOverlay.destroy()
    }

    fun togglePersona() {
        val next = if (prefs.getActivePersona() == AssistantPersona.JARVIS) {
            AssistantPersona.MAYA
        } else {
            AssistantPersona.JARVIS
        }
        switchPersona(next, reconnectIfActive = true, fromVoiceTool = false)
    }

    fun switchPersona(
        persona: AssistantPersona,
        reconnectIfActive: Boolean = true,
        fromVoiceTool: Boolean = false
    ) {
        if (prefs.getActivePersona() == persona) return
        val wasActive = activeSession != null
        prefs.setActivePersona(persona)
        appendTranscript(
            TranscriptSpeaker.JARVIS,
            if (persona == AssistantPersona.MAYA) {
                "Hey! Maya online — bolo kya chal raha hai?"
            } else {
                "Jarvis back online."
            },
            isNewTurn = true
        )
        if (wasActive && reconnectIfActive) {
            scope.launch {
                if (fromVoiceTool) {
                    delay(450L)
                }
                val old = activeSession
                activeSession = null
                old?.stop()
                delay(180L)
                startLiveSessionInternal()
            }
        }
    }

    fun startCouncil(topic: String = "") {
        if (prefs.getApiKey().isNullOrBlank()) {
            showTransientError("add your api key in settings")
            return
        }
        micExecutor.execute {
            activeSession?.stop()
            activeSession = null
            setLiveScreenWatch(false)
            wakeWordEngine.stopSync()
            _orbState.value = OrbState.STANDBY
            _audioLevel.value = 0f
            _phoneTaskRunning.value = false
            _hudToolStatus.value = null
            pushOverlayVisuals()
            councilSession.start(topic)
        }
    }

    fun stopCouncil() {
        councilSession.stop()
        councilOverlay.hide()
        _councilState.value = CouncilUiState()
        ensureWakeListeningIfStandby()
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

    fun toggleLiveScreenWatch() {
        if (_liveScreenWatch.value) {
            setLiveScreenWatch(false)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            showTransientError("screen watch requires android 11+")
            return
        }
        if (JarvisAccessibilityService.instance == null) {
            showTransientError("enable phone control in settings")
            return
        }
        if (activeSession != null) {
            setLiveScreenWatch(true)
            return
        }
        if (prefs.getApiKey().isNullOrBlank()) {
            showTransientError("add your api key in settings")
            return
        }
        if (_inputMode.value == InputMode.VOICE && !hasRecordAudioPermission()) {
            showTransientError("mic permission needed")
            return
        }
        micExecutor.execute {
            wakeWordEngine.stopSync()
            startLiveSessionInternal(initialMode = _inputMode.value)
            setLiveScreenWatch(true)
        }
    }

    fun setLiveScreenWatch(enabled: Boolean): Boolean {
        if (!enabled) {
            screenWatchJob?.cancel()
            screenWatchJob = null
            _liveScreenWatch.value = false
            annotationOverlay.setLiveWatchBorder(false)
            pushOverlayVisuals()
            return true
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            showTransientError("screen watch requires android 11+")
            return false
        }
        if (JarvisAccessibilityService.instance == null) {
            showTransientError("enable phone control in settings")
            return false
        }
        if (activeSession == null) {
            return false
        }
        _liveScreenWatch.value = true
        annotationOverlay.setLiveWatchBorder(true)
        pushOverlayVisuals()
        startScreenWatchLoop()
        return true
    }

    private fun startScreenWatchLoop() {
        screenWatchJob?.cancel()
        screenWatchJob = scope.launch(Dispatchers.IO) {
            var lastFrameHash = 0L
            var hasLastFrame = false
            var lastSentElapsedMs = 0L
            try {
                while (isActive && _liveScreenWatch.value) {
                    val session = activeSession ?: break
                    val screenOn = runCatching { powerManager.isInteractive }.getOrDefault(true)
                    if (screenOn && session.isSetupComplete()) {
                        val capture = JarvisAccessibilityService.instance?.captureScreenWithMeta(
                            maxDim = SCREEN_WATCH_MAX_DIM,
                            quality = SCREEN_WATCH_QUALITY
                        )
                        if (capture != null && !capture.blocked && capture.base64Jpeg.isNotEmpty()) {
                            val now = SystemClock.elapsedRealtime()
                            val changed = !hasLastFrame || capture.frameHash != lastFrameHash
                            val keepaliveDue = now - lastSentElapsedMs >= SCREEN_WATCH_KEEPALIVE_MS
                            if (changed || keepaliveDue) {
                                session.sendImageFrame(capture.base64Jpeg)
                                lastFrameHash = capture.frameHash
                                hasLastFrame = true
                                lastSentElapsedMs = now
                            }
                        }
                    }
                    delay(SCREEN_WATCH_INTERVAL_MS)
                }
            } finally {
                if (activeSession == null) {
                    _liveScreenWatch.value = false
                    annotationOverlay.setLiveWatchBorder(false)
                    pushOverlayVisuals()
                }
            }
        }
    }

    fun interruptAndStopAutomation() {
        toolDispatcher.cancel()
        setLiveScreenWatch(false)
        annotationOverlay.clear()
        skydivePillOverlay.hide()
        activeSession?.interruptPlayback()
        _phoneTaskRunning.value = false
        _hudToolStatus.value = null
        JarvisForegroundService.updateNotificationState(appContext, taskRunning = false)
        pushOverlayVisuals()
    }

    fun cancelActiveTask() {
        interruptAndStopAutomation()
    }

    fun stopAll() {
        micExecutor.execute {
            councilSession.stop()
            councilOverlay.hide()
            _councilState.value = CouncilUiState()
            setLiveScreenWatch(false)
            annotationOverlay.clear()
            skydivePillOverlay.hide()
            activeSession?.stop()
            activeSession = null
            wakeWordEngine.stopSync()
            _orbState.value = OrbState.STANDBY
            _audioLevel.value = 0f
            _phoneTaskRunning.value = false
            _hudToolStatus.value = null
            pushOverlayVisuals()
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
            isScreenWatchActive = { _liveScreenWatch.value },
            onStateChanged = { state ->
                _orbState.value = state
                pushOverlayVisuals()
            },
            onAudioLevel = { level ->
                _audioLevel.value = level
                pushOverlayVisuals()
            },
            onPhoneTaskRunning = { running ->
                _phoneTaskRunning.value = running
                pushOverlayVisuals()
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
        systemRpg.recordEvent(SystemRpgEngine.EVENT_VOICE_CHECKIN)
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
            setLiveScreenWatch(false)
            annotationOverlay.clear()
            _orbState.value = OrbState.STANDBY
            _audioLevel.value = 0f
            _phoneTaskRunning.value = false
            _hudToolStatus.value = null
            pushOverlayVisuals()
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
        DiagnosticLog.log("APP", message)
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
        private const val SCREEN_WATCH_INTERVAL_MS = 1_200L
        private const val SCREEN_WATCH_KEEPALIVE_MS = 5_000L
        private const val SCREEN_WATCH_MAX_DIM = 540
        private const val SCREEN_WATCH_QUALITY = 55

        @Volatile
        private var instance: JarvisController? = null

        fun getInstance(context: Context): JarvisController {
            return instance ?: synchronized(this) {
                instance ?: JarvisController(context.applicationContext).also { instance = it }
            }
        }
    }
}
