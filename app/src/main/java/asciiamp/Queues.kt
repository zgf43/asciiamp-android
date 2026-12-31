package io.github.zgf43.asciiamp

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray
import org.json.JSONObject

/**
 * The queues of the user. [player] holds the one in use, and its place is saved as it plays;
 * the others wait in the settings with their own places. For the main thread.
 */
@OptIn(UnstableApi::class)
class Queues(private val player: ExoPlayer, private val context: Context) {
    private val saved = context.getSharedPreferences("queue", Context.MODE_PRIVATE)
    private val waiting = JSONArray(saved.getString("waiting", "[]")).let { all -> MutableList(all.length()) { all.getJSONObject(it) } }

    /** Which of [names] is in use. */
    var now = saved.getInt("now", 0).coerceIn(0, waiting.size)
        private set

    /** An empty player means an empty queue only once the queue of last time was read. */
    private var ready = false

    val names get() = waiting.map { it.getString("name") }.toMutableList().apply { add(now, saved.getString("name", null) ?: "Queue 1") }

    fun size(which: Int) = if (which == now) player.mediaItemCount else ids(other(which)).size

    private fun other(which: Int) = waiting[if (which > now) which - 1 else which]
    private fun ids(queue: JSONObject) = queue.getString("ids").split(",").filter { it.isNotEmpty() }

    fun save() {
        if (player.mediaItemCount == 0 && !ready) return
        saved.edit()
            .putString("ids", (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId })
            .putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition)
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .putString("order", shuffled(player.currentTimeline).joinToString(","))
            .putInt("repeat", player.repeatMode)
            .apply()
    }

    /** The queue of last time, paused where it was, without songs that are gone. */
    fun restore(tracks: List<Track>) {
        val known = tracks.associateBy { "${it.id}" }
        val ids = saved.getString("ids", "")!!.split(",")
        val index = saved.getInt("index", 0)
        val queue = ids.mapNotNull { known[it] }
        if (queue.isNotEmpty()) {
            val position = if (ids.getOrNull(index) in known) saved.getLong("position", 0) else 0
            val shuffle = saved.getBoolean("shuffle", false)
            val places = ids.indices.filter { ids[it] in known }.withIndex().associate { it.value to it.index }
            val order = saved.getString("order", "")!!.split(",").mapNotNull { places[it.toIntOrNull()] }
            val at = ids.take(index).count { it in known }.coerceAtMost(queue.size - 1)
            player.repeatMode = saved.getInt("repeat", Player.REPEAT_MODE_OFF)
            player.shuffleModeEnabled = shuffle
            player.setMediaItems(queue.map { it.toItem() }, at, position)
            // The same round goes on. Without a usable one, the player has just mixed a new one.
            if (shuffle && order.sorted() == queue.indices.toList()) player.setShuffleOrder(Mixed(order, false, player::getCurrentMediaItemIndex))
            player.prepare()
        }
        // A queue whose songs are all out of reach, on a card perhaps, is kept as it is.
        if (tracks.isNotEmpty() && (queue.isNotEmpty() || ids == listOf(""))) ready = true
    }

    /** Goes on with another queue where it was left. */
    fun open(which: Int, tracks: List<Track>) {
        if (which == now) return
        val next = other(which)
        set(next.getString("name"), next) {
            waiting.remove(next)
            waiting.add(if (which > now) now else now - 1, it)
            now = which
        }
        restore(tracks)
    }

    /** Starts an empty queue. One that is empty already is used instead of a second one. */
    fun start(name: String) {
        if (player.mediaItemCount == 0 && ready) return rename(name)
        val new = free(name)
        set(new, null) { waiting.add(now, it); now = waiting.size }
    }

    fun rename(name: String) = saved.edit().putString("name", free(name, names - names[now])).apply()

    /** Deletes the queue in use, and goes on with the one before it. */
    fun delete(tracks: List<Track>) {
        if (waiting.isEmpty()) return set("Queue 1", null) {}
        val which = maxOf(0, now - 1)
        val next = waiting[which]
        set(next.getString("name"), next) { waiting.remove(next); now = which }
        restore(tracks)
    }

    /** Takes songs out of the queue in use. The others leave them out when they are opened. */
    fun remove(tracks: List<Track>) {
        val ids = tracks.map { "${it.id}" }.toSet()
        for (i in player.mediaItemCount - 1 downTo 0) if (player.getMediaItemAt(i).mediaId in ids) player.removeMediaItem(i)
    }

    /** Adds songs at the end of a queue that is waiting. */
    fun add(which: Int, tracks: List<Track>) {
        val queue = other(which)
        val old = ids(queue)
        queue.put("ids", (old + tracks.map { "${it.id}" }).joinToString(","))
        val order = queue.getString("order").split(",").filter { it.isNotEmpty() } + tracks.indices.map { "${old.size + it}" }.shuffled()
        queue.put("order", order.joinToString(","))
        saved.edit().putString("waiting", "${JSONArray(waiting)}").apply()
    }

    /** Puts [next] (or nothing) in the place of the queue in use, which [keep] may take. Saves all of it at once. */
    private fun set(name: String, next: JSONObject?, keep: (JSONObject) -> Unit) {
        save()
        val old = JSONObject().put("name", names[now])
        for (key in listOf("ids", "order")) old.put(key, saved.getString(key, ""))
        old.put("index", saved.getInt("index", 0)).put("position", saved.getLong("position", 0))
        keep(old)
        ready = false // emptying the player is no change to the queue
        player.clearMediaItems()
        saved.edit().putString("waiting", "${JSONArray(waiting)}").putInt("now", now).putString("name", name)
            .putString("ids", next?.getString("ids") ?: "").putString("order", next?.getString("order") ?: "")
            .putInt("index", next?.getInt("index") ?: 0).putLong("position", next?.getLong("position") ?: 0)
            .apply()
        ready = next == null || ids(next).isEmpty()
    }

    private fun free(name: String, taken: List<String> = names) =
        (listOf(name) + (2..taken.size + 2).map { "$name $it" }).first { it !in taken }
}
