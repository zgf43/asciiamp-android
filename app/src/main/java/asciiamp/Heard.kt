package io.github.zgf43.asciiamp

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The last seconds of sound, and which moment of it is heard right now. The player hands
 * over sound well before it is heard, so both carry the player's own time.
 */
object Heard {
    var rate = 44100
        private set
    private val ring = FloatArray(1 shl 18)
    private var written = 0L // samples since the start
    private var endUs = 0L // the time of the newest sample
    private var heardUs = 0L
    private var heardAt = 0L // when that was, on the system's clock
    private var playing = false

    @Synchronized fun write(sound: ByteBuffer, timeUs: Long, rate: Int, channels: Int, encoding: Int) {
        this.rate = rate
        val data = sound.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val bytes = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frames = data.remaining() / (bytes * channels)
        repeat(frames) {
            var sum = 0f
            repeat(channels) {
                sum += when (encoding) {
                    C.ENCODING_PCM_16BIT -> data.short / 32768f
                    C.ENCODING_PCM_24BIT -> ((data.short.toInt() and 0xFFFF) or (data.get().toInt() shl 16)) / 8388608f
                    C.ENCODING_PCM_32BIT -> data.int / 2147483648f
                    else -> data.float
                }
            }
            ring[(written++ % ring.size).toInt()] = sum / channels
        }
        endUs = timeUs + frames * 1_000_000L / rate
    }

    @Synchronized fun at(timeUs: Long, now: Long = System.nanoTime()) { heardUs = timeUs; heardAt = now }

    @Synchronized fun playing(yes: Boolean) { if (yes != playing) heardAt = System.nanoTime(); playing = yes }

    /** The moment that is heard, in seconds. Only differences mean something. */
    @Synchronized fun seconds(now: Long = System.nanoTime()): Double =
        (heardUs + if (playing) (now - heardAt) / 1000 else 0) / 1e6

    /** Fills [into] with sound up to [after] samples past [seconds]; silence where there is none. */
    @Synchronized fun read(into: FloatArray, seconds: Double, after: Int = 0) {
        val end = written - ((endUs / 1e6 - seconds) * rate).toLong() + after
        for (i in into.indices) {
            val at = end - into.size + i
            into[i] = if (playing && at in maxOf(0, written - ring.size) until written) ring[(at % ring.size).toInt()] else 0f
        }
    }
}

/** Plays as usual, and lets [Heard] listen. */
@OptIn(UnstableApi::class)
class ListeningRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, floats: Boolean, parameters: Boolean): AudioSink? =
        super.buildAudioSink(context, floats, parameters)?.let(::Listening)

    private class Listening(sink: AudioSink) : ForwardingAudioSink(sink) {
        private var format: Format? = null
        private var last = C.TIME_UNSET

        override fun configure(config: AudioSink.AudioSinkConfig) {
            super.configure(config)
            format = config.format
        }

        override fun handleBuffer(buffer: ByteBuffer, timeUs: Long, units: Int): Boolean {
            val format = format
            if (timeUs != last && format != null) { // a full player is offered the same sound again
                last = timeUs
                Heard.write(buffer, timeUs, format.sampleRate, format.channelCount, format.pcmEncoding)
            }
            return super.handleBuffer(buffer, timeUs, units)
        }

        override fun getCurrentPositionUs(ended: Boolean): Long =
            super.getCurrentPositionUs(ended).also { if (it != AudioSink.CURRENT_POSITION_NOT_SET) Heard.at(it) }

        override fun play() { super.play(); Heard.playing(true) }
        override fun pause() { super.pause(); Heard.playing(false) }
        override fun flush() { super.flush(); last = C.TIME_UNSET }
        override fun reset() { super.reset(); last = C.TIME_UNSET; Heard.playing(false) }
    }
}
