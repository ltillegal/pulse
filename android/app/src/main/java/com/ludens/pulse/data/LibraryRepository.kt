package com.ludens.pulse.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class LibraryRepository(private val context: Context, private val dao: PulseDao) {

    private val tracksDir: File
        get() = File(context.filesDir, "tracks").apply { mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    suspend fun import(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        var added = 0
        for (uri in uris) {
            val name = queryName(uri) ?: "track-${UUID.randomUUID()}.mp3"
            val extension = name.substringAfterLast('.', "mp3")
            val fileName = "${UUID.randomUUID()}.$extension"
            val target = File(tracksDir, fileName)
            val copied = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
                input.use { source ->
                    target.outputStream().use { output -> source.copyTo(output) }
                }
                true
            }.getOrDefault(false)
            if (!copied) continue

            val meta = readMetadata(target, name.substringBeforeLast('.'))
            dao.insertTrack(
                TrackEntity(
                    fileName = fileName,
                    title = meta.title,
                    artist = meta.artist,
                    album = meta.album,
                    durationMs = meta.durationMs,
                    artworkPath = meta.artworkPath
                )
            )
            added++
        }
        added
    }

    fun fileFor(track: TrackEntity): File = File(tracksDir, track.fileName)

    private fun queryName(uri: Uri): String? {
        val cursor = context.contentResolver.query(uri, null, null, null, null) ?: return null
        cursor.use {
            val index = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && it.moveToFirst()) return it.getString(index)
        }
        return null
    }

    private data class Meta(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val artworkPath: String?
    )

    private fun readMetadata(file: File, fallbackTitle: String): Meta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L

            val artworkPath = retriever.embeddedPicture?.let { bytes ->
                val cover = File(coversDir, "${UUID.randomUUID()}.jpg")
                cover.writeBytes(bytes)
                cover.absolutePath
            }

            Meta(title, artist, album, duration, artworkPath)
        } catch (error: Exception) {
            Meta(fallbackTitle, "", "", 0L, null)
        } finally {
            retriever.release()
        }
    }
}
