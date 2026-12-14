package com.ludens.pulse.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class],
    version = 5,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun dao(): PulseDao

    companion object {
        @Volatile
        private var instance: PulseDatabase? = null

        fun get(context: Context): PulseDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, PulseDatabase::class.java, "pulse.db")
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
