package io.github.zgf43.asciiamp

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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
    private lateinit var session: MediaSession

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        player = buildPlayer(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(OnlyMusic).build()
        thread {
            val tracks = loadLibrary(this).tracks
            Handler(mainLooper).post { if (player.mediaItemCount == 0 && !player.isReleased) restore(player, this, tracks) }
        }
    }

    override fun onGetSession(controller: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        save(player, this)
        session.release()
        player.release()
        super.onDestroy()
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
    player.addListener(object : Player.Listener {
        private var broken = 0

        override fun onPlayerError(error: PlaybackException) {
            val name = player.currentMediaItem?.mediaMetadata?.title ?: "this song"
            Toast.makeText(context, "Can't play $name", Toast.LENGTH_SHORT).show()
            Trouble.add(context, player.currentMediaItem, error)
            // After three in a row the trouble is not the song.
            if (++broken < 3 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }

        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { if (on) broken = 0 }
        override fun onIsPlayingChanged(playing: Boolean) { if (playing) broken = 0; save(player, context) }
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) = save(player, context)
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = save(player, context)
        override fun onShuffleModeEnabledChanged(on: Boolean) = save(player, context)
        override fun onRepeatModeChanged(mode: Int) = save(player, context)
    })
    return player
}

private fun store(context: Context) = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

fun save(player: Player, context: Context) {
    if (player.mediaItemCount == 0) return // also so while the old queue is still being read
    store(context).edit()
        .putString("ids", (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId })
        .putInt("index", player.currentMediaItemIndex)
        .putLong("position", player.currentPosition)
        .putBoolean("shuffle", player.shuffleModeEnabled)
        .putInt("repeat", player.repeatMode)
        .apply()
}

/** The queue of last time, paused where it was, without songs that are gone. */
fun restore(player: Player, context: Context, tracks: List<Track>) {
    val saved = store(context)
    val known = tracks.associateBy { "${it.id}" }
    val ids = saved.getString("ids", "")!!.split(",")
    val index = saved.getInt("index", 0)
    val queue = ids.mapNotNull { known[it] }
    if (queue.isEmpty()) return
    val same = ids.getOrNull(index) in known
    val position = if (same) saved.getLong("position", 0) else 0
    val shuffle = saved.getBoolean("shuffle", false)
    val repeat = saved.getInt("repeat", Player.REPEAT_MODE_OFF)
    val at = ids.take(index).count { it in known }.coerceAtMost(queue.size - 1)
    player.shuffleModeEnabled = shuffle
    player.repeatMode = repeat
    player.setMediaItems(queue.map { it.toItem() }, at, position)
    player.prepare()
}
