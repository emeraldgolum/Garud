package com.ottm.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A single group-chat message, persisted so history survives app restarts and
 * so late-joining / reconnecting peers can be shown what happened while they
 * were out of range.
 */
@Entity(tableName = "chat_messages")
data class ChatMessage(
    @PrimaryKey val messageId: String, // UUID, also used for de-duplication during mesh relay
    val senderId: String,
    val senderCallSign: String,
    val body: String,
    val timestampEpochMs: Long,
    val isSos: Boolean = false,
    val isOutgoing: Boolean = false,
    val deliveredDirect: Boolean = true, // false if received via multi-hop relay
)
