package com.ludens.pulse.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/// A playable entry: either a whole file from MediaStore, or one track inside a CUE sheet.
@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val uri: String,
    val path: String = "",
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUri: String? = null,
    val startMs: Long = 0,
    val endMs: Long = 0,
    val trackNumber: Int = 0,
    val cueFile: String? = null,
    val folder: String = "",
    val genre: String = "",
    val format: String = "",
    val sampleRate: Int = 0,
    val bitsPerSample: Int = 0,
    val replayGain: Float = 0f,
    val year: Int = 0,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0,
    val addedAt: Long = System.currentTimeMillis()
) {
    val subtitle: String
        get() = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ")

    val isCueTrack: Boolean
        get() = cueFile != null
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistId", "trackId"])
data class PlaylistTrackEntity(
    val playlistId: Long,
    val trackId: String,
    val position: Int
)
