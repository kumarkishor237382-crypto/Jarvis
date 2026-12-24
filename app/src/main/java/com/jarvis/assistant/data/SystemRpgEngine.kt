package com.jarvis.assistant.data

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class RpgQuest(
    val id: String,
    val title: String,
    val xpReward: Int,
    val completed: Boolean = false,
    val isDaily: Boolean = false
)

data class SystemStats(
    val totalXp: Int = 0,
    val level: Int = 1,
    val rank: String = "E-RANK",
    val xpIntoLevel: Int = 0,
    val xpForNextLevel: Int = 120,
    val streakDays: Int = 1,
    val quests: List<RpgQuest> = emptyList()
)

data class SystemPopupEvent(
    val tag: String,
    val title: String,
    val subtitle: String,
    val isLevelUp: Boolean = false
)

/**
 * Local Solo Leveling / Stark "System" RPG engine persisted in SharedPreferences
 * (zero Room DB schema changes). Tracks XP, Level, Rank, Streak, Daily & Custom Quests.
 */
class SystemRpgEngine(
    context: Context,
    private val onPopup: (SystemPopupEvent) -> Unit = {}
) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _statsFlow = MutableStateFlow(loadAndRefreshStatsLocked())
    val statsFlow: StateFlow<SystemStats> = _statsFlow.asStateFlow()

    fun getStats(): SystemStats = synchronized(lock) {
        loadAndRefreshStatsLocked().also { _statsFlow.value = it }
    }

    fun recordEvent(eventKey: String) {
        when (eventKey) {
            EVENT_AUTONOMOUS_DONE -> {
                val questDone = completeQuestByIdInternal(DAILY_AUTONOMOUS_ID)
                if (!questDone) {
                    awardXp(20, "AUTONOMOUS TASK")
                }
            }
            EVENT_COUNCIL_DONE -> {
                val questDone = completeQuestByIdInternal(DAILY_COUNCIL_ID)
                if (!questDone) {
                    awardXp(25, "THE COUNCIL")
                }
            }
            EVENT_MEMORY_SAVED -> {
                completeQuestByIdInternal(DAILY_MEMORY_ID)
            }
            EVENT_VOICE_CHECKIN -> {
                completeQuestByIdInternal(DAILY_CHECKIN_ID)
            }
        }
    }

    fun addQuest(rawTitle: String, rawXp: Int = 40): RpgQuest? {
        val title = rawTitle.trim().take(60)
        if (title.isEmpty()) return null
        val xp = rawXp.coerceIn(10, 500)
        val quest = RpgQuest(
            id = "c_" + UUID.randomUUID().toString().take(8),
            title = title,
            xpReward = xp,
            completed = false,
            isDaily = false
        )
        synchronized(lock) {
            val current = loadQuestsLocked().toMutableList()
            current.add(quest)
            saveQuestsLocked(current)
            _statsFlow.value = loadAndRefreshStatsLocked()
        }
        onPopup(
            SystemPopupEvent(
                tag = "NEW QUEST",
                title = title.uppercase(),
                subtitle = "REWARD: +$xp XP",
                isLevelUp = false
            )
        )
        return quest
    }

    fun completeQuest(query: String): RpgQuest? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val matched = synchronized(lock) {
            ensureFreshDayLocked()
            val list = loadQuestsLocked()
            list.firstOrNull { !it.completed && it.id.equals(trimmed, ignoreCase = true) }
                ?: list.firstOrNull { !it.completed && it.title.equals(trimmed, ignoreCase = true) }
                ?: list.firstOrNull { !it.completed && it.title.contains(trimmed, ignoreCase = true) }
                ?: list.firstOrNull { !it.completed && trimmed.contains(it.title, ignoreCase = true) }
        } ?: return null

        return if (completeQuestByIdInternal(matched.id)) matched else null
    }

    private fun completeQuestByIdInternal(questId: String): Boolean {
        val completedQuest: RpgQuest
        val prevLevel: Int
        val newStats: SystemStats
        synchronized(lock) {
            ensureFreshDayLocked()
            val list = loadQuestsLocked().toMutableList()
            val idx = list.indexOfFirst { it.id == questId }
            if (idx < 0 || list[idx].completed) return false
            val target = list[idx]
            completedQuest = target.copy(completed = true)
            list[idx] = completedQuest
            saveQuestsLocked(list)

            val oldXp = prefs.getInt(KEY_TOTAL_XP, 0).coerceAtLeast(0)
            prevLevel = computeLevelProgress(oldXp).first
            val updatedXp = oldXp + completedQuest.xpReward
            prefs.edit().putInt(KEY_TOTAL_XP, updatedXp).apply()
            newStats = loadAndRefreshStatsLocked()
            _statsFlow.value = newStats
        }

        onPopup(
            SystemPopupEvent(
                tag = "QUEST COMPLETE",
                title = completedQuest.title.uppercase(),
                subtitle = "+${completedQuest.xpReward} XP  •  LVL ${newStats.level} [${newStats.rank}]",
                isLevelUp = false
            )
        )
        if (newStats.level > prevLevel) {
            onPopup(
                SystemPopupEvent(
                    tag = "★ LEVEL UP ★",
                    title = "LEVEL ${newStats.level} UNLOCKED",
                    subtitle = "RANK: ${newStats.rank}  •  STREAK ${newStats.streakDays}D",
                    isLevelUp = true
                )
            )
        }
        return true
    }

    fun awardXp(amount: Int, reason: String): Boolean {
        if (amount <= 0) return false
        val prevLevel: Int
        val newStats: SystemStats
        synchronized(lock) {
            ensureFreshDayLocked()
            val oldXp = prefs.getInt(KEY_TOTAL_XP, 0).coerceAtLeast(0)
            prevLevel = computeLevelProgress(oldXp).first
            val updatedXp = oldXp + amount
            prefs.edit().putInt(KEY_TOTAL_XP, updatedXp).apply()
            newStats = loadAndRefreshStatsLocked()
            _statsFlow.value = newStats
        }

        val leveledUp = newStats.level > prevLevel
        onPopup(
            SystemPopupEvent(
                tag = if (leveledUp) "★ LEVEL UP ★" else "SYSTEM",
                title = if (leveledUp) "LEVEL ${newStats.level} UNLOCKED" else reason.uppercase(),
                subtitle = "+$amount XP  •  ${newStats.rank}",
                isLevelUp = leveledUp
            )
        )
        return leveledUp
    }

    private fun loadAndRefreshStatsLocked(): SystemStats {
        ensureFreshDayLocked()
        val totalXp = prefs.getInt(KEY_TOTAL_XP, 0).coerceAtLeast(0)
        val (level, intoLevel, forNext) = computeLevelProgress(totalXp)
        val streak = prefs.getInt(KEY_STREAK, 1).coerceAtLeast(1)
        val quests = loadQuestsLocked()
        return SystemStats(
            totalXp = totalXp,
            level = level,
            rank = rankForLevel(level),
            xpIntoLevel = intoLevel,
            xpForNextLevel = forNext,
            streakDays = streak,
            quests = quests
        )
    }

    private fun ensureFreshDayLocked() {
        val today = todayString()
        val savedDay = prefs.getString(KEY_LAST_DAY, null)
        if (savedDay == today) return

        val prevStreak = prefs.getInt(KEY_STREAK, 0)
        val newStreak = when {
            savedDay == null -> 1
            savedDay == yesterdayString() -> (prevStreak + 1).coerceAtLeast(1)
            else -> 1
        }

        // Preserve uncompleted custom quests; refresh the 4 daily quests.
        val existingCustom = loadQuestsLocked().filter { !it.isDaily && !it.completed }
        val refreshed = defaultDailyQuests() + existingCustom
        saveQuestsLocked(refreshed)
        prefs.edit()
            .putString(KEY_LAST_DAY, today)
            .putInt(KEY_STREAK, newStreak)
            .apply()
    }

    private fun loadQuestsLocked(): List<RpgQuest> {
        val raw = prefs.getString(KEY_QUESTS_JSON, null)
        if (raw.isNullOrBlank()) return defaultDailyQuests()
        return runCatching {
            val arr = JsonParser.parseString(raw).asJsonArray
            val out = ArrayList<RpgQuest>(arr.size())
            for (el in arr) {
                val obj = el.asJsonObject ?: continue
                val id = obj.get("id")?.asString.orEmpty()
                val title = obj.get("title")?.asString.orEmpty()
                if (id.isEmpty() || title.isEmpty()) continue
                out.add(
                    RpgQuest(
                        id = id,
                        title = title,
                        xpReward = obj.get("xp")?.asInt ?: 30,
                        completed = obj.get("done")?.asBoolean ?: false,
                        isDaily = obj.get("daily")?.asBoolean ?: false
                    )
                )
            }
            if (out.isEmpty()) defaultDailyQuests() else out
        }.getOrElse { defaultDailyQuests() }
    }

    private fun saveQuestsLocked(quests: List<RpgQuest>) {
        val arr = JsonArray()
        for (q in quests) {
            arr.add(JsonObject().apply {
                addProperty("id", q.id)
                addProperty("title", q.title)
                addProperty("xp", q.xpReward)
                addProperty("done", q.completed)
                addProperty("daily", q.isDaily)
            })
        }
        prefs.edit().putString(KEY_QUESTS_JSON, arr.toString()).apply()
    }

    private fun computeLevelProgress(totalXp: Int): Triple<Int, Int, Int> {
        var level = 1
        var remaining = totalXp.coerceAtLeast(0)
        var needed = xpRequiredForLevel(level)
        while (remaining >= needed && level < 99) {
            remaining -= needed
            level++
            needed = xpRequiredForLevel(level)
        }
        return Triple(level, remaining, needed)
    }

    private fun xpRequiredForLevel(level: Int): Int = (level * 120).coerceAtLeast(120)

    private fun rankForLevel(level: Int): String = when {
        level >= 20 -> "STARK-TIER"
        level >= 14 -> "S-RANK"
        level >= 10 -> "A-RANK"
        level >= 7 -> "B-RANK"
        level >= 5 -> "C-RANK"
        level >= 3 -> "D-RANK"
        else -> "E-RANK"
    }

    private fun defaultDailyQuests(): List<RpgQuest> = listOf(
        RpgQuest(DAILY_CHECKIN_ID, "Complete a voice check-in", 25, completed = false, isDaily = true),
        RpgQuest(DAILY_MEMORY_ID, "Save a new memory", 30, completed = false, isDaily = true),
        RpgQuest(DAILY_AUTONOMOUS_ID, "Run an autonomous task", 50, completed = false, isDaily = true),
        RpgQuest(DAILY_COUNCIL_ID, "Convene The Council", 60, completed = false, isDaily = true)
    )

    private fun todayString(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private fun yesterdayString(): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -1)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    companion object {
        private const val PREFS_NAME = "jarvis_rpg_system"
        private const val KEY_TOTAL_XP = "total_xp"
        private const val KEY_STREAK = "streak_days"
        private const val KEY_LAST_DAY = "last_active_day"
        private const val KEY_QUESTS_JSON = "quests_json"

        private const val DAILY_CHECKIN_ID = "d_checkin"
        private const val DAILY_MEMORY_ID = "d_memory"
        private const val DAILY_AUTONOMOUS_ID = "d_autonomous"
        private const val DAILY_COUNCIL_ID = "d_council"

        const val EVENT_VOICE_CHECKIN = "voice_checkin"
        const val EVENT_MEMORY_SAVED = "memory_saved"
        const val EVENT_AUTONOMOUS_DONE = "autonomous_done"
        const val EVENT_COUNCIL_DONE = "council_done"
    }
}
