package io.github.zgf43.asciiamp

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.math.max

/**
 * A random order that keeps the same song and the same artist apart, and does not bring back early
 * what was just heard. The same as in player.py of the desktop player. "" is an unknown title or artist.
 */
class Shuffle(private val titles: List<String>, private val artists: List<String>, private val random: () -> Double) {
    private val count = titles.size
    // Numbers are quicker to compare than words, and there are many comparisons.
    private val title = titles.map(titles.withIndex().reversed().associate { it.value to it.index }::getValue).toIntArray()
    private val artist = artists.map(artists.withIndex().reversed().associate { it.value to it.index }::getValue).toIntArray()

    /** A new order for [tracks], to follow [heard]. */
    fun mix(tracks: List<Int>, heard: List<Int>): List<Int> {
        val recent = heard.takeLast(max(1, count / 3)).toSet()
        var best = tracks
        var fewest = Int.MAX_VALUE to Int.MAX_VALUE
        repeat(TRIES) {
            val spread = spread(tracks)
            val fresh = spread.filter { it !in recent }.take(recent.size)
            val first = fresh.toSet()
            val order = (listOf(heard.last()) + fresh + spread.filter { it !in first }).toMutableList()
            keepApart(order, 1, fresh.size + 1, recent)
            val clashes = order.zipWithNext(::clash)
            val score = clashes.count { it == 2 } to clashes.count { it == 1 }
            if (compareValuesBy(score, fewest, { it.first }, { it.second }) < 0) { best = order.drop(1); fewest = score }
            if (fewest == 0 to 0) return best
        }
        return best
    }

    /** Random, but with the songs of one artist spread over the whole order. */
    private fun spread(tracks: List<Int>): List<Int> {
        val place = DoubleArray(count)
        for (songs in tracks.groupBy { if (artists[it].isEmpty()) -1 - it else artist[it] }.values) {
            val mixed = songs.toMutableList()
            for (i in mixed.lastIndex downTo 1) {
                val other = (random() * (i + 1)).toInt()
                mixed[i] = mixed[other].also { mixed[other] = mixed[i] }
            }
            val start = random()
            mixed.forEachIndexed { number, index -> place[index] = (number + start) / mixed.size }
        }
        return tracks.sortedBy { place[it] }
    }

    /** 2 for the same song, also as another file; 1 for the same artist. */
    private fun clash(one: Int, other: Int) = when {
        one == other -> 2
        artists[one].isEmpty() || artist[one] != artist[other] -> 0
        else -> if (title[one] == title[other]) 2 else 1
    }

    /** Swaps tracks from [start] on that clash with the one before. Places before [fresh] are not for [recent] ones. */
    fun keepApart(order: MutableList<Int>, start: Int, fresh: Int = 0, recent: Set<Int> = emptySet()) {
        for (at in start until order.size) {
            val clash = clash(order[at - 1], order[at])
            if (clash == 0) continue
            for (other in at + 1 until order.size) {
                if (at < fresh && order[other] in recent) continue
                if (clash(order[at - 1], order[other]) < clash) {
                    order[at] = order[other].also { order[other] = order[at] }
                    break
                }
            }
        }
    }

    private companion object { const val TRIES = 10 }
}

/** [order] as the player wants it. It is [fresh] as long as it is still to be mixed, which takes titles and artists. */
@OptIn(UnstableApi::class)
class Mixed(val order: List<Int>, val fresh: Boolean, private val current: () -> Int) : ShuffleOrder {
    private val places = IntArray(order.size).also { order.forEachIndexed { place, index -> it[index] = place } }

    override fun getLength() = order.size
    override fun getNextIndex(index: Int) = order.getOrElse(places[index] + 1) { -1 }
    override fun getPreviousIndex(index: Int) = order.getOrElse(places[index] - 1) { -1 }
    override fun getFirstIndex() = order.firstOrNull() ?: -1
    override fun getLastIndex() = order.lastOrNull() ?: -1

    override fun cloneAndInsert(at: Int, count: Int): ShuffleOrder {
        val new = List(count) { at + it }
        if (order.isEmpty()) return Mixed(new, fresh, current)
        val now = current()
        val all = order.map { if (it >= at) it + count else it }.toMutableList()
        val after = places[now.coerceIn(order.indices)] + 1
        if (at == now + 1) all.addAll(after, new) // "play next" means next
        else for (index in new) all.add((after..all.size).random(), index)
        return Mixed(all, fresh, current)
    }

    override fun cloneAndRemove(from: Int, to: Int): ShuffleOrder =
        Mixed(order.filter { it !in from until to }.map { if (it >= to) it - (to - from) else it }, fresh, current)

    /** Every song keeps its turn, except that one moved to right after the current song comes next here too. */
    override fun cloneAndMove(from: Int, to: Int, at: Int): ShuffleOrder {
        val rows = order.indices.toMutableList()
        val moved = rows.subList(from, to).toList()
        rows.subList(from, to).clear()
        rows.addAll(at, moved)
        val now = current()
        val all = order.toMutableList()
        if (now !in moved && at > 0 && rows[at - 1] == now) {
            all.removeAll(moved)
            all.addAll(all.indexOf(now) + 1, moved)
        }
        val places = IntArray(rows.size).also { rows.forEachIndexed { place, row -> it[row] = place } }
        return Mixed(all.map { places[it] }, fresh, current)
    }

    override fun cloneAndClear(): ShuffleOrder = Mixed(emptyList(), true, current)
}

/** Lets [player] shuffle like the desktop player. */
@OptIn(UnstableApi::class)
class Mixer(private val player: ExoPlayer, private val random: () -> Double = Math::random) : Player.Listener {
    init {
        player.setShuffleOrder(Mixed(emptyList(), true, player::getCurrentMediaItemIndex))
        player.addListener(this)
    }

    /** The current song goes first, so every other one is still to come. */
    private fun start() {
        val now = player.currentMediaItemIndex
        val rest = (0 until player.mediaItemCount) - now
        use(listOf(now) + shuffle().mix(rest, listOf(now)))
    }

    private fun shuffle(): Shuffle {
        val about = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaMetadata }
        return Shuffle(about.map { plain("${it.title ?: ""}") }, about.map { if ("${it.artist}" == UNKNOWN_ARTIST) "" else plain("${it.artist ?: ""}") }, random)
    }

    private fun use(order: List<Int>) = player.setShuffleOrder(Mixed(order, false, player::getCurrentMediaItemIndex))

    override fun onShuffleModeEnabledChanged(on: Boolean) { if (on && player.mediaItemCount > 0) start() }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (player.shuffleModeEnabled && player.mediaItemCount > 0 && (player.shuffleOrder as? Mixed)?.fresh != false) start()
    }

    /** A song that was chosen moves to here in the order: what was heard stays behind, the rest is still to come. */
    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK || !player.shuffleModeEnabled) return
        val order = shuffled(player.currentTimeline).toMutableList()
        val from = order.indexOf(old.mediaItemIndex)
        val to = order.indexOf(new.mediaItemIndex)
        if (from < 0 || to < 0 || to - from in -1..1) return // the same, the next or the previous one
        order.removeAt(to)
        val here = if (to > from) from + 1 else from
        order.add(here, new.mediaItemIndex)
        shuffle().keepApart(order, here + 1)
        use(order)
    }

    /** With repeat on there is no last song: what was heard longest ago is mixed again and comes after it. */
    override fun onEvents(player: Player, events: Player.Events) {
        if (!player.shuffleModeEnabled || player.repeatMode != Player.REPEAT_MODE_ALL || player.mediaItemCount < 2) return
        val order = shuffled(player.currentTimeline)
        if (order.lastOrNull() != player.currentMediaItemIndex) return
        val recent = order.takeLast(max(1, order.size / 3))
        use(recent + shuffle().mix(order.dropLast(recent.size), order))
    }
}

/** The rows of the queue in the order they are played with shuffle on. */
fun shuffled(timeline: Timeline): List<Int> =
    generateSequence(timeline.getFirstWindowIndex(true)) { timeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, true) }
        .takeWhile { it != -1 }.toList()
