package com.ludens.pulse.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat

enum class AppTheme(val id: String, val label: String) {
    BLUE("blue", "Blue"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    MAGENTA("magenta", "Magenta"),
    GREEN("green", "Green"),
    RED("red", "Red"),
    ORANGE("orange", "Orange");

    companion object {
        fun fromId(id: String?): AppTheme = entries.firstOrNull { it.id == id } ?: BLUE
    }
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme by mutableStateOf(AppTheme.fromId(prefs.getString("theme", null)))
        private set

    var language by mutableStateOf(prefs.getString("language", null) ?: "system")
        private set

    var tagEncoding by mutableStateOf(prefs.getString("tagEncoding", null) ?: TagEncoding.AUTO.id)
        private set

    var replayGain by mutableStateOf(prefs.getBoolean("replayGain", false))
        private set

    var crossfade by mutableStateOf(prefs.getBoolean("crossfade", false))
        private set

    var crossfadeMs by mutableStateOf(prefs.getInt("crossfadeMs", 3000))
        private set

    var sleeveOnTrack by mutableStateOf(prefs.getBoolean("sleeveOnTrack", true))
        private set

    var curveInsideSleeve by mutableStateOf(prefs.getBoolean("curveInsideSleeve", true))
        private set

    var lookupGenreOnline by mutableStateOf(prefs.getBoolean("lookupGenreOnline", true))
        private set

    var visualizationMode by mutableStateOf(
        prefs.getString("visualizationMode", null)?.takeIf { it in setOf("wave", "bars", "vu") } ?: "wave"
    )
        private set

    var fullActive by mutableStateOf(false)
        private set

    var fullEmail by mutableStateOf("")
        private set

    /// The last track that actually became current. On a cold start it is used
    /// to restore the player screen (paused, from the beginning) and to rebuild
    /// a queue from that track's directory.
    var lastTrackId by mutableStateOf(prefs.getString("lastTrackId", null))
        private set
    var lastTrackPath by mutableStateOf(prefs.getString("lastTrackPath", null))
        private set
    var lastTrackStartMs by mutableStateOf(prefs.getLong("lastTrackStartMs", 0L))
        private set

    init {
        val storedCode = prefs.getString("fullCode", null)
        val storedEmail = prefs.getString("fullEmail", null)
        if (storedCode != null && storedEmail != null && FullLicence.isValid(storedCode, storedEmail)) {
            fullActive = true
            fullEmail = storedEmail
        }
        FullAccess.isFull = fullActive
    }

    fun rememberLastTrack(track: TrackEntity?) {
        val id = track?.id?.trim().orEmpty().ifEmpty { null }
        val path = track?.path?.takeIf { it.isNotBlank() }
        val start = track?.startMs ?: 0L
        if (lastTrackId == id && lastTrackPath == path && lastTrackStartMs == start) return
        lastTrackId = id
        lastTrackPath = path
        lastTrackStartMs = start
        val editor = prefs.edit()
        if (id == null) editor.remove("lastTrackId") else editor.putString("lastTrackId", id)
        if (path == null) editor.remove("lastTrackPath") else editor.putString("lastTrackPath", path)
        editor.putLong("lastTrackStartMs", start).apply()
    }

    // Effective flags: the corresponding switch is only honoured when Full is unlocked.
    val activeReplayGain: Boolean get() = fullActive && replayGain
    val activeCrossfade: Boolean get() = fullActive && crossfade
    val activeSleeveOnTrack: Boolean get() = fullActive && sleeveOnTrack
    val activeCurveInsideSleeve: Boolean get() = fullActive && curveInsideSleeve
    val activeLookupGenreOnline: Boolean get() = fullActive && lookupGenreOnline

    fun unlockFull(email: String, code: String): Boolean {
        val cleanEmail = email.trim()
        val cleanCode = code.trim()
        if (!FullLicence.isValid(cleanCode, cleanEmail)) return false
        prefs.edit()
            .putString("fullEmail", cleanEmail)
            .putString("fullCode", cleanCode)
            .apply()
        fullEmail = cleanEmail
        fullActive = true
        FullAccess.isFull = true
        return true
    }

    fun selectReplayGain(value: Boolean) {
        replayGain = value
        prefs.edit().putBoolean("replayGain", value).apply()
    }

    fun selectCrossfade(value: Boolean) {
        crossfade = value
        prefs.edit().putBoolean("crossfade", value).apply()
    }

    fun selectCrossfadeMs(value: Int) {
        crossfadeMs = value
        prefs.edit().putInt("crossfadeMs", value).apply()
    }

    fun selectSleeveOnTrack(value: Boolean) {
        sleeveOnTrack = value
        prefs.edit().putBoolean("sleeveOnTrack", value).apply()
    }

    fun selectCurveInsideSleeve(value: Boolean) {
        curveInsideSleeve = value
        prefs.edit().putBoolean("curveInsideSleeve", value).apply()
    }

    fun selectLookupGenreOnline(value: Boolean) {
        lookupGenreOnline = value
        prefs.edit().putBoolean("lookupGenreOnline", value).apply()
    }

    fun selectVisualizationMode(mode: String) {
        if (mode !in setOf("wave", "bars", "vu")) return
        if (!fullActive && mode != "wave") return
        visualizationMode = mode
        prefs.edit().putString("visualizationMode", mode).apply()
    }

    fun selectTheme(value: AppTheme) {
        theme = value
        prefs.edit().putString("theme", value.id).apply()
    }

    fun selectTagEncoding(value: TagEncoding) {
        tagEncoding = value.id
        prefs.edit().putString("tagEncoding", value.id).apply()
    }

    fun selectLanguage(tag: String) {
        language = tag
        prefs.edit().putString("language", tag).apply()
        applyLanguage()
    }

    fun applyLanguage() {
        val tag = language
        val locales = if (tag == "system") LocaleListCompat.getEmptyLocaleList()
        else LocaleListCompat.forLanguageTags(tag)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
