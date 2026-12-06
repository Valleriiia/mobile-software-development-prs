package app.energymonitor.data.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.energymonitor.domain.ImageSampling
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Декодує зображення зі зменшенням і тримає готові картинки в LruCache.
 * Знімок камери в повному розмірі займає десятки мегабайтів, а в сітці їх
 * десятки, тож без зменшення застосунок швидко впирається в пам'ять. Декодування
 * робиться в два проходи: спершу лише розміри (inJustDecodeBounds), потім
 * повноцінне з inSampleSize, підібраним під потрібну сторону.
 *
 * Кеш обмежений за обсягом байтів, а не за кількістю картинок: мініатюра й
 * повноекранний перегляд відрізняються за розміром у десятки разів. Ключ містить
 * розмір, тому мініатюра не підміняє повноекранну картинку.
 */
class ThumbnailLoader(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    cacheBytes: Int = (Runtime.getRuntime().maxMemory() / 8).toInt()
) {

    private val cache = object : LruCache<String, Bitmap>(cacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Повертає зображення, не меншу за [targetPx] по меншій стороні (якщо оригінал не менший), або null, якщо файл не декодується. */
    suspend fun load(file: File, cacheKey: String, targetPx: Int): Bitmap? {
        val key = "$cacheKey@$targetPx"
        cache.get(key)?.let { return it }
        val bitmap = withContext(dispatcher) { decode(file, targetPx) } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    /** Прибирає всі розміри зображення з кешу, коли файл видалено. */
    fun evict(cacheKey: String) {
        cache.snapshot().keys.filter { it.startsWith("$cacheKey@") }.forEach { cache.remove(it) }
    }

    private fun decode(file: File, targetPx: Int): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSampling.sampleSize(bounds.outWidth, bounds.outHeight, targetPx)
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }
}
