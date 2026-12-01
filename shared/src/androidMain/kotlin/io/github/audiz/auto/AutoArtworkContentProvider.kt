package io.github.audiz.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.core.content.ContextCompat
import io.github.audiz.AppContextHolder
import io.github.audiz.loadLocalCoverBytes
import io.github.audiz.ui.CoverImageLoader
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Exported ContentProvider для раздачи обложек треков и иконок категорий в Android Auto.
 * URI имеют вид:
 * - content://${applicationId}.autoartwork/cover?uri=...&trackId=...
 * - content://${applicationId}.autoartwork/icon/<drawableName>
 */
class AutoArtworkContentProvider : ContentProvider() {

    companion object {
        private const val MEMORY_CACHE_BYTES = 16 * 1024 * 1024 // 16 MB
        private val SAFE_DRAWABLE_NAME = Regex("^[a-z0-9_]+$")

        private val memoryCache = object : LruCache<String, ByteArray>(MEMORY_CACHE_BYTES) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size
        }

        fun authority(context: android.content.Context): String = "${context.packageName}.autoartwork"

        fun buildCoverUri(
            context: android.content.Context,
            coverUri: String?,
            trackId: String?
        ): Uri? {
            val cleanCover = coverUri?.trim()?.takeIf { it.isNotBlank() }
            val cleanTrackId = trackId?.trim()?.takeIf { it.isNotBlank() }
            if (cleanCover == null && cleanTrackId == null) return null

            val builder = Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath("cover")
            if (cleanCover != null) {
                builder.appendQueryParameter("uri", cleanCover)
            }
            if (cleanTrackId != null) {
                builder.appendQueryParameter("trackId", cleanTrackId)
            }
            return builder.build()
        }

        fun buildIconUri(context: android.content.Context, drawableName: String): Uri {
            return Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath("icon")
                .appendPath(drawableName)
                .build()
        }
    }

    override fun onCreate(): Boolean {
        context?.let { AppContextHolder.ensureInitialized(it) }
        AutoLogger.d("ArtworkProvider", "AutoArtworkContentProvider создан")
        return true
    }

    override fun getType(uri: Uri): String {
        val segments = uri.pathSegments
        return when (segments.firstOrNull()) {
            "icon" -> "image/png"
            "cover" -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        AppContextHolder.ensureInitialized(ctx)

        val segments = uri.pathSegments
        val kind = segments.firstOrNull()
        val bytes: ByteArray? = when (kind) {
            "icon" -> {
                val drawableName = segments.getOrNull(1).orEmpty()
                loadVectorIconPng(ctx, drawableName)
            }
            "cover" -> {
                val rawUri = uri.getQueryParameter("uri")
                val trackId = uri.getQueryParameter("trackId")
                loadCoverBytes(ctx, rawUri, trackId)
            }
            else -> null
        }

        if (bytes == null || bytes.isEmpty()) {
            AutoLogger.d("ArtworkProvider", "Обложка/иконка не найдена для $uri")
            throw FileNotFoundException("No artwork found for $uri")
        }

        val mime = getType(uri)
        return openPipeHelper(uri, mime, null, bytes) { output, _, _, _, data ->
            if (data != null) {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(output).use { stream ->
                        stream.write(data)
                        stream.flush()
                    }
                } catch (t: Throwable) {
                    AutoLogger.w("ArtworkProvider", "Ошибка записи artwork pipe для $uri: ${t.message}")
                }
            }
        }
    }

    private fun loadVectorIconPng(ctx: android.content.Context, drawableName: String): ByteArray? {
        if (!SAFE_DRAWABLE_NAME.matches(drawableName)) {
            AutoLogger.w("ArtworkProvider", "Отклонено небезопасное имя drawable: '$drawableName'")
            return null
        }
        val cacheKey = "icon:$drawableName"
        memoryCache.get(cacheKey)?.let { return it }

        val resId = ctx.resources.getIdentifier(drawableName, "drawable", ctx.packageName)
        if (resId == 0) {
            AutoLogger.w("ArtworkProvider", "Drawable ресурс не найден: $drawableName")
            return null
        }

        val drawable = ContextCompat.getDrawable(ctx, resId)?.mutate() ?: return null
        drawable.setTint(Color.WHITE)
        val size = 256
        val pad = 32
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(pad, pad, size - pad, size - pad)
        drawable.draw(canvas)

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        val pngBytes = out.toByteArray()
        memoryCache.put(cacheKey, pngBytes)
        return pngBytes
    }

    private fun loadCoverBytes(ctx: android.content.Context, rawUri: String?, trackId: String?): ByteArray? {
        val cleanUri = rawUri?.trim()?.takeIf { it.isNotBlank() }
        val cleanTrackId = trackId?.trim()?.takeIf { it.isNotBlank() }
        val cacheKey = "cover:${cleanTrackId.orEmpty()}|${cleanUri.orEmpty()}"
        memoryCache.get(cacheKey)?.let { return it }

        // 1. Локальный файл / встроенная обложка
        val localCandidate = when {
            cleanUri != null && (cleanUri.startsWith("local:") || cleanUri.startsWith("file:") || cleanUri.startsWith("/")) -> cleanUri
            cleanTrackId != null && (cleanTrackId.startsWith("local:") || cleanTrackId.startsWith("file:") || cleanTrackId.startsWith("/")) -> cleanTrackId
            else -> null
        }
        if (localCandidate != null) {
            val localBytes = try {
                loadLocalCoverBytes(localCandidate)
            } catch (t: Throwable) {
                AutoLogger.w("ArtworkProvider", "Ошибка чтения локальной обложки '$localCandidate': ${t.message}")
                null
            }
            if (localBytes != null && localBytes.isNotEmpty()) {
                memoryCache.put(cacheKey, localBytes)
                return localBytes
            }
        }

        // 2. Сетевая обложка Яндекс Музыки (400x400) + дисковый кэш
        val formattedUrl = CoverImageLoader.formatCoverUrl(cleanUri, 400) ?: return null
        if (!formattedUrl.startsWith("http://") && !formattedUrl.startsWith("https://")) {
            return null
        }

        val cacheDir = File(ctx.cacheDir, "auto_artwork").apply { if (!exists()) mkdirs() }
        val diskFile = File(cacheDir, "${sha256Key(formattedUrl)}.img")
        if (diskFile.exists() && diskFile.length() > 0L) {
            try {
                val diskBytes = diskFile.readBytes()
                if (diskBytes.isNotEmpty()) {
                    memoryCache.put(cacheKey, diskBytes)
                    return diskBytes
                }
            } catch (_: Throwable) {}
        }

        val fetchedBytes: ByteArray? = try {
            CoverImageLoader.repository?.let { repo ->
                runBlocking { repo.fetchImageBytes(formattedUrl) }
            } ?: fetchViaHttpUrlConnection(formattedUrl)
        } catch (t: Throwable) {
            AutoLogger.w("ArtworkProvider", "Ошибка загрузки обложки $formattedUrl: ${t.message}")
            fetchViaHttpUrlConnection(formattedUrl)
        }

        if (fetchedBytes != null && fetchedBytes.isNotEmpty()) {
            memoryCache.put(cacheKey, fetchedBytes)
            try {
                diskFile.writeBytes(fetchedBytes)
            } catch (_: Throwable) {}
            return fetchedBytes
        }
        return null
    }

    private fun fetchViaHttpUrlConnection(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = true
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun sha256Key(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
