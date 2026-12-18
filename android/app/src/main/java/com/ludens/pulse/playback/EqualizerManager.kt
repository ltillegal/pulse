package com.ludens.pulse.playback

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import com.ludens.pulse.data.FullAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/// Wraps android.media.audiofx.Equalizer for the ExoPlayer audio session.
object EqualizerManager {
    data class State(
        val available: Boolean = false,
        val enabled: Boolean = false,
        val levels: List<Short> = emptyList(),
        val minLevel: Short = -1500,
        val maxLevel: Short = 1500,
        val centersHz: List<Int> = emptyList(),
        val presets: List<String> = emptyList(),
        val preset: Int = -1
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var equalizer: Equalizer? = null
    private var prefs: SharedPreferences? = null

    fun attach(context: Context, sessionId: Int) {
        prefs = context.applicationContext.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
        release()

        runCatching {
            val fx = Equalizer(0, sessionId)
            equalizer = fx

            val bands = fx.numberOfBands.toInt()
            val range = fx.bandLevelRange
            val presets = List(fx.numberOfPresets.toInt()) { index ->
                runCatching { fx.getPresetName(index.toShort()) }.getOrDefault("")
            }
            val centers = List(bands) { index ->
                runCatching { fx.getCenterFreq(index.toShort()) / 1000 }.getOrDefault(0)
            }

            val saved: List<Short> = prefs?.getString("levels", null)
                ?.split(',')
                ?.mapNotNull { it.toShortOrNull() }
                ?.takeIf { it.size == bands }
                ?: List(bands) { 0.toShort() }

            val enabled = FullAccess.isFull && (prefs?.getBoolean("enabled", false) ?: false)
            fx.enabled = enabled
            saved.forEachIndexed { index, level -> fx.setBandLevel(index.toShort(), level) }

            _state.value = State(
                available = true,
                enabled = enabled,
                levels = saved,
                minLevel = range[0],
                maxLevel = range[1],
                centersHz = centers,
                presets = presets.filter { it.isNotBlank() },
                preset = -1
            )
        }.onFailure {
            _state.value = State()
        }
    }

    fun setEnabled(value: Boolean) {
        if (!FullAccess.isFull && value) return
        val fx = equalizer ?: return
        runCatching { fx.enabled = value }
        prefs?.edit()?.putBoolean("enabled", value)?.apply()
        _state.value = _state.value.copy(enabled = value)
    }

    fun setBand(band: Int, level: Short) {
        val fx = equalizer ?: return
        runCatching { fx.setBandLevel(band.toShort(), level) }
        val levels = _state.value.levels.toMutableList()
        if (band in levels.indices) {
            levels[band] = level
            prefs?.edit()?.putString("levels", levels.joinToString(","))?.apply()
            _state.value = _state.value.copy(levels = levels, preset = -1)
        }
    }

    fun usePreset(index: Int) {
        val fx = equalizer ?: return
        runCatching { fx.usePreset(index.toShort()) }
        val levels = List(_state.value.levels.size) { band ->
            runCatching { fx.getBandLevel(band.toShort()) }.getOrDefault(0)
        }
        prefs?.edit()?.putString("levels", levels.joinToString(","))?.apply()
        _state.value = _state.value.copy(levels = levels, preset = index)
    }

    fun reset() {
        val fx = equalizer ?: return
        _state.value.levels.indices.forEach { band -> runCatching { fx.setBandLevel(band.toShort(), 0) } }
        prefs?.edit()?.putString("levels", _state.value.levels.joinToString { "0" })?.apply()
        _state.value = _state.value.copy(levels = List(_state.value.levels.size) { 0 }, preset = -1)
    }

    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
        _state.value = State()
    }
}
