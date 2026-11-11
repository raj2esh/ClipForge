package app.clipforge.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import app.clipforge.core.model.MediaAsset
import app.clipforge.core.model.MediaKind
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bounded thumbnail cache. Frames are decoded at *thumbnail size* (never full 4K), quantised to 500 ms buckets so repeated
 * strips reuse the same frames, and decode work is cancellable (a scrolled-away strip stops decoding). Memory cap = 1/12 of the app heap.
 */
class ThumbnailCache(private val context: Context) {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 12).toInt().coerceAtMost(48 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(2)
    private class Handle(val retriever: MediaMetadataRetriever, val lock: Mutex = Mutex())
    private val retrievers = object : LinkedHashMap<String, Handle>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Handle>): Boolean {
            if (size > 4) { runCatching { eldest.value.retriever.release() }; return true }; return false
        }
    }
    @Volatile var decodeCount = 0; private set
    val cacheBytes get() = cache.size()

    fun peek(asset: MediaAsset, timeUs: Long): Bitmap? = cache.get(key(asset, timeUs))
    private fun key(a: MediaAsset, t: Long) = if (a.kind == MediaKind.IMAGE) "${a.id}@img" else "${a.id}@${t / BUCKET_US}"

    suspend fun get(asset: MediaAsset, timeUs: Long, heightPx: Int = 96): Bitmap? {
        val k = key(asset, timeUs)
        cache.get(k)?.let { return it }
        return withContext(decodeDispatcher) {
            ensureActive()
            cache.get(k) ?: runCatching { decode(asset, (timeUs / BUCKET_US) * BUCKET_US, heightPx) }.getOrNull()?.also { cache.put(k, it) }
        }
    }

    private suspend fun decode(a: MediaAsset, timeUs: Long, h: Int): Bitmap? {
        decodeCount++
        val uri = Uri.parse(a.uri)
        if (a.kind == MediaKind.IMAGE) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1; while (o.outHeight / (s * 2) >= h) s *= 2
            return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        }
        if (a.kind != MediaKind.VIDEO) return null
        val handle = synchronized(retrievers) { retrievers.getOrPut(a.id) { Handle(MediaMetadataRetriever().apply { setDataSource(context, uri) }) } }
        return handle.lock.withLock {
            currentCoroutineContext().ensureActive()
            val w = (h * (a.displayWidth.coerceAtLeast(1).toFloat() / a.displayHeight.coerceAtLeast(1))).toInt().coerceAtLeast(16)
            if (Build.VERSION.SDK_INT >= 27) handle.retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
            else handle.retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { Bitmap.createScaledBitmap(it, w, h, true) }
        }
    }

    fun trimMemory() { cache.evictAll() }
    fun release() { synchronized(retrievers) { retrievers.values.forEach { runCatching { it.retriever.release() } }; retrievers.clear() }; cache.evictAll() }

    companion object { const val BUCKET_US = 500_000L }
}
