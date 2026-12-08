package io.github.audiz.ui

import androidx.compose.ui.graphics.ImageBitmap
import io.github.audiz.DispatcherIO
import io.github.audiz.api.MusicRepository
import io.github.audiz.getLocalCoverArtUrl
import io.github.audiz.loadLocalCoverBytes
import io.github.audiz.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal expect fun decodeSampledImageBitmap(bytes: ByteArray, maxSizePx: Int): ImageBitmap?

/**
 * 🖼️ Загрузчик и кэш обложек альбомов и треков
 */
object CoverImageLoader {
    private const val MAX_MEMORY_CACHE_BYTES = 24L * 1024 * 1024
    private const val MAX_PALETTE_ENTRIES = 256
    private var memoryCacheBytes = 0L
    private const val MAX_MISSING_LOCAL_ENTRIES = 1024
    private const val THUMBNAIL_MAX_SIZE = 200
    private const val FULL_COVER_SIZE = 1000
    private const val PALETTE_MIN_COVER_SIZE = 400

    private val cacheLock = Any()
    private val memoryCache = mutableMapOf<String, ImageBitmap>()
    private val paletteCache = mutableMapOf<String, AmbilightPalette>()
    private val missingLocalCovers = LinkedHashSet<String>()
    private val localCoverSemaphore = Semaphore(4)
    var repository: MusicRepository? = null

    // Поддерживаемые стандартные разрешения CDN Яндекс Музыки (avatars.yandex.net)
    private val YANDEX_VALID_SIZES = intArrayOf(50, 100, 150, 200, 300, 400, 600, 800, 1000)

    private fun isLocalUri(trimmed: String): Boolean {
        return trimmed.startsWith("local:") || trimmed.startsWith("file:") || trimmed.startsWith("/")
    }

    private fun localCacheBucket(size: Int): Int {
        return if (size <= 250) THUMBNAIL_MAX_SIZE else FULL_COVER_SIZE
    }

    private fun localCacheKey(trimmed: String, bucketSize: Int): String {
        return "local::$bucketSize::$trimmed"
    }

    private fun ImageBitmap.estimatedBytes(): Long = width.toLong() * height * 4

    private fun removeMemoryCacheLocked(key: String) {
        memoryCache.remove(key)?.let { memoryCacheBytes -= it.estimatedBytes() }
    }

    private fun putMemoryCacheLocked(key: String, bitmap: ImageBitmap) {
        removeMemoryCacheLocked(key)
        memoryCache[key] = bitmap
        memoryCacheBytes += bitmap.estimatedBytes()
        trimMemoryCacheLocked(MAX_MEMORY_CACHE_BYTES)
    }

    private fun trimMemoryCacheLocked(maxBytes: Long) {
        while (memoryCacheBytes > maxBytes) {
            val oldest = memoryCache.keys.firstOrNull() ?: break
            removeMemoryCacheLocked(oldest)
        }
    }

    fun trimMemoryCache() {
        synchronized(cacheLock) { trimMemoryCacheLocked(MAX_MEMORY_CACHE_BYTES / 4) }
    }

    private fun putPaletteLocked(key: String, palette: AmbilightPalette) {
        paletteCache.remove(key)
        paletteCache[key] = palette
        while (paletteCache.size > MAX_PALETTE_ENTRIES) {
            paletteCache.remove(paletteCache.keys.first())
        }
    }

    private fun markLocalCoverMissingLocked(trimmed: String) {
        missingLocalCovers.remove(trimmed)
        missingLocalCovers.add(trimmed)
        while (missingLocalCovers.size > MAX_MISSING_LOCAL_ENTRIES) {
            val oldest = missingLocalCovers.firstOrNull() ?: break
            missingLocalCovers.remove(oldest)
        }
    }

    fun invalidateLocalCoverCache() {
        synchronized(cacheLock) {
            missingLocalCovers.clear()
            val localKeys = memoryCache.keys.filter { it.startsWith("local::") }
            for (k in localKeys) {
                removeMemoryCacheLocked(k)
            }
        }
    }

    fun isKnownMissingLocal(coverUri: String?): Boolean {
        if (coverUri.isNullOrBlank()) return false
        val trimmed = coverUri.trim()
        if (!isLocalUri(trimmed)) return false
        return synchronized(cacheLock) { trimmed in missingLocalCovers }
    }

    /**
     * Округляет произвольный размер (например 140, 120, 46) до ближайшего валидного размера Яндекс Аватаров.
     * Запрос нестандартных размеров (например 140x140) возвращает HTTP 404 на серверах Яндекса.
     */
    fun normalizeYandexCoverSize(requestedSize: Int): Int {
        for (valid in YANDEX_VALID_SIZES) {
            if (requestedSize <= valid) return valid
        }
        return 1000
    }

    /**
     * Форматирование шаблона URI от Яндекс Музыки (например avatars.yandex.net/.../%%) в прямой URL нужного разрешения
     * Для локальных файлов возвращает локальный URL к обложке (file://...).
     */
    fun formatCoverUrl(uri: String?, size: Int = 400): String? {
        if (uri.isNullOrBlank()) return null
        var clean = uri.trim()
        if (isLocalUri(clean)) {
            return getLocalCoverArtUrl(clean) ?: clean
        }

        val effectiveSize = normalizeYandexCoverSize(size)
        val sizeString = "${effectiveSize}x${effectiveSize}"

        if (clean.contains("%%")) {
            clean = clean.replace("%%", sizeString)
        } else if (clean.contains("avatars.yandex.net") && !clean.contains(Regex("""\d+x\d+"""))) {
            clean = clean.trimEnd('/') + "/$sizeString"
        }

        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            clean = "https://$clean"
        }
        return clean
    }

    fun getCachedPalette(coverUri: String?): AmbilightPalette? {
        if (coverUri.isNullOrBlank()) return null
        val trimmed = coverUri.trim()
        synchronized(cacheLock) {
            paletteCache[trimmed] ?: formatCoverUrl(trimmed, 400)?.let { paletteCache[it] }
        }?.let { return it }
        return null
    }

    /**
     * Асинхронная загрузка обложки трека с кэшированием в оперативной памяти
     */
    suspend fun loadCover(coverUri: String?, size: Int = 400): ImageBitmap? {
        if (coverUri.isNullOrBlank()) return null
        val trimmed = coverUri.trim()

        // 1. Локальные файлы: декодируем с downsampling строго на DispatcherIO
        // и извлекаем Ambilight-палитру только для крупных обложек плеера.
        if (isLocalUri(trimmed)) {
            val bucket = localCacheBucket(size)
            val cacheKey = localCacheKey(trimmed, bucket)
            synchronized(cacheLock) {
                memoryCache[cacheKey]
                    ?: if (bucket == THUMBNAIL_MAX_SIZE) memoryCache[localCacheKey(trimmed, FULL_COVER_SIZE)] else null
            }?.let { return it }

            if (synchronized(cacheLock) { trimmed in missingLocalCovers }) {
                return null
            }

            return withContext(DispatcherIO) {
                localCoverSemaphore.withPermit {
                    synchronized(cacheLock) {
                        memoryCache[cacheKey]
                            ?: if (bucket == THUMBNAIL_MAX_SIZE) memoryCache[localCacheKey(trimmed, FULL_COVER_SIZE)] else null
                    }?.let { return@withPermit it }

                    if (synchronized(cacheLock) { trimmed in missingLocalCovers }) {
                        return@withPermit null
                    }

                    val bytes = loadLocalCoverBytes(trimmed)
                    if (bytes == null || bytes.isEmpty()) {
                        synchronized(cacheLock) { markLocalCoverMissingLocked(trimmed) }
                        return@withPermit null
                    }

                    try {
                        val bitmap = decodeSampledImageBitmap(bytes, bucket)
                        if (bitmap == null) {
                            synchronized(cacheLock) { markLocalCoverMissingLocked(trimmed) }
                            return@withPermit null
                        }
                        val palette = if (size >= PALETTE_MIN_COVER_SIZE) {
                            extractAmbilightPalette(bitmap, trimmed)
                        } else null
                        synchronized(cacheLock) {
                            missingLocalCovers.remove(trimmed)
                            putMemoryCacheLocked(cacheKey, bitmap)
                            if (palette != null) {
                                putPaletteLocked(trimmed, palette)
                            }
                        }
                        bitmap
                    } catch (e: Exception) {
                        println("CoverImageLoader: Ошибка декодирования локальной обложки $trimmed: ${e.message}")
                        null
                    }
                }
            }
        }

        // 2. Сетевая обложка Яндекс Музыки — кэшируем строго по URL с учётом размера,
        // чтобы миниатюра 200x200 не затирала HD-версию 1000x1000.
        val effectiveSize = normalizeYandexCoverSize(size)
        val url = formatCoverUrl(trimmed, effectiveSize) ?: return null
        synchronized(cacheLock) { memoryCache[url] }?.let { return it }

        val repo = repository ?: return null
        var loadedUrl = url
        var bytes = withContext(DispatcherIO) {
            repo.fetchImageBytes(url)
        }
        if (bytes == null && effectiveSize > 600) {
            val fallbackUrl = formatCoverUrl(trimmed, 600)
            if (fallbackUrl != null && fallbackUrl != url) {
                bytes = withContext(DispatcherIO) {
                    repo.fetchImageBytes(fallbackUrl)
                }
                if (bytes != null) {
                    loadedUrl = fallbackUrl
                }
            }
        }
        if (bytes == null) return null

        return withContext(DispatcherIO) {
            try {
                val bitmap = decodeSampledImageBitmap(bytes, effectiveSize) ?: return@withContext null
                val palette = if (effectiveSize >= PALETTE_MIN_COVER_SIZE) {
                    extractAmbilightPalette(bitmap, trimmed)
                } else null
                synchronized(cacheLock) {
                    putMemoryCacheLocked(loadedUrl, bitmap)
                    if (loadedUrl != url) {
                        putMemoryCacheLocked(url, bitmap)
                    }
                    if (palette != null) {
                        putPaletteLocked(trimmed, palette)
                        putPaletteLocked(loadedUrl, palette)
                    }
                }
                bitmap
            } catch (e: Exception) {
                println("CoverImageLoader: Ошибка декодирования изображения $loadedUrl: ${e.message}")
                null
            }
        }
    }

    /**
     * Быстрая мгновенная проверка наличия обложки запрошенного размера в оперативном кэше (без I/O операций).
     */
    fun getCached(coverUri: String?, size: Int = 400): ImageBitmap? {
        if (coverUri.isNullOrBlank()) return null
        val trimmed = coverUri.trim()
        synchronized(cacheLock) {
            if (isLocalUri(trimmed)) {
                val bucket = localCacheBucket(size)
                memoryCache[localCacheKey(trimmed, bucket)]
                    ?: if (bucket == THUMBNAIL_MAX_SIZE) memoryCache[localCacheKey(trimmed, FULL_COVER_SIZE)] else null
            } else {
                formatCoverUrl(trimmed, size)?.let { memoryCache[it] }
            }
        }?.let { return it }
        return null
    }

    /**
     * Возвращает лучший доступный закэшированный вариант обложки (сначала точный размер,
     * затем более крупные, затем меньшие — для мгновенного отображения без мерцания, пока грузится HD).
     */
    fun getBestCached(coverUri: String?, preferredSize: Int = 400): ImageBitmap? {
        getCached(coverUri, preferredSize)?.let { return it }
        if (coverUri.isNullOrBlank()) return null
        val trimmed = coverUri.trim()
        if (isLocalUri(trimmed)) {
            synchronized(cacheLock) {
                return memoryCache[localCacheKey(trimmed, FULL_COVER_SIZE)]
                    ?: memoryCache[localCacheKey(trimmed, THUMBNAIL_MAX_SIZE)]
            }
        }

        val target = normalizeYandexCoverSize(preferredSize)
        synchronized(cacheLock) {
            // Сначала ищем уже закэшированный вариант большего или равного разрешения
            for (i in YANDEX_VALID_SIZES.indices.reversed()) {
                val candidate = YANDEX_VALID_SIZES[i]
                if (candidate >= target) {
                    formatCoverUrl(trimmed, candidate)?.let { memoryCache[it] }?.let { return it }
                }
            }
            // Затем ближайший меньший (например 400 или 200) в качестве мгновенного превью
            for (i in YANDEX_VALID_SIZES.indices.reversed()) {
                val candidate = YANDEX_VALID_SIZES[i]
                if (candidate < target) {
                    formatCoverUrl(trimmed, candidate)?.let { memoryCache[it] }?.let { return it }
                }
            }
        }
        return null
    }

    /**
     * Предварительная фоновая загрузка обложки трека в память (например для следующего трека в очереди).
     */
    fun preloadCover(coverUri: String?, size: Int = 400) {
        if (coverUri.isNullOrBlank()) return
        if (getCached(coverUri, size) != null || isKnownMissingLocal(coverUri)) return
        CoroutineScope(DispatcherIO).launch {
            loadCover(coverUri, size)
        }
    }
}

/**
 * 🎨 Composable-хэлпер для автоматической загрузки и реактивного обновления ImageBitmap.
 * Мгновенно показывает доступный кэш меньшего разрешения, пока асинхронно догружается HD-версия.
 */
@androidx.compose.runtime.Composable
fun rememberCoverBitmap(coverUri: String?, size: Int = 400): ImageBitmap? {
    val initialBitmap = androidx.compose.runtime.remember(coverUri, size) {
        CoverImageLoader.getBestCached(coverUri, size)
    }
    val bitmapState = androidx.compose.runtime.remember(coverUri, size) {
        androidx.compose.runtime.mutableStateOf(initialBitmap)
    }

    androidx.compose.runtime.LaunchedEffect(coverUri, size) {
        if (!coverUri.isNullOrBlank()) {
            val exactCached = CoverImageLoader.getCached(coverUri, size)
            if (exactCached != null) {
                bitmapState.value = exactCached
            } else if (CoverImageLoader.isKnownMissingLocal(coverUri)) {
                bitmapState.value = null
            } else {
                CoverImageLoader.getBestCached(coverUri, size)?.let { preview ->
                    bitmapState.value = preview
                }
                val loaded = CoverImageLoader.loadCover(coverUri, size)
                if (loaded != null) {
                    bitmapState.value = loaded
                }
            }
        } else {
            bitmapState.value = null
        }
    }
    return bitmapState.value
}
