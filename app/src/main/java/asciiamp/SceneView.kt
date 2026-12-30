package io.github.zgf43.asciiamp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Choreographer
import android.view.View
import android.widget.SeekBar

/** Dim, then 16 steps from low over middle to high, then the highlight: the green theme. */
private val PALETTE = IntArray(18) { i ->
    fun mix(a: Int, b: Int, part: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * part).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * part).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * part).toInt(),
    )
    val way = (i - 1) / 15f * 2
    when {
        i == 0 -> 0xFF4C5750.toInt()
        i == 17 -> 0xFFF4FFF7.toInt()
        way < 1 -> mix(MAIN, 0xFFF3E969.toInt(), way)
        else -> mix(0xFFF3E969.toInt(), 0xFFFF5F5F.toInt(), way - 1)
    }
}

/** Draws the scene 30 times a second while there is music, and nothing once it has settled. */
class SceneView(context: Context) : View(context), Choreographer.FrameCallback {
    var playing = false
        set(value) { field = value; if (value) wake() }

    // Without linear text every letter is rounded to whole pixels, and long rows drift.
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        .apply { typeface = Typeface.MONOSPACE }
    private var rate = 0
    private var spectrum = Spectrum(44100, Scene.BANDS)
    private var rhythm = newRhythm(44100)
    private val around = FloatArray(Spectrum.SIZE)

    /** How many milliseconds later the picture comes than the phone's own clocks say it should. */
    var delay = 0
    private var scene: Scene? = null
    var kind = "lofi"
        set(value) {
            field = value
            contentDescription = "Visualizer: $value. Tap for the next one."
            create()
            invalidate()
        }
    private var cellWide = 0f
    private var cellHigh = 0f
    private var last = 0L
    private var stopAt = 0L
    private var running = false

    fun wake() {
        if (!running) { running = true; last = 0; Choreographer.getInstance().postFrameCallback(this) }
    }

    fun sleep() { running = false; Choreographer.getInstance().removeFrameCallback(this) }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        if (w == 0 || h == 0) return
        // Everything fits across; a wide window gets smaller letters, so that she fits as well.
        cellWide = minOf(w / COLUMNS.toFloat(), h / ROWS / 1.9f)
        cellHigh = cellWide * 1.9f
        paint.textSize = 100f
        paint.textSize = 100f * cellWide / paint.measureText("M")
        create()
    }

    private fun create() {
        if (cellWide == 0f) return // not on the screen yet
        scene = SCENES.getValue(kind)((width / cellWide).toInt(), (height / cellHigh).toInt())
            .also { it.draw(spectrum.levels, false, null, 0f) }
    }

    override fun doFrame(now: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        if (playing) stopAt = now + SETTLE
        else if (now > stopAt) return sleep()
        if (last == 0L) last = now - FRAME
        if (now - last < FRAME - 4_000_000) return
        val dt = ((now - last) / 1e9f).coerceAtMost(0.1f)
        last = now
        listen(dt, now)
        invalidate()
    }

    private fun newRhythm(rate: Int) = Rhythm(rate) { piece, start -> Heard.read(piece, start, ahead = true) }

    /** One step of the picture, for the screen that is drawn from [now] on. */
    fun listen(dt: Float, now: Long = System.nanoTime()) {
        if (rate != Heard.rate) {
            rate = Heard.rate
            spectrum = Spectrum(rate, Scene.BANDS)
            rhythm = newRhythm(rate)
        }
        val seen = Heard.place(Heard.seconds(now) + LEAD - delay / 1000.0)
        Heard.read(around, (seen + EASE * rate).toLong() - around.size / 2)
        spectrum.update(around, dt)
        val beat = rhythm.update(seen, Heard.oldest, Heard.written)
        scene?.draw(spectrum.levels, beat, rhythm.phase, dt)
    }

    override fun onDraw(canvas: Canvas) {
        val scene = scene ?: return
        val left = (width - scene.width * cellWide) / 2
        val rise = -paint.ascent() * cellHigh / maxOf(1f, paint.descent() - paint.ascent())
        for (y in 0 until scene.height) {
            var x = 0
            while (x < scene.width) {
                val from = x
                val at = y * scene.width
                val color = scene.colors[at + from]
                while (x < scene.width && scene.colors[at + x] == color) x++
                paint.color = PALETTE[color.toInt()]
                canvas.drawText(scene.chars, at + from, x - from, left + from * cellWide, y * cellHigh + rise, paint)
            }
        }
    }

    private companion object {
        const val COLUMNS = 44
        const val ROWS = 26
        const val FRAME = 33_333_333L
        const val SETTLE = 5_000_000_000L
        const val LEAD = 0.042 // seconds: 25 ms until the picture is on the screen, and half of the time it stays there
        const val EASE = 0.04 // what moves with the loudness eases in, so it has to start this much earlier
    }
}

/** The place in the song, with the times beside it. Everything but the looks is an ordinary SeekBar. */
class SeekLine(context: Context) : SeekBar(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * resources.displayMetrics.scaledDensity
        strokeCap = Paint.Cap.ROUND
        strokeWidth = context.dp(4).toFloat()
    }

    init {
        contentDescription = "Place in the song"
        background = null
        thumb = null
        val side = (paint.measureText("0:00:00") + context.dp(18)).toInt()
        setPadding(side, 0, side, 0)
    }

    override fun onDraw(canvas: Canvas) {
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        val middle = height / 2f
        val now = left + (right - left) * progress / maxOf(1, max)
        paint.color = BORDER
        canvas.drawLine(left, middle, right, middle, paint)
        paint.color = MAIN
        canvas.drawLine(left, middle, now, middle, paint)
        canvas.drawCircle(now, middle, context.dp(if (isPressed) 10 else 7).toFloat(), paint)
        paint.color = DIM_TEXT
        val base = middle + paint.textSize * 0.36f
        canvas.drawText(clock(progress), left - context.dp(12) - paint.measureText(clock(progress)), base, paint)
        canvas.drawText(clock(max), right + context.dp(12), base, paint)
    }
}

fun clock(seconds: Int) = if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60)
else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
