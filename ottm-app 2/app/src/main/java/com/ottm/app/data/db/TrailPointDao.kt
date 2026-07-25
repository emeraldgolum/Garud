package com.ottm.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.ottm.app.data.model.TrailPoint
import kotlinx.coroutines.flow.Flow

@Dao
interface TrailPointDao {

    @Insert
    suspend fun insert(point: TrailPoint): Long

    @Query("SELECT * FROM trail_points WHERE ownerId = :ownerId ORDER BY timestampEpochMs ASC")
    fun observeForOwner(ownerId: String): Flow<List<TrailPoint>>

    @Query("SELECT * FROM trail_points ORDER BY timestampEpochMs ASC")
    fun observeAll(): Flow<List<TrailPoint>>

    @Query("""
        SELECT * FROM trail_points
        WHERE ownerId = :ownerId AND timestampEpochMs >= :sinceEpochMs
        ORDER BY timestampEpochMs ASC
    """)
    suspend fun getSince(ownerId: String, sinceEpochMs: Long): List<TrailPoint>

    @Query("DELETE FROM trail_points")
    suspend fun clearAll()
}
