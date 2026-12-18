package com.jarvis.assistant.data.memory

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent long-term memory entry stored in Room SQLite.
 */
@Entity(
    tableName = "memories",
    indices = [
        Index(value = ["memoryKey"], unique = true),
        Index(value = ["category"]),
        Index(value = ["importance", "updatedAt"])
    ]
)
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val category: String,
    val memoryKey: String,
    val content: String,
    val importance: Int = 1,
    val updatedAt: Long = System.currentTimeMillis()
)
