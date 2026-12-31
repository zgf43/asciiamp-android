package io.github.zgf43.asciiamp

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Audio.Media
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.text.Normalizer

data class Track(
    val id: Long, val title: String, val artist: String, val album: String,
    val albumId: Long, val number: Int, val path: String,
) {
    val plain by lazy { plain("$title $artist $album") }
}

private val MARKS = Regex("\\p{Mn}+")

/** Without capitals and accents, for searching. */
fun plain(text: String) = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()

/** Whether every word of [search] is somewhere in [text], which is [plain] already. */
fun matches(text: String, search: String) = plain(search).split(' ').all { it in text }

const val UNKNOWN_ARTIST = "Unknown artist"

private val VIDEO_ID = Regex("\\s*\\[[\\w-]{11}]$")

/**
 * Guesses artist and title from the name of a file; the artist is "" when unknown. The same as in library.py
 * of the desktop player: understands "Artist - Title [video id]", as saved by yt-dlp, and "01 - Title".
 */
fun namesFromFile(stem: String): Pair<String, String> {
    val text = stem.replace(VIDEO_ID, "").trim().ifEmpty { stem }
    val artist = text.substringBefore(" - ", "").trim()
    val title = text.substringAfter(" - ").trim()
    if (artist.isEmpty() || title.isEmpty()) return "" to text
    return (if (artist.all(Char::isDigit)) "" else artist) to title
}

data class Group(val name: String, val detail: String, val tracks: List<Track>)

fun folders(tracks: List<Track>) = tracks.groupBy { it.path.substringBeforeLast('/') }
    .map { (path, songs) -> Group(path.substringAfterLast('/'), path, songs.sortedWith(byText { it.path })) }
    .sortedWith(byText { it.name })

fun artists(tracks: List<Track>) = tracks.groupBy { it.artist.lowercase() }.values
    .map { Group(it[0].artist, count(it.size), it.sortedWith(byText<Track> { t -> t.album }.thenBy { t -> t.number })) }
    .sortedWith(byText { it.name })

fun albums(tracks: List<Track>) = tracks.groupBy { it.albumId }.values
    .map { songs ->
        val by = songs.map { it.artist }.distinct().singleOrNull() ?: "Various artists"
        Group(songs[0].album, "$by, ${count(songs.size)}", songs.sortedWith(compareBy({ it.number }, { it.path })))
    }
    .sortedWith(byText { it.name })

fun count(songs: Int) = if (songs == 1) "1 song" else "$songs songs"

fun <T> byText(text: (T) -> String): Comparator<T> = compareBy(String.CASE_INSENSITIVE_ORDER, text)

val MUSIC_PERMISSION =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

fun mayRead(context: Context) = context.checkSelfPermission(MUSIC_PERMISSION) == PackageManager.PERMISSION_GRANTED

/** All music on the phone by title, and how many files hold nothing at all. */
class Library(val tracks: List<Track>, val empty: Int)

/** Slow: not for the main thread. */
@Suppress("DEPRECATION") // DATA is still the only column with the folder on every Android version
fun loadLibrary(context: Context): Library {
    if (!mayRead(context)) return Library(emptyList(), 0)
    val columns = arrayOf(Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.ALBUM_ID, Media.TRACK, Media.DATA, Media.SIZE)
    val tracks = mutableListOf<Track>()
    var empty = 0
    context.contentResolver.query(Media.EXTERNAL_CONTENT_URI, columns, "${Media.IS_MUSIC} != 0", null, null)?.use {
        while (it.moveToNext()) {
            fun text(column: Int, other: String) =
                it.getString(column)?.takeUnless { text -> text.isBlank() || text == "<unknown>" } ?: other
            if (it.getLong(7) == 0L && isEmpty(context, it.getLong(0))) { empty++; continue }
            val path = text(6, "/unknown")
            val stem = path.substringAfterLast('/').substringBeforeLast('.')
            val (artist, title) = namesFromFile(stem)
            // Without a title in the file, the phone gives the name of the file.
            tracks += Track(it.getLong(0), text(1, stem).let { given -> if (given == stem) title else given }, text(2, artist.ifEmpty { UNKNOWN_ARTIST }),
                text(3, "Unknown album"), it.getLong(4), it.getInt(5), path)
        }
    }
    return Library(tracks.sortedWith(byText { it.title }), empty)
}

/** Looks at the file itself, because the phone's list can be out of date. */
private fun isEmpty(context: Context, id: Long) = runCatching {
    context.contentResolver.openFileDescriptor(songUri(id), "r")!!.use { it.statSize == 0L }
}.getOrDefault(false)

fun Track.toItem(): MediaItem = MediaItem.Builder().setMediaId("$id")
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build())
    .build().playable()

/** Adds where the sound is. That gets lost on the way to the service, and only music may be opened there. */
fun MediaItem.playable(): MediaItem =
    buildUpon().setUri(songUri(mediaId.toLongOrNull() ?: -1)).build()

fun songUri(id: Long): Uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id)
