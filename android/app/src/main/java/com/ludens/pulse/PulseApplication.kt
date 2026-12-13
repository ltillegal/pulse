package com.ludens.pulse

import android.app.Application
import com.ludens.pulse.data.AppSettings
import com.ludens.pulse.data.LibraryRepository
import com.ludens.pulse.data.PulseDatabase

class PulseApplication : Application() {
    lateinit var database: PulseDatabase
        private set
    lateinit var library: LibraryRepository
        private set
    lateinit var settings: AppSettings
        private set

    override fun onCreate() {
        super.onCreate()
        database = PulseDatabase.get(this)
        library = LibraryRepository(this, database.dao())
        settings = AppSettings(this)
        settings.applyLanguage()
    }
}
