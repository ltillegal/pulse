package com.ludens.pulse.playback

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import com.ludens.pulse.ui.Spectrum
import java.nio.ByteBuffer

/// Pass-through processor that hands the decoded PCM to the FFT analyser.
/// Used instead of android Visualizer, which some ROMs refuse to start.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TapAudioProcessor : BaseAudioProcessor() {
    // BaseAudioProcessor reports inactive until the format is configured, which is too late.
    @android.annotation.SuppressLint("MissingSuperCall")
    override fun isActive(): Boolean = true


    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        Spectrum.setFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val data = ByteArray(remaining)
        inputBuffer.get(data)
        Spectrum.pushPcm(data)

        val output = replaceOutputBuffer(remaining)
        output.put(data)
        output.flip()
    }
}
