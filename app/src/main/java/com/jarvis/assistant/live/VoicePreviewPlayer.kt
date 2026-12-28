package com.jarvis.assistant.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Previews a chosen voice using the currently selected Gemini Live model and posts callbacks to Main.
 */
class VoicePreviewPlayer(
    private val context: Context,
    private val prefs: JarvisPreferences
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentClient: GeminiLiveClient? = null
    private var currentPlayer: PcmPlayer? = null
    private var currentRouter: AudioSessionRouter? = null
    private var timeoutJob: Job? = null

    fun playPreview(
        voiceName: String,
        onState: (playingVoice: String?) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        prefs.setVoice(voiceName)

        val apiKey = prefs.getApiKey()
        if (apiKey.isNullOrBlank()) {
            mainHandler.post {
                onError("add your api key in settings")
                onState(null)
            }
            return
        }

        mainHandler.post { onState(voiceName) }
        val hdAudio = prefs.isHdAudioEnabled()
        val router = AudioSessionRouter(context).also { it.acquire(hdAudio = hdAudio) }
        val player = PcmPlayer(
            hdAudio = hdAudio,
            onLevel = {},
            onPlaybackStateChanged = {}
        ).also { it.start() }
        val client = GeminiLiveClient()

        currentRouter = router
        currentPlayer = player
        currentClient = client

        timeoutJob = scope.launch {
            delay(12_000L)
            stop()
            mainHandler.post { onState(null) }
        }

        client.connect(
            apiKey = apiKey,
            model = prefs.getModel(),
            voiceName = voiceName,
            systemInstruction = "You are Jarvis. Speak warmly and naturally like a real human.",
            includeTools = false,
            languageCode = prefs.getVoiceAccent().languageCode,
            affectiveDialog = prefs.isAffectiveDialogEnabled(),
            listener = object : GeminiLiveClient.Listener {
                override fun onSetupComplete() {
                    client.sendClientUserText("Say only: Hi, this is my new voice.")
                }

                override fun onAudioChunk(pcmBytes: ByteArray) {
                    player.enqueue(pcmBytes)
                }

                override fun onInterrupted() {
                    player.interrupt()
                }

                override fun onTurnComplete() {
                    player.markTurnComplete()
                    scope.launch {
                        player.awaitDrain(6_000L)
                        stop()
                        mainHandler.post { onState(null) }
                    }
                }

                override fun onInputTranscription(text: String) {}
                override fun onToolCalls(calls: List<GeminiLiveClient.FunctionCallItem>) {}
                override fun onGoAway() {}

                override fun onClosed(code: Int, reason: String) {
                    stop()
                    mainHandler.post { onState(null) }
                }

                override fun onFailure(errorSummary: String, isTransient: Boolean) {
                    stop()
                    mainHandler.post {
                        onError(errorSummary)
                        onState(null)
                    }
                }
            }
        )
    }

    fun stop() {
        timeoutJob?.cancel()
        timeoutJob = null
        runCatching { currentClient?.close(1000, "preview_done") }
        currentClient = null
        runCatching { currentPlayer?.stop() }
        currentPlayer = null
        runCatching { currentRouter?.release() }
        currentRouter = null
    }
}
