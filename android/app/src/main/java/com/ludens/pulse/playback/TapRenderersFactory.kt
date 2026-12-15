package com.ludens.pulse.playback

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/// Installs TapAudioProcessor into the audio sink so the FFT analyser sees PCM,
/// and enables the bundled FFmpeg decoders (ALAC on Android 8, for example).
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TapRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setAudioProcessorChain(
            DefaultAudioSink.DefaultAudioProcessorChain(TapAudioProcessor())
        )
        .build()
}
