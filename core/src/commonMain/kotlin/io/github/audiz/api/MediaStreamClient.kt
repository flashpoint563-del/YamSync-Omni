package io.github.audiz.api

import io.github.audiz.core.CoreLogger
import io.github.audiz.core.ParsedTrackInfo
import io.github.audiz.core.parseTrackDownloadInfo
import io.github.audiz.models.BatchDownloadResponse
import io.github.audiz.models.BatchTrackDownloadInfo
import io.github.audiz.models.DownloadedTrackAudio
import io.github.audiz.models.DownloadedTrackStreamInfo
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
    private val context: ApiSessionContext
) {
    private val client get() = context.client

    private fun HttpRequestBuilder.applyAuthHeaders() {
        with(context) { applyAuthHeaders() }
    }

    private suspend fun fetchParsedDownloadInfo(
        trackId: String,
        quality: String,
        customTimestamp: String?
    ): Pair<ParsedTrackInfo, Int?> {
        val timestamp = customTimestamp ?: (io.ktor.util.date.getTimeMillis() / 1000).toString()

        var fileInfoUrl = context.trackSigner.signTrackUrl(trackId, quality, timestamp)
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
            headers["x-yandex-music-client"] = "YandexMusicWebNext/1.0.0"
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

        return parsedInfo to bitrate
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
            val (parsedInfo, bitrate) = fetchParsedDownloadInfo(trackId, quality, customTimestamp)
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
            val (parsedInfo, bitrate) = fetchParsedDownloadInfo(trackId, quality, customTimestamp)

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
        val timestamp = customTimestamp ?: (io.ktor.util.date.getTimeMillis() / 1000).toString()
        var fileInfoUrl = context.trackSigner.signTrackUrl(trackId, quality, timestamp)
            ?: throw Exception("Не удалось получить ссылку на поток")

        if (fileInfoUrl.contains("sign=")) {
            val urlParts = fileInfoUrl.split("sign=")
            val baseUrl = urlParts[0]
            val sign = urlParts[1]
            val encodedSign = sign.replace("+", "%2B").replace("/", "%2F").replace("=", "%3D")
            fileInfoUrl = "${baseUrl}sign=$encodedSign"
        }

        val response: HttpResponse = client.get(fileInfoUrl) {
            applyAuthHeaders()
            headers["x-yandex-music-client"] = "YandexMusicWebNext/1.0.0"
            header("x-yandex-music-without-invocation-info", "1")
        }

        val rawJsonText = response.bodyAsText()
        val parsedInfo = parseTrackDownloadInfo(rawJsonText)
            ?: throw Exception("Не удалось распарсить JSON метаданных скачивания трека")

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
        } catch (_: Exception) {}

        if (bitrate == null && parsedInfo.type.contains("-")) {
            val candidate = parsedInfo.type.substringAfter("-").substringBefore("-").toIntOrNull()
            if (candidate != null && candidate in 32..1000) {
                bitrate = candidate
            }
        }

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

    /**
     * 📥 Загрузка фрагмента аудиопотока по HTTP Range
     */
    suspend fun fetchEncryptedRange(directUrl: String, startByte: Long, endByte: Long): ByteArray {
        return client.get(directUrl) {
            header("Range", "bytes=$startByte-$endByte")
        }.bodyAsBytes()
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
        var batchUrl = context.trackSigner.signBatchUrl(param, quality, timestamp) ?: return emptyMap()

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
                headers["x-yandex-music-client"] = "YandexMusicWebNext/1.0.0"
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
}
