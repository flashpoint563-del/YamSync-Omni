package io.github.audiz.stream

import io.github.audiz.api.MusicRepository
import io.github.audiz.api.decryptAesCtrChunk
import io.github.audiz.core.CoreLogger
import io.github.audiz.localFileExists
import io.github.audiz.models.TrackStreamMeta
import io.github.audiz.sanitizeKeepSpaces
import io.github.audiz.saveTrackFile
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.*
import kotlin.concurrent.Volatile
import platform.Foundation.*

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
actual object LocalStreamProxy {
    @Volatile internal actual var onAudioHeader: ((String, io.github.audiz.player.TrackBitrate) -> Unit)? = null

    private val stateLock = NSLock()
    @Volatile private var isStarted: Boolean = false
    @Volatile private var repository: MusicRepository? = null
    @Volatile private var getMusicStoragePathFunc: (() -> String)? = null
    @Volatile private var isRecordToDiskFunc: (() -> Boolean)? = null
    @Volatile private var onTrackSavedCallback: ((trackId: String, filePath: String) -> Unit)? = null
    @Volatile private var onStreamMetaCallback: ((trackId: String, codec: String, bitrate: Int?, totalSizeBytes: Long) -> Unit)? = null
    @Volatile private var prepareTaggedAudioFunc: (suspend (trackId: String, title: String, artist: String, extension: String, rawAudioBytes: ByteArray) -> ByteArray)? = null

    private val proxyScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val activeDownloadJobs = mutableMapOf<String, Job>()

    actual fun start(
        repository: MusicRepository,
        getMusicStoragePath: () -> String,
        isRecordToDisk: () -> Boolean,
        onTrackSaved: ((trackId: String, filePath: String) -> Unit)?,
        onStreamMeta: ((trackId: String, codec: String, bitrate: Int?, totalSizeBytes: Long) -> Unit)?,
        prepareTaggedAudio: (suspend (trackId: String, title: String, artist: String, extension: String, rawAudioBytes: ByteArray) -> ByteArray)?,
        prepareTagMetadata: (suspend (trackId: String) -> AudioTagMetadata?)?
    ) {
        stateLock.lock()
        try {
            this.repository = repository
            this.getMusicStoragePathFunc = getMusicStoragePath
            this.isRecordToDiskFunc = isRecordToDisk
            this.onTrackSavedCallback = onTrackSaved
            this.onStreamMetaCallback = onStreamMeta
            this.prepareTaggedAudioFunc = prepareTaggedAudio
            this.isStarted = true
            CoreLogger.i("LocalStreamProxy", "iOS LocalStreamProxy активирован (AVAssetResourceLoaderDelegate)")
        } finally {
            stateLock.unlock()
        }
    }

    actual fun stop() {
        val jobsToCancel: List<Job>
        stateLock.lock()
        try {
            isStarted = false
            repository = null
            jobsToCancel = activeDownloadJobs.values.toList()
            activeDownloadJobs.clear()
            CoreLogger.d("LocalStreamProxy", "iOS LocalStreamProxy остановлен")
        } finally {
            stateLock.unlock()
        }
        jobsToCancel.forEach { it.cancel() }
    }

    actual fun isRunning(): Boolean = isStarted && repository != null

    actual fun invalidateTrackSession(trackId: String) {
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanTrackId.isBlank()) return
        val toCancel: List<Job>
        stateLock.lock()
        try {
            toCancel = listOfNotNull(
                activeDownloadJobs.remove(cleanTrackId),
                activeDownloadJobs.remove(trackId)
            )
        } finally {
            stateLock.unlock()
        }
        toCancel.forEach { it.cancel() }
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
        // iOS использует потоковый AVAssetResourceLoaderDelegate
    }

    actual fun getStreamUrl(trackId: String, quality: String, title: String, artist: String): String {
        val cleanTrackId = trackId.removePrefix("local:")
        val ext = if (quality == "2") "flac" else "m4a"
        val encTitle = encodeQueryParam(title)
        val encArtist = encodeQueryParam(artist)
        return "yamusic-stream://stream/$cleanTrackId.$ext?quality=$quality&title=$encTitle&artist=$encArtist"
    }

    fun createResourceLoaderDelegate(
        trackId: String,
        quality: String,
        title: String,
        artist: String
    ): AudioResourceLoaderDelegate? {
        val repo = repository ?: return null
        return AudioResourceLoaderDelegate(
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
    }

    private fun encodeQueryParam(param: String): String {
        return (param as platform.Foundation.NSString).stringByAddingPercentEncodingWithAllowedCharacters(
            NSCharacterSet.URLQueryAllowedCharacterSet
        ) ?: param
    }

    private fun triggerBackgroundSave(
        meta: TrackStreamMeta,
        trackId: String,
        quality: String,
        title: String,
        artist: String
    ) {
        val saveKey = "save:$trackId:$quality"
        val jobsToCancel = mutableListOf<Job>()
        stateLock.lock()
        try {
            if (activeDownloadJobs.containsKey(saveKey)) return
            val it = activeDownloadJobs.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (entry.key != saveKey) {
                    jobsToCancel.add(entry.value)
                    it.remove()
                }
            }
        } finally {
            stateLock.unlock()
        }
        jobsToCancel.forEach { it.cancel() }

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

                val finalPath = "$basePath/$cleanArtist/$fullFileName"
                if (localFileExists(finalPath)) {
                    CoreLogger.d("LocalStreamProxy", "Трек уже сохранен на диске: $finalPath")
                    onTrackSavedCallback?.invoke(trackId, finalPath)
                    return@launch
                }

                val repo = repository ?: return@launch
                val totalSize = meta.totalSizeBytes
                if (totalSize <= 0L) return@launch

                CoreLogger.i("LocalStreamProxy", "Старт фоновой загрузки трека: $fullFileName")
                val chunkSize = 512 * 1024L
                var pos = 0L

                val mutableData = NSMutableData.create(length = totalSize.toULong()) ?: return@launch

                while (pos < totalSize && isActive) {
                    val end = minOf(pos + chunkSize - 1L, totalSize - 1L)
                    val enc = repo.fetchEncryptedRange(meta.directUrl, pos, end)
                    val dec = if (meta.aesKey.isEmpty()) enc else decryptAesCtrChunk(enc, meta.aesKey, pos)
                    if (pos == 0L) reportHeader(trackId, dec, meta.totalSizeBytes)

                    dec.usePinned { pinned ->
                        val chunkData = NSData.create(bytes = pinned.addressOf(0), length = dec.size.toULong())
                        mutableData.appendData(chunkData)
                    }
                    pos = end + 1L
                }

                if (isActive && mutableData.length.toLong() == totalSize) {
                    val rawBytes = ByteArray(totalSize.toInt())
                    rawBytes.usePinned { pinned ->
                        mutableData.getBytes(pinned.addressOf(0), length = totalSize.toULong())
                    }
                    val bytes = try {
                        prepareTaggedAudioFunc?.invoke(trackId, cleanTitle, cleanArtist, ext, rawBytes) ?: rawBytes
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        CoreLogger.e("LocalStreamProxy", "Ошибка встраивания тегов/обложки: ${e.message}")
                        rawBytes
                    }
                    saveTrackFile(basePath, cleanArtist, fullFileName, bytes)
                    CoreLogger.i("LocalStreamProxy", "Трек успешно сохранен на диск в фоне: $finalPath")
                    onTrackSavedCallback?.invoke(trackId, finalPath)
                }
            } catch (_: CancellationException) {
            } catch (e: Throwable) {
                CoreLogger.e("LocalStreamProxy", "Ошибка фонового сохранения трека: ${e.message}")
            } finally {
                stateLock.lock()
                try {
                    activeDownloadJobs.remove(saveKey)
                } finally {
                    stateLock.unlock()
                }
            }
        }
        stateLock.lock()
        try {
            if (isStarted) {
                activeDownloadJobs[saveKey] = job
            } else {
                job.cancel()
            }
        } finally {
            stateLock.unlock()
        }
    }
}
