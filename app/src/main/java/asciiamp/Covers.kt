package io.github.zgf43.asciiamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.util.concurrent.Executors

/** Album covers, read in the background. A song without one gets a tile in the colour of its artist. */
object Covers {
    private val known = LruCache<Long, Bitmap>(300) // about 7 MB
    private val without = mutableSetOf<Long>()
    internal var read: (Context, Long) -> Bitmap? = ::cover // tests cannot decode pictures on Windows
    private val reader = Executors.newFixedThreadPool(2)

    fun show(view: ImageView, track: Track?, icon: Int) {
        view.tag = track?.id
        view.setPadding(0, 0, 0, 0)
        val cover = track?.let { known[it.id] }
        if (cover != null) return put(view, cover)
        val side = view.context.dp(12)
        view.setPadding(side, side, side, side)
        view.setImageResource(icon)
        val tile = if (track == null) RAISED
        else Color.HSVToColor(floatArrayOf((plain(track.artist).hashCode() and 0xFFFF) % 360f, 0.35f, if (isLight(BACKGROUND)) 0.85f else 0.30f))
        view.tint(readable(TEXT, tile))
        (view.background as GradientDrawable).setColor(tile)
        if (track == null || track.id in without) return
        val context = view.context.applicationContext
        reader.execute {
            if (view.tag != track.id) return@execute // scrolled away already
            val found = runCatching { read(context, track.id) }.getOrNull()
            view.post {
                if (found == null) without += track.id else known.put(track.id, found)
                if (found != null && view.tag == track.id) put(view, found)
            }
        }
    }

    private fun put(view: ImageView, cover: Bitmap) {
        view.setPadding(0, 0, 0, 0)
        view.imageTintList = null
        view.setImageBitmap(cover)
    }

    private fun cover(context: Context, id: Long): Bitmap? {
        val uri = songUri(id)
        val side = context.dp(56)
        if (Build.VERSION.SDK_INT >= 29) return context.contentResolver.loadThumbnail(uri, Size(side, side), null)
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            val bytes = reader.embeddedPicture ?: return null
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            val scale = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(size.outWidth, size.outHeight) / side) }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, scale)
        } finally { reader.release() }
    }
}
