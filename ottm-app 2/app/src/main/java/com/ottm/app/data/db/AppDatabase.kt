package com.ottm.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.ottm.app.data.model.ChatMessage
import com.ottm.app.data.model.SosAlert
import com.ottm.app.data.model.TrailPoint

@Database(
    entities = [ChatMessage::class, TrailPoint::class, SosAlert::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun trailPointDao(): TrailPointDao
    abstract fun sosAlertDao(): SosAlertDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ottm.db",
                ).build().also { instance = it }
            }
    }
}
