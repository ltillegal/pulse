package com.ludens.pulse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.ui.theme.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/// Log-frequency FFT analyser modelled on LudensScope's SpectrumAnalyzer:
/// 20 Hz - 16 kHz logarithmic bands, Hann window, attack/release and peak hold.
/// PCM is fed by TapAudioProcessor, so no system Visualizer is required.
object Spectrum {
    data class State(val active: Boolean = false, val bars: FloatArray = FloatArray(0), val peaks: FloatArray = FloatArray(0))

    private const val FFT_SIZE = 1024
    private const val RING_SIZE = 4096
    private const val BARS = 48
    private const val MIN_HZ = 20f
    private const val MAX_HZ = 16000f

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /// Changes only when the analyser starts/stops, unlike `state` which ticks at 20 Hz.
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active

    private var sampleRate = 44100
    private var channels = 2
    private val ring = FloatArray(RING_SIZE)
    private var writeIndex = 0
    private var pendingSamples = 0

    private val window = FloatArray(FFT_SIZE) { index ->
        (0.5f - 0.5f * cos(2.0 * PI * index / (FFT_SIZE - 1))).toFloat()
    }
    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val smoothed = FloatArray(BARS)
    private val peaks = FloatArray(BARS)
    private val barStart = IntArray(BARS)
    private val barEnd = IntArray(BARS)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null

    fun setFormat(rate: Int, channelCount: Int) {
        sampleRate = if (rate > 0) rate else 44100
        channels = channelCount.coerceAtLeast(1)
        prepareBands()
    }

    private fun prepareBands() {
        val maxFreq = sampleRate / 2f
        val low = MIN_HZ
        val high = MAX_HZ.coerceAtMost(maxFreq)
        for (bar in 0 until BARS) {
            val from = low * (high / low).toDouble().pow(bar.toDouble() / BARS)
            val to = low * (high / low).toDouble().pow((bar + 1).toDouble() / BARS)
            barStart[bar] = (from / maxFreq * (FFT_SIZE / 2)).toInt().coerceIn(1, FFT_SIZE / 2 - 1)
            barEnd[bar] = (to / maxFreq * (FFT_SIZE / 2)).toInt().coerceIn(barStart[bar] + 1, FFT_SIZE / 2)
        }
    }

    /** PCM16 little endian frames straight from the decoder. */
    fun pushPcm(data: ByteArray) {
        if (channels <= 0) return
        if (loop == null) start()
        val frameBytes = 2 * channels
        var offset = 0
        synchronized(ring) {
            while (offset + frameBytes <= data.size) {
                var sum = 0f
                for (channel in 0 until channels) {
                    val low = data[offset + channel * 2].toInt() and 0xFF
                    val high = data[offset + channel * 2 + 1].toInt()
                    val sample = (high shl 8) or low
                    sum += sample / 32768f
                }
                ring[writeIndex] = sum / channels
                writeIndex = (writeIndex + 1) % RING_SIZE
                pendingSamples++
                offset += frameBytes
            }
        }
    }

    fun start() {
        if (loop != null) return
        prepareBands()
        loop = scope.launch {
            while (true) {
                delay(50)
                if (pendingSamples >= FFT_SIZE) {
                    pendingSamples = 0
                    process()
                }
            }
        }
    }

    /// Stops the analysis loop (service stopped) while keeping the last frame.
    fun stop() {
        loop?.cancel()
        loop = null
    }

    fun release() {
        loop?.cancel()
        loop = null
        synchronized(ring) {
            writeIndex = 0
            pendingSamples = 0
        }
        _active.value = false
        _state.value = State()
    }

    private fun snapshot(): FloatArray {
        val out = FloatArray(FFT_SIZE)
        synchronized(ring) {
            for (index in 0 until FFT_SIZE) {
                val position = (writeIndex - FFT_SIZE + index + RING_SIZE) % RING_SIZE
                out[index] = ring[position]
            }
        }
        return out
    }

    private fun process() {
        val samples = snapshot()
        for (index in 0 until FFT_SIZE) {
            real[index] = samples[index] * window[index]
            imag[index] = 0f
        }
        fft(real, imag)

        for (bar in 0 until BARS) {
            var sum = 0f
            for (bin in barStart[bar] until barEnd[bar]) {
                val r = real[bin]
                val i = imag[bin]
                sum += sqrt(r * r + i * i)
            }
            val average = sum / (barEnd[bar] - barStart[bar]).coerceAtLeast(1)
            // A full-scale sine peaks at FFT_SIZE / 4 with a Hann window.
            val reference = FFT_SIZE / 4f
            val db = 20f * log10(average / reference + 1e-9f)
            val normalized = ((db + 60f) / 60f).coerceIn(0f, 1f)
            val tilt = 1f + (bar.toFloat() / BARS) * 0.8f
            val target = (normalized * tilt).coerceIn(0f, 1f)

            smoothed[bar] = if (target > smoothed[bar]) {
                smoothed[bar] + (target - smoothed[bar]) * 0.55f
            } else {
                smoothed[bar] + (target - smoothed[bar]) * 0.16f
            }
            peaks[bar] = maxOf(smoothed[bar], peaks[bar] * 0.90f)
        }

        _active.value = true
        _state.value = State(active = true, bars = smoothed.copyOf(), peaks = peaks.copyOf())
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wRe = cos(angle).toFloat()
            val wIm = sin(angle).toFloat()
            var start = 0
            while (start < n) {
                var curRe = 1f
                var curIm = 0f
                for (k in 0 until length / 2) {
                    val uRe = re[start + k]
                    val uIm = im[start + k]
                    val vRe = re[start + k + length / 2] * curRe - im[start + k + length / 2] * curIm
                    val vIm = re[start + k + length / 2] * curIm + im[start + k + length / 2] * curRe
                    re[start + k] = uRe + vRe
                    im[start + k] = uIm + vIm
                    re[start + k + length / 2] = uRe - vRe
                    im[start + k + length / 2] = uIm - vIm

                    val nextRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nextRe
                }
                start += length
            }
            length = length shl 1
        }
    }
}

@Composable
fun SpectrumBars(palette: Palette, modifier: Modifier = Modifier) {
    val state by Spectrum.state.collectAsStateWithLifecycle()
    if (!state.active || state.bars.isEmpty()) return

    Canvas(modifier = modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp)) {
        val count = state.bars.size
        val slot = size.width / count
        val barWidth = slot * 0.62f

        for (index in 0 until count) {
            val value = state.bars[index].coerceIn(0f, 1f)
            val height = (value * size.height).coerceAtLeast(2f)
            val x = index * slot + (slot - barWidth) / 2f
            drawRoundRect(
                color = palette.accent.copy(alpha = 0.85f),
                topLeft = Offset(x, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )

            val peak = state.peaks[index].coerceIn(0f, 1f)
            val peakY = size.height - (peak * size.height)
            drawRoundRect(
                color = palette.accent.copy(alpha = 0.45f),
                topLeft = Offset(x, peakY.coerceAtLeast(0f)),
                size = Size(barWidth, 2.5f),
                cornerRadius = CornerRadius(1f, 1f)
            )
        }
    }
}
