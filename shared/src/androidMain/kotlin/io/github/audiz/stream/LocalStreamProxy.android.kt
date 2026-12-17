package io.github.audiz.stream

import io.github.audiz.api.MusicRepository
import io.github.audiz.api.decryptAesCtrChunk
import io.github.audiz.localFileExists
import io.github.audiz.models.TrackStreamMeta
import io.github.audiz.sanitizeKeepSpaces
import io.github.audiz.saveTaggedAudioFileFromTemp
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

actual object LocalStreamProxy {
    @Volatile internal actual var onAudioHeader: ((String, io.github.audiz.player.TrackBitrate) -> Unit)? = null

    @Volatile private var isStarted: Boolean = false
    @Volatile private var repository: MusicRepository? = null
    @Volatile private var getMusicStoragePathFunc: (() -> String)? = null
    @Volatile private var isRecordToDiskFunc: (() -> Boolean)? = null
    @Volatile private var onTrackSavedCallback: ((trackId: String, filePath: String) -> Unit)? = null
    @Volatile private var onStreamMetaCallback: ((trackId: String, codec: String, bitrate: Int?, totalSizeBytes: Long) -> Unit)? = null
    @Volatile private var prepareTaggedAudioFunc: (suspend (trackId: String, title: String, artist: String, extension: String, rawAudioBytes: ByteArray) -> ByteArray)? = null
    @Volatile private var prepareTagMetadataFunc: (suspend (trackId: String) -> AudioTagMetadata?)? = null

    private val proxyScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val activeDataSources = ConcurrentHashMap<String, AndroidStreamMediaDataSource>()

    actual fun start(
        repository: MusicRepository,
        getMusicStoragePath: () -> String,
        isRecordToDisk: () -> Boolean,
        onTrackSaved: ((trackId: String, filePath: String) -> Unit)?,
        onStreamMeta: ((trackId: String, codec: String, bitrate: Int?, totalSizeBytes: Long) -> Unit)?,
        prepareTaggedAudio: (suspend (trackId: String, title: String, artist: String, extension: String, rawAudioBytes: ByteArray) -> ByteArray)?,
        prepareTagMetadata: (suspend (trackId: String) -> AudioTagMetadata?)?
    ) {
        this.repository = repository
        this.getMusicStoragePathFunc = getMusicStoragePath
        this.isRecordToDiskFunc = isRecordToDisk
        this.onTrackSavedCallback = onTrackSaved
        this.onStreamMetaCallback = onStreamMeta
        this.prepareTaggedAudioFunc = prepareTaggedAudio
        this.prepareTagMetadataFunc = prepareTagMetadata
        this.isStarted = true
        println("⚡ [StreamProxy] Android LocalStreamProxy активирован (MediaDataSource)")
    }

    actual fun stop() {
        isStarted = false
        repository = null
        prepareTaggedAudioFunc = null
        prepareTagMetadataFunc = null
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
        activeDataSources.values.forEach { it.close() }
        activeDataSources.clear()
        println("⚡ [StreamProxy] Android LocalStreamProxy остановлен")
    }

    actual fun isRunning(): Boolean = isStarted && repository != null

    actual fun invalidateTrackSession(trackId: String) {
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanTrackId.isBlank()) return
        activeDownloadJobs.remove(cleanTrackId)?.cancel()
        activeDownloadJobs.remove(trackId)?.cancel()
        activeDataSources.remove(cleanTrackId)?.close()
        activeDataSources.remove(trackId)?.close()
    }

    actual suspend fun preloadTrack(trackId: String, quality: String): String {
        val repo = repository ?: return ""
        return try {
            val meta = repo.getTrackStreamMeta(trackId, quality)
            val cleanTrackId = trackId.removePrefix("local:")
            val rawExt = meta.codec.substringBefore("-")
            val ext = if (rawExt.equals("aac", ignoreCase = true)) "m4a" else rawExt
            "yamusic-stream://stream/$cleanTrackId.$ext?quality=$quality"
        } catch (_: Exception) {
            ""
        }
    }

    actual fun onTrackCompleted(trackId: String, quality: String) {
        // Android использует потоковый MediaDataSource
    }

    actual fun getStreamUrl(trackId: String, quality: String, title: String, artist: String): String {
        val cleanTrackId = trackId.removePrefix("local:")
        val ext = if (quality == "2") "flac" else "m4a"
        val encTitle = encodeParam(title)
        val encArtist = encodeParam(artist)
        return "yamusic-stream://stream/$cleanTrackId.$ext?quality=$quality&title=$encTitle&artist=$encArtist"
    }

    fun createMediaDataSource(
        trackId: String,
        quality: String,
        title: String,
        artist: String
    ): AndroidStreamMediaDataSource? {
        val repo = repository ?: return null
        val dataSource = AndroidStreamMediaDataSource(
            repository = repo,
            trackId = trackId,
            quality = quality,
            onMetaLoaded = { meta ->
                onStreamMetaCallback?.invoke(trackId, meta.codec, meta.bitrate, meta.totalSizeBytes)
                if (isRecordToDiskFunc?.invoke() == true) {
                    triggerBackgroundSave(meta, trackId, quality, title, artist)
                }
            }
        )
        activeDataSources[trackId] = dataSource
        return dataSource
    }

    fun releaseMediaDataSource(trackId: String) {
        activeDataSources.remove(trackId)?.close()
    }

    private fun triggerBackgroundSave(
        meta: TrackStreamMeta,
        trackId: String,
        quality: String,
        title: String,
        artist: String
    ) {
        val saveKey = "save:$trackId:$quality"
        if (activeDownloadJobs.containsKey(saveKey)) return

        // Отменяем фоновые сохранения предыдущих треков для экономии сети
        activeDownloadJobs.forEach { (key, oldJob) ->
            if (key != saveKey) {
                oldJob.cancel()
                activeDownloadJobs.remove(key)
            }
        }

        val job = proxyScope.launch {
            try {
                val storagePath = getMusicStoragePathFunc?.invoke() ?: return@launch
                val qualityFolder = if (quality == "2") "HQ" else "LQ"
                val basePath = "$storagePath/$qualityFolder"
                val rawExt = meta.codec.substringBefore("-")
                val ext = if (rawExt.equals("aac", ignoreCase = true)) "m4a" else rawExt
                val cleanArtist = artist.trim()
                val cleanTitle = title.trim()
                val fullFileName = sanitizeKeepSpaces(if (cleanArtist.isNotEmpty()) {
                    "$cleanArtist — $cleanTitle.$ext"
                } else {
                    "$cleanTitle.$ext"
                })

                val folderArtist = sanitizeKeepSpaces(cleanArtist.ifBlank { "Unknown Artist" })
                val finalPath = "$basePath/$folderArtist/$fullFileName"
                if (localFileExists(finalPath)) {
                    println("⚡ [StreamProxy Android] Трек уже сохранен на диске: $finalPath")
                    onTrackSavedCallback?.invoke(trackId, finalPath)
                    return@launch
                }

                val repo = repository ?: return@launch
                val totalSize = meta.totalSizeBytes
                if (totalSize <= 0L) return@launch

                println("⚡ [StreamProxy Android] Старт фонового сохранения трека: $fullFileName")
                val tempFile = File.createTempFile("ya_save_", ".$ext").apply {
                    setReadable(true, true)
                    setWritable(true, true)
                }
                tempFile.deleteOnExit()

                try {
                    val chunkSize = 512 * 1024L
                    var pos = 0L

                    FileOutputStream(tempFile).buffered(128 * 1024).use { fos ->
                        while (pos < totalSize && isActive) {
                            val end = minOf(pos + chunkSize - 1L, totalSize - 1L)
                            val enc = repo.fetchEncryptedRange(meta.directUrl, pos, end)
                            val dec = if (meta.aesKey.isEmpty()) enc else decryptAesCtrChunk(enc, meta.aesKey, pos)
                            fos.write(dec)
                            pos = end + 1L
                        }
                    }

                    if (isActive && tempFile.length() == totalSize) {
                        val tagMeta = try {
                            prepareTagMetadataFunc?.invoke(trackId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            println("⚡ [StreamProxy Android] Ошибка получения метаданных тегов: ${e.message}")
                            null
                        }
                        val savedPath = saveTaggedAudioFileFromTemp(
                            tempFile = tempFile,
                            basePath = basePath,
                            artist = cleanArtist,
                            fileName = fullFileName,
                            extension = ext,
                            title = cleanTitle,
                            album = tagMeta?.album,
                            year = tagMeta?.year,
                            coverBytes = tagMeta?.coverBytes
                        )
                        println("⚡ [StreamProxy Android] Трек успешно сохранен на диск в фоне: $savedPath")
                        onTrackSavedCallback?.invoke(trackId, savedPath)
                    }
                } finally {
                    tempFile.delete()
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                println("⚡ [StreamProxy Android] Ошибка фонового сохранения трека: ${e.message}")
            } finally {
                activeDownloadJobs.remove(saveKey)
            }
        }
        activeDownloadJobs[saveKey] = job
    }

    private fun encodeParam(s: String): String {
        return try {
            URLEncoder.encode(s, "UTF-8")
        } catch (_: Exception) {
            s
        }
    }

    fun decodeParam(s: String): String {
        return try {
            URLDecoder.decode(s, "UTF-8")
        } catch (_: Exception) {
            s
        }
    }
}
