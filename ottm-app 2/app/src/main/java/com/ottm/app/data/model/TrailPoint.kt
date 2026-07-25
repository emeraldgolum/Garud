package com.ottm.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One breadcrumb sample for a team member's movement history. Persisted so the
 * patrol/team leader can review the route travelled after (or during) a movement,
 * per the "breadcrumb trail recording" feature in the OTTM brief.
 */
@Entity(tableName = "trail_points")
data class TrailPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerId: String,       // deviceId of the team member this point belongs to
    val callSign: String,
    val latitude: Double,
    val longitude: Double,
    val timestampEpochMs: Long,
)
