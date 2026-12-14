package com.ludens.pulse

import android.app.Application
import com.ludens.pulse.data.AppSettings
import com.ludens.pulse.data.LibraryScanner
import com.ludens.pulse.data.PulseDatabase

class PulseApplication : Application() {
    lateinit var database: PulseDatabase
        private set
    lateinit var scanner: LibraryScanner
        private set
    lateinit var settings: AppSettings
        private set

    override fun onCreate() {
        super.onCreate()
        database = PulseDatabase.get(this)
        scanner = LibraryScanner(this, database.dao())
        settings = AppSettings(this)
        settings.applyLanguage()
    }
}
