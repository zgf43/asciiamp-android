package io.github.zgf43.asciiamp

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import java.io.FileDescriptor
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * How loud music is, in LUFS: the average power with the ear's sensitivity applied and quiet passages
 * left out (ITU-R BS.1770). The same as loudness.py of the desktop player.
 */
class Meter(rate: Int, private val channels: Int) {
    private val heard = minOf(channels, 2)
    private val size = (rate * 0.4).toInt()
    private val shelf: DoubleArray
    private val cut: DoubleArray
    private val memory = Array(heard) { DoubleArray(4) }
    private val blocks = mutableListOf<Double>()
    private var sum = 0.0
    private var count = 0
    private var channel = 0

    init {
        var k = tan(PI * 1681.974450955533 / rate)
        var q = 0.7071752369554196
        val high = 10.0.pow(3.999843853973347 / 20)
        val band = high.pow(0.4996667741545416)
        var bottom = 1 + k / q + k * k
        shelf = doubleArrayOf((high + band * k / q + k * k) / bottom, 2 * (k * k - high) / bottom,
            (high - band * k / q + k * k) / bottom, 2 * (k * k - 1) / bottom, (1 - k / q + k * k) / bottom)
        k = tan(PI * 38.13547087602444 / rate)
        q = 0.5003270373238773
        bottom = 1 + k / q + k * k
        cut = doubleArrayOf(1.0, -2.0, 1.0, 2 * (k * k - 1) / bottom, (1 - k / q + k * k) / bottom)
    }

    /** The next sample; those of all channels come in turn. */
    fun add(sample: Float) {
        if (channel < heard) {
            val memory = memory[channel]
            val loud = filter(shelf, memory, 0, sample.toDouble())
            val last = filter(cut, memory, 2, loud)
            sum += last * last
        }
        if (++channel < channels) return
        channel = 0
        if (++count < size) return
        // The player plays mono files on both sides.
        blocks += sum / size * if (channels == 1) 2 else 1
        sum = 0.0
        count = 0
    }

    private fun filter(by: DoubleArray, memory: DoubleArray, at: Int, value: Double): Double {
        val out = by[0] * value + memory[at]
        memory[at] = by[1] * value - by[3] * out + memory[at + 1]
        memory[at + 1] = by[2] * value - by[4] * out
        return out
    }

    /** Null if there was nothing to hear. */
    fun lufs(): Float? {
        val loud = blocks.filter { lufs(it) > -70 }
        if (loud.isEmpty()) return null
        val least = lufs(loud.average()) - 10
        return lufs(loud.filter { lufs(it) > least }.average()).toFloat()
    }

    private fun lufs(power: Double) = -0.691 + 10 * log10(power + 1e-12)
}

/** Reads a song without playing it, much faster than it lasts. Null if [goOn] said to stop. */
fun measure(file: FileDescriptor, goOn: () -> Boolean): Float? {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(file)
        val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var meter: Meter? = null
        var floats = false
        var fed = false
        var idle = 0
        while (goOn()) {
            if (!fed) {
                val at = codec.dequeueInputBuffer(5000)
                if (at >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(at)!!, 0)
                    // shortcut: of a very long file only the start counts, measure parts of all of it if that is not enough
                    fed = size < 0 || extractor.sampleTime > LONGEST
                    if (fed) codec.queueInputBuffer(at, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else { codec.queueInputBuffer(at, 0, size, extractor.sampleTime, 0); extractor.advance() }
                }
            }
            val at = codec.dequeueOutputBuffer(info, 5000)
            if (at == MediaCodec.INFO_TRY_AGAIN_LATER) { if (++idle > 1000) throw IOException("the decoder is stuck"); continue }
            idle = 0
            if (at < 0) continue
            val now = meter ?: codec.outputFormat.let { out ->
                floats = when (if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) out.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT) {
                    AudioFormat.ENCODING_PCM_16BIT -> false
                    AudioFormat.ENCODING_PCM_FLOAT -> true
                    else -> throw IOException("the sound has an unusual form")
                }
                Meter(out.getInteger(MediaFormat.KEY_SAMPLE_RATE), out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)).also { meter = it }
            }
            val sound = codec.getOutputBuffer(at)!! // already in the byte order of the phone
            sound.position(info.offset).limit(info.offset + info.size)
            if (floats) sound.asFloatBuffer().let { while (it.hasRemaining()) now.add(it.get()) }
            else sound.asShortBuffer().let { while (it.hasRemaining()) now.add(it.get() / 32768f) }
            codec.releaseOutputBuffer(at, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return meter?.lufs() ?: SILENT
        }
        return null
    } finally {
        codec?.release()
        extractor.release()
    }
}

private const val LONGEST = 15 * 60 * 1_000_000L
private const val SILENT = -100f

/**
 * Turns loud songs down, so that all of them play about equally loud. A song is measured once, when it
 * plays or is the next to play. Android cannot play a song louder than it is, so quiet ones stay.
 */
class Leveler(private val player: Player, private val context: Context) : Player.Listener {
    private val saved = context.getSharedPreferences("loudness", Context.MODE_PRIVATE)
    private val known = ConcurrentHashMap<Long, Float>() // LUFS; NaN if it cannot be measured
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var wanted = emptyList<Long>()
    private var aim = 1f
    private var gain = 1f

    var on = saved.getBoolean("on", true)
        set(value) { field = value; saved.edit().putBoolean("on", value).apply(); update(false) }

    /** From 1 down to 0, for the sleep timer. */
    var fade = 1f
        set(value) { field = value; player.volume = gain * fade }

    /** By how many decibels the song is turned down; null while that is not known. */
    val quieter get() = known[song(player.currentMediaItem)]?.takeUnless { it.isNaN() }?.let { -20 * log10(gainFor(it)) }

    override fun onMediaItemTransition(item: MediaItem?, reason: Int) = update(true)
    override fun onTimelineChanged(timeline: Timeline, reason: Int) = update(false)
    override fun onShuffleModeEnabledChanged(on: Boolean) = update(false)

    fun close() {
        main.removeCallbacksAndMessages(null)
        wanted = emptyList()
        worker.shutdown()
    }

    private fun song(item: MediaItem?) = item?.mediaId?.toLongOrNull() ?: -1

    /** A new song starts at its own loudness; during one, changes come slowly. */
    private fun update(fresh: Boolean) {
        val now = song(player.currentMediaItem)
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { song(player.getMediaItemAt(it)) }
        wanted = if (on) listOfNotNull(now, next).filter { it >= 0 } else emptyList()
        if (wanted.any { !known.containsKey(it) } && !worker.isShutdown) worker.execute(::learn)
        aim = if (!on || now < 0) 1f else known[now]?.takeUnless { it.isNaN() }?.let(::gainFor) ?: guess()
        main.removeCallbacks(glide)
        if (fresh) gain = aim
        glide.run()
    }

    /** For a song that is not measured yet: like the others. */
    private fun guess() = known.values.filterNot { it.isNaN() }.sorted().let { if (it.isEmpty()) 0.6f else gainFor(it[it.size / 2]) }

    private val glide: Runnable = object : Runnable {
        override fun run() {
            gain = if (abs(aim - gain) <= STEP) aim else if (aim > gain) gain + STEP else gain - STEP
            player.volume = gain * fade
            if (gain != aim) main.postDelayed(this, 50)
        }
    }

    private fun learn() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        for (id in wanted) {
            if (known.containsKey(id)) continue
            val found = runCatching {
                context.contentResolver.openFileDescriptor(songUri(id), "r")!!.use { file ->
                    val key = "$id ${file.statSize}" // another file may get the same number later
                    if (saved.contains(key)) saved.getFloat(key, 0f)
                    else measurer(file.fileDescriptor) { id in wanted }?.also { saved.edit().putFloat(key, it).apply() }
                }
            }.getOrDefault(Float.NaN) ?: continue // it is not wanted any more
            known[id] = found
            main.post { update(false) }
        }
    }

    companion object {
        private const val TARGET = -14f // LUFS, the same as the big streaming services
        private const val STEP = 0.01f

        /** Replaced in tests, where there are no decoders. */
        var measurer: (FileDescriptor, () -> Boolean) -> Float? = ::measure

        fun gainFor(lufs: Float) = if (lufs <= -70) 1f else 10f.pow((TARGET - lufs) / 20).coerceAtMost(1f)
    }
}
