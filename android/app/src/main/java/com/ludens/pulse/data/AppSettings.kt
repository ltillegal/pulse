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

    fun selectTheme(value: AppTheme) {
        theme = value
        prefs.edit().putString("theme", value.id).apply()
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
