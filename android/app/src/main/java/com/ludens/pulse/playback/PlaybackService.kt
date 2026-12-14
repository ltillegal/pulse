package com.ludens.pulse.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.ludens.pulse.ui.Spectrum

class PlaybackService : MediaSessionService() {
    private var audioSessionId = 0
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        audioSessionId = (getSystemService(android.media.AudioManager::class.java)).generateAudioSessionId()

        val player = ExoPlayer.Builder(this, TapRenderersFactory(this)).build().apply {
            setAudioSessionId(audioSessionId)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
        }

        EqualizerManager.attach(this, audioSessionId)
        Spectrum.start()
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {

            }
        })
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        com.ludens.pulse.ui.Spectrum.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
