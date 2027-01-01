package com.jarvis.assistant.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class DiagnosticEntry(
    val id: Long,
    val timestamp: String,
    val tag: String,
    val message: String
)

/**
 * Lightweight in-memory ring buffer capturing recent WebSocket/API/runtime errors
 * so users can inspect and copy the exact error text directly from Settings.
 */
object DiagnosticLog {
    private const val MAX_ENTRIES = 50
    private val nextId = AtomicLong(1L)
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _entriesFlow = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entriesFlow: StateFlow<List<DiagnosticEntry>> = _entriesFlow.asStateFlow()

    fun log(tag: String, message: String) {
        val cleaned = message.trim()
        if (cleaned.isEmpty()) return
        synchronized(lock) {
            val entry = DiagnosticEntry(
                id = nextId.getAndIncrement(),
                timestamp = timeFormat.format(Date()),
                tag = tag.uppercase(Locale.US),
                message = cleaned.take(400)
            )
            val updated = ArrayList<DiagnosticEntry>(minOf(_entriesFlow.value.size + 1, MAX_ENTRIES))
            updated.add(entry)
            for (existing in _entriesFlow.value) {
                if (updated.size >= MAX_ENTRIES) break
                updated.add(existing)
            }
            _entriesFlow.value = updated
        }
    }

    fun formatForCopy(selectedModel: String? = null): String {
        val snapshot = _entriesFlow.value
        val sb = StringBuilder()
        sb.appendLine("JARVIS Diagnostic Log (${snapshot.size} entries)")
        if (!selectedModel.isNullOrBlank()) {
            sb.appendLine("model: $selectedModel")
        }
        sb.appendLine("---")
        if (snapshot.isEmpty()) {
            sb.appendLine("(empty)")
        } else {
            for (item in snapshot) {
                sb.appendLine("[${item.timestamp}] [${item.tag}] ${item.message}")
            }
        }
        return sb.toString().trimEnd()
    }

    fun hasError(): Boolean {
        return _entriesFlow.value.any { entry ->
            entry.tag == "WS_ERR" ||
                entry.tag == "WS_CLOSE" ||
                entry.tag == "WS_FAIL" ||
                entry.tag == "APP"
        }
    }

    fun clear() {
        synchronized(lock) {
            _entriesFlow.value = emptyList()
        }
    }
}
