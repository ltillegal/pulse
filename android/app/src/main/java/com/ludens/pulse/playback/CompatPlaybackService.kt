package com.ludens.pulse.playback

import android.app.Service
import android.content.Intent
import android.os.IBinder

/// Keeps fallback (APE/WMA/CUE) playback alive in the background.
class CompatPlaybackService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = CompatPlayback.currentNotification(this)
        if (notification == null) {
            // The track vanished while the service was starting (for example
            // ExoPlayer failed and fallback was stopped). The system still
            // requires startForeground, so meet that contract first.
            runCatching {
                startForeground(
                    CompatPlayback.NOTIFICATION_ID,
                    CompatPlayback.placeholderNotification(this)
                )
            }
            stopSelf()
            return START_NOT_STICKY
        }
        val started = runCatching {
            startForeground(CompatPlayback.NOTIFICATION_ID, notification)
        }.isSuccess
        if (started) {
            CompatPlayback.onServiceForeground()
        } else {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CompatPlayback.onServiceStopped()
        CompatPlayback.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
