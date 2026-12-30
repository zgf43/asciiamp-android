package io.github.zgf43.asciiamp

import android.content.Context
import android.os.Build
import android.provider.MediaStore.Audio.Media
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException

/** Why songs did not play, in words that can be sent to somebody who can fix it. Newest last. */
object Trouble {
    val reports = ArrayDeque<String>()

    fun add(context: Context, item: MediaItem?, error: PlaybackException) {
        val uri = item?.localConfiguration?.uri
        val file = runCatching {
            val columns = arrayOf(Media.MIME_TYPE, Media.SIZE, Media.DISPLAY_NAME)
            context.contentResolver.query(uri!!, columns, null, null, null)!!.use {
                if (it.moveToFirst()) "${it.getString(0)}, ${it.getLong(1)} bytes, .${it.getString(2)?.substringAfterLast('.')}"
                else "not in the phone's list"
            }
        }.getOrElse { "$it" }
        val opens = runCatching { context.contentResolver.openFileDescriptor(uri!!, "r")!!.use { "opens" } }.getOrElse { "does not open: $it" }
        val causes = generateSequence(error.cause) { it.cause }.take(4).joinToString("\n") { cause ->
            "- $cause\n  at ${cause.stackTrace.take(2).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }}"
        }
        reports += "${item?.mediaMetadata?.title}\n$file, $opens\n${error.errorCodeName}\n$causes"
        while (reports.size > 5) reports.removeFirst()
    }

    fun text() = "asciiamp ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n\n" +
        reports.joinToString("\n\n")
}
