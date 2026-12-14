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
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.ludens.pulse.PulseApplication
import com.ludens.pulse.data.TrackEntity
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
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        controller?.let {
            if (it.currentPosition > 3_000) it.seekTo(0) else it.seekToPreviousMediaItem()
        }
    }

    fun seekTo(fraction: Float) {
        controller?.let {
            val duration = it.duration
            if (duration > 0) it.seekTo((duration * fraction).toLong())
        }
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
