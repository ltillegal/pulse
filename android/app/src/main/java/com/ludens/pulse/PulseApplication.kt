package com.ludens.pulse

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import com.ludens.pulse.data.AppSettings
import com.ludens.pulse.data.LibraryScanner
import com.ludens.pulse.data.LibraryScanMeta
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ludens.pulse.data.PulseDatabase
import com.ludens.pulse.data.UpdateCenter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PulseApplication : Application() {
    lateinit var database: PulseDatabase
        private set
    lateinit var scanner: LibraryScanner
        private set
    lateinit var settings: AppSettings
        private set

    /// Set when another app (file manager) asks us to play a specific file.
    var openRequest by mutableStateOf<String?>(null)
        private set

    fun requestOpen(uri: String) {
        openRequest = uri
    }

    fun consumeOpenRequest() {
        openRequest = null
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        database = PulseDatabase.get(this)
        scanner = LibraryScanner(this, database)
        settings = AppSettings(this)
        settings.applyLanguage()

        // Silent update check once per launch.
        appScope.launch {
            delay(4_000)
            UpdateCenter.check()
        }

        // Refresh the library in the background after the player has had a
        // chance to restore. Never awaited by playback/UI.
        appScope.launch {
            delay(1_500)
            runCatching { refreshLibraryIfNeeded() }
        }
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private suspend fun refreshLibraryIfNeeded() {
        if (!hasAudioPermission()) return
        val empty = runCatching { database.dao().trackCount() == 0 }.getOrDefault(false)
        val lastScanAt = LibraryScanMeta.lastScanAt(this)
        val oldSignature = LibraryScanMeta.signature(this)
        val currentSignature = runCatching { scanner.mediaStoreSignature() }.getOrNull()
        val changed = currentSignature != null && currentSignature != oldSignature
        val stale = System.currentTimeMillis() - lastScanAt >= 24L * 60L * 60L * 1000L
        if (empty || changed || stale) {
            scanner.scan()
        }
    }
}
