package com.ludens.pulse.playback

import android.app.Service
import android.content.Intent
import android.os.IBinder

/// Keeps fallback (APE/WMA/CUE) playback alive in the background.
class CompatPlaybackService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = CompatPlayback.currentNotification(this)
        if (notification == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        runCatching { startForeground(CompatPlayback.NOTIFICATION_ID, notification) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CompatPlayback.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
