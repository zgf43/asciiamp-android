package io.github.zgf43.asciiamp

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** Stops the music after a while, or at the end of the song. For the main thread. */
@OptIn(UnstableApi::class)
class Sleeper(private val player: ExoPlayer, private val leveler: Leveler) : Player.Listener {
    private val clock = Handler(Looper.getMainLooper())
    private var end = 0L // on the clock that goes on while the phone sleeps; 0 if there is none

    val atEndOfSong get() = player.pauseAtEndOfMediaItems
    val on get() = end > 0 || atEndOfSong

    /** Minutes that are left, the last one counted as a whole one. */
    val left get() = ((end - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 60_000.0).let { Math.ceil(it).toInt() }

    fun after(minutes: Int) {
        off()
        end = SystemClock.elapsedRealtime() + minutes * 60_000L
        clock.post(tick)
    }

    fun afterThisSong() { off(); player.pauseAtEndOfMediaItems = true }

    fun off() {
        clock.removeCallbacks(tick)
        end = 0
        player.pauseAtEndOfMediaItems = false
        leveler.fade = 1f
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            val left = end - SystemClock.elapsedRealtime()
            if (left <= 0) { player.pause(); return off() }
            val part = (left.toFloat() / FADE).coerceAtMost(1f)
            leveler.fade = part * part
            clock.postDelayed(this, if (left > FADE) left - FADE else 100)
        }
    }

    override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
        // While it was paused the phone may have slept through the end. That must not stop new music.
        if (on && end in 1..SystemClock.elapsedRealtime()) off()
        if (!on && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) off()
    }

    override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && atEndOfSong) off() }

    private companion object { const val FADE = 20_000L }
}
