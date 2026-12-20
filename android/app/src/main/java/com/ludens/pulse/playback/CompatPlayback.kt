package com.ludens.pulse.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.ludens.pulse.R
import com.ludens.pulse.data.TrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/// Plays formats ExoPlayer cannot read (APE, WMA) through the platform MediaPlayer.
/// Owns a media session, so the notification and the lock screen keep working.
object CompatPlayback {
    data class State(
        val active: Boolean = false,
        val playing: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = 0
    )

    private const val CHANNEL_ID = "compat_playback"
    const val NOTIFICATION_ID = 4101

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var player: MediaPlayer? = null
    private var session: MediaSessionCompat? = null
    private var appContext: Context? = null
    private var current: TrackEntity? = null
    private var onFinished: (() -> Unit)? = null
    private var onPrevious: (() -> Unit)? = null
    private var volume = 1f
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private var noisyRegistered = false
    @Volatile private var serviceForeground = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.playing) {
                toggle()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = _state.value.playing
                if (_state.value.playing) toggle()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val shouldResume = resumeOnFocusGain
                resumeOnFocusGain = false
                if (shouldResume && !_state.value.playing) toggle()
            }
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val endRunnable = Runnable { finish(advance = true) }

    fun start(
        context: Context,
        track: TrackEntity,
        onFinished: () -> Unit,
        onPrevious: (() -> Unit)? = null
    ) {
        stop()
        appContext = context.applicationContext
        current = track
        this.onFinished = onFinished
        this.onPrevious = onPrevious
        requestFocus()
        registerNoisy()
        if (session == null) session = createSession(context)

        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                Intent(context, CompatPlaybackService::class.java)
            )
        }

        val created = MediaPlayer()
        player = created
        runCatching {
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            created.setDataSource(context, Uri.parse(track.uri))
            created.setOnPreparedListener { prepared ->
                if (player !== created || current == null) return@setOnPreparedListener
                runCatching { EqualizerManager.attach(context, prepared.audioSessionId) }
                if (track.startMs > 0) prepared.seekTo(track.startMs.toInt())
                prepared.setVolume(volume, volume)
                prepared.start()
                val span = if (track.endMs > track.startMs) track.endMs - track.startMs else 0L
                _state.value = State(
                    active = true,
                    playing = true,
                    positionMs = 0,
                    durationMs = span.takeIf { it > 0 } ?: prepared.duration.toLong()
                )
                if (span > 0) handler.postDelayed(endRunnable, span)
                publish(track)
            }
            created.setOnCompletionListener { finish(advance = true) }
            created.setOnErrorListener { _, _, _ ->
                finish(advance = true)
                true
            }
            created.prepareAsync()
        }.onFailure { finish(advance = false) }
    }

    fun setVolume(value: Float) {
        volume = value
        player?.let { active -> runCatching { active.setVolume(value, value) } }
    }

    fun toggle() {
        val active = player ?: return
        runCatching {
            if (active.isPlaying) active.pause() else active.start()
        }
        _state.value = _state.value.copy(playing = runCatching { active.isPlaying }.getOrDefault(false))
        current?.let { publish(it) }
    }

    fun seekTo(positionMs: Long) {
        val active = player ?: return
        val track = current ?: return
        val target = (track.startMs + positionMs).coerceAtLeast(0)
        runCatching { active.seekTo(target.toInt()) }
        _state.value = _state.value.copy(positionMs = positionMs)

        // Re-arm the CUE window end after a seek.
        handler.removeCallbacks(endRunnable)
        val span = if (track.endMs > track.startMs) track.endMs - track.startMs else 0L
        if (span > 0) {
            val remaining = (span - positionMs).coerceAtLeast(0)
            handler.postDelayed(endRunnable, remaining)
        }
        current?.let { publish(it) }
    }

    fun stop() {
        handler.removeCallbacks(endRunnable)
        resumeOnFocusGain = false
        abandonFocus()
        unregisterNoisy()
        onPrevious = null
        player?.let { active ->
            runCatching {
                active.setOnPreparedListener(null)
                active.setOnCompletionListener(null)
                active.setOnErrorListener(null)
                if (active.isPlaying) active.stop()
                active.release()
            }
        }
        player = null
        session?.let { active ->
            runCatching {
                active.isActive = false
                active.release()
            }
        }
        session = null
        appContext?.let { context ->
            runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
            // A service start may still be pending; it will show a placeholder,
            // meet the startForeground contract and stop itself. Only stop a
            // service that has already called startForeground.
            if (serviceForeground) {
                serviceForeground = false
                runCatching { context.stopService(Intent(context, CompatPlaybackService::class.java)) }
            }
        }
        current = null
        _state.value = State()
    }

    /// Called by the UI loop so the slider keeps moving.
    fun refreshPosition() {
        val active = player ?: return
        val track = current ?: return
        val state = _state.value
        if (!state.active) return
        runCatching {
            val offset = track.startMs
            _state.value = state.copy(
                playing = active.isPlaying,
                positionMs = (active.currentPosition - offset).coerceAtLeast(0)
            )
        }
    }

    private fun requestFocus() {
        val context = appContext ?: return
        val manager = context.getSystemService(AudioManager::class.java) ?: return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = request
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonFocus() {
        val context = appContext ?: return
        val manager = context.getSystemService(AudioManager::class.java) ?: return
        focusRequest?.let { request -> runCatching { manager.abandonAudioFocusRequest(request) } }
        focusRequest = null
    }

    private fun registerNoisy() {
        val context = appContext ?: return
        if (noisyRegistered) return
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                context,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyRegistered = true
        }
    }

    private fun unregisterNoisy() {
        val context = appContext ?: return
        if (!noisyRegistered) return
        runCatching { context.unregisterReceiver(noisyReceiver) }
        noisyRegistered = false
    }

    private fun finish(advance: Boolean) {
        // Completion and onError can both fire for the same track. Claim the
        // callback once so a single track advances the queue only one time.
        val callback = onFinished ?: return
        onFinished = null
        stop()
        if (advance) callback.invoke()
    }

    fun onServiceForeground() {
        serviceForeground = true
    }

    fun onServiceStopped() {
        serviceForeground = false
    }

    /// Used only to satisfy startForeground when the real track disappeared
    /// while the service was still starting.
    fun placeholderNotification(context: Context): android.app.Notification {
        ensureChannel(context)
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, com.ludens.pulse.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    /// Notification for startForeground; null until there is something to show.
    fun currentNotification(context: Context): android.app.Notification? {
        val track = current ?: return null
        val active = session ?: createSession(context).also { session = it }
        return buildNotification(context, active, track, _state.value)
    }

    private fun publish(track: TrackEntity) {
        val context = appContext ?: return
        val active = session ?: createSession(context).also { session = it }

        active.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, _state.value.durationMs)
                .apply { track.artworkUri?.let { putString(MediaMetadataCompat.METADATA_KEY_ART_URI, it) } }
                .build()
        )

        val state = _state.value
        active.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (state.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    state.positionMs,
                    1f
                )
                .build()
        )

        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, buildNotification(context, active, track, state))
        }
    }

    private fun createSession(context: Context): MediaSessionCompat {
        val created = MediaSessionCompat(context, "PulseCompat")
        created.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() { if (_state.value.playing.not()) toggle() }
            override fun onPause() { if (_state.value.playing) toggle() }
            override fun onStop() { stop() }
            override fun onSkipToNext() { finish(advance = true) }
            override fun onSkipToPrevious() {
                val previous = onPrevious
                stop()
                previous?.invoke()
            }
            override fun onSeekTo(pos: Long) {
                // pos is already relative to the CUE window start.
                seekTo(pos.coerceAtLeast(0))
            }
        })
        created.isActive = true
        return created
    }

    private fun buildNotification(
        context: Context,
        session: MediaSessionCompat,
        track: TrackEntity,
        state: State
    ): android.app.Notification {
        ensureChannel(context)

        val playPause = if (state.playing) PlaybackStateCompat.ACTION_PAUSE else PlaybackStateCompat.ACTION_PLAY
        val playPauseIcon = if (state.playing) R.drawable.ic_pause else R.drawable.ic_play
        val playPauseLabel = if (state.playing) R.string.pause else R.string.play

        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, com.ludens.pulse.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(track.title)
            .setContentText(track.subtitle)
            .setContentIntent(contentIntent)
            .setOngoing(state.playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                R.drawable.ic_previous,
                context.getString(R.string.previous),
                MediaButtonReceiver.buildMediaButtonPendingIntent(context, PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
            )
            .addAction(
                playPauseIcon,
                context.getString(playPauseLabel),
                MediaButtonReceiver.buildMediaButtonPendingIntent(context, playPause)
            )
            .addAction(
                R.drawable.ic_next,
                context.getString(R.string.next),
                MediaButtonReceiver.buildMediaButtonPendingIntent(context, PlaybackStateCompat.ACTION_SKIP_TO_NEXT)
            )
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.playback_channel), NotificationManager.IMPORTANCE_LOW)
        )
    }
}
