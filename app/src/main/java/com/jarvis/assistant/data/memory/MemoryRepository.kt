package com.jarvis.assistant.data.memory

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Room-backed long-term memory repository with a lock-free cached top-N snapshot
 * so PromptBuilder reads memory in 0 ms without blocking WebSocket connection setup.
 */
class MemoryRepository(context: Context) {

    private val dao = JarvisDatabase.getInstance(context).memoryDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val topCache = AtomicReference<List<MemoryEntity>>(emptyList())
    private val _allMemoriesFlow = MutableStateFlow<List<MemoryEntity>>(emptyList())
    val allMemoriesFlow: StateFlow<List<MemoryEntity>> = _allMemoriesFlow.asStateFlow()

    init {
        warmupAsync()
    }

    fun warmupAsync() {
        scope.launch {
            refreshCache()
        }
    }

    /**
     * Zero-latency snapshot for prompt injection at session startup.
     */
    fun getCachedTopMemories(): List<MemoryEntity> = topCache.get()

    fun saveMemory(
        category: String,
        key: String,
        content: String,
        importance: Int = 2
    ): MemoryEntity {
        val cleanCategory = normalizeCategory(category)
        val cleanContent = content.trim().take(280)
        val cleanKey = normalizeKey(key, cleanContent)
        val clampedImportance = importance.coerceIn(1, 3)

        val existing = dao.findByKey(cleanKey)
        val entity = MemoryEntity(
            id = existing?.id ?: 0L,
            category = cleanCategory,
            memoryKey = cleanKey,
            content = cleanContent,
            importance = clampedImportance,
            updatedAt = System.currentTimeMillis()
        )
        dao.upsert(entity)
        refreshCache()
        return entity
    }

    fun searchMemory(query: String, limit: Int = 8): List<MemoryEntity> {
        val trimmed = query.trim()
        val results = if (trimmed.isEmpty()) {
            dao.getTopMemories(limit)
        } else {
            dao.search(trimmed, limit)
        }
        if (trimmed.isEmpty()) {
            topCache.set(results)
        }
        return results
    }

    fun deleteMemoryAsync(memoryKey: String) {
        scope.launch {
            runCatching {
                dao.deleteByKey(memoryKey)
                refreshCache()
            }
        }
    }

    fun clearAllMemoriesAsync() {
        scope.launch {
            runCatching {
                dao.deleteAll()
                topCache.set(emptyList())
                _allMemoriesFlow.value = emptyList()
            }
        }
    }

    private fun refreshCache() {
        runCatching {
            val all = dao.getAllMemories()
            _allMemoriesFlow.value = all
            topCache.set(all.take(PROMPT_CACHE_LIMIT))
        }
    }

    private fun normalizeCategory(raw: String): String {
        return when (raw.trim().lowercase()) {
            "preference", "pref" -> "preference"
            "task", "summary" -> "task"
            else -> "fact"
        }
    }

    private fun normalizeKey(rawKey: String, fallbackContent: String): String {
        val cleaned = rawKey.trim().lowercase()
            .replace(Regex("""[^a-z0-9_.-]+"""), "_")
            .trim('_')
        if (cleaned.isNotEmpty()) return cleaned.take(64)
        return "mem_${fallbackContent.hashCode().toUInt()}"
    }

    companion object {
        private const val PROMPT_CACHE_LIMIT = 10
    }
}
