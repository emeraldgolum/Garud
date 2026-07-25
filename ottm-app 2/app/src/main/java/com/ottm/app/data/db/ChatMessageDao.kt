package com.ottm.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ottm.app.data.model.ChatMessage
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE) // IGNORE => relay de-duplication by messageId
    suspend fun insert(message: ChatMessage): Long

    @Query("SELECT * FROM chat_messages ORDER BY timestampEpochMs ASC")
    fun observeAll(): Flow<List<ChatMessage>>

    @Query("SELECT EXISTS(SELECT 1 FROM chat_messages WHERE messageId = :messageId)")
    suspend fun exists(messageId: String): Boolean

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()
}
