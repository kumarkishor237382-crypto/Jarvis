package com.jarvis.assistant.data.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface MemoryDao {

    @Query("SELECT * FROM memories ORDER BY importance DESC, updatedAt DESC LIMIT :limit")
    fun getTopMemories(limit: Int = 12): List<MemoryEntity>

    @Query("SELECT * FROM memories ORDER BY importance DESC, updatedAt DESC")
    fun getAllMemories(): List<MemoryEntity>

    @Query(
        "SELECT * FROM memories " +
            "WHERE content LIKE '%' || :query || '%' " +
            "OR memoryKey LIKE '%' || :query || '%' " +
            "OR category LIKE '%' || :query || '%' " +
            "ORDER BY importance DESC, updatedAt DESC LIMIT :limit"
    )
    fun search(query: String, limit: Int = 10): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE memoryKey = :memoryKey LIMIT 1")
    fun findByKey(memoryKey: String): MemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entity: MemoryEntity): Long

    @Query("DELETE FROM memories WHERE memoryKey = :memoryKey")
    fun deleteByKey(memoryKey: String): Int

    @Query("DELETE FROM memories")
    fun deleteAll(): Int
}
