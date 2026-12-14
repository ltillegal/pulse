package com.ludens.pulse

import android.app.Application
import com.ludens.pulse.data.AppSettings
import com.ludens.pulse.data.LibraryScanner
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
