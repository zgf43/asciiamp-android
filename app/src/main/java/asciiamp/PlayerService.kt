package io.github.zgf43.asciiamp

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.concurrent.thread

/** Keeps playing while the app is closed, and remembers the queue. */
class PlayerService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var queues: Queues
    private lateinit var session: MediaSession
    private lateinit var leveler: Leveler
    private lateinit var sleeper: Sleeper

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        player = buildPlayer(this)
        queues = Queues(player, this)
        player.addListener(Saver(queues))
        shared = queues
        leveler = Leveler(player, this).also(player::addListener)
        sleeper = Sleeper(player, leveler).also(player::addListener)
        loudness = leveler
        sleep = sleeper
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(OnlyMusic).build()
        thread {
            val tracks = loadLibrary(this).tracks
            Handler(mainLooper).post { if (player.mediaItemCount == 0 && !player.isReleased) queues.restore(tracks) }
        }
    }

    override fun onGetSession(controller: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        shared = null
        loudness = null
        sleep = null
        queues.save()
        sleeper.off()
        leveler.close()
        session.release()
        player.release()
        super.onDestroy()
    }

    /** The app and the player live in one process, so the screen can use the queues directly. */
    companion object {
        var shared: Queues? = null
            private set
        var loudness: Leveler? = null
            private set
        var sleep: Sleeper? = null
            private set
    }

    private class Saver(private val queues: Queues) : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) = queues.save()
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) = queues.save()
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = queues.save()
        override fun onShuffleModeEnabledChanged(on: Boolean) = queues.save()
        override fun onRepeatModeChanged(mode: Int) = queues.save()
    }

    private object OnlyMusic : MediaSession.Callback {
        override fun onAddMediaItems(session: MediaSession, by: MediaSession.ControllerInfo, items: List<MediaItem>):
            ListenableFuture<List<MediaItem>> = Futures.immediateFuture(items.map { it.playable() })
    }
}

@OptIn(UnstableApi::class)
fun buildPlayer(context: Context): ExoPlayer {
    val music = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    val player = ExoPlayer.Builder(context, ListeningRenderers(context))
        .setAudioAttributes(music, true) // stops for calls and other players
        .setHandleAudioBecomingNoisy(true) // and when the headphones are pulled out
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()
    Mixer(player)
    player.addListener(object : Player.Listener {
        private var broken = 0

        override fun onPlayerError(error: PlaybackException) {
            Trouble.add(context, player.currentMediaItem, error)
            // After three in a row the trouble is not the song.
            if (++broken < 3 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }

        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { if (on) broken = 0 }
        override fun onIsPlayingChanged(playing: Boolean) { if (playing) broken = 0 }
    })
    return player
}
