package io.github.audiz.api

import io.github.audiz.core.HmacSha256
import io.ktor.util.encodeBase64
import io.github.audiz.core.CoreLogger
import io.github.audiz.core.ParsedTrackInfo
import io.github.audiz.core.parseTrackDownloadInfo
import io.github.audiz.models.BatchDownloadResponse
import io.github.audiz.models.BatchTrackDownloadInfo
import io.github.audiz.models.DownloadedTrackAudio
import io.github.audiz.models.DownloadedTrackStreamInfo
import io.github.audiz.models.FckCensorAudioReplacement
import io.github.audiz.models.TrackStreamMeta
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.serialization.json.*
import kotlinx.coroutines.CancellationException

/**
 * 🎧 Клиент загрузки и подготовки аудиопотоков, метаданных воспроизведения и обложек
 */
class MediaStreamClient(
    private val context: ApiSessionContext,
    private val fckCensorRegistry: FckCensorRegistry = FckCensorRegistry()
) {
    private val client get() = context.client

    private fun HttpRequestBuilder.applyAuthHeaders() {
        with(context) { applyAuthHeaders() }
    }

    private fun musicClient(quality: String) =
        if (quality == "3") "YandexMusicDesktopAppWindows/5.95.0" else "YandexMusicWebNext/1.0.0"

    // The native signer only supports nq and lossless.
    private fun balancedUrl(ids: String, timestamp: String, batch: Boolean): String {
        val codecs = "aac,he-aac,mp3"
        val message = timestamp + ids + "hq" + codecs.replace(",", "") + "encraw"
        val signature = HmacSha256.sign("kzqU4XhfCaY6B6JTHODeq5", message)
            .encodeBase64().trimEnd('=')
        val endpoint = if (batch) "get-file-info/batch" else "get-file-info"
        val parameter = if (batch) "trackIds" else "trackId"
        return "https://api.music.yandex.ru/$endpoint?ts=$timestamp&$parameter=$ids" +
            "&quality=hq&codecs=$codecs&transports=encraw&sign=$signature"
    }

    private suspend fun fetchParsedDownloadInfo(
        trackId: String,
        quality: String,
        customTimestamp: String?
    ): Pair<ParsedTrackInfo, Int?> {
        val timestamp = customTimestamp ?: (io.ktor.util.date.getTimeMillis() / 1000).toString()

        var fileInfoUrl = if (quality == "3") balancedUrl(trackId, timestamp, batch = false)
        else context.trackSigner.signTrackUrl(trackId, quality, timestamp)
            ?: throw Exception("Не удалось получить ссылку на трек")

        if (fileInfoUrl.contains("sign=")) {
            val urlParts = fileInfoUrl.split("sign=")
            val baseUrl = urlParts[0]
            val sign = urlParts[1]
            val encodedSign = sign.replace("+", "%2B").replace("/", "%2F").replace("=", "%3D")
            fileInfoUrl = "${baseUrl}sign=$encodedSign"
        }

        val response: HttpResponse = client.get(fileInfoUrl) {
            applyAuthHeaders()
            headers["x-yandex-music-client"] = musicClient(quality)
            header("x-yandex-music-without-invocation-info", "1")
        }

        CoreLogger.i("MediaStreamClient", "Сервер ответил get-file-info. Статус: ${response.status}")

        val rawJsonText = response.bodyAsText()
        if (response.status.value !in 200..299) {
            CoreLogger.e("MediaStreamClient", "Ошибка получения get-file-info: ${response.status} ($rawJsonText)")
            throw Exception("Сервер вернул ошибку ${response.status}: $rawJsonText")
        }

        val parsedInfo = parseTrackDownloadInfo(rawJsonText)
            ?: throw Exception("Не удалось распарсить JSON метаданных: $rawJsonText")

        var bitrate: Int? = null
        try {
            val json = Json { ignoreUnknownKeys = true }
            val root = json.parseToJsonElement(rawJsonText).jsonObject
            val resultArray = root["result"] as? JsonArray
            if (resultArray != null && resultArray.isNotEmpty()) {
                val item = resultArray[0].jsonObject
                bitrate = item["bitrateInKbps"]?.jsonPrimitive?.content?.toIntOrNull()
                    ?: item["bitrate"]?.jsonPrimitive?.content?.toIntOrNull()
            } else {
                val resultObj = (root["result"] as? JsonObject)
                    ?: (root["downloadInfo"] as? JsonObject)
                    ?: root
                bitrate = resultObj["bitrateInKbps"]?.jsonPrimitive?.content?.toIntOrNull()
                    ?: resultObj["bitrate"]?.jsonPrimitive?.content?.toIntOrNull()
            }
        } catch (e: Exception) {
            println("Не удалось распарсить битрейт: ${e.message}")
        }

        if (bitrate == null && parsedInfo.type.contains("-")) {
            val candidate = parsedInfo.type.substringAfter("-").substringBefore("-").toIntOrNull()
            if (candidate != null && candidate in 32..1000) {
                bitrate = candidate
            }
        }

        CoreLogger.d("MediaStreamClient", "track=$trackId quality=$quality codec=${parsedInfo.type} bitrate=$bitrate")
        return parsedInfo to bitrate
    }

    private suspend fun getExternalWithRedirects(
        initialUrl: String,
        rangeHeader: String? = null,
        maxRedirects: Int = 5
    ): Pair<String, HttpResponse> {
        var currentUrl = initialUrl
        var redirectsLeft = maxRedirects
        while (true) {
            val response = client.get(currentUrl) {
                headers.remove(HttpHeaders.Authorization)
                if (rangeHeader != null) {
                    header("Range", rangeHeader)
                }
                timeout {
                    requestTimeoutMillis = 300_000
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = 30_000
                }
            }
            if (response.status.value in 300..399 && redirectsLeft > 0) {
                val loc = response.headers[HttpHeaders.Location]?.trim()
                if (!loc.isNullOrBlank()) {
                    currentUrl = FckCensorClient.resolveRedirectUrl(currentUrl, loc)
                    redirectsLeft--
                    continue
                }
            }
            return currentUrl to response
        }
    }

    private suspend fun <T> executeExternalPrepareGetWithRedirects(
        initialUrl: String,
        rangeHeader: String? = null,
        requestTimeoutMs: Long = 300_000,
        maxRedirects: Int = 5,
        block: suspend (finalUrl: String, response: HttpResponse) -> T
    ): T {
        var currentUrl = initialUrl
        var redirectsLeft = maxRedirects
        while (true) {
            var nextRedirect: String? = null
            var hasResult = false
            var capturedResult: T? = null
            client.prepareGet(currentUrl) {
                headers.remove(HttpHeaders.Authorization)
                if (rangeHeader != null) {
                    header("Range", rangeHeader)
                }
                timeout {
                    requestTimeoutMillis = requestTimeoutMs
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = 30_000
                }
            }.execute { httpResponse ->
                if (httpResponse.status.value in 300..399 && redirectsLeft > 0) {
                    val loc = httpResponse.headers[HttpHeaders.Location]?.trim()
                    if (!loc.isNullOrBlank()) {
                        nextRedirect = FckCensorClient.resolveRedirectUrl(currentUrl, loc)
                        return@execute
                    }
                }
                capturedResult = block(currentUrl, httpResponse)
                hasResult = true
            }
            val redirectUrl = nextRedirect
            if (redirectUrl != null) {
                currentUrl = redirectUrl
                redirectsLeft--
                continue
            }
            if (hasResult) {
                @Suppress("UNCHECKED_CAST")
                return capturedResult as T
            }
        }
    }

    private suspend fun streamDecryptedAudio(
        url: String,
        hexKey: String,
        codecType: String,
        bitrate: Int?,
        onStart: suspend (codecType: String, bitrate: Int?, contentLength: Long?) -> Boolean,
        onChunk: suspend (decryptedBytes: ByteArray, length: Int) -> Unit
    ): DownloadedTrackStreamInfo {
        val aesKey = io.ktor.util.hex(hexKey)
        var totalWritten = 0L
        var aborted = false

        client.prepareGet(url) {
            timeout {
                requestTimeoutMillis = 300_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }.execute { httpResponse ->
            if (httpResponse.status.value !in 200..299) {
                throw Exception("Ошибка загрузки аудиопотока: HTTP ${httpResponse.status}")
            }

            if (!onStart(codecType, bitrate, httpResponse.contentLength())) {
                aborted = true
                return@execute
            }

            val channel: ByteReadChannel = httpResponse.bodyAsChannel()
            val buffer = ByteArray(256 * 1024)
            while (!channel.isClosedForRead) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                val decrypted = decryptAesCtrChunk(slice, aesKey, totalWritten)
                onChunk(decrypted, decrypted.size)
                totalWritten += read
            }
        }

        return DownloadedTrackStreamInfo(
            type = codecType,
            bitrate = bitrate,
            totalBytesWritten = totalWritten,
            abortedByCaller = aborted
        )
    }

    private suspend fun streamUnencryptedAudio(
        url: String,
        durationMs: Long?,
        onStart: suspend (codecType: String, bitrate: Int?, contentLength: Long?) -> Boolean,
        onChunk: suspend (decryptedBytes: ByteArray, length: Int) -> Unit
    ): DownloadedTrackStreamInfo {
        return executeExternalPrepareGetWithRedirects(initialUrl = url) { finalUrl, httpResponse ->
            if (httpResponse.status.value !in 200..299) {
                throw Exception("Ошибка загрузки внешнего аудиопотока (FckCensor): HTTP ${httpResponse.status}")
            }

            val contentType = httpResponse.headers[HttpHeaders.ContentType]
            val contentLength = httpResponse.contentLength()
            val channel: ByteReadChannel = httpResponse.bodyAsChannel()
            val firstBuffer = ByteArray(64 * 1024)
            var firstRead = 0
            while (!channel.isClosedForRead && firstRead == 0) {
                val r = channel.readAvailable(firstBuffer, 0, firstBuffer.size)
                if (r < 0) break
                firstRead = r
            }
            val headerSlice = if (firstRead > 0) firstBuffer.copyOf(firstRead) else ByteArray(0)
            val codecType = detectExternalAudioCodec(headerSlice, contentType, finalUrl)
            val bitrate = estimateBitrateKbps(contentLength ?: 0L, durationMs)

            if (!onStart(codecType, bitrate, contentLength)) {
                return@executeExternalPrepareGetWithRedirects DownloadedTrackStreamInfo(
                    type = codecType,
                    bitrate = bitrate,
                    totalBytesWritten = 0L,
                    abortedByCaller = true
                )
            }

            var totalWritten = 0L
            if (headerSlice.isNotEmpty()) {
                onChunk(headerSlice, headerSlice.size)
                totalWritten += headerSlice.size
            }

            val buffer = ByteArray(256 * 1024)
            while (!channel.isClosedForRead) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                onChunk(slice, slice.size)
                totalWritten += read
            }

            DownloadedTrackStreamInfo(
                type = codecType,
                bitrate = bitrate,
                totalBytesWritten = totalWritten,
                abortedByCaller = false
            )
        }
    }

    /**
     * Потоковая загрузка и расшифровка аудиопотока трека чанками (без выделения всего файла в RAM).
     */
    suspend fun downloadTrackAudioToSink(
        trackId: String,
        quality: String = "1",
        customTimestamp: String? = null,
        onStart: suspend (codecType: String, bitrate: Int?, contentLength: Long?) -> Boolean = { _, _, _ -> true },
        onChunk: suspend (decryptedBytes: ByteArray, length: Int) -> Unit
    ): DownloadedTrackStreamInfo {
        try {
            val replacement = fckCensorRegistry.resolveAudioReplacement(trackId)
            val effectiveTrackId = when (replacement) {
                is FckCensorAudioReplacement.DirectUrl -> {
                    CoreLogger.i("MediaStreamClient", "FckCensor потоковая загрузка по внешнему URL для трека $trackId")
                    return streamUnencryptedAudio(
                        url = replacement.url,
                        durationMs = replacement.durationMs,
                        onStart = onStart,
                        onChunk = onChunk
                    )
                }
                is FckCensorAudioReplacement.AudioSourceTrack -> {
                    CoreLogger.i("MediaStreamClient", "FckCensor перенаправление аудио $trackId -> ${replacement.sourceTrackId}")
                    replacement.sourceTrackId
                }
                null -> trackId
            }

            val (parsedInfo, bitrate) = fetchParsedDownloadInfo(effectiveTrackId, quality, customTimestamp)
            CoreLogger.d("MediaStreamClient", "Старт потоковой загрузки аудио...")
            val result = streamDecryptedAudio(
                url = parsedInfo.url,
                hexKey = parsedInfo.hex,
                codecType = parsedInfo.type,
                bitrate = bitrate,
                onStart = onStart,
                onChunk = onChunk
            )
            CoreLogger.i("MediaStreamClient", "Потоковая загрузка завершена. Размер: ${result.totalBytesWritten} байт (aborted=${result.abortedByCaller})")
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (networkException: Throwable) {
            CoreLogger.e("MediaStreamClient", "Сетевая ошибка при загрузке аудиопотока: ${networkException.message}")
            throw networkException
        }
    }

    /**
     * Загрузка аудиоданных трека и подготовка потока
     */
    suspend fun downloadTrackAudio(
        trackId: String,
        quality: String = "1",
        customTimestamp: String? = null
    ): DownloadedTrackAudio {
        try {
            val replacement = fckCensorRegistry.resolveAudioReplacement(trackId)
            val effectiveTrackId = when (replacement) {
                is FckCensorAudioReplacement.DirectUrl -> {
                    CoreLogger.i("MediaStreamClient", "FckCensor загрузка аудио по внешнему URL для трека $trackId")
                    val (finalUrl, response) = getExternalWithRedirects(replacement.url)
                    if (response.status.value !in 200..299) {
                        throw Exception("Ошибка загрузки внешнего аудио (FckCensor): HTTP ${response.status}")
                    }
                    val streamBytes = response.bodyAsBytes()
                    val codec = detectExternalAudioCodec(
                        headerBytes = streamBytes,
                        contentType = response.headers[HttpHeaders.ContentType],
                        url = finalUrl
                    )
                    val estBitrate = estimateBitrateKbps(streamBytes.size.toLong(), replacement.durationMs)
                    CoreLogger.i("MediaStreamClient", "Внешнее аудио загружено. Размер: ${streamBytes.size} байт, codec=$codec")
                    return DownloadedTrackAudio(streamBytes, codec, estBitrate)
                }
                is FckCensorAudioReplacement.AudioSourceTrack -> {
                    CoreLogger.i("MediaStreamClient", "FckCensor перенаправление аудио $trackId -> ${replacement.sourceTrackId}")
                    replacement.sourceTrackId
                }
                null -> trackId
            }

            val (parsedInfo, bitrate) = fetchParsedDownloadInfo(effectiveTrackId, quality, customTimestamp)

            CoreLogger.d("MediaStreamClient", "Старт загрузки аудиопотока...")
            val streamBytes: ByteArray = client.get(parsedInfo.url) {
                timeout {
                    requestTimeoutMillis = 300_000
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = 30_000
                }
            }.bodyAsBytes()
            CoreLogger.i("MediaStreamClient", "Аудиопоток успешно загружен. Размер: ${streamBytes.size} байт")

            val processedAudio = decryptAesCtr(streamBytes, io.ktor.util.hex(parsedInfo.hex), ByteArray(16))
            return DownloadedTrackAudio(processedAudio, parsedInfo.type, bitrate)

        } catch (networkException: Throwable) {
            CoreLogger.e("MediaStreamClient", "Сетевая ошибка при загрузке аудиопотока: ${networkException.message}")
            throw networkException
        }
    }

    /**
     * 🌐 Получение информации о прямом потоке трека для локального стриминг-прокси.
     * Получает метаданные и размер аудиофайла.
     */
    suspend fun getTrackStreamMeta(
        trackId: String,
        quality: String = "1",
        customTimestamp: String? = null
    ): TrackStreamMeta {
        val replacement = fckCensorRegistry.resolveAudioReplacement(trackId)
        val effectiveTrackId = when (replacement) {
            is FckCensorAudioReplacement.DirectUrl -> {
                CoreLogger.i("MediaStreamClient", "FckCensor стриминг-мета по внешнему URL для трека $trackId")
                return getDirectUrlStreamMeta(replacement.url, replacement.durationMs)
            }
            is FckCensorAudioReplacement.AudioSourceTrack -> {
                CoreLogger.i("MediaStreamClient", "FckCensor перенаправление стрима $trackId -> ${replacement.sourceTrackId}")
                replacement.sourceTrackId
            }
            null -> trackId
        }

        val (parsedInfo, bitrate) = fetchParsedDownloadInfo(effectiveTrackId, quality, customTimestamp)

        var totalSizeBytes = 0L
        try {
            val headResponse: HttpResponse = client.get(parsedInfo.url) {
                header("Range", "bytes=0-0")
            }
            val contentRange = headResponse.headers["Content-Range"]
            if (contentRange != null && contentRange.contains("/")) {
                totalSizeBytes = contentRange.substringAfterLast("/").trim().toLongOrNull() ?: 0L
            }
            if (totalSizeBytes <= 0L) {
                totalSizeBytes = headResponse.headers["Content-Length"]?.toLongOrNull() ?: 0L
            }
        } catch (e: Exception) {
            println("MediaStreamClient: Ошибка определения размера трека: ${e.message}")
        }

        return TrackStreamMeta(
            directUrl = parsedInfo.url,
            aesKey = io.ktor.util.hex(parsedInfo.hex),
            codec = parsedInfo.type,
            bitrate = bitrate,
            totalSizeBytes = totalSizeBytes
        )
    }

    private suspend fun getDirectUrlStreamMeta(
        url: String,
        durationMs: Long?
    ): TrackStreamMeta {
        return executeExternalPrepareGetWithRedirects(
            initialUrl = url,
            rangeHeader = "bytes=0-63",
            requestTimeoutMs = 20_000
        ) { finalUrl, resp ->
            if (resp.status.value !in 200..299) {
                throw Exception("Внешний источник FckCensor недоступен (HTTP ${resp.status})")
            }

            val contentRange = resp.headers[HttpHeaders.ContentRange]
            var totalSizeBytes = 0L
            if (contentRange != null && contentRange.contains("/")) {
                totalSizeBytes = contentRange.substringAfterLast("/").trim().toLongOrNull() ?: 0L
            }
            if (totalSizeBytes <= 0L && resp.status == HttpStatusCode.OK) {
                totalSizeBytes = resp.contentLength() ?: resp.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0L
            }

            val channel = resp.bodyAsChannel()
            val headerBuf = ByteArray(64)
            var offset = 0
            while (offset < headerBuf.size && !channel.isClosedForRead) {
                val read = channel.readAvailable(headerBuf, offset, headerBuf.size - offset)
                if (read < 0) break
                offset += read
            }
            val headerBytes = if (offset > 0) headerBuf.copyOf(offset) else ByteArray(0)
            val codec = detectExternalAudioCodec(
                headerBytes = headerBytes,
                contentType = resp.headers[HttpHeaders.ContentType],
                url = finalUrl
            )
            val bitrate = estimateBitrateKbps(totalSizeBytes, durationMs)

            TrackStreamMeta(
                directUrl = finalUrl,
                aesKey = ByteArray(0),
                codec = codec,
                bitrate = bitrate,
                totalSizeBytes = totalSizeBytes
            )
        }
    }

    /**
     * 📥 Загрузка фрагмента аудиопотока по HTTP Range
     */
    suspend fun fetchEncryptedRange(directUrl: String, startByte: Long, endByte: Long): ByteArray {
        val (_, response) = getExternalWithRedirects(
            initialUrl = directUrl,
            rangeHeader = "bytes=$startByte-$endByte"
        )
        if (response.status == HttpStatusCode.RequestedRangeNotSatisfiable) {
            return ByteArray(0)
        }
        if (response.status.value !in 200..299) {
            throw Exception("Ошибка загрузки диапазона аудио: HTTP ${response.status}")
        }
        val bytes = response.bodyAsBytes()
        if (response.status == HttpStatusCode.OK) {
            val expectedLen = (endByte - startByte + 1).coerceAtLeast(0L)
            if (startByte >= bytes.size) return ByteArray(0)
            if (bytes.size > expectedLen || startByte > 0L) {
                val from = startByte.toInt().coerceIn(0, bytes.size)
                val to = (endByte + 1L).coerceAtMost(bytes.size.toLong()).toInt().coerceAtLeast(from)
                return bytes.copyOfRange(from, to)
            }
        }
        return bytes
    }

    /**
     * 🖼️ Загрузка байтов изображения (обложки альбома, трека или плейлиста)
     */
    suspend fun fetchImageBytes(url: String): ByteArray? {
        return try {
            val cleanUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) "https://$url" else url
            client.get(cleanUrl) {
                // Avatars CDN can redirect http->https or across subdomains
                this.headers.remove(HttpHeaders.Authorization)
                timeout {
                    requestTimeoutMillis = 10_000
                    connectTimeoutMillis = 6_000
                    socketTimeoutMillis = 10_000
                }
            }.let { resp ->
                if (resp.status.value in 300..399) {
                    var redirectLocation = resp.headers[HttpHeaders.Location]
                    if (!redirectLocation.isNullOrBlank()) {
                        if (!redirectLocation.startsWith("http://") && !redirectLocation.startsWith("https://")) {
                            redirectLocation = "https://$redirectLocation"
                        }
                        val redirectResp = client.get(redirectLocation) {
                            timeout {
                                requestTimeoutMillis = 10_000
                                connectTimeoutMillis = 6_000
                                socketTimeoutMillis = 10_000
                            }
                        }
                        if (redirectResp.status.value in 200..299) {
                            redirectResp.bodyAsBytes()
                        } else {
                            null
                        }
                    } else {
                        resp.bodyAsBytes()
                    }
                } else if (resp.status.value in 200..299) {
                    resp.bodyAsBytes()
                } else {
                    println("MediaStreamClient: Не удалось загрузить изображение $cleanUrl (статус ${resp.status})")
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("MediaStreamClient: Ошибка загрузки изображения $url: ${e.message}")
            null
        }
    }

    /**
     * ⚡ Пакетное получение метаданных и ссылок прямого аудиопотока для списка треков (до 10 треков за раз)
     */
    suspend fun getBatchTrackDownloadInfo(
        trackIds: List<String>,
        quality: String = "1",
        customTimestamp: String? = null
    ): Map<String, BatchTrackDownloadInfo> {
        val limitedIds = trackIds.filter { it.isNotBlank() }.take(10)
        if (limitedIds.isEmpty()) return emptyMap()

        val timestamp = customTimestamp ?: (io.ktor.util.date.getTimeMillis() / 1000).toString()
        val param = limitedIds.joinToString(",")
        var batchUrl = if (quality == "3") balancedUrl(param, timestamp, batch = true)
        else context.trackSigner.signBatchUrl(param, quality, timestamp) ?: return emptyMap()

        if (batchUrl.contains("sign=")) {
            val urlParts = batchUrl.split("sign=")
            val baseUrl = urlParts[0]
            val sign = urlParts[1]
            val encodedSign = sign.replace("+", "%2B").replace("/", "%2F").replace("=", "%3D")
            batchUrl = "${baseUrl}sign=$encodedSign"
        }

        return try {
            val response: HttpResponse = client.get(batchUrl) {
                applyAuthHeaders()
                headers["x-yandex-music-client"] = musicClient(quality)
                header("x-yandex-music-without-invocation-info", "1")
            }

            if (response.status.value !in 200..299) {
                CoreLogger.e("MediaStreamClient", "Ошибка get-file-info/batch: ${response.status}")
                return emptyMap()
            }

            val rawJson = response.bodyAsText()
            val batchResponse = context.json.decodeFromString<BatchDownloadResponse>(rawJson)
            val resultMap = mutableMapOf<String, BatchTrackDownloadInfo>()
            for (item in batchResponse.downloadInfos) {
                resultMap[item.trackId] = item
                if (!item.realId.isNullOrBlank()) {
                    resultMap[item.realId] = item
                }
            }
            resultMap
        } catch (e: Throwable) {
            CoreLogger.e("MediaStreamClient", "Исключение при пакетном запросе ссылок: ${e.message}")
            emptyMap()
        }
    }

    /**
     * 📥 Загрузка аудиопотока трека по готовым пакетным метаданным
     */
    suspend fun downloadTrackAudioFromInfo(info: BatchTrackDownloadInfo): DownloadedTrackAudio {
        val streamBytes: ByteArray = client.get(info.url) {
            timeout {
                requestTimeoutMillis = 300_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }.bodyAsBytes()
        val processedAudio = decryptAesCtr(streamBytes, io.ktor.util.hex(info.key), ByteArray(16))
        return DownloadedTrackAudio(processedAudio, info.codec, info.bitrate)
    }

    /**
     * 📥 Потоковая загрузка и расшифровка аудиопотока по пакетным метаданным (без OOM на больших файлах)
     */
    suspend fun downloadTrackAudioFromInfoToSink(
        info: BatchTrackDownloadInfo,
        onStart: suspend (codecType: String, bitrate: Int?, contentLength: Long?) -> Boolean = { _, _, _ -> true },
        onChunk: suspend (decryptedBytes: ByteArray, length: Int) -> Unit
    ): DownloadedTrackStreamInfo = streamDecryptedAudio(
        url = info.url,
        hexKey = info.key,
        codecType = info.codec,
        bitrate = info.bitrate,
        onStart = onStart,
        onChunk = onChunk
    )

    companion object {
        internal fun detectExternalAudioCodec(
            headerBytes: ByteArray?,
            contentType: String?,
            url: String
        ): String {
            if (headerBytes != null && headerBytes.size >= 4) {
                val b0 = headerBytes[0].toInt() and 0xFF
                val b1 = headerBytes[1].toInt() and 0xFF
                val b2 = headerBytes[2].toInt() and 0xFF
                val b3 = headerBytes[3].toInt() and 0xFF
                // ID3 tag or MPEG ADTS sync frame
                if ((b0 == 0x49 && b1 == 0x44 && b2 == 0x33) || (b0 == 0xFF && (b1 and 0xE0) == 0xE0)) {
                    return "mp3"
                }
                // fLaC
                if (b0 == 0x66 && b1 == 0x4C && b2 == 0x61 && b3 == 0x43) {
                    return "flac"
                }
                // OggS
                if (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53) {
                    return "ogg"
                }
                // MP4/M4A ftyp box at offset 4..7
                if (headerBytes.size >= 8 &&
                    (headerBytes[4].toInt() and 0xFF) == 0x66 &&
                    (headerBytes[5].toInt() and 0xFF) == 0x74 &&
                    (headerBytes[6].toInt() and 0xFF) == 0x79 &&
                    (headerBytes[7].toInt() and 0xFF) == 0x70
                ) {
                    return "aac-mp4"
                }
            }

            val ct = contentType?.lowercase().orEmpty()
            when {
                ct.contains("flac") -> return "flac"
                ct.contains("mp4") || ct.contains("m4a") || ct.contains("aac") -> return "aac-mp4"
                ct.contains("ogg") || ct.contains("opus") -> return "ogg"
                ct.contains("mpeg") || ct.contains("mp3") -> return "mp3"
            }

            val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                cleanPath.endsWith(".flac") -> "flac"
                cleanPath.endsWith(".m4a") || cleanPath.endsWith(".mp4") || cleanPath.endsWith(".aac") -> "aac-mp4"
                cleanPath.endsWith(".ogg") || cleanPath.endsWith(".opus") -> "ogg"
                else -> "mp3"
            }
        }

        internal fun estimateBitrateKbps(sizeBytes: Long, durationMs: Long?): Int? {
            if (sizeBytes <= 0L || durationMs == null || durationMs <= 0L) return null
            val kbps = ((sizeBytes * 8L) / durationMs).toInt()
            return if (kbps in 32..5000) kbps else null
        }
    }
}
