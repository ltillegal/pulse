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
    data class State(
        val active: Boolean = false,
        val bars: FloatArray = FloatArray(0),
        val peaks: FloatArray = FloatArray(0),
        val anchorDb: Float = -60f,
        // Per-channel VU reading in dB relative to 0 VU. 0 VU is calibrated
        // around -9 LUFS; the visual uses it only for the analog needle.
        val vuLeftDb: Float = -20f,
        val vuRightDb: Float = -20f
    )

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
    private val ringLeft = FloatArray(RING_SIZE)
    private val ringRight = FloatArray(RING_SIZE)
    private var writeIndex = 0
    private var pendingSamples = 0
    private var vuSmoothLeft = -20f
    private var vuSmoothRight = -20f

    private val window = FloatArray(FFT_SIZE) { index ->
        (0.5f - 0.5f * cos(2.0 * PI * index / (FFT_SIZE - 1))).toFloat()
    }
    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val smoothed = FloatArray(BARS)
    private val smoothedPlain = FloatArray(BARS)
    private val peaks = FloatArray(BARS)
    private val barStart = IntArray(BARS)
    private val barEnd = IntArray(BARS)
    private val barHz = FloatArray(BARS)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var stopped = false

    fun setFormat(rate: Int, channelCount: Int) {
        sampleRate = if (rate > 0) rate else 44100
        channels = channelCount.coerceAtLeast(1)
        // A new audio session is starting: buffered PCM may arrive again.
        stopped = false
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
            barHz[bar] = sqrt((from * to).toFloat())
        }
    }

    /** PCM16 little endian frames straight from the decoder. */
    fun pushPcm(data: ByteArray) {
        if (channels <= 0) return
        if (!stopped && loop == null) start()
        val frameBytes = 2 * channels
        var offset = 0
        synchronized(ring) {
            while (offset + frameBytes <= data.size) {
                var sum = 0f
                var left = 0f
                var right = 0f
                for (channel in 0 until channels) {
                    val low = data[offset + channel * 2].toInt() and 0xFF
                    val high = data[offset + channel * 2 + 1].toInt()
                    val sample = (high shl 8) or low
                    val value = sample / 32768f
                    sum += value
                    if (channel == 0) left = value
                    if (channel == 1) right = value
                }
                if (channels == 1) right = left
                ring[writeIndex] = sum / channels
                ringLeft[writeIndex] = left
                ringRight[writeIndex] = right
                writeIndex = (writeIndex + 1) % RING_SIZE
                pendingSamples++
                offset += frameBytes
            }
        }
    }

    fun start() {
        if (loop != null) return
        stopped = false
        prepareBands()
        loop = scope.launch {
            while (true) {
                delay(50)
                val ready = synchronized(ring) {
                    if (pendingSamples >= FFT_SIZE) {
                        pendingSamples = 0
                        true
                    } else {
                        false
                    }
                }
                if (ready) process()
            }
        }
    }

    /// Stops the analysis loop (service stopped) while keeping the last frame.
    fun stop() {
        stopped = true
        loop?.cancel()
        loop = null
    }

    fun release() {
        stopped = true
        loop?.cancel()
        loop = null
        synchronized(ring) {
            writeIndex = 0
            pendingSamples = 0
        }
        for (bar in 0 until BARS) {
            smoothed[bar] = 0f
            smoothedPlain[bar] = 0f
            peaks[bar] = 0f
        }
        synchronized(ring) {
            java.util.Arrays.fill(ringLeft, 0f)
            java.util.Arrays.fill(ringRight, 0f)
            vuSmoothLeft = -20f
            vuSmoothRight = -20f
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
            smoothedPlain[bar] = if (normalized > smoothedPlain[bar]) {
                smoothedPlain[bar] + (normalized - smoothedPlain[bar]) * 0.55f
            } else {
                smoothedPlain[bar] + (normalized - smoothedPlain[bar]) * 0.16f
            }
            peaks[bar] = maxOf(smoothed[bar], peaks[bar] * 0.90f)
        }

        var anchorSum = 0f
        var anchorCount = 0
        for (bar in 0 until BARS) {
            val hz = barHz[bar]
            if (hz >= 100f && hz <= 10000f) {
                anchorSum += smoothedPlain[bar] * 60f - 60f
                anchorCount++
            }
        }
        val anchor = if (anchorCount > 0) anchorSum / anchorCount else -60f

        // RMS per channel for the analog VU needles. The sum is taken over the
        // same 1024-sample window as the FFT. 0 VU is calibrated around -9 LUFS;
        // this is the light-weight approximation used by the visual.
        var sumLeft = 0f
        var sumRight = 0f
        synchronized(ring) {
            for (index in 0 until FFT_SIZE) {
                val position = (writeIndex - FFT_SIZE + index + RING_SIZE) % RING_SIZE
                val l = ringLeft[position]
                val r = ringRight[position]
                sumLeft += l * l
                sumRight += r * r
            }
        }
        val rmsLeft = sqrt(sumLeft / FFT_SIZE)
        val rmsRight = sqrt(sumRight / FFT_SIZE)
        val targetLeft = (20f * log10(rmsLeft + 1e-9f) + 9f).coerceIn(-20f, 3f)
        val targetRight = (20f * log10(rmsRight + 1e-9f) + 9f).coerceIn(-20f, 3f)
        val leftAlpha = if (targetLeft > vuSmoothLeft) 0.34f else 0.08f
        val rightAlpha = if (targetRight > vuSmoothRight) 0.34f else 0.08f
        vuSmoothLeft += (targetLeft - vuSmoothLeft) * leftAlpha
        vuSmoothRight += (targetRight - vuSmoothRight) * rightAlpha

        _active.value = true
        _state.value = State(
            active = true,
            bars = smoothed.copyOf(),
            peaks = peaks.copyOf(),
            anchorDb = anchor,
            vuLeftDb = vuSmoothLeft,
            vuRightDb = vuSmoothRight
        )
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
