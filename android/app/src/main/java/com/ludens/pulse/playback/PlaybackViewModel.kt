package com.ludens.pulse.playback

import android.app.Application
import android.content.ComponentName
import android.media.AudioAttributes
import android.media.MediaPlayer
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
import com.ludens.pulse.data.TrackEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set

    /// ExoPlayer has no APE/WMA/WavPack extractors, so those files fall back to the
    /// platform MediaPlayer (vendor FFmpeg extractors).
    private var compat: MediaPlayer? = null
    private var compatTrack: TrackEntity? = null
    private var compatEndJob: Job? = null

    val hasTrack: Boolean get() = current != null
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    init {
        future.addListener({
            runCatching { future.get() }.onSuccess { mediaController ->
                controller = mediaController
                isPlaying = mediaController.isPlaying
                mediaController.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        startCompat()
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        index = mediaController.currentMediaItemIndex
                        current = queue.getOrNull(index)
                        durationMs = mediaController.duration.takeIf { it > 0 }
                            ?: current?.durationMs ?: 0L
                        positionMs = 0
                        current?.let { track ->
                            viewModelScope.launch {
                                runCatching {
                                    app.database.dao().markPlayed(track.id, System.currentTimeMillis())
                                }
                            }
                        }
                    }
                })
            }
        }, MoreExecutors.directExecutor())

        viewModelScope.launch {
            while (true) {
                compat?.let { player ->
                    val track = compatTrack
                    runCatching {
                        isPlaying = player.isPlaying
                        val offset = track?.startMs ?: 0L
                        positionMs = (player.currentPosition - offset).coerceAtLeast(0)
                    }
                }
                controller?.let { mediaController ->
                    positionMs = mediaController.currentPosition.coerceAtLeast(0)
                    val duration = mediaController.duration
                    if (duration > 0) durationMs = duration
                    if (mediaController.mediaItemCount > 0) index = mediaController.currentMediaItemIndex
                }
                delay(500)
            }
        }
    }

    /// Plays a file handed over by another app.
    fun playUri(uri: String, title: String?) {
        viewModelScope.launch {
            val stored = runCatching { app.database.dao().trackByUri(uri) }.getOrNull()
            val track = stored ?: TrackEntity(
                id = uri,
                uri = uri,
                title = title ?: uri.substringAfterLast('/'),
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

        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        current = queue.getOrNull(index)

        val items = tracks.map { track -> mediaItem(track) }
        mediaController.setMediaItems(items, index, 0)
        mediaController.prepare()
        mediaController.play()
    }

    fun toggle() {
        compat?.let { player ->
            runCatching { if (player.isPlaying) player.pause() else player.start() }
            isPlaying = runCatching { player.isPlaying }.getOrDefault(isPlaying)
            return
        }
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun next() {
        if (compat != null) {
            stopCompat()
            controller?.seekToNextMediaItem()
            return
        }
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        if (compat != null) {
            stopCompat()
            controller?.seekToPreviousMediaItem()
            return
        }
        controller?.let {
            if (it.currentPosition > 3_000) it.seekTo(0) else it.seekToPreviousMediaItem()
        }
    }

    fun seekTo(fraction: Float) {
        val player = compat
        if (player != null) {
            val track = compatTrack
            val span = durationMs.coerceAtLeast(1)
            val target = (span * fraction).toLong() + (track?.startMs ?: 0L)
            runCatching { player.seekTo(target.toInt()) }
            positionMs = (target - (track?.startMs ?: 0L)).coerceAtLeast(0)
            return
        }
        controller?.let {
            val duration = it.duration
            if (duration > 0) it.seekTo((duration * fraction).toLong())
        }
    }

    private fun startCompat() {
        val track = current ?: return
        stopCompat()

        val player = MediaPlayer()
        compat = player
        compatTrack = track

        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            player.setDataSource(app, Uri.parse(track.uri))
            player.setOnPreparedListener { prepared ->
                if (track.startMs > 0) prepared.seekTo(track.startMs.toInt())
                prepared.start()
                isPlaying = true
                durationMs = if (track.endMs > track.startMs) {
                    track.endMs - track.startMs
                } else {
                    prepared.duration.toLong().takeIf { it > 0 } ?: track.durationMs
                }
                positionMs = 0
                scheduleCompatEnd(track)
            }
            player.setOnCompletionListener { finishCompat(advance = true) }
            player.setOnErrorListener { _, _, _ ->
                finishCompat(advance = true)
                true
            }
            player.prepareAsync()
        }.onFailure {
            finishCompat(advance = false)
        }
    }

    /// CUE tracks are windows inside one file: stop at the window end.
    private fun scheduleCompatEnd(track: TrackEntity) {
        compatEndJob?.cancel()
        if (track.endMs > track.startMs) {
            val span = track.endMs - track.startMs
            compatEndJob = viewModelScope.launch {
                delay(span)
                finishCompat(advance = true)
            }
        }
    }

    private fun finishCompat(advance: Boolean) {
        stopCompat()
        if (advance) next()
    }

    private fun stopCompat() {
        compatEndJob?.cancel()
        compatEndJob = null
        compat?.let { player ->
            runCatching {
                player.setOnPreparedListener(null)
                player.setOnCompletionListener(null)
                player.setOnErrorListener(null)
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        compat = null
        compatTrack = null
    }

    override fun onCleared() {
        stopCompat()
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
            .setClippingConfiguration(clipping)
            .setMediaMetadata(metadata.build())
            .build()
    }
}
