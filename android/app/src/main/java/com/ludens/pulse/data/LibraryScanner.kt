package com.ludens.pulse.data

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/// Builds the library from what is already on the phone: MediaStore audio plus CUE sheets.
/// Files are never copied into the app.
class LibraryScanner(private val context: Context, private val database: PulseDatabase) {

    private val dao = database.dao()
    private val scanMutex = Mutex()

    private data class AudioRow(
        val uri: String,
        val path: String,
        val title: String,
        val artist: String,
        val album: String,
        val albumId: Long,
        val durationMs: Long,
        val genre: String,
        val year: Int
    )

    suspend fun scan(): Int = scanMutex.withLock {
        scanInternal()
    }

    private suspend fun scanInternal(): Int = withContext(Dispatchers.IO) {
        val oldPriority = Process.getThreadPriority(Process.myTid())
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        try {
        val encoding = TagEncoding.fromId(AppSettings(context).tagEncoding)
        val indexed = queryAudioSafe(encoding)
        val audio = indexed + queryLooseFiles(audioPaths = indexed.map { it.path }.toSet())
        val byPath = audio.associateBy { it.path }
        val byFileName = audio.groupBy { File(it.path).name }
        val usedPaths = mutableSetOf<String>()
        val tracks = mutableListOf<TrackEntity>()

        for (cueFile in findCueFiles()) {
            val parsed = parseCue(cueFile, byPath, byFileName, encoding)
            if (parsed != null) {
                tracks += parsed.tracks
                usedPaths += parsed.audioPaths
            }
        }

        tracks += audio
            .filter { it.path !in usedPaths }
            .map { row ->
                val extension = File(row.path).extension
                val tags = ReplayGainReader.readTags(row.path, extension)
                TrackEntity(
                    id = row.uri,
                    uri = row.uri,
                    path = row.path,
                    title = row.title,
                    artist = row.artist,
                    album = row.album,
                    durationMs = row.durationMs,
                    artworkUri = folderArt(row.path) ?: artworkUri(row.albumId),
                    folder = File(row.path).parent ?: "",
                    genre = row.genre.ifBlank { tagGenre(row.path, tags) },
                    year = row.year,
                    format = File(row.path).extension.lowercase(),
                    sampleRate = if (row.path.endsWith(".flac", true)) flacInfo(row.path)?.first ?: 0 else 0,
                    bitsPerSample = if (row.path.endsWith(".flac", true)) flacInfo(row.path)?.second ?: 0 else 0,
                    replayGain = tags.replayGain ?: 0f
                )
            }

        // Keep play statistics, "added" dates and playlist references across
        // rescans. MediaStore IDs can change after an SD-card remount; in that
        // case keep the old app ID (and its URI updates), matching by path and
        // CUE start instead of replacing the whole row.
        val existingTracks = dao.tracksOnce()
        val existing = existingTracks.associateBy { it.id }
        val existingByPath = existingTracks.groupBy { it.path }
        val usedExistingIds = mutableSetOf<String>()
        val merged = mutableListOf<TrackEntity>()

        for (fresh in tracks) {
            val exact = existing[fresh.id]
            if (exact != null) {
                usedExistingIds += exact.id
                merged += fresh.copy(
                    playCount = exact.playCount,
                    lastPlayedAt = exact.lastPlayedAt,
                    addedAt = exact.addedAt,
                    artworkUri = fresh.artworkUri ?: exact.artworkUri
                )
                continue
            }

            val sameFile = existingByPath[fresh.path]?.firstOrNull { old ->
                old.id !in usedExistingIds && old.startMs == fresh.startMs
            }
            if (sameFile != null) {
                usedExistingIds += sameFile.id
                merged += fresh.copy(
                    id = sameFile.id,
                    uri = fresh.uri,
                    playCount = sameFile.playCount,
                    lastPlayedAt = sameFile.lastPlayedAt,
                    addedAt = sameFile.addedAt,
                    artworkUri = fresh.artworkUri ?: sameFile.artworkUri
                )
            } else {
                merged += fresh
            }
        }
        val newIds = merged.map { it.id }.toSet()
        val removed = existingTracks.map { it.id }.filter { it !in newIds }

        // One transaction and one invalidation for the whole scan. Updating
        // existing rows in place avoids CASCADE deletions from playlists.
        database.withTransaction {
            val updated = merged.filter { it.id in existing }
            val inserted = merged.filter { it.id !in existing }
            if (updated.isNotEmpty()) dao.updateAll(updated)
            if (inserted.isNotEmpty()) dao.insertAll(inserted)
            removed.chunked(500).forEach { ids -> dao.deleteTracks(ids) }
        }

        runCatching {
            LibraryScanMeta.record(context, mediaStoreSignature())
        }
        merged.size
        } finally {
            runCatching { Process.setThreadPriority(oldPriority) }
        }
    }

    /// Resolves current MediaStore audio URIs for the given file paths. Used
    /// while restoring the last track: MediaStore IDs can change after a
    /// remount while the app's rows still point at the old IDs.
    suspend fun resolveMediaStoreUris(paths: Collection<String>): Map<String, String> =
        withContext(Dispatchers.IO) {
            if (paths.isEmpty()) return@withContext emptyMap()
            val result = mutableMapOf<String, String>()
            paths.toSet().chunked(400).forEach { chunk ->
                runCatching {
                    val placeholders = chunk.joinToString(",") { "?" }
                    context.contentResolver.query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA),
                        "${MediaStore.Audio.Media.DATA} IN ($placeholders)",
                        chunk.toTypedArray(),
                        null
                    )?.use { cursor ->
                        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val dataIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                        while (cursor.moveToNext()) {
                            val path = cursor.getString(dataIndex) ?: continue
                            val uri = ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                cursor.getLong(idIndex)
                            ).toString()
                            result[path] = uri
                        }
                    }
                }
            }
            result
        }

    /// Cheap change detector for the startup check: audio row count, newest
    /// modification time and total duration. The 24h fallback in the app covers
    /// anything this signature cannot see (loose files, CUE changes).
    suspend fun mediaStoreSignature(): String = withContext(Dispatchers.IO) {
        val audio = runCatching {
            var count = 0
            var maxModified = 0L
            var totalDuration = 0L
            var idSum = 0L
            var idXor = 0L
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DATE_MODIFIED,
                    MediaStore.Audio.Media.DURATION
                ),
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val modifiedIndex = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                val durationIndex = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                while (cursor.moveToNext()) {
                    count++
                    if (idIndex >= 0) {
                        val id = cursor.getLong(idIndex)
                        idSum += id
                        idXor = idXor xor id
                    }
                    if (modifiedIndex >= 0) {
                        maxModified = maxOf(maxModified, cursor.getLong(modifiedIndex))
                    }
                    if (durationIndex >= 0) totalDuration += cursor.getLong(durationIndex)
                }
            }
            "$count:$maxModified:$totalDuration:$idSum:$idXor"
        }.getOrDefault("error")
        audio
    }

    /**
     * Genre from the file itself when MediaStore has none. FLAC/MP3 tags are
     * parsed by ReplayGainReader; other containers (m4a, wav, ape) go through
     * MediaMetadataRetriever.
     */
    private fun tagGenre(path: String, tags: TrackTags): String {
        tags.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val extension = File(path).extension.lowercase()
        if (extension == "flac" || extension == "mp3") return ""
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim().orEmpty()
            } finally {
                retriever.release()
            }
        }.getOrDefault("")
    }

    /// Reads sample rate and bit depth out of a FLAC STREAMINFO block.
    private fun flacInfo(path: String): Pair<Int, Int>? = runCatching {
        FileInputStream(path).use { stream ->
            val header = ByteArray(42)
            if (stream.read(header) < 42) return@use null
            if (header[0] != 'f'.code.toByte() || header[1] != 'L'.code.toByte() ||
                header[2] != 'a'.code.toByte() || header[3] != 'C'.code.toByte()
            ) return@use null

            // 4 magic bytes + 4 metadata header bytes, then STREAMINFO:
            // 10 fixed bytes, then 8 bytes with rate/channels/depth/total samples.
            var packed = 0L
            for (index in 18..25) {
                packed = (packed shl 8) or (header[index].toLong() and 0xFF)
            }
            val sampleRate = (packed shr 44).toInt()
            val bits = ((packed shr 36) and 0x1F).toInt() + 1
            sampleRate to bits
        }
    }.getOrNull()

    /// In-folder artwork: cover/folder/albumart/front in common image formats.
    private fun folderArt(filePath: String): String? {
        val directory = File(filePath).parentFile ?: return null
        val names = listOf("cover", "folder", "albumart", "front", "Folder", "Cover")
        val extensions = listOf("jpg", "jpeg", "png", "webp")
        for (name in names) {
            for (extension in extensions) {
                val candidate = File(directory, "$name.$extension")
                if (candidate.exists()) return candidate.toURI().toString()
            }
        }
        return null
    }

    private fun artworkUri(albumId: Long): String? =
        if (albumId > 0) {
            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString()
        } else {
            null
        }

    /// Extracts embedded artwork into cache files for tracks without in-folder covers.
    /// Runs in the background after a scan and resumes where it stopped.
    suspend fun extractMissingArtwork(limit: Int = 600) = withContext(Dispatchers.IO) {
        val covers = File(context.filesDir, "covers").apply { mkdirs() }
        val pending = dao.tracksOnce().filter { track ->
            // Keep artwork MediaStore already found (albumart) and our own extracted files.
            track.artworkUri == null
        }
        for (track in pending.take(limit)) {
            val cover = File(covers, "${track.id.hashCode()}.jpg")
            val miss = File(covers, "${track.id.hashCode()}.none")
            if (miss.exists()) continue
            if (cover.exists()) {
                dao.setArtwork(track.id, cover.toURI().toString())
                continue
            }
            val bytes = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, Uri.parse(track.uri))
                    retriever.embeddedPicture
                } finally {
                    retriever.release()
                }
            }.getOrNull()
            if (bytes != null) {
                cover.writeBytes(bytes)
                dao.setArtwork(track.id, cover.toURI().toString())
            } else {
                // Remember that this file has no embedded art so later passes skip it.
                runCatching { miss.createNewFile() }
            }
        }
    }

    /// Formats MediaStore rarely indexes as music (WavPack, DSD, Musepack, TAK, WMA...).
    private val looseExtensions = listOf("wv", "dsf", "dff", "mpc", "tta", "tak", "aif", "aiff", "wma", "mka")

    /// ExoPlayer has no extractors for these, but the platform MediaPlayer usually does,
    /// so they are listed and played through the fallback path.
    private fun queryLooseFiles(audioPaths: Set<String>): List<AudioRow> {
        val selection = looseExtensions.joinToString(" OR ") { "LOWER(_data) LIKE '%.${it}'" }
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.TITLE
        )
        val rows = mutableListOf<AudioRow>()
        val uri = MediaStore.Files.getContentUri("external")
        runCatching {
            context.contentResolver.query(uri, projection, "($selection)", null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val dataIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val titleIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.TITLE)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataIndex) ?: continue
                    if (path in audioPaths) continue
                    val file = File(path)
                    if (!file.exists()) continue
                    val id = cursor.getLong(idIndex)
                    rows += AudioRow(
                        uri = ContentUris.withAppendedId(uri, id).toString(),
                        path = path,
                        title = cursor.getString(titleIndex)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension,
                        artist = "",
                        album = file.parentFile?.name ?: "",
                        albumId = 0,
                        durationMs = readDuration(path),
                        genre = "",
                        year = 0
                    )
                }
            }
        }
        return rows
    }

    private fun readDuration(path: String): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            retriever.release()
        }
    }.getOrDefault(0L)

    /// Some vendor builds (Huawei EMUI) do not expose `genre`/`year` columns.
    private fun queryAudioSafe(encoding: TagEncoding): List<AudioRow> =
        runCatching { queryAudio(withExtras = true, encoding) }
            .getOrElse { queryAudio(withExtras = false, encoding) }

    private fun queryAudio(withExtras: Boolean, encoding: TagEncoding): List<AudioRow> {
        val columns = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA
        )
        if (withExtras) {
            columns += MediaStore.Audio.Media.GENRE
            columns += MediaStore.Audio.Media.YEAR
        }
        val projection = columns.toTypedArray()
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val rows = mutableListOf<AudioRow>()

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            null
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dataIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val genreIndex = cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
            val yearIndex = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val path = cursor.getString(dataIndex) ?: continue
                rows += AudioRow(
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
                    path = path,
                    title = CyrillicText.repair(cursor.getString(titleIndex) ?: File(path).name, encoding),
                    artist = CyrillicText.repair(cursor.getString(artistIndex) ?: "", encoding),
                    album = CyrillicText.repair(cursor.getString(albumIndex) ?: "", encoding),
                    albumId = cursor.getLong(albumIdIndex),
                    durationMs = cursor.getLong(durationIndex),
                    genre = if (genreIndex >= 0) cursor.getString(genreIndex) ?: "" else "",
                    year = if (yearIndex >= 0) cursor.getInt(yearIndex) else 0
                )
            }
        }
        return rows
    }

    /// CUE files are usually indexed by MediaStore.Files; if not, fall back to a directory walk.
    private fun findCueFiles(): List<File> {
        val found = mutableListOf<File>()

        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DATA),
            "${MediaStore.Files.FileColumns.DATA} LIKE ?",
            arrayOf("%.cue"),
            null
        )?.use { cursor ->
            val dataIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            while (cursor.moveToNext()) {
                cursor.getString(dataIndex)?.let { path ->
                    val file = File(path)
                    if (file.exists()) found += file
                }
            }
        }

        if (found.isEmpty()) {
            val roots = listOf(
                File("/storage/emulated/0/Music"),
                File("/storage/emulated/0/Download"),
                File("/storage/emulated/0")
            )
            for (root in roots) {
                root.listFiles()?.forEach { probe(it, found) }
            }
        }

        return found.distinctBy { it.absolutePath }
    }

    private fun probe(file: File, found: MutableList<File>) {
        if (!file.isDirectory) return
        val children = file.listFiles() ?: return
        for (child in children) {
            if (child.isFile && child.extension.equals("cue", ignoreCase = true)) {
                found += child
            }
        }
    }

    private data class ParsedCue(val audioPaths: Set<String>, val tracks: List<TrackEntity>)

    private data class CueFileBlock(
        val file: String,
        val entries: MutableList<Triple<Long, String, String>>,
        val numbers: MutableList<Int>
    )

    private fun parseCue(cue: File, byPath: Map<String, AudioRow>, byFileName: Map<String, List<AudioRow>>, encoding: TagEncoding): ParsedCue? {
        val text = runCatching { CyrillicText.decodeFile(cue.readBytes(), encoding) }.getOrNull() ?: return null

        var albumTitle = ""
        var albumArtist = ""
        var currentStart = -1L
        var currentTitle = ""
        var currentPerformer = ""
        var currentNumber = 0

        val blocks = mutableListOf<CueFileBlock>()
        var block: CueFileBlock? = null

        fun flushEntry() {
            val active = block ?: return
            if (currentStart >= 0) {
                active.entries += Triple(currentStart, currentTitle, currentPerformer)
                active.numbers += currentNumber
            }
            currentStart = -1
            currentTitle = ""
            currentPerformer = ""
        }

        fun flushBlock() {
            flushEntry()
            block?.takeIf { it.entries.isNotEmpty() }?.let { blocks += it }
            block = null
            currentNumber = 0
        }

        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("FILE ", ignoreCase = true) -> {
                    flushBlock()
                    val name = line.substringAfter('"').substringBefore('"').ifEmpty {
                        line.removePrefix("FILE").trim().split(" ").firstOrNull().orEmpty()
                    }
                    if (name.isNotEmpty()) {
                        block = CueFileBlock(name, mutableListOf(), mutableListOf())
                    }
                }
                line.startsWith("TRACK ", ignoreCase = true) -> {
                    flushEntry()
                    currentNumber = line.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: 0
                }
                line.startsWith("TITLE ", ignoreCase = true) -> {
                    val value = line.substringAfter('"').substringBefore('"')
                    if (currentStart >= 0 || currentNumber > 0) currentTitle = value else albumTitle = value
                }
                line.startsWith("PERFORMER ", ignoreCase = true) -> {
                    val value = line.substringAfter('"').substringBefore('"')
                    if (currentStart >= 0 || currentNumber > 0) currentPerformer = value else albumArtist = value
                }
                line.startsWith("INDEX 01", ignoreCase = true) -> {
                    currentStart = parseTimestamp(line.substringAfter("INDEX 01").trim())
                }
            }
        }
        flushBlock()

        if (blocks.isEmpty()) return null

        // Full relative path first. A bare filename is only safe when it
        // identifies exactly one indexed file.
        val normalizedByPath = byPath.mapKeys { it.key.lowercase() }
        val tracks = mutableListOf<TrackEntity>()
        val usedPaths = mutableSetOf<String>()

        for (entry in blocks) {
            val audioPath = normalizedByPath[File(cue.parentFile, entry.file).absolutePath.lowercase()]?.path
                ?: byFileName[File(entry.file).name]?.singleOrNull()?.path
                ?: continue
            val row = byPath[audioPath] ?: continue
            usedPaths += audioPath

            val album = albumTitle.ifBlank { row.album }
            val artist = albumArtist.ifBlank { row.artist }
            val audioTags = ReplayGainReader.readTags(audioPath, File(audioPath).extension)
            val genre = row.genre.ifBlank { tagGenre(audioPath, audioTags) }
            val flac = flacInfo(audioPath)

            entry.entries.forEachIndexed { index, (start, title, performer) ->
                val end = entry.entries.getOrNull(index + 1)?.first ?: row.durationMs
                tracks += TrackEntity(
                    id = "${row.uri}#$start",
                    uri = row.uri,
                    title = title.ifBlank { "Track ${entry.numbers.getOrElse(index) { index + 1 }}" },
                    artist = performer.ifBlank { artist },
                    album = album,
                    durationMs = (end - start).coerceAtLeast(0),
                    artworkUri = folderArt(audioPath) ?: artworkUri(row.albumId),
                    folder = File(audioPath).parent ?: "",
                    genre = genre,
                    year = row.year,
                    format = "cue",
                    sampleRate = flac?.first ?: 0,
                    bitsPerSample = flac?.second ?: 0,
                    startMs = start,
                    endMs = end,
                    trackNumber = entry.numbers.getOrElse(index) { index + 1 },
                    cueFile = cue.name
                )
            }
        }

        return if (tracks.isEmpty()) null else ParsedCue(usedPaths, tracks)
    }

    private fun parseTimestamp(value: String): Long {
        val parts = value.split(':')
        if (parts.size < 2) return 0
        val minutes = parts[0].toLongOrNull() ?: 0
        val seconds = parts[1].toLongOrNull() ?: 0
        val frames = parts.getOrNull(2)?.toLongOrNull() ?: 0
        return minutes * 60_000 + seconds * 1_000 + frames * 1000 / 75
    }
}
