package com.ludens.pulse.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class],
    version = 8,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun dao(): PulseDao

    companion object {
        @Volatile
        private var instance: PulseDatabase? = null

        /// Adds foreign keys so playlist entries follow track deletions.
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS playlist_tracks_new (" +
                        "playlistId INTEGER NOT NULL, trackId TEXT NOT NULL, position INTEGER NOT NULL, " +
                        "PRIMARY KEY(playlistId, trackId), " +
                        "FOREIGN KEY(playlistId) REFERENCES playlists(id) ON DELETE CASCADE, " +
                        "FOREIGN KEY(trackId) REFERENCES tracks(id) ON DELETE CASCADE)"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO playlist_tracks_new (playlistId, trackId, position) " +
                        "SELECT playlistId, trackId, position FROM playlist_tracks " +
                        "WHERE trackId IN (SELECT id FROM tracks)"
                )
                db.execSQL("DROP TABLE playlist_tracks")
                db.execSQL("ALTER TABLE playlist_tracks_new RENAME TO playlist_tracks")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playlist_tracks_trackId ON playlist_tracks(trackId)")
            }
        }

        fun get(context: Context): PulseDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, PulseDatabase::class.java, "pulse.db")
                    .addMigrations(MIGRATION_7_8)
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                    .also { instance = it }
            }
    }
}
