package com.jarvis.assistant.live

import android.content.Context
import android.os.SystemClock
import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.InputMode
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.memory.MemoryRepository
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

enum class TranscriptSpeaker {
    USER,
    JARVIS
}

data class TranscriptEntry(
    val id: Long,
    val speaker: TranscriptSpeaker,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Manages one live Gemini voice/text conversation, parallel WebSocket connect, post-chime
 * pre-setup ring buffer (~600 ms), live transcription, audio routing, tool loop, silence timeout,
 * voice-switch reconnection, and up to 2 transient reconnect retries.
 */
class LiveVoiceSession(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val memoryRepository: MemoryRepository,
    private val toolDispatcher: ToolDispatcher,
    initialInputMode: InputMode = InputMode.VOICE,
    initialSilentOutput: Boolean = false,
    private val isScreenWatchActive: () -> Boolean = { false },
    private val onStateChanged: (OrbState) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onPhoneTaskRunning: (Boolean) -> Unit,
    private val onTranscriptDelta: (speaker: TranscriptSpeaker, text: String, isNewTurn: Boolean) -> Unit = { _, _, _ -> },
    private val onTurnFinished: () -> Unit = {},
    private val onError: (String) -> Unit,
    private val onSessionFinished: () -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioRouter = AudioSessionRouter(context)
    private val micRecorder = MicRecorder()
    private val pcmPlayer = PcmPlayer(
        hdAudio = prefs.isHdAudioEnabled(),
        onLevel = { level ->
            if (currentState == OrbState.SPEAKING) {
                onAudioLevel(level)
            }
        },
        onPlaybackStateChanged = { playing ->
            if (active.get()) {
                if (playing) {
                    markActivity()
                    updateState(OrbState.SPEAKING)
                } else if (currentState == OrbState.SPEAKING && !toolRunning.get()) {
                    markActivity()
                    updateState(OrbState.LISTENING)
                }
            }
        }
    )

    private val active = AtomicBoolean(false)
    private val toolRunning = AtomicBoolean(false)
    private val pendingVoiceReconnect = AtomicBoolean(false)
    private val chimeFinished = AtomicBoolean(false)

    private val audioLock = Any()
    private val preSetupBuffer = ArrayDeque<ByteArray>(PRE_SETUP_BUFFER_CHUNKS)
    private val pendingTextQueue = ArrayDeque<String>()

    @Volatile
    private var inputMode: InputMode = initialInputMode
    @Volatile
    private var silentOutput: Boolean = initialSilentOutput
    @Volatile
    private var currentState: OrbState = OrbState.LISTENING
    @Volatile
    private var lastActivityMs: Long = SystemClock.elapsedRealtime()
    @Volatile
    private var reconnectCount = 0
    @Volatile
    private var quotaRotatedCount = 0
    @Volatile
    private var setupCompleted = false
    @Volatile
    private var loudFramesDuringTool = 0

    private var client: GeminiLiveClient? = null
    private var silenceWatchJob: Job? = null
    private var voiceReconnectJob: Job? = null

    fun start() {
        if (!active.compareAndSet(false, true)) return
        val apiKey = prefs.getApiKey()
        if (apiKey.isNullOrBlank()) {
            onError("add your api key in settings")
            stopInternal(notify = true)
            return
        }

        toolDispatcher.resetTaskState()
        chimeFinished.set(inputMode == InputMode.TEXT)
        synchronized(audioLock) {
            preSetupBuffer.clear()
        }

        updateState(OrbState.LISTENING)
        markActivity()

        // Connect WebSocket immediately in parallel with audio setup and connect chime.
        connectSocket(apiKey)

        audioRouter.acquire(hdAudio = prefs.isHdAudioEnabled())
        pcmPlayer.start()

        if (inputMode == InputMode.VOICE) {
            ChimePlayer.playConnectChime {
                chimeFinished.set(true)
            }
            if (!startMicCapture()) {
                stopInternal(notify = true)
                return
            }
        }

        startSilenceWatchdog()
    }

    private fun startMicCapture(): Boolean {
        return micRecorder.start(
            onChunk = { pcm ->
                if (active.get() && inputMode == InputMode.VOICE && chimeFinished.get()) {
                    handleCapturedMicChunk(pcm)
                }
            },
            onLevel = { level ->
                if (inputMode == InputMode.VOICE && chimeFinished.get()) {
                    if (level > SPEECH_ACTIVITY_THRESHOLD) {
                        markActivity()
                    }
                    if (toolRunning.get()) {
                        if (level > BARGE_IN_SPEECH_THRESHOLD) {
                            loudFramesDuringTool++
                            if (loudFramesDuringTool >= 2) {
                                toolDispatcher.cancel()
                            }
                        } else {
                            loudFramesDuringTool = 0
                        }
                    } else {
                        loudFramesDuringTool = 0
                    }
                    if (currentState == OrbState.LISTENING) {
                        onAudioLevel(level)
                    }
                }
            },
            onError = { err ->
                onError(err)
                stopInternal(notify = true)
            }
        )
    }

    fun setInputMode(mode: InputMode) {
        if (inputMode == mode) return
        inputMode = mode
        markActivity()
        if (!active.get()) return

        if (mode == InputMode.TEXT) {
            synchronized(audioLock) {
                preSetupBuffer.clear()
            }
            micRecorder.stop()
            onAudioLevel(0f)
            client?.sendAudioStreamEnd()
        } else {
            chimeFinished.set(true)
            startMicCapture()
        }
    }

    fun setSilentOutput(silent: Boolean) {
        silentOutput = silent
        if (silent) {
            pcmPlayer.interrupt()
            if (active.get() && currentState == OrbState.SPEAKING && !toolRunning.get()) {
                updateState(OrbState.LISTENING)
            }
        }
    }

    fun sendTextMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || !active.get()) return
        toolDispatcher.onNewUserTurn()
        markActivity()
        onTranscriptDelta(TranscriptSpeaker.USER, text, true)
        updateState(OrbState.THINKING)

        val targetClient: GeminiLiveClient?
        synchronized(audioLock) {
            if (!setupCompleted) {
                pendingTextQueue.addLast(text)
                return
            }
            targetClient = client
        }
        targetClient?.sendTextMessage(text)
    }

    fun stop() {
        toolDispatcher.cancel()
        stopInternal(notify = true)
    }

    fun requestVoiceReconnect() {
        pendingVoiceReconnect.set(true)
    }

    fun isSetupComplete(): Boolean = active.get() && setupCompleted

    fun interruptPlayback() {
        pcmPlayer.interrupt()
        if (active.get() && currentState == OrbState.SPEAKING && !toolRunning.get()) {
            updateState(OrbState.LISTENING)
        }
    }

    fun sendImageFrame(base64Jpeg: String) {
        if (!active.get()) return
        client?.sendImageFrame(base64Jpeg)
    }

    private fun handleCapturedMicChunk(pcm: ByteArray) {
        val activeClient: GeminiLiveClient?
        synchronized(audioLock) {
            if (!setupCompleted) {
                if (preSetupBuffer.size >= PRE_SETUP_BUFFER_CHUNKS) {
                    preSetupBuffer.removeFirst()
                }
                preSetupBuffer.addLast(pcm)
                return
            }
            activeClient = client
        }
        activeClient?.sendAudioChunk(pcm)
    }

    private fun flushPreSetupBuffer(targetClient: GeminiLiveClient) {
        val drainedAudio: List<ByteArray>
        val drainedTexts: List<String>
        synchronized(audioLock) {
            setupCompleted = true
            drainedAudio = if (preSetupBuffer.isEmpty()) {
                emptyList()
            } else {
                ArrayList<ByteArray>(preSetupBuffer.size).apply {
                    while (preSetupBuffer.isNotEmpty()) {
                        add(preSetupBuffer.removeFirst())
                    }
                }
            }
            drainedTexts = if (pendingTextQueue.isEmpty()) {
                emptyList()
            } else {
                ArrayList<String>(pendingTextQueue.size).apply {
                    while (pendingTextQueue.isNotEmpty()) {
                        add(pendingTextQueue.removeFirst())
                    }
                }
            }
        }
        for (chunk in drainedAudio) {
            if (!active.get() || inputMode != InputMode.VOICE) break
            targetClient.sendAudioChunk(chunk)
        }
        for (text in drainedTexts) {
            if (!active.get()) break
            targetClient.sendTextMessage(text)
        }
    }

    private fun connectSocket(apiKey: String) {
        if (!active.get()) return
        synchronized(audioLock) {
            setupCompleted = false
        }
        val newClient = GeminiLiveClient()
        client = newClient

        val selectedVoice = prefs.getVoice()
        val selectedModel = prefs.getModel()
        val selectedAccent = prefs.getVoiceAccent()
        val selectedVibe = prefs.getPersonalityVibe()
        val activePersona = prefs.getActivePersona()
        val prompt = PromptBuilder.build(
            userName = prefs.getUserName(),
            language = prefs.getLanguage(),
            voiceName = selectedVoice,
            memories = memoryRepository.getCachedTopMemories(),
            vibe = selectedVibe,
            accent = selectedAccent,
            assistantPersona = activePersona
        )

        newClient.connect(
            apiKey = apiKey,
            model = selectedModel,
            voiceName = selectedVoice,
            systemInstruction = prompt,
            includeTools = true,
            enableWebSearch = prefs.isWebSearchEnabled(),
            languageCode = selectedAccent.languageCode,
            affectiveDialog = prefs.isAffectiveDialogEnabled(),
            listener = object : GeminiLiveClient.Listener {
                override fun onSetupComplete() {
                    if (!active.get() || client !== newClient) return
                    flushPreSetupBuffer(newClient)
                    reconnectCount = 0
                    quotaRotatedCount = 0
                    markActivity()
                    if (!pcmPlayer.isPlaying() && !toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                }

                override fun onAudioChunk(pcmBytes: ByteArray) {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    if (!silentOutput) {
                        pcmPlayer.enqueue(pcmBytes)
                    }
                }

                override fun onInterrupted() {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    if (toolRunning.get()) {
                        toolDispatcher.cancel()
                    }
                    pcmPlayer.interrupt()
                    onTurnFinished()
                    if (pendingVoiceReconnect.getAndSet(false)) {
                        reconnectQuietly()
                        return
                    }
                    if (!toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                }

                override fun onTurnComplete() {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    pcmPlayer.markTurnComplete()
                    onTurnFinished()
                    if (!toolRunning.get() &&
                        SystemClock.elapsedRealtime() - toolDispatcher.lastCancelledElapsedMs() > 400L
                    ) {
                        toolDispatcher.onNewUserTurn()
                    }
                    if (!pcmPlayer.isPlaying() && !toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                    if (pendingVoiceReconnect.getAndSet(false)) {
                        voiceReconnectJob?.cancel()
                        voiceReconnectJob = scope.launch {
                            pcmPlayer.awaitDrain(6_000L)
                            if (active.get()) reconnectQuietly()
                        }
                    }
                }

                override fun onInputTranscription(text: String) {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    if (toolRunning.get()) {
                        toolDispatcher.cancel()
                    } else if (
                        SystemClock.elapsedRealtime() - toolDispatcher.lastCancelledElapsedMs() > 600L
                    ) {
                        toolDispatcher.onNewUserTurn()
                    }
                    onTranscriptDelta(TranscriptSpeaker.USER, text, false)
                }

                override fun onOutputTranscription(text: String) {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    onTranscriptDelta(TranscriptSpeaker.JARVIS, text, false)
                }

                override fun onModelText(text: String) {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    onTranscriptDelta(TranscriptSpeaker.JARVIS, text, false)
                }

                override fun onToolCalls(calls: List<GeminiLiveClient.FunctionCallItem>) {
                    if (!active.get() || client !== newClient) return
                    handleToolCalls(calls, newClient)
                }

                override fun onGoAway() {
                    if (active.get() && client === newClient) reconnectQuietly()
                }

                override fun onClosed(code: Int, reason: String) {
                    if (!active.get() || client !== newClient) return
                    if (isQuotaExceeded(code, reason) && tryRotateApiKeyAndReconnect(reason)) {
                        return
                    }
                    if (code != 1000 && code != 1001) {
                        val note = if (isQuotaExceeded(code, reason)) {
                            "quota exceeded — add backup key in settings"
                        } else if (reason.isNotBlank()) {
                            "ws $code ${reason.take(90)}"
                        } else {
                            "ws $code"
                        }
                        onError(note.lowercase())
                    }
                    stopInternal(notify = true)
                }

                override fun onFailure(errorSummary: String, isTransient: Boolean) {
                    if (!active.get() || client !== newClient) return
                    if (isQuotaExceeded(0, errorSummary) && tryRotateApiKeyAndReconnect(errorSummary)) {
                        return
                    }
                    if (isTransient && reconnectCount < MAX_RECONNECTS) {
                        reconnectCount++
                        scope.launch {
                            delay(350L)
                            if (active.get() && client === newClient) reconnectQuietly()
                        }
                    } else {
                        updateState(OrbState.ERROR)
                        onError(errorSummary)
                        stopInternal(notify = true)
                    }
                }
            }
        )
    }

    private fun isQuotaExceeded(code: Int, detail: String): Boolean {
        val lower = detail.lowercase()
        return (code == 1011 && (lower.contains("quota") || lower.contains("exceeded") || lower.contains("billing"))) ||
            lower.contains("http 429") ||
            lower.contains("exceeded your current quota")
    }

    private fun tryRotateApiKeyAndReconnect(reason: String): Boolean {
        val totalKeys = prefs.getApiKeys().size
        if (totalKeys <= 1 || quotaRotatedCount >= totalKeys - 1) return false
        val nextKey = prefs.rotateToNextApiKey() ?: return false
        quotaRotatedCount++
        val activeNum = prefs.getActiveKeyIndex() + 1
        com.jarvis.assistant.data.DiagnosticLog.log(
            "KEY_ROTATE",
            "quota hit ($reason) -> auto-switched to key $activeNum/$totalKeys"
        )
        onError("quota hit — switching to backup key $activeNum/$totalKeys")
        scope.launch {
            delay(350L)
            if (active.get()) {
                val old = client
                client = null
                synchronized(audioLock) {
                    setupCompleted = false
                }
                old?.close(1000, "key_rotate")
                connectSocket(nextKey)
            }
        }
        return true
    }

    private fun handleToolCalls(
        calls: List<GeminiLiveClient.FunctionCallItem>,
        targetClient: GeminiLiveClient
    ) {
        scope.launch {
            toolRunning.set(true)
            markActivity()
            updateState(OrbState.THINKING)

            val hasPhoneTask = calls.any { toolDispatcher.isPhoneTaskTool(it.name) }
            if (hasPhoneTask) {
                onPhoneTaskRunning(true)
            }

            val responses = ArrayList<Pair<GeminiLiveClient.FunctionCallItem, JsonObject>>(calls.size)
            try {
                for (call in calls) {
                    if (!active.get()) break
                    val result = toolDispatcher.dispatch(call.name, call.args)
                    responses.add(call to result)
                    markActivity()
                }
            } finally {
                toolRunning.set(false)
                if (hasPhoneTask) {
                    onPhoneTaskRunning(false)
                }
            }

            if (active.get() && client === targetClient && responses.isNotEmpty()) {
                targetClient.sendToolResponses(responses)
                if (!pcmPlayer.isPlaying()) {
                    updateState(OrbState.LISTENING)
                }
            }
        }
    }

    private fun reconnectQuietly() {
        val apiKey = prefs.getApiKey() ?: return
        val old = client
        client = null
        synchronized(audioLock) {
            setupCompleted = false
        }
        old?.close(1000, "reconnect")
        if (active.get()) {
            connectSocket(apiKey)
        }
    }

    private fun startSilenceWatchdog() {
        silenceWatchJob?.cancel()
        silenceWatchJob = scope.launch {
            while (isActive && active.get()) {
                delay(500L)
                val idleMs = SystemClock.elapsedRealtime() - lastActivityMs
                val busy = pcmPlayer.isPlaying() || toolRunning.get()
                val timeoutMs = when {
                    isScreenWatchActive() -> SCREEN_WATCH_SILENCE_TIMEOUT_MS
                    inputMode == InputMode.TEXT -> TEXT_SILENCE_TIMEOUT_MS
                    else -> SILENCE_TIMEOUT_MS
                }
                if (!busy && idleMs >= timeoutMs) {
                    stopInternal(notify = true)
                    break
                }
            }
        }
    }

    private fun stopInternal(notify: Boolean) {
        if (!active.getAndSet(false)) return
        silenceWatchJob?.cancel()
        silenceWatchJob = null
        voiceReconnectJob?.cancel()
        voiceReconnectJob = null
        synchronized(audioLock) {
            setupCompleted = false
            preSetupBuffer.clear()
            pendingTextQueue.clear()
        }
        val oldClient = client
        client = null
        runCatching { oldClient?.close(1000, "session_end") }
        micRecorder.stop()
        pcmPlayer.stop()
        audioRouter.release()
        onPhoneTaskRunning(false)
        onAudioLevel(0f)
        if (notify) {
            onSessionFinished()
        }
    }

    private fun markActivity() {
        lastActivityMs = SystemClock.elapsedRealtime()
    }

    private fun updateState(newState: OrbState) {
        currentState = newState
        onStateChanged(newState)
    }

    companion object {
        private const val SILENCE_TIMEOUT_MS = 10_000L
        private const val TEXT_SILENCE_TIMEOUT_MS = 60_000L
        private const val SCREEN_WATCH_SILENCE_TIMEOUT_MS = 120_000L
        private const val SPEECH_ACTIVITY_THRESHOLD = 0.06f
        private const val BARGE_IN_SPEECH_THRESHOLD = 0.18f
        private const val MAX_RECONNECTS = 2
        private const val PRE_SETUP_BUFFER_CHUNKS = 30 // ~600 ms @ 20 ms/chunk
    }
}
