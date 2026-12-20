package com.ludens.pulse.playback

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.data.GenreLookup
import com.ludens.pulse.data.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

enum class QueueSort { FILE_NAME, TITLE }

class PlaybackViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PulseApplication
    private val future = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java))
    ).buildAsync()

    private var controller: MediaController? = null

    var queue by mutableStateOf<List<TrackEntity>>(emptyList())
        private set
    var index by mutableStateOf(0)
        private set
    var current by mutableStateOf<TrackEntity?>(null)
        private set
    /// True while the last track/folder queue is being restored for the player.
    var restoring by mutableStateOf(app.settings.lastTrackId != null)
        private set
    /// Genre resolved from the internet for the current tagless track.
    var resolvedGenre by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set

    val hasTrack: Boolean get() = current != null
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    private val compatActive: Boolean get() = CompatPlayback.state.value.active
    private var pendingOpen: Uri? = null

    /// Fade-in at the start of a track; the fade-out is computed from the remaining time.
    private fun fadeFactor(): Float {
        if (!app.settings.activeCrossfade) return 1f
        val span = app.settings.crossfadeMs.toLong()
        if (span <= 0) return 1f

        val startedAt = fadeInStartedAt
        if (startedAt != 0L) {
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < span) return elapsed.toFloat() / span
        }
        val total = durationMs
        if (total > span) {
            val remaining = total - positionMs
            if (remaining in 0..span) return (remaining.toFloat() / span).coerceIn(0f, 1f)
        }
        return 1f
    }
    private var appliedVolume = 1f

    private fun desiredVolume(track: TrackEntity?): Float {
        if (!app.settings.activeReplayGain || track == null || track.replayGain == 0f) return 1f
        // Player volume is limited to 0..1, so ReplayGain can only attenuate.
        return 10f.pow(track.replayGain / 20f).coerceIn(0f, 1f)
    }

    private var fadeInStartedAt = 0L

    private fun applyVolume() {
        val base = desiredVolume(current)
        val target = base * fadeFactor()
        if (kotlin.math.abs(target - appliedVolume) < 0.005f) return
        appliedVolume = target
        controller?.setVolume(target)
        CompatPlayback.setVolume(target)
    }

    init {
        future.addListener({
            runCatching { future.get() }.onSuccess { mediaController ->
                controller = mediaController
                isPlaying = mediaController.isPlaying
                mediaController.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        if (!compatActive) isPlaying = playing
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        // Only a real play request may start fallback playback.
                        // Preparing a restored, paused queue must stay silent.
                        val userWantedPlay = mediaController.playWhenReady
                        runCatching { mediaController.stop() }
                        if (userWantedPlay) {
                            startCompat()
                        } else {
                            isPlaying = false
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        index = mediaController.currentMediaItemIndex
                        current = queue.getOrNull(index)
                        app.settings.rememberLastTrack(current)
                        requestGenreLookup()
                        durationMs = mediaController.duration.takeIf { it > 0 }
                            ?: current?.durationMs ?: 0L
                        positionMs = 0
                        fadeInStartedAt = System.currentTimeMillis()
                        current?.let { track ->
                            viewModelScope.launch {
                                runCatching {
                                    app.database.dao().markPlayed(track.id, System.currentTimeMillis())
                                }
                            }
                        }
                    }
                })
                val pendingUri = pendingOpen
                if (pendingUri != null) {
                    pendingOpen = null
                    restoring = false
                    openUri(pendingUri)
                } else {
                    viewModelScope.launch { restoreSession(mediaController) }
                }
            }.onFailure {
                restoring = false
            }
        }, MoreExecutors.directExecutor())

        viewModelScope.launch {
            while (true) {
                applyVolume()
                CompatPlayback.refreshPosition()
                val fallback = CompatPlayback.state.value
                if (fallback.active) {
                    isPlaying = fallback.playing
                    positionMs = fallback.positionMs
                    if (fallback.durationMs > 0) durationMs = fallback.durationMs
                } else {
                    controller?.let { mediaController ->
                        positionMs = mediaController.currentPosition.coerceAtLeast(0)
                        val duration = mediaController.duration
                        if (duration > 0) durationMs = duration
                        if (mediaController.mediaItemCount > 0) index = mediaController.currentMediaItemIndex
                    }
                }
                delay(500)
            }
        }
    }

    /// Restores the Player on a cold start. The current track is rebuilt as a
    /// queue of all tracks from its directory (file-name order), positioned at
    /// that track, at position 0 and paused. If the playback service is still
    /// alive, its queue is adopted instead so a configuration change does not
    /// discard it.
    private suspend fun restoreSession(mediaController: MediaController) {
        try {
            restoring = true
            val liveItems = runCatching {
                (0 until mediaController.mediaItemCount).map { mediaController.getMediaItemAt(it) }
            }.getOrNull().orEmpty()
            if (liveItems.isNotEmpty()) {
                val ids = liveItems.mapNotNull { it.mediaId.takeIf(String::isNotEmpty) }
                val all = withContext(Dispatchers.IO) { app.database.dao().tracksOnce() }.associateBy { it.id }
                val adopted = ids.mapNotNull { all[it] }
                if (adopted.isNotEmpty()) {
                    val currentId = liveItems.getOrNull(mediaController.currentMediaItemIndex)?.mediaId
                    val adoptedIndex = adopted.indexOfFirst { it.id == currentId }
                        .takeIf { it >= 0 }
                        ?: mediaController.currentMediaItemIndex.coerceIn(0, adopted.lastIndex)
                    queue = adopted
                    index = adoptedIndex
                    current = queue.getOrNull(index)
                    positionMs = mediaController.currentPosition.coerceAtLeast(0)
                    durationMs = mediaController.duration.takeIf { it > 0 }
                        ?: current?.durationMs ?: 0L
                    isPlaying = false
                    app.settings.rememberLastTrack(current)
                    runCatching { mediaController.pause() }
                    requestGenreLookup()
                    return
                }
            }

            val lastId = app.settings.lastTrackId
            val lastPath = app.settings.lastTrackPath
            val lastStart = app.settings.lastTrackStartMs
            if (lastId == null && lastPath == null) return
            val restored = withContext(Dispatchers.IO) {
                val dao = app.database.dao()
                val track = (lastId?.let { dao.trackById(it) }
                    ?: lastPath?.let { path ->
                        dao.tracksByPath(path).minByOrNull { kotlin.math.abs(it.startMs - lastStart) }
                    }
                    // If an old scan replaced the row, fall back to the most
                    // recently played track instead of dumping the user back
                    // into the library.
                    ?: runCatching { dao.mostRecentlyPlayed() }.getOrNull())
                    ?: return@withContext null
                val folderTracks = if (track.folder.isNotBlank()) {
                    dao.tracksByFolder(track.folder)
                } else {
                    emptyList()
                }
                val rebuilt = folderTracks.toMutableList()
                if (rebuilt.none { it.id == track.id }) rebuilt.add(track)
                rebuilt.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.path.substringAfterLast('/') })
                val at = rebuilt.indexOfFirst { it.id == track.id }
                if (at >= 0) rebuilt to at else null
            } ?: return

            // MediaStore IDs may have changed after a remount; refresh the
            // folder's URIs before playback while the library scan catches up.
            val resolvedUris = runCatching {
                app.scanner.resolveMediaStoreUris(restored.first.map { it.path }.toSet())
            }.getOrDefault(emptyMap())
            val restoredQueue = restored.first.map { track ->
                val currentUri = resolvedUris[track.path]
                if (currentUri != null && currentUri != track.uri) track.copy(uri = currentUri) else track
            }
            val restoredIndex = restored.second
            runCatching { mediaController.pause() }
            CompatPlayback.stop()
            queue = restoredQueue
            index = restoredIndex
            current = queue.getOrNull(index)
            positionMs = 0
            durationMs = current?.durationMs ?: 0
            isPlaying = false
            fadeInStartedAt = System.currentTimeMillis()
            app.settings.rememberLastTrack(current)
            requestGenreLookup()

            val items = restoredQueue.map { mediaItem(it) }
            mediaController.setMediaItems(items, restoredIndex, 0)
            mediaController.pause()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Restoration is best-effort; playback starts only when the user asks.
        } finally {
            restoring = false
        }
    }

    /// Plays a file handed over by another app.
    fun playUri(uri: String, title: String?) {
        if (controller == null) {
            pendingOpen = Uri.parse(uri)
            return
        }
        openUri(Uri.parse(uri), title)
    }

    private fun openUri(uri: Uri, title: String? = null) {
        val text = uri.toString()
        viewModelScope.launch {
            val stored = runCatching { app.database.dao().trackByUri(text) }.getOrNull()
            val track = stored ?: TrackEntity(
                id = text,
                uri = text,
                title = title ?: text.substringAfterLast('/'),
                artist = "",
                album = "",
                durationMs = 0
            )
            play(listOf(track), 0)
        }
    }

    fun play(tracks: List<TrackEntity>, startIndex: Int) {
        val mediaController = controller ?: return
        if (tracks.isEmpty()) return

        CompatPlayback.stop()

        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        current = queue.getOrNull(index)
        app.settings.rememberLastTrack(current)
        requestGenreLookup()
        positionMs = 0
        durationMs = current?.durationMs ?: 0
        fadeInStartedAt = System.currentTimeMillis()

        val items = tracks.map { track -> mediaItem(track) }
        mediaController.setMediaItems(items, index, 0)
        mediaController.prepare()
        mediaController.play()
    }

    /// Sorts the live queue (and therefore Up Next) while keeping the current
    /// track playing. File-name order restores track-number-style album order
    /// for files with numeric prefixes; title order is alphabetical.
    fun sortQueue(sort: QueueSort) {
        if (queue.size < 2) return
        val titleCollator = Collator.getInstance(Locale.getDefault())
        val sorted = queue.sortedWith { a, b ->
            when (sort) {
                QueueSort.FILE_NAME -> String.CASE_INSENSITIVE_ORDER.compare(
                    a.path.substringAfterLast('/'),
                    b.path.substringAfterLast('/')
                )
                QueueSort.TITLE -> titleCollator.compare(a.title, b.title)
            }
        }
        if (sorted == queue) return

        val currentId = current?.id
        val working = queue.toMutableList()
        for (target in sorted.indices) {
            val wanted = sorted[target]
            if (working[target] === wanted) continue
            val from = working.indexOfFirst { it === wanted }
            if (from < 0 || from == target) continue
            runCatching { controller?.moveMediaItem(from, target) }
            val item = working.removeAt(from)
            working.add(target, item)
        }
        queue = sorted
        index = if (currentId != null) {
            sorted.indexOfFirst { it.id == currentId }.let { if (it >= 0) it else index }
        } else {
            index
        }.coerceIn(0, sorted.lastIndex)
        current = queue.getOrNull(index)
    }

    /// Reorders the live queue from the full-screen Playlist. The current item is
    /// kept playing; only its index is remapped. Media3 reorders its copy so
    /// next/previous follow the same order immediately.
    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        if (queue.size < 2) return
        val from = fromIndex.coerceIn(0, queue.lastIndex)
        val to = toIndex.coerceIn(0, queue.lastIndex)
        if (from == to) return

        val oldIndex = index
        val reordered = queue.toMutableList()
        val moved = reordered.removeAt(from)
        reordered.add(to, moved)
        val newIndex = when {
            oldIndex == from -> to
            from < oldIndex && to >= oldIndex -> oldIndex - 1
            from > oldIndex && to <= oldIndex -> oldIndex + 1
            else -> oldIndex
        }.coerceIn(0, reordered.lastIndex)

        controller?.let { mediaController ->
            runCatching { mediaController.moveMediaItem(from, to) }
        }
        queue = reordered
        index = newIndex
        current = queue.getOrNull(index)
    }

    fun toggle() {
        if (compatActive) {
            CompatPlayback.toggle()
            isPlaying = CompatPlayback.state.value.playing
            return
        }
        controller?.let { mediaController ->
            if (mediaController.isPlaying) {
                mediaController.pause()
            } else {
                if (mediaController.playbackState == Player.STATE_IDLE) {
                    mediaController.prepare()
                }
                mediaController.play()
            }
        }
    }

    fun next() {
        if (CompatPlayback.state.value.active) {
            advanceCompat(1)
            return
        }
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        if (CompatPlayback.state.value.active) {
            if (CompatPlayback.state.value.positionMs > 3_000) {
                CompatPlayback.stop()
                play(queue, index)
            } else {
                advanceCompat(-1)
            }
            // The 3 second replay above is handled by play(); keep this branch explicit.
            return
        }
        controller?.let {
            if (it.currentPosition > 3_000) it.seekTo(0) else it.seekToPreviousMediaItem()
        }
    }

    /// Moves through our own queue in fallback mode, then lets ExoPlayer try the next item.
    private fun advanceCompat(delta: Int) {
        CompatPlayback.stop()
        val target = (index + delta).coerceIn(0, queue.lastIndex.coerceAtLeast(0))
        if (queue.isEmpty() || index + delta !in queue.indices) {
            controller?.stop()
            isPlaying = false
            return
        }
        play(queue, target)
    }

    fun seekTo(fraction: Float) {
        if (compatActive) {
            val span = durationMs.coerceAtLeast(1)
            CompatPlayback.seekTo((span * fraction).toLong())
            positionMs = CompatPlayback.state.value.positionMs
            return
        }
        controller?.let {
            val duration = it.duration
            if (duration > 0) it.seekTo((duration * fraction).toLong())
        }
    }

    /// ExoPlayer cannot read APE/WMA: hand those files to the platform player.
    private fun startCompat() {
        val track = current ?: return
        CompatPlayback.start(
            app,
            track,
            onFinished = { advanceCompat(1) },
            onPrevious = {
                if (index <= 0) play(queue, 0) else advanceCompat(-1)
            }
        )
        isPlaying = false
    }

    private val genreLookups = mutableSetOf<String>()
    private var genreLookupJob: Job? = null

    /// Resolves a missing genre through the internet (MusicBrainz, then iTunes,
    /// then Wikipedia) and caches it per track. The embedded genre tag always wins.
    /// The lookup is cancelled when playback moves to another track and is never
    /// awaited by the playback path.
    private fun requestGenreLookup() {
        val track = current
        genreLookupJob?.cancel()
        genreLookupJob = null
        resolvedGenre = null
        if (track == null || !GenreLookup.isUnknownGenre(track.genre) || !app.settings.activeLookupGenreOnline) return
        val key = track.id
        GenreLookup.cached(app, key)?.let {
            resolvedGenre = it
            return
        }
        if (!genreLookups.add(key)) return
        genreLookupJob = viewModelScope.launch {
            val genre = runCatching {
                GenreLookup.resolve(app, key, track.title, track.artist, track.album)
            }.getOrNull()
            genreLookups.remove(key)
            if (genre != null && current?.id == key) resolvedGenre = genre
        }
    }

    override fun onCleared() {
        CompatPlayback.stop()
        controller?.release()
        controller = null
        future.cancel(true)
        super.onCleared()
    }

    private fun mediaItem(track: TrackEntity): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)

        track.artworkUri?.let { metadata.setArtworkUri(Uri.parse(it)) }

        // CUE sheet tracks are windows inside one file.
        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(track.startMs)
            .apply { if (track.endMs > track.startMs) setEndPositionMs(track.endMs) }
            .build()

        return MediaItem.Builder()
            .setUri(Uri.parse(track.uri))
            .setMediaId(track.id)
            .setClippingConfiguration(clipping)
            .setMediaMetadata(metadata.build())
            .build()
    }
}
