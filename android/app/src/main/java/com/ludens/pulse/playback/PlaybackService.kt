package com.ludens.pulse.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.ludens.pulse.ui.Spectrum

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val sessionId = (getSystemService(android.media.AudioManager::class.java)).generateAudioSessionId()

        val player = ExoPlayer.Builder(this, TapRenderersFactory(this)).build().apply {
            // Use the local, not audioSessionId: inside apply this name would
            // resolve to ExoPlayer's own property and the setter would be a no-op.
            setAudioSessionId(sessionId)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
        }

        EqualizerManager.attach(this, sessionId)
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {

            }
        })
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        // Full release: stale bars and _active survive a plain stop() and can
        // leak into the next playback service instance.
        runCatching { Spectrum.release() }
        runCatching { EqualizerManager.release() }
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
