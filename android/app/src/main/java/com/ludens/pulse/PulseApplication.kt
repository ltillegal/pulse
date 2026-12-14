package com.ludens.pulse

import android.app.Application
import com.ludens.pulse.data.AppSettings
import com.ludens.pulse.data.LibraryScanner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ludens.pulse.data.PulseDatabase
import com.ludens.pulse.data.UpdateCenter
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
        scanner = LibraryScanner(this, database.dao())
        settings = AppSettings(this)
        settings.applyLanguage()

        // Silent update check once per launch.
        appScope.launch {
            delay(4_000)
            UpdateCenter.check()
        }
    }
}
