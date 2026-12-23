package com.example.sunflix.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * 🌙 Nachtmodus: leise Stellen (Dialoge) lauter, laute Stellen (Explosionen) leiser.
 * Bei 5.1/7.1 wird zusätzlich der Center (Sprache) angehoben und der Tiefton abgesenkt.
 */
class NightCompressor(sampleRate: Int, private val channels: Int) {
    private companion object {
        const val THRESHOLD_DB = -30f
        const val RATIO = 3f
        const val MAKEUP_DB = 10f
        const val CEILING = 0.89f      // −1 dB: nie übersteuern
        const val BLOCK = 16           // Verstärkung alle 16 Abtastwerte neu berechnen
    }

    private val release = exp(-1f / (0.35f * sampleRate))
    private val smooth = 1f - exp(-1f / (0.010f * sampleRate))
    private val weights = FloatArray(channels) { ch ->
        // Android-Reihenfolge ab 5.1: FL FR FC LFE …
        if (channels < 6) 1f else when (ch) { 2 -> 1.41f; 3 -> 0.5f; else -> 1f }
    }
    private var envelope = 0f
    private var target = 1f
    private var gain = 1f
    private var counter = 0

    fun reset() { envelope = 0f; target = 1f; gain = 1f; counter = 0 }

    /** Verarbeitet verschachtelte 16-Bit-Werte an Ort und Stelle. */
    fun process(samples: ShortArray, count: Int) {
        var i = 0
        while (i + channels <= count) {
            var peak = 0f
            for (ch in 0 until channels) peak = max(peak, abs(samples[i + ch] * weights[ch]) / 32768f)
            envelope = max(peak, envelope * release)
            if (counter == 0) target = gainFor(envelope)
            counter = (counter + 1) % BLOCK
            gain += (target - gain) * smooth
            if (peak * gain > CEILING) gain = CEILING / peak
            for (ch in 0 until channels)
                samples[i + ch] = (samples[i + ch] * weights[ch] * gain).toInt().coerceIn(-32768, 32767).toShort()
            i += channels
        }
    }

    private fun gainFor(level: Float): Float {
        val db = 20f * log10(max(level, 1e-5f))
        val over = (db - THRESHOLD_DB).coerceAtLeast(0f)
        return 10f.pow((MAKEUP_DB - over * (1f - 1f / RATIO)) / 20f)
    }
}

/** Hängt den Nachtmodus in die Tonausgabe von ExoPlayer; [enabled] lässt sich während der Wiedergabe umschalten. */
@OptIn(UnstableApi::class)
class NightAudioProcessor(@Volatile var enabled: Boolean) : BaseAudioProcessor() {
    private var compressor: NightCompressor? = null
    private var buffer = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val out = replaceOutputBuffer(bytes)
        val c = compressor
        if (!enabled || c == null) {
            out.put(inputBuffer)
        } else {
            val n = bytes / 2
            if (buffer.size < n) buffer = ShortArray(n)
            inputBuffer.asShortBuffer().get(buffer, 0, n)
            inputBuffer.position(inputBuffer.limit())
            c.process(buffer, n)
            out.asShortBuffer().put(buffer, 0, n)
            out.position(bytes)
        }
        out.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        compressor = NightCompressor(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
    }

    override fun onReset() { compressor = null; buffer = ShortArray(0) }
}

/**
 * Tonausgabe mit Nachtmodus. [decodeAll] = Dolby/DTS nicht an den Receiver durchleiten, sondern selbst
 * dekodieren – ein durchgeleiteter Datenstrom lässt sich nicht bearbeiten.
 */
@OptIn(UnstableApi::class)
class NightRenderersFactory(
    context: Context, private val processor: NightAudioProcessor, private val decodeAll: Boolean,
) : DefaultRenderersFactory(context) {
    @Suppress("DEPRECATION")
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
        (if (decodeAll) DefaultAudioSink.Builder() else DefaultAudioSink.Builder(context))
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(arrayOf(processor))
            .build()
}
