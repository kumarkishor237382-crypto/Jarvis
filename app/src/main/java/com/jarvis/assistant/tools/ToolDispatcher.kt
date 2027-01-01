package com.jarvis.assistant.tools

import android.content.Context
import android.os.SystemClock
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.AssistantPersona
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.SystemRpgEngine
import com.jarvis.assistant.data.memory.MemoryRepository
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.service.JarvisNotificationListener
import java.util.ArrayDeque
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dispatches all tools with safety guards, 25-step budget, 3-repeat stuck check,
 * dynamic timeout, instant user cancellation flag, and a 50-entry in-memory audit log
 * (never logging typed text or keys).
 */
class ToolDispatcher(
    context: Context,
    private val prefs: JarvisPreferences,
    private val memoryRepository: MemoryRepository,
    private val onVoiceSwitched: (String) -> Unit,
    private val onSendImageFrame: (String) -> Unit = {},
    private val onToolStatusChanged: (String?) -> Unit = {},
    private val onShowPointer: (xNorm: Int, yNorm: Int, label: String, durationMs: Long) -> Boolean = { _, _, _, _ -> false },
    private val onClearHighlights: () -> Unit = {},
    private val onSetScreenWatch: (enabled: Boolean) -> Boolean = { false },
    private val onTapRipple: (pixelX: Float, pixelY: Float) -> Unit = { _, _ -> },
    private val onConveneCouncil: (topic: String) -> Unit = {},
    private val systemRpg: SystemRpgEngine? = null,
    private val onSkydiveProgress: (step: Int, maxSteps: Int, thought: String) -> Unit = { _, _, _ -> },
    private val onSkydiveEnded: () -> Unit = {},
    private val onSwitchPersona: (AssistantPersona) -> Unit = {}
) {

    data class AuditEntry(val timestampMs: Long, val tool: String, val ok: Boolean)

    private val appContext = context.applicationContext
    private val automationCancelled = AtomicBoolean(false)
    @Volatile
    private var lastCancelledAtMs = 0L

    private val screenInspector = ScreenInspector(
        context = appContext,
        isCancelled = { automationCancelled.get() },
        onTapRipple = onTapRipple
    )
    private val directTools = DirectTools(appContext)
    private val phoneTaskAgent = PhoneTaskAgent(
        context = appContext,
        prefs = prefs,
        screenInspector = screenInspector,
        isCancelled = { automationCancelled.get() },
        onStatusUpdate = { status -> onToolStatusChanged(status) },
        onSkydiveProgress = onSkydiveProgress,
        onSkydiveEnded = onSkydiveEnded
    )
    private val executor = Executors.newSingleThreadExecutor()

    private var stepsUsed = 0
    private var lastActionSignature = ""
    private var repeatCount = 0

    private val auditLog = ArrayDeque<AuditEntry>(MAX_AUDIT_ENTRIES)

    fun resetTaskState() {
        automationCancelled.set(false)
        stepsUsed = 0
        lastActionSignature = ""
        repeatCount = 0
    }

    fun onNewUserTurn() {
        if (automationCancelled.getAndSet(false)) {
            stepsUsed = 0
            lastActionSignature = ""
            repeatCount = 0
        }
    }

    fun cancel() {
        lastCancelledAtMs = SystemClock.elapsedRealtime()
        automationCancelled.set(true)
        phoneTaskAgent.abortActiveCall()
    }

    fun isCancelled(): Boolean = automationCancelled.get()

    fun lastCancelledElapsedMs(): Long = lastCancelledAtMs

    fun isPhoneTaskTool(name: String): Boolean {
        return name in setOf(
            "run_autonomous_task", "inspect_screen", "look_at_screen", "tap", "tap_coordinates",
            "type_text", "scroll", "press_key", "wait",
            "open_app", "open_url", "call_contact"
        )
    }

    fun dispatch(name: String, args: JsonObject): JsonObject {
        if (automationCancelled.get()) {
            return recordAndReturn(name, cancelledResult())
        }

        if (name != "task_done" && stepsUsed >= MAX_STEPS) {
            return recordAndReturn(
                name,
                fail("step_limit", "Reached the 25-step task budget. Tell the user where you stopped.")
            )
        }

        val actionSig = buildRepeatSignature(name, args)
        if (actionSig == lastActionSignature && name != "wait" && name != "inspect_screen" && name != "look_at_screen") {
            repeatCount++
            if (repeatCount >= 3) {
                return recordAndReturn(
                    name,
                    fail("stuck", "Repeated the same action 3 times. Try something else or ask the user.")
                )
            }
        } else {
            lastActionSignature = actionSig
            repeatCount = 1
        }

        if (name != "task_done") {
            stepsUsed++
        }

        onToolStatusChanged(hudStatusForTool(name))
        val timeoutSec = timeoutForTool(name)
        val future = executor.submit(Callable { executeTool(name, args) })
        val result = try {
            future.get(timeoutSec, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            fail("timeout", "Tool '$name' timed out after $timeoutSec seconds.")
        } catch (t: Throwable) {
            fail("tool_error", t.message ?: "Tool execution failed.")
        } finally {
            onToolStatusChanged(null)
        }

        return recordAndReturn(name, result)
    }

    fun getAuditSnapshot(): List<AuditEntry> = synchronized(auditLog) { auditLog.toList() }

    private fun executeTool(name: String, args: JsonObject): JsonObject {
        return when (name) {
            "get_system_stats" -> handleGetSystemStats()
            "add_quest" -> handleAddQuest(args.str("title"), args.int("xp_reward", 40))
            "complete_quest" -> handleCompleteQuest(args.str("title"))
            "convene_council" -> {
                onConveneCouncil(args.str("topic"))
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("status", "council_convened")
                    addProperty("note", "The Council is taking over audio to debate. Stay silent and end your turn.")
                }
            }
            "run_autonomous_task" -> {
                val res = phoneTaskAgent.runTask(args.str("goal"))
                if (res.get("ok")?.asBoolean == true && res.get("status")?.asString == "done") {
                    systemRpg?.recordEvent(SystemRpgEngine.EVENT_AUTONOMOUS_DONE)
                }
                res
            }
            "inspect_screen" -> screenInspector.inspect()
            "look_at_screen" -> handleLookAtScreen()
            "highlight_screen" -> handleHighlightScreen(
                xNorm = args.int("x", 500),
                yNorm = args.int("y", 500),
                label = args.str("label"),
                durationMs = args.long("duration_ms", 5_000L)
            )
            "clear_highlights" -> {
                onClearHighlights()
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("status", "cleared")
                }
            }
            "set_screen_watch" -> {
                val enabled = args.bool("enabled", false)
                val ok = onSetScreenWatch(enabled)
                if (enabled && !ok) {
                    fail(
                        "screen_watch_unavailable",
                        "Enable phone control (Android 11+) in Settings to stream the screen."
                    )
                } else {
                    JsonObject().apply {
                        addProperty("ok", true)
                        addProperty("screen_watch", enabled)
                    }
                }
            }
            "tap" -> screenInspector.tap(
                number = args.int("number"),
                label = args.str("label"),
                mode = args.str("mode", "tap"),
                userConfirmed = args.bool("user_confirmed", false)
            )
            "tap_coordinates" -> screenInspector.tapCoordinates(
                xNorm = args.int("x", 500),
                yNorm = args.int("y", 500),
                reason = args.str("reason"),
                userConfirmed = args.bool("user_confirmed", false)
            )
            "type_text" -> screenInspector.typeText(
                number = args.int("number"),
                label = args.str("label"),
                text = args.str("text"),
                submit = args.bool("submit", false),
                clearFirst = args.bool("clear_first", false)
            )
            "scroll" -> screenInspector.scroll(
                direction = args.str("direction", "down"),
                amount = args.str("amount", "step")
            )
            "press_key" -> screenInspector.pressKey(args.str("key"))
            "wait" -> screenInspector.waitAndInspect(args.long("ms", 800L))

            "open_app" -> directTools.openApp(args.str("app_name"))
            "open_url" -> directTools.openUrl(args.str("url"))
            "control_media", "media_control" -> directTools.controlMedia(args.str("action"))
            "set_volume" -> directTools.setVolume(
                percent = if (args.has("percent") && !args.get("percent").isJsonNull) args.int("percent") else null,
                direction = if (args.has("direction") && !args.get("direction").isJsonNull) args.str("direction") else null
            )
            "toggle_flashlight" -> directTools.setFlashlight(args.bool("enabled", false))
            "set_flashlight" -> directTools.setFlashlight(args.bool("on", false))
            "get_device_status" -> directTools.getDeviceStatus()
            "get_notifications" -> handleGetNotifications(args.str("app_filter"))
            "set_alarm" -> directTools.setAlarm(
                hour = args.int("hour", -1),
                minute = args.int("minute", -1),
                label = args.str("label").ifBlank { null }
            )
            "set_timer" -> directTools.setTimer(
                seconds = args.int("seconds", -1),
                label = args.str("label").ifBlank { null }
            )
            "call_contact" -> directTools.callContact(
                name = args.str("name"),
                userConfirmed = args.bool("user_confirmed", false)
            )
            "switch_persona" -> handleSwitchPersona(args.str("persona"))
            "set_voice" -> handleSetVoice(args.str("name"))
            "save_memory" -> handleSaveMemory(
                category = args.str("category", "fact"),
                key = args.str("key"),
                content = args.str("content"),
                importance = args.int("importance", 2)
            )
            "search_memory" -> handleSearchMemory(args.str("query"))
            "task_done" -> {
                val summary = args.str("summary")
                resetTaskState()
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("summary", summary)
                }
            }
            else -> fail("unknown_tool", "Unknown tool: $name")
        }
    }

    private fun handleSwitchPersona(rawPersona: String): JsonObject {
        val target = when (rawPersona.trim().lowercase()) {
            "maya", "gf", "girlfriend" -> AssistantPersona.MAYA
            "jarvis" -> AssistantPersona.JARVIS
            else -> return fail("invalid_persona", "Choose either 'jarvis' or 'maya'.")
        }
        onSwitchPersona(target)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("status", "switching")
            addProperty("persona", target.displayName)
        }
    }

    private fun handleLookAtScreen(): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return fail("accessibility_disabled", "Enable phone control in Settings.")
        val capture = service.captureScreenWithMeta(maxDim = 720, quality = 68)
            ?: return fail("screenshot_failed", "Could not capture the current screen (requires Android 11+).")
        if (capture.blocked) {
            return fail("blocked_app", "Sensitive financial or credential app is blocked from screen capture.")
        }
        if (capture.base64Jpeg.isEmpty()) {
            return fail("screenshot_failed", "Captured frame was empty.")
        }
        onSendImageFrame(capture.base64Jpeg)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("width", capture.width)
            addProperty("height", capture.height)
            addProperty("packageName", capture.packageName)
            addProperty("note", "Screenshot sent to visual stream; use tap_coordinates(x, y, reason) with 0..1000 normalized coords.")
        }
    }

    private fun handleHighlightScreen(
        xNorm: Int,
        yNorm: Int,
        label: String,
        durationMs: Long
    ): JsonObject {
        val fgPkg = runCatching {
            JarvisAccessibilityService.instance?.rootInActiveWindow?.packageName?.toString().orEmpty()
        }.getOrDefault("")
        if (fgPkg.isNotEmpty() && BlockedApps.isBlockedAppOrPackage(fgPkg, null)) {
            return fail("blocked_app", "Sensitive financial or credential app is blocked from annotation.")
        }
        val shown = onShowPointer(
            xNorm.coerceIn(0, 1000),
            yNorm.coerceIn(0, 1000),
            label.ifBlank { "HERE" },
            durationMs
        )
        if (!shown) {
            return fail(
                "overlay_permission_missing",
                "Enable Display Over Other Apps permission for Jarvis in Settings to show screen pointers."
            )
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("status", "highlighted")
            addProperty("x", xNorm.coerceIn(0, 1000))
            addProperty("y", yNorm.coerceIn(0, 1000))
            addProperty("label", label)
        }
    }

    private fun handleGetNotifications(appFilter: String): JsonObject {
        if (!JarvisNotificationListener.isEnabled(appContext)) {
            return fail(
                "notification_access_disabled",
                "Enable Notification Access for Jarvis in Settings."
            )
        }
        val items = JarvisNotificationListener.getRecentNotifications(appFilter = appFilter, limit = 12)
        val arr = JsonArray()
        for (item in items) {
            arr.add(JsonObject().apply {
                addProperty("app", item.appName)
                addProperty("package", item.packageName)
                addProperty("sender", item.title)
                addProperty("text", item.text)
                addProperty("timestampMs", item.timestampMs)
            })
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("count", items.size)
            add("notifications", arr)
        }
    }

    private fun timeoutForTool(name: String): Long {
        return when (name) {
            "run_autonomous_task" -> AUTONOMOUS_TASK_TIMEOUT_SECONDS
            "call_contact" -> PERMISSION_TOOL_TIMEOUT_SECONDS
            "look_at_screen", "tap", "tap_coordinates", "type_text", "scroll", "press_key", "wait" ->
                AUTOMATION_TIMEOUT_SECONDS
            else -> TOOL_TIMEOUT_SECONDS
        }
    }

    private fun handleGetSystemStats(): JsonObject {
        val rpg = systemRpg ?: return fail("system_unavailable", "System RPG HUD is unavailable.")
        val s = rpg.getStats()
        val arr = JsonArray()
        for (q in s.quests) {
            arr.add(JsonObject().apply {
                addProperty("id", q.id)
                addProperty("title", q.title)
                addProperty("xp", q.xpReward)
                addProperty("completed", q.completed)
                addProperty("daily", q.isDaily)
            })
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("level", s.level)
            addProperty("rank", s.rank)
            addProperty("total_xp", s.totalXp)
            addProperty("xp_into_level", s.xpIntoLevel)
            addProperty("xp_for_next_level", s.xpForNextLevel)
            addProperty("streak_days", s.streakDays)
            add("quests", arr)
        }
    }

    private fun handleAddQuest(title: String, xpReward: Int): JsonObject {
        val rpg = systemRpg ?: return fail("system_unavailable", "System RPG HUD is unavailable.")
        val created = rpg.addQuest(title, xpReward)
            ?: return fail("invalid_arg", "Quest title is required.")
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("id", created.id)
            addProperty("title", created.title)
            addProperty("xp_reward", created.xpReward)
        }
    }

    private fun handleCompleteQuest(query: String): JsonObject {
        val rpg = systemRpg ?: return fail("system_unavailable", "System RPG HUD is unavailable.")
        val done = rpg.completeQuest(query)
            ?: return fail("quest_not_found", "No open quest matching '$query'.")
        val stats = rpg.getStats()
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("completed", done.title)
            addProperty("xp_awarded", done.xpReward)
            addProperty("level", stats.level)
            addProperty("rank", stats.rank)
        }
    }

    private fun hudStatusForTool(name: String): String {
        return when (name) {
            "get_system_stats", "add_quest", "complete_quest" -> "SYSTEM.HUD // UPDATING"
            "convene_council" -> "COUNCIL // CONVENING"
            "run_autonomous_task" -> "AUTO.EXEC // INITIALIZING"
            "look_at_screen" -> "OPTICAL.SCAN // CAPTURING"
            "highlight_screen" -> "POINTER.HUD // MARKING"
            "clear_highlights" -> "POINTER.HUD // CLEARING"
            "set_screen_watch" -> "VISION.LIVE // TOGGLING"
            "get_notifications" -> "NOTIF.SYNC // READING"
            "inspect_screen", "tap", "tap_coordinates", "type_text", "scroll", "press_key", "wait" ->
                "AUTO.EXEC // VERIFYING"
            "save_memory", "search_memory" -> "MEM.CORE // SYNCING"
            else -> "SYS.CTRL // EXECUTING"
        }
    }

    private fun handleSetVoice(rawName: String): JsonObject {
        val matched = JarvisConstants.ALL_VOICES.firstOrNull {
            it.equals(rawName.trim(), ignoreCase = true)
        } ?: return fail(
            "invalid_voice",
            "Voice must be one of: ${JarvisConstants.ALL_VOICES.joinToString(", ")}"
        )

        prefs.setVoice(matched)
        onVoiceSwitched(matched)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("voice", matched)
            addProperty("message", "Voice switched to $matched.")
        }
    }

    private fun handleSaveMemory(
        category: String,
        key: String,
        content: String,
        importance: Int
    ): JsonObject {
        if (content.isBlank()) {
            return fail("invalid_arg", "content is required to save memory.")
        }
        val saved = memoryRepository.saveMemory(
            category = category,
            key = key,
            content = content,
            importance = importance
        )
        systemRpg?.recordEvent(SystemRpgEngine.EVENT_MEMORY_SAVED)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("key", saved.memoryKey)
            addProperty("category", saved.category)
        }
    }

    private fun handleSearchMemory(query: String): JsonObject {
        val matches = memoryRepository.searchMemory(query)
        val arr = JsonArray()
        for (item in matches) {
            arr.add(JsonObject().apply {
                addProperty("category", item.category)
                addProperty("key", item.memoryKey)
                addProperty("content", item.content)
            })
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("count", matches.size)
            add("memories", arr)
        }
    }

    private fun recordAndReturn(tool: String, result: JsonObject): JsonObject {
        val ok = result.get("ok")?.asBoolean ?: false
        synchronized(auditLog) {
            if (auditLog.size >= MAX_AUDIT_ENTRIES) {
                auditLog.removeFirst()
            }
            auditLog.addLast(AuditEntry(System.currentTimeMillis(), tool, ok))
        }
        return result
    }

    private fun buildRepeatSignature(name: String, args: JsonObject): String {
        // Never include typed text in any diagnostic or signature log.
        return when (name) {
            "type_text" -> "$name:${args.int("number")}:${args.str("label")}"
            else -> "$name:$args"
        }
    }

    private fun fail(error: String, hint: String): JsonObject {
        return JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", error)
            addProperty("hint", hint)
        }
    }

    private fun cancelledResult(): JsonObject {
        return JsonObject().apply {
            addProperty("ok", false)
            addProperty("status", "cancelled_by_user")
            addProperty("error", "cancelled_by_user")
            addProperty("note", "User interrupted. Stop automating and listen.")
        }
    }

    private fun JsonObject.str(key: String, default: String = ""): String {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else el.asString
    }

    private fun JsonObject.int(key: String, default: Int = 0): Int {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else runCatching { el.asInt }.getOrDefault(default)
    }

    private fun JsonObject.long(key: String, default: Long = 0L): Long {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else runCatching { el.asLong }.getOrDefault(default)
    }

    private fun JsonObject.bool(key: String, default: Boolean = false): Boolean {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else runCatching { el.asBoolean }.getOrDefault(default)
    }

    companion object {
        private const val MAX_STEPS = 25
        private const val TOOL_TIMEOUT_SECONDS = 5L
        private const val AUTOMATION_TIMEOUT_SECONDS = 8L
        private const val PERMISSION_TOOL_TIMEOUT_SECONDS = 30L
        private const val AUTONOMOUS_TASK_TIMEOUT_SECONDS = 90L
        private const val MAX_AUDIT_ENTRIES = 50
    }
}
