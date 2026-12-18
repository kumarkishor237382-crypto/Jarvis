package com.jarvis.assistant.live

import android.content.Context
import android.os.SystemClock
import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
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

/**
 * Manages one live Gemini voice conversation, parallel WebSocket connect, post-chime
 * pre-setup ring buffer (~600 ms), audio routing, tool loop, 10s silence timeout,
 * voice-switch reconnection, and up to 2 transient reconnect retries.
 */
class LiveVoiceSession(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val memoryRepository: MemoryRepository,
    private val toolDispatcher: ToolDispatcher,
    private val onStateChanged: (OrbState) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onPhoneTaskRunning: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onSessionFinished: () -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioRouter = AudioSessionRouter(context)
    private val micRecorder = MicRecorder()
    private val pcmPlayer = PcmPlayer(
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

    @Volatile
    private var currentState: OrbState = OrbState.LISTENING
    @Volatile
    private var lastActivityMs: Long = SystemClock.elapsedRealtime()
    @Volatile
    private var reconnectCount = 0
    @Volatile
    private var setupCompleted = false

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
        chimeFinished.set(false)
        synchronized(audioLock) {
            preSetupBuffer.clear()
        }

        updateState(OrbState.LISTENING)
        markActivity()

        // Connect WebSocket immediately in parallel with audio setup and connect chime.
        connectSocket(apiKey)

        audioRouter.acquire()
        ChimePlayer.playConnectChime {
            chimeFinished.set(true)
        }
        pcmPlayer.start()

        val micStarted = micRecorder.start(
            onChunk = { pcm ->
                if (active.get() && chimeFinished.get()) {
                    handleCapturedMicChunk(pcm)
                }
            },
            onLevel = { level ->
                if (chimeFinished.get()) {
                    if (level > SPEECH_ACTIVITY_THRESHOLD) {
                        markActivity()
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

        if (!micStarted) {
            stopInternal(notify = true)
            return
        }

        startSilenceWatchdog()
    }

    fun stop() {
        toolDispatcher.cancel()
        stopInternal(notify = true)
    }

    fun requestVoiceReconnect() {
        pendingVoiceReconnect.set(true)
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
        val drained: List<ByteArray>
        synchronized(audioLock) {
            setupCompleted = true
            drained = if (preSetupBuffer.isEmpty()) {
                emptyList()
            } else {
                ArrayList<ByteArray>(preSetupBuffer.size).apply {
                    while (preSetupBuffer.isNotEmpty()) {
                        add(preSetupBuffer.removeFirst())
                    }
                }
            }
        }
        for (chunk in drained) {
            if (!active.get()) break
            targetClient.sendAudioChunk(chunk)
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
        val prompt = PromptBuilder.build(
            userName = prefs.getUserName(),
            language = prefs.getLanguage(),
            voiceName = selectedVoice,
            memories = memoryRepository.getCachedTopMemories()
        )

        newClient.connect(
            apiKey = apiKey,
            model = selectedModel,
            voiceName = selectedVoice,
            systemInstruction = prompt,
            includeTools = true,
            enableWebSearch = prefs.isWebSearchEnabled(),
            listener = object : GeminiLiveClient.Listener {
                override fun onSetupComplete() {
                    if (!active.get() || client !== newClient) return
                    flushPreSetupBuffer(newClient)
                    reconnectCount = 0
                    markActivity()
                    if (!pcmPlayer.isPlaying() && !toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                }

                override fun onAudioChunk(pcmBytes: ByteArray) {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    pcmPlayer.enqueue(pcmBytes)
                }

                override fun onInterrupted() {
                    if (!active.get() || client !== newClient) return
                    markActivity()
                    pcmPlayer.interrupt()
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
                    if (pendingVoiceReconnect.getAndSet(false)) {
                        voiceReconnectJob?.cancel()
                        voiceReconnectJob = scope.launch {
                            pcmPlayer.awaitDrain(6_000L)
                            if (active.get()) reconnectQuietly()
                        }
                    }
                }

                override fun onInputTranscription(text: String) {
                    markActivity()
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
                    if (code != 1000 && code != 1001) {
                        val note = if (reason.isNotBlank()) "ws $code ${reason.take(20)}" else "ws $code"
                        onError(note.lowercase())
                    }
                    stopInternal(notify = true)
                }

                override fun onFailure(errorSummary: String, isTransient: Boolean) {
                    if (!active.get() || client !== newClient) return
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
                if (!busy && idleMs >= SILENCE_TIMEOUT_MS) {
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
        private const val SPEECH_ACTIVITY_THRESHOLD = 0.06f
        private const val MAX_RECONNECTS = 2
        private const val PRE_SETUP_BUFFER_CHUNKS = 30 // ~600 ms @ 20 ms/chunk
    }
}
