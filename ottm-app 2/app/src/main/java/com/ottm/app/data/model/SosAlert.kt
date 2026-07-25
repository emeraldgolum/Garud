package com.ottm.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Emergency alert broadcast by a team member. Kept separate from [ChatMessage] so
 * the UI can surface it distinctly (banner, sound, requires acknowledgement) and so
 * SOS history can be reviewed/exported after an exercise or incident.
 */
@Entity(tableName = "sos_alerts")
data class SosAlert(
    @PrimaryKey val alertId: String, // UUID
    val senderId: String,
    val senderCallSign: String,
    val latitude: Double,
    val longitude: Double,
    val timestampEpochMs: Long,
    val acknowledgedByLocalUser: Boolean = false,
    val resolvedEpochMs: Long? = null,
)
