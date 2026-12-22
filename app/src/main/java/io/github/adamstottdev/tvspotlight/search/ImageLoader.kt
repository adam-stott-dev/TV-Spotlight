package io.github.adamstottdev.tvspotlight.search

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Loads small poster images. Posters are tiny, so a memory cache is enough. */
class ImageLoader(private val scope: CoroutineScope) {
    private val cache = LruCache<String, Bitmap>(80)

    fun load(url: String?, into: ImageView) {
        // Already showing, or on its way: the row was only updated.
        if (url != null && into.tag == url) return
        into.tag = url
        into.setImageDrawable(null)
        if (url == null) return
        cache.get(url)?.let { into.setImageBitmap(it); return }
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { fetch(url) }
            if (bitmap == null) {
                // Try again next time the row is shown.
                if (into.tag == url) into.tag = null
                return@launch
            }
            cache.put(url, bitmap)
            if (into.tag == url) into.setImageBitmap(bitmap)
        }
    }

    private fun fetch(url: String): Bitmap? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try {
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
