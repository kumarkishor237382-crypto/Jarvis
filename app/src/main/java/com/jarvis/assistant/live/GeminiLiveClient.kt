package com.jarvis.assistant.live

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.DiagnosticLog
import com.jarvis.assistant.data.JarvisConstants
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Low-latency OkHttp WebSocket client for the Gemini Live BidiGenerateContent API.
 * Offloads audio encoding/sending onto a dedicated sender executor so the urgent mic thread never blocks.
 */
class GeminiLiveClient(
    private val okHttpClient: OkHttpClient = defaultClient()
) {

    data class FunctionCallItem(val id: String, val name: String, val args: JsonObject)

    interface Listener {
        fun onSetupComplete()
        fun onAudioChunk(pcmBytes: ByteArray)
        fun onInterrupted()
        fun onTurnComplete()
        fun onInputTranscription(text: String)
        fun onOutputTranscription(text: String) {}
        fun onModelText(text: String) {}
        fun onToolCalls(calls: List<FunctionCallItem>)
        fun onGoAway()
        fun onClosed(code: Int, reason: String)
        fun onFailure(errorSummary: String, isTransient: Boolean)
    }

    private val gson = Gson()
    private val sendExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "JarvisWsSender").apply { isDaemon = true }
    }
    private val pendingAudioFrames = AtomicInteger(0)

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var lastServerErrorText: String = ""
    private val isClosed = AtomicBoolean(false)

    fun connect(
        apiKey: String,
        model: String = JarvisConstants.DEFAULT_MODEL,
        voiceName: String,
        systemInstruction: String,
        includeTools: Boolean,
        enableWebSearch: Boolean = false,
        languageCode: String? = null,
        affectiveDialog: Boolean = true,
        allowNonBlockingTools: Boolean = true,
        listener: Listener
    ) {
        isClosed.set(false)
        lastServerErrorText = ""
        connectInternal(
            apiKey = apiKey,
            model = model,
            voiceName = voiceName,
            systemInstruction = systemInstruction,
            includeTools = includeTools,
            enableWebSearch = enableWebSearch,
            languageCode = languageCode,
            affectiveDialog = affectiveDialog,
            allowNonBlockingTools = allowNonBlockingTools,
            allowExtendedVad = true,
            affectiveRetried = false,
            nonBlockingRetried = false,
            vadRetried = false,
            listener = listener
        )
    }

    private fun connectInternal(
        apiKey: String,
        model: String,
        voiceName: String,
        systemInstruction: String,
        includeTools: Boolean,
        enableWebSearch: Boolean,
        languageCode: String?,
        affectiveDialog: Boolean,
        allowNonBlockingTools: Boolean,
        allowExtendedVad: Boolean,
        affectiveRetried: Boolean,
        nonBlockingRetried: Boolean,
        vadRetried: Boolean,
        listener: Listener
    ) {
        val url = "${JarvisConstants.GEMINI_WS_ENDPOINT}?key=$apiKey"
        val request = Request.Builder().url(url).build()
        val normalizedModel = JarvisConstants.normalizeModel(model)
        val terminalNotified = AtomicBoolean(false)
        val setupCompleted = AtomicBoolean(false)

        val ws = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (isClosed.get() || (webSocket != null && webSocket !== ws)) return
                val setupPayload = buildSetupPayload(
                    model = normalizedModel,
                    voiceName = voiceName,
                    systemInstructionText = systemInstruction,
                    includeTools = includeTools,
                    enableWebSearch = enableWebSearch,
                    languageCode = languageCode,
                    affectiveDialog = affectiveDialog,
                    allowNonBlockingTools = allowNonBlockingTools,
                    allowExtendedVad = allowExtendedVad
                )
                ws.send(gson.toJson(setupPayload))
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (isClosed.get() || (webSocket != null && webSocket !== ws)) return
                handleJsonMessage(text, normalizedModel, voiceName, setupCompleted, listener)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (isClosed.get() || (webSocket != null && webSocket !== ws)) return
                // Gemini Live sends UTF-8 JSON inside binary WebSocket frames.
                handleJsonMessage(bytes.utf8(), normalizedModel, voiceName, setupCompleted, listener)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(code, reason)
                if (isClosed.get() || (webSocket != null && webSocket !== ws) || !terminalNotified.compareAndSet(false, true)) return
                if (maybeRetrySetupFallback(code, reason, setupCompleted.get())) return
                val detail = reason.ifBlank { lastServerErrorText }
                if (code != 1000 && code != 1001) {
                    DiagnosticLog.log("WS_CLOSE", "[$normalizedModel] code=$code ${detail.take(240)}")
                }
                listener.onClosed(code, detail)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (isClosed.get() || (webSocket != null && webSocket !== ws) || !terminalNotified.compareAndSet(false, true)) return
                if (maybeRetrySetupFallback(code, reason, setupCompleted.get())) return
                val detail = reason.ifBlank { lastServerErrorText }
                if (code != 1000 && code != 1001) {
                    DiagnosticLog.log("WS_CLOSE", "[$normalizedModel] code=$code ${detail.take(240)}")
                }
                listener.onClosed(code, detail)
            }

            private fun maybeRetrySetupFallback(code: Int, reason: String, wasSetupDone: Boolean): Boolean {
                if (wasSetupDone || code == 1000 || code == 1001) return false
                val combined = "$reason $lastServerErrorText".lowercase()
                if (affectiveDialog && !affectiveRetried && (
                        combined.contains("affective") ||
                            combined.contains("emotion") ||
                            combined.contains("awareness") ||
                            code == 1007
                        )
                ) {
                    DiagnosticLog.log("WS_RETRY", "[$normalizedModel] code=$code retrying without affectiveDialog ($reason)")
                    lastServerErrorText = ""
                    connectInternal(
                        apiKey = apiKey,
                        model = normalizedModel,
                        voiceName = voiceName,
                        systemInstruction = systemInstruction,
                        includeTools = includeTools,
                        enableWebSearch = enableWebSearch,
                        languageCode = languageCode,
                        affectiveDialog = false,
                        allowNonBlockingTools = allowNonBlockingTools,
                        allowExtendedVad = allowExtendedVad,
                        affectiveRetried = true,
                        nonBlockingRetried = nonBlockingRetried,
                        vadRetried = vadRetried,
                        listener = listener
                    )
                    return true
                }
                if (allowNonBlockingTools && !nonBlockingRetried &&
                    (combined.contains("behavior") || combined.contains("non_blocking"))
                ) {
                    DiagnosticLog.log("WS_RETRY", "[$normalizedModel] code=$code retrying without nonBlockingTools ($reason)")
                    lastServerErrorText = ""
                    connectInternal(
                        apiKey = apiKey,
                        model = normalizedModel,
                        voiceName = voiceName,
                        systemInstruction = systemInstruction,
                        includeTools = includeTools,
                        enableWebSearch = enableWebSearch,
                        languageCode = languageCode,
                        affectiveDialog = affectiveDialog,
                        allowNonBlockingTools = false,
                        allowExtendedVad = allowExtendedVad,
                        affectiveRetried = affectiveRetried,
                        nonBlockingRetried = true,
                        vadRetried = vadRetried,
                        listener = listener
                    )
                    return true
                }
                if (allowExtendedVad && !vadRetried && (
                        combined.contains("sensitivity") ||
                            combined.contains("prefix_padding") ||
                            combined.contains("prefixpadding") ||
                            combined.contains("automatic_activity_detection") ||
                            combined.contains("automaticactivitydetection")
                        )
                ) {
                    DiagnosticLog.log("WS_RETRY", "[$normalizedModel] code=$code retrying with basic VAD ($reason)")
                    lastServerErrorText = ""
                    connectInternal(
                        apiKey = apiKey,
                        model = normalizedModel,
                        voiceName = voiceName,
                        systemInstruction = systemInstruction,
                        includeTools = includeTools,
                        enableWebSearch = enableWebSearch,
                        languageCode = languageCode,
                        affectiveDialog = affectiveDialog,
                        allowNonBlockingTools = allowNonBlockingTools,
                        allowExtendedVad = false,
                        affectiveRetried = affectiveRetried,
                        nonBlockingRetried = nonBlockingRetried,
                        vadRetried = true,
                        listener = listener
                    )
                    return true
                }
                return false
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (isClosed.get() || (webSocket != null && webSocket !== ws) || !terminalNotified.compareAndSet(false, true)) return
                val httpCode = response?.code
                val respMsg = response?.message.orEmpty().trim()
                val msg = when {
                    httpCode != null && respMsg.isNotEmpty() -> "http $httpCode: ${respMsg.take(60)}"
                    httpCode != null -> "http $httpCode"
                    !t.message.isNullOrBlank() -> t.message!!.take(90).lowercase()
                    else -> "socket failed"
                }
                val isTransient = httpCode == null || httpCode >= 500 || httpCode == 429
                DiagnosticLog.log("WS_FAIL", "[$normalizedModel] $msg")
                listener.onFailure(msg, isTransient)
            }
        })
        webSocket = ws
    }

    fun sendAudioChunk(pcmBytes: ByteArray) {
        val ws = webSocket ?: return
        if (pendingAudioFrames.get() >= MAX_QUEUED_AUDIO_FRAMES) return
        pendingAudioFrames.incrementAndGet()
        sendExecutor.execute {
            try {
                if (webSocket !== ws) return@execute
                val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
                val payload = """{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":"$b64"}}}"""
                ws.send(payload)
            } finally {
                pendingAudioFrames.decrementAndGet()
            }
        }
    }

    fun sendImageFrame(base64Jpeg: String) {
        val ws = webSocket ?: return
        if (base64Jpeg.isBlank()) return
        sendExecutor.execute {
            if (webSocket !== ws) return@execute
            val chunk = JsonObject().apply {
                addProperty("mimeType", "image/jpeg")
                addProperty("data", base64Jpeg)
            }
            val mediaChunks = JsonArray().apply { add(chunk) }
            val realtimeInput = JsonObject().apply {
                add("mediaChunks", mediaChunks)
            }
            val root = JsonObject().apply {
                add("realtimeInput", realtimeInput)
            }
            ws.send(gson.toJson(root))
        }
    }

    fun sendAudioStreamEnd() {
        val ws = webSocket ?: return
        sendExecutor.execute {
            if (webSocket !== ws) return@execute
            ws.send("""{"realtimeInput":{"audioStreamEnd":true}}""")
        }
    }

    fun sendTextMessage(text: String) {
        sendClientUserText(text)
    }

    fun sendClientUserText(text: String) {
        val ws = webSocket ?: return
        sendExecutor.execute {
            if (webSocket !== ws) return@execute
            val part = JsonObject().apply { addProperty("text", text) }
            val parts = JsonArray().apply { add(part) }
            val turn = JsonObject().apply {
                addProperty("role", "user")
                add("parts", parts)
            }
            val turns = JsonArray().apply { add(turn) }
            val clientContent = JsonObject().apply {
                add("turns", turns)
                addProperty("turnComplete", true)
            }
            val root = JsonObject().apply {
                add("clientContent", clientContent)
            }
            ws.send(gson.toJson(root))
        }
    }

    fun sendToolResponses(responses: List<Pair<FunctionCallItem, JsonObject>>) {
        val ws = webSocket ?: return
        sendExecutor.execute {
            if (webSocket !== ws) return@execute
            val list = JsonArray()
            for ((call, resultObj) in responses) {
                val item = JsonObject().apply {
                    if (call.id.isNotEmpty()) addProperty("id", call.id)
                    addProperty("name", call.name)
                    add("response", JsonObject().apply { add("result", resultObj) })
                }
                list.add(item)
            }
            val toolResponse = JsonObject().apply {
                add("functionResponses", list)
            }
            val root = JsonObject().apply {
                add("toolResponse", toolResponse)
            }
            ws.send(gson.toJson(root))
        }
    }

    fun close(code: Int = 1000, reason: String = "done") {
        isClosed.set(true)
        val ws = webSocket
        webSocket = null
        ws?.close(code, reason)
        sendExecutor.shutdownNow()
    }

    private fun handleJsonMessage(
        raw: String,
        model: String,
        voiceName: String,
        setupCompleted: AtomicBoolean,
        listener: Listener
    ) {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return

        if (root.has("error")) {
            val errObj = runCatching { root.getAsJsonObject("error") }.getOrNull()
            lastServerErrorText = errObj?.get("message")?.asString?.takeIf { it.isNotBlank() }
                ?: raw.take(160)
            DiagnosticLog.log("WS_ERR", "[$model] $lastServerErrorText")
        }

        if (root.has("setupComplete")) {
            setupCompleted.set(true)
            DiagnosticLog.log("WS_OK", "connected [$model] voice=$voiceName")
            listener.onSetupComplete()
        }

        if (root.has("goAway")) {
            listener.onGoAway()
        }

        if (root.has("toolCall")) {
            val calls = parseToolCalls(root.getAsJsonObject("toolCall"))
            if (calls.isNotEmpty()) {
                listener.onToolCalls(calls)
            }
        }

        if (root.has("serverContent")) {
            val sc = root.getAsJsonObject("serverContent")
            if (sc.has("interrupted") && sc.get("interrupted").asBoolean) {
                listener.onInterrupted()
            }
            if (sc.has("inputTranscription")) {
                val txt = sc.getAsJsonObject("inputTranscription").get("text")?.asString.orEmpty()
                if (txt.isNotBlank()) {
                    listener.onInputTranscription(txt)
                }
            }
            if (sc.has("outputTranscription")) {
                val txt = sc.getAsJsonObject("outputTranscription").get("text")?.asString.orEmpty()
                if (txt.isNotBlank()) {
                    listener.onOutputTranscription(txt)
                }
            }
            if (sc.has("modelTurn")) {
                val modelTurn = sc.getAsJsonObject("modelTurn")
                val parts = modelTurn.getAsJsonArray("parts")
                if (parts != null) {
                    for (el in parts) {
                        val partObj = el.asJsonObject
                        if (partObj.has("inlineData")) {
                            val inline = partObj.getAsJsonObject("inlineData")
                            val mime = inline.get("mimeType")?.asString.orEmpty()
                            val data = inline.get("data")?.asString.orEmpty()
                            if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                                val decoded = Base64.decode(data, Base64.DEFAULT)
                                listener.onAudioChunk(decoded)
                            }
                        }
                        if (partObj.has("text")) {
                            val isThought = partObj.get("thought")?.asBoolean ?: false
                            if (!isThought) {
                                val txt = partObj.get("text")?.asString.orEmpty()
                                if (txt.isNotBlank()) {
                                    listener.onModelText(txt)
                                }
                            }
                        }
                    }
                }
            }
            if (sc.has("turnComplete") && sc.get("turnComplete").asBoolean) {
                listener.onTurnComplete()
            }
        }
    }

    private fun parseToolCalls(toolCall: JsonObject): List<FunctionCallItem> {
        val arr = toolCall.getAsJsonArray("functionCalls") ?: return emptyList()
        val result = ArrayList<FunctionCallItem>(arr.size())
        for (el in arr) {
            val obj = el.asJsonObject
            val id = obj.get("id")?.asString.orEmpty()
            val name = obj.get("name")?.asString.orEmpty()
            val args = obj.getAsJsonObject("args") ?: JsonObject()
            if (name.isNotEmpty()) {
                result.add(FunctionCallItem(id, name, args))
            }
        }
        return result
    }

    private fun buildSetupPayload(
        model: String,
        voiceName: String,
        systemInstructionText: String,
        includeTools: Boolean,
        enableWebSearch: Boolean,
        languageCode: String?,
        affectiveDialog: Boolean,
        allowNonBlockingTools: Boolean,
        allowExtendedVad: Boolean
    ): JsonObject {
        val prebuilt = JsonObject().apply { addProperty("voiceName", voiceName) }
        val voiceConfig = JsonObject().apply { add("prebuiltVoiceConfig", prebuilt) }
        val speechConfig = JsonObject().apply {
            add("voiceConfig", voiceConfig)
            if (!languageCode.isNullOrBlank()) {
                addProperty("languageCode", languageCode)
            }
        }
        val modalities = JsonArray().apply { add("AUDIO") }
        val generationConfig = JsonObject().apply {
            add("responseModalities", modalities)
            add("speechConfig", speechConfig)
            if (affectiveDialog) {
                addProperty("enableAffectiveDialog", true)
            }
        }

        val setup = JsonObject().apply {
            addProperty("model", model)
            add("generationConfig", generationConfig)
            if (systemInstructionText.isNotBlank()) {
                val sysParts = JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", systemInstructionText) })
                }
                add("systemInstruction", JsonObject().apply { add("parts", sysParts) })
            }
            val vad = JsonObject().apply {
                addProperty("disabled", false)
                if (allowExtendedVad) {
                    addProperty("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                    addProperty("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                    addProperty("prefixPaddingMs", 250)
                    addProperty("silenceDurationMs", 550)
                } else {
                    addProperty("silenceDurationMs", 600)
                }
            }
            add("realtimeInputConfig", JsonObject().apply {
                add("automaticActivityDetection", vad)
            })
            add("inputAudioTranscription", JsonObject())
            add("outputAudioTranscription", JsonObject())
            if (includeTools) {
                val toolsArr = JsonArray().apply {
                    add(JsonObject().apply {
                        add(
                            "functionDeclarations",
                            ToolDeclarations.buildFunctionDeclarations(
                                model = model,
                                allowNonBlocking = allowNonBlockingTools
                            )
                        )
                    })
                    if (enableWebSearch) {
                        add(JsonObject().apply {
                            add("googleSearch", JsonObject())
                        })
                    }
                }
                add("tools", toolsArr)
            }
        }

        return JsonObject().apply { add("setup", setup) }
    }

    data class ConnectionTestResult(val ok: Boolean, val detail: String)

    companion object {
        private const val MAX_QUEUED_AUDIO_FRAMES = 40

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        suspend fun testConnection(
            apiKey: String,
            model: String = JarvisConstants.DEFAULT_MODEL
        ): Boolean = testConnectionDetailed(apiKey, model).ok

        suspend fun testConnectionDetailed(
            apiKey: String,
            model: String = JarvisConstants.DEFAULT_MODEL
        ): ConnectionTestResult {
            val trimmed = apiKey.filterNot { it.isWhitespace() }
            if (trimmed.isEmpty()) {
                return ConnectionTestResult(false, "empty api key")
            }
            val result = CompletableDeferred<ConnectionTestResult>()
            val client = GeminiLiveClient()
            client.connect(
                apiKey = trimmed,
                model = model,
                voiceName = JarvisConstants.DEFAULT_VOICE,
                systemInstruction = "",
                includeTools = false,
                affectiveDialog = false,
                allowNonBlockingTools = false,
                listener = object : Listener {
                    override fun onSetupComplete() {
                        result.complete(ConnectionTestResult(true, "ok"))
                    }
                    override fun onAudioChunk(pcmBytes: ByteArray) {}
                    override fun onInterrupted() {}
                    override fun onTurnComplete() {}
                    override fun onInputTranscription(text: String) {}
                    override fun onToolCalls(calls: List<FunctionCallItem>) {}
                    override fun onGoAway() {}
                    override fun onClosed(code: Int, reason: String) {
                        val cleaned = reason.trim().take(120)
                        val detail = when {
                            code != 1000 && code != 1001 && cleaned.isNotEmpty() -> "ws $code: $cleaned"
                            code != 1000 && code != 1001 -> "ws $code"
                            else -> "closed ($code)"
                        }
                        result.complete(ConnectionTestResult(false, detail))
                    }
                    override fun onFailure(errorSummary: String, isTransient: Boolean) {
                        result.complete(ConnectionTestResult(false, errorSummary.ifBlank { "socket failed" }))
                    }
                }
            )
            val outcome = withTimeoutOrNull(12_000L) { result.await() }
                ?: ConnectionTestResult(false, "timeout (12s) - check network/vpn")
            client.close()
            return outcome
        }
    }
}
