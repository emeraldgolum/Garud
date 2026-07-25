package com.ottm.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.ottm.app.data.model.SosAlert
import kotlinx.coroutines.flow.Flow

@Dao
interface SosAlertDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(alert: SosAlert): Long

    @Update
    suspend fun update(alert: SosAlert)

    @Query("UPDATE sos_alerts SET resolvedEpochMs = :resolvedAtEpochMs WHERE alertId = :alertId AND resolvedEpochMs IS NULL")
    suspend fun resolveById(alertId: String, resolvedAtEpochMs: Long)

    @Query("SELECT * FROM sos_alerts ORDER BY timestampEpochMs DESC")
    fun observeAll(): Flow<List<SosAlert>>

    @Query("SELECT * FROM sos_alerts WHERE resolvedEpochMs IS NULL ORDER BY timestampEpochMs DESC")
    fun observeActive(): Flow<List<SosAlert>>

    @Query("SELECT EXISTS(SELECT 1 FROM sos_alerts WHERE alertId = :alertId)")
    suspend fun exists(alertId: String): Boolean
}
