package io.github.audiz.api

import io.github.audiz.core.HmacSha256
import io.github.audiz.models.LrcParser
import io.github.audiz.models.LyricLine
import io.github.audiz.models.LyricsSource
import io.github.audiz.models.TrackLyrics
import io.github.audiz.models.isLocalTrackId
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

@Serializable
data class LrcLibRecord(
    val id: Long = 0L,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val hasWordSync: Boolean = false,
    val lyricsfile: String? = null,
    val syncedLyrics: String? = null,
)

@Serializable
private data class YandexLyricsInfoResponse(
    val result: YandexLyricsInfoResult? = null,
)

@Serializable
private data class YandexLyricsInfoResult(
    val downloadUrl: String? = null,
)

@Serializable
private data class YandexSupplementResponse(
    val result: YandexSupplementResult? = null,
)

@Serializable
private data class YandexSupplementResult(
    val lyrics: YandexSupplementLyrics? = null,
)

@Serializable
private data class YandexSupplementLyrics(
    val lyrics: String? = null,
    val fullLyrics: String? = null,
)

@Serializable
internal data class KpoeLyricsResponse(
    val type: String? = null,
    val lyrics: List<KpoeLyricItem> = emptyList(),
)

@Serializable
internal data class KpoeLyricItem(
    val time: Long? = null,
    val text: String? = null,
)

@Serializable
private data class KuGouSearchResponse(
    val candidates: List<KuGouCandidate> = emptyList(),
)

@Serializable
private data class KuGouCandidate(
    val id: String = "",
    val accesskey: String = "",
    val duration: Long = 0L,
)

@Serializable
private data class KuGouDownloadResponse(
    val content: String? = null,
)

@Serializable
private data class LyricsOvhResponse(
    val lyrics: String? = null,
)

/**
 * 🎤 Клиент загрузки текстов песен с каскадом резервных источников:
 * Word-synced lyrics take precedence over line-synced network results.
 * Local LRC is preferred over unsynchronized network lyrics.
 */
class LyricsClient(
    private val context: ApiSessionContext,
    private val fckCensorRegistry: FckCensorRegistry = FckCensorRegistry()
) {
    private val client get() = context.client
    private val json get() = context.json

    suspend fun fetchLyrics(
        trackKey: String,
        trackId: String?,
        title: String,
        artist: String,
        album: String? = null,
        durationMs: Long = 0L,
        localLrcText: String? = null
    ): TrackLyrics? {
        var lineSyncedFallback: TrackLyrics? = null

        fun preferWordSync(lyrics: TrackLyrics): TrackLyrics? {
            if (lyrics.lines.any { it.words.isNotEmpty() }) return lyrics
            if (lineSyncedFallback == null) lineSyncedFallback = lyrics
            return null
        }

        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank()) return localLyrics(trackKey, localLrcText)

        val cleanTrackId = trackId?.takeIf { !isLocalTrackId(it) }?.substringBefore(":")?.trim()
        val isSyntheticTrack = io.github.audiz.models.FckCensorDatabase.isSyntheticTrackId(cleanTrackId)
        val yandexTrackId = cleanTrackId?.takeIf { it.isNotBlank() && !isSyntheticTrack && context.getAuthHeader() != null }
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0) else null

        // 1.5. Тексты песен из базы FkCensorData (__fckCensor.lyrics)
        var fckPlainFallback: TrackLyrics? = null
        val fckLyricsUrl = cleanTrackId?.let { fckCensorRegistry.getTrackLyricsUrl(it) }
        if (!fckLyricsUrl.isNullOrBlank()) {
            val fckLyrics = fetchFckCensorLyrics(trackKey, fckLyricsUrl)
            if (fckLyrics != null) {
                if (fckLyrics.isSynced) {
                    preferWordSync(fckLyrics)?.let { return it }
                } else {
                    fckPlainFallback = fckLyrics
                }
            }
        }

        // 2. Официальный синхронизированный текст Яндекс Музыки (/tracks/{id}/lyrics?format=LRC)
        if (yandexTrackId != null) {
            fetchYandexOfficialLyrics(
                trackKey = trackKey,
                cleanTrackId = yandexTrackId,
                durationMs = durationMs,
                format = "LRC"
            )?.let(::preferWordSync)?.let { return it }
        }

        // 3. LRCLIB (/api/get и /api/search) — синхронизированный текст или plain-фолбэк
        var lrcLibPlainFallback: LrcLibRecord? = null
        val exactRecord = fetchLrcLibGet(cleanTitle, cleanArtist, album, durationSec)
        if (exactRecord != null) {
            toSyncedTrackLyrics(trackKey, exactRecord)?.let(::preferWordSync)?.let { return it }
            if (!exactRecord.plainLyrics.isNullOrBlank() || exactRecord.instrumental) {
                lrcLibPlainFallback = exactRecord
            }
        }

        val strippedTitle = cleanTrackTitleForLyrics(cleanTitle)
        val primaryArtist = cleanArtistForLyrics(cleanArtist)
        val searchQueries = buildList {
            add(cleanTitle to cleanArtist)
            if (!strippedTitle.equals(cleanTitle, ignoreCase = true) ||
                !primaryArtist.equals(cleanArtist, ignoreCase = true)
            ) {
                add(strippedTitle to primaryArtist)
            }
        }

        for ((qTitle, qArtist) in searchQueries) {
            if (qTitle.isBlank()) continue
            val candidates = fetchLrcLibSearch(title = qTitle, artist = qArtist)
            pickBestLrcLibMatch(candidates.filter { it.hasWordSync }, qTitle, qArtist, durationSec)
                ?.let { toSyncedTrackLyrics(trackKey, it) }
                ?.takeIf { it.lines.any { line -> line.words.isNotEmpty() } }
                ?.let { return it }
            val best = pickBestLrcLibMatch(candidates, qTitle, qArtist, durationSec)
            if (best != null) {
                toSyncedTrackLyrics(trackKey, best)?.let(::preferWordSync)?.let { return it }
                if (lrcLibPlainFallback == null && (!best.plainLyrics.isNullOrBlank() || best.instrumental)) {
                    lrcLibPlainFallback = best
                }
            }
        }

        // Широкий поиск LRCLIB по строке ?q= (если предыдущие запросы не дали синхронизации)
        val broadQuery = listOf(primaryArtist, strippedTitle).filter { it.isNotBlank() }.joinToString(" ")
        if (broadQuery.isNotBlank()) {
            val broadCandidates = fetchLrcLibBroadSearch(broadQuery)
            pickBestLrcLibMatch(broadCandidates.filter { it.hasWordSync }, strippedTitle, primaryArtist, durationSec)
                ?.let { toSyncedTrackLyrics(trackKey, it) }
                ?.takeIf { it.lines.any { line -> line.words.isNotEmpty() } }
                ?.let { return it }
            val bestBroad = pickBestLrcLibMatch(broadCandidates, strippedTitle, primaryArtist, durationSec)
            if (bestBroad != null) {
                toSyncedTrackLyrics(trackKey, bestBroad)?.let(::preferWordSync)?.let { return it }
                if (lrcLibPlainFallback == null && (!bestBroad.plainLyrics.isNullOrBlank() || bestBroad.instrumental)) {
                    lrcLibPlainFallback = bestBroad
                }
            }
        }

        fetchLrcLibGet(cleanTitle, cleanArtist, album, null, "https://api.amll.dev/v1/lrclib/get")
            ?.takeIf { it.trackName.equals(cleanTitle, true) && it.artistName.equals(cleanArtist, true) }
            ?.let { toSyncedTrackLyrics(trackKey, it, LyricsSource.AMLL_SYNC) }
            ?.let(::preferWordSync)?.let { return it }

        lineSyncedFallback?.let { return it }

        // 4. LrcMux / KPoe (возвращает как синхронизированный, так и обычный текст, напр. из Deezer/YTM)
        var lrcMuxPlainFallback: TrackLyrics? = null
        val lrcMuxResult = fetchLrcMuxLyrics(
            trackKey = trackKey,
            title = strippedTitle,
            artist = primaryArtist,
            album = album,
            durationSec = durationSec
        )
        if (lrcMuxResult != null) {
            if (lrcMuxResult.isSynced) return lrcMuxResult
            lrcMuxPlainFallback = lrcMuxResult
        }

        // 5. KuGou (синхронизированные LRC)
        fetchKuGouLyrics(
            trackKey = trackKey,
            title = strippedTitle,
            artist = primaryArtist,
            durationMs = durationMs
        )?.let { return it }

        localLyrics(trackKey, localLrcText)?.let { return it }

        // 6a. Обычный текст из базы FkCensorData (.txt), если нигде не нашлась синхронизация
        if (fckPlainFallback != null) {
            return fckPlainFallback
        }

        // 6b. Яндекс Музыка — официальный обычный текст (/tracks/{id}/lyrics?format=TEXT)
        if (yandexTrackId != null) {
            fetchYandexOfficialLyrics(
                trackKey = trackKey,
                cleanTrackId = yandexTrackId,
                durationMs = durationMs,
                format = "TEXT"
            )?.let { return it }

            // 6b. Старый эндпоинт Яндекс Музыки (/tracks/{id}/supplement)
            fetchYandexSupplementLyrics(trackKey, yandexTrackId)?.let { return it }
        }

        // 6c. Несинхронизированный текст LrcMux (без доп. сетевого запроса)
        if (lrcMuxPlainFallback != null) {
            return lrcMuxPlainFallback
        }

        // 6d. Несинхронизированный текст LRCLIB или отметка «Инструментал»
        val fallback = lrcLibPlainFallback
        if (fallback != null) {
            val plain = fallback.plainLyrics
            if (!plain.isNullOrBlank()) {
                val lines = LrcParser.parsePlainLyrics(plain)
                if (lines.isNotEmpty()) {
                    return TrackLyrics(
                        trackKey = trackKey,
                        lines = lines,
                        isSynced = false,
                        source = LyricsSource.LRCLIB_PLAIN
                    )
                }
            } else if (fallback.instrumental) {
                return TrackLyrics(
                    trackKey = trackKey,
                    lines = emptyList(),
                    isSynced = false,
                    source = LyricsSource.LRCLIB_PLAIN,
                    isInstrumental = true
                )
            }
        }

        // 6e. Запасной источник обычного текста — Lyrics.ovh
        if (primaryArtist.isNotBlank() && strippedTitle.isNotBlank()) {
            fetchLyricsOvh(trackKey, primaryArtist, strippedTitle)?.let { return it }
        }

        return null
    }

    private fun localLyrics(trackKey: String, localLrcText: String?): TrackLyrics? {
        if (!localLrcText.isNullOrBlank()) {
            val lrcLines = LrcParser.parseLrc(localLrcText)
            if (lrcLines.isNotEmpty()) {
                return TrackLyrics(
                    trackKey = trackKey,
                    lines = lrcLines,
                    isSynced = true,
                    source = LyricsSource.LOCAL_LRC
                )
            }
            val plainLines = LrcParser.parsePlainLyrics(localLrcText)
            if (plainLines.isNotEmpty()) {
                return TrackLyrics(
                    trackKey = trackKey,
                    lines = plainLines,
                    isSynced = false,
                    source = LyricsSource.LOCAL_LRC
                )
            }
        }
        return null
    }

    private fun toSyncedTrackLyrics(trackKey: String, record: LrcLibRecord, source: LyricsSource = LyricsSource.LRCLIB_SYNC): TrackLyrics? {
        if (record.hasWordSync && record.lyricsfile != null) {
            parseLyricsfile(record.lyricsfile)?.let { return TrackLyrics(trackKey, it, true, source) }
        }
        val syncedRaw = record.syncedLyrics?.takeIf { it.isNotBlank() } ?: return null
        val lines = LrcParser.parseLrc(syncedRaw)
        if (lines.isEmpty()) return null
        return TrackLyrics(
            trackKey = trackKey,
            lines = lines,
            isSynced = true,
            source = source
        )
    }

    private suspend fun fetchLrcLibGet(
        title: String,
        artist: String,
        album: String?,
        durationSec: Double?,
        endpoint: String = LRCLIB_GET_URL
    ): LrcLibRecord? {
        if (artist.isBlank()) return null
        return try {
            val response: HttpResponse = client.get(endpoint) {
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                parameter("track_name", title)
                parameter("artist_name", artist)
                if (!album.isNullOrBlank()) {
                    parameter("album_name", album.trim())
                }
                if (durationSec != null && durationSec > 1.0) {
                    parameter("duration", durationSec.toInt())
                }
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status != HttpStatusCode.OK) return null
            json.decodeFromString(LrcLibRecord.serializer(), response.bodyAsText())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchLrcLibSearch(
        title: String,
        artist: String
    ): List<LrcLibRecord> {
        return try {
            val response: HttpResponse = client.get(LRCLIB_SEARCH_URL) {
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                parameter("track_name", title)
                if (artist.isNotBlank()) {
                    parameter("artist_name", artist)
                }
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status != HttpStatusCode.OK) return emptyList()
            json.decodeFromString(ListSerializer(LrcLibRecord.serializer()), response.bodyAsText())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun fetchFckCensorLyrics(
        trackKey: String,
        lyricsUrl: String
    ): TrackLyrics? {
        return try {
            val response: HttpResponse = client.get(lyricsUrl) {
                headers.remove(HttpHeaders.Authorization)
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status.value !in 200..299) return null
            val rawText = response.bodyAsText().trim()
            if (rawText.isBlank()) return null

            val pathWithoutQuery = lyricsUrl.substringBefore('?').lowercase()
            if (pathWithoutQuery.endsWith(".lrc") || LrcParser.looksLikeLrc(rawText)) {
                val synced = LrcParser.parseLrc(rawText)
                if (synced.isNotEmpty()) {
                    return TrackLyrics(
                        trackKey = trackKey,
                        lines = synced,
                        isSynced = true,
                        source = LyricsSource.FCK_CENSOR_SYNC
                    )
                }
            }
            val plain = LrcParser.parsePlainLyrics(rawText)
            if (plain.isEmpty()) return null
            TrackLyrics(
                trackKey = trackKey,
                lines = plain,
                isSynced = false,
                source = LyricsSource.FCK_CENSOR_PLAIN
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchLrcLibBroadSearch(query: String): List<LrcLibRecord> {
        return try {
            val response: HttpResponse = client.get(LRCLIB_SEARCH_URL) {
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                parameter("q", query)
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status != HttpStatusCode.OK) return emptyList()
            json.decodeFromString(ListSerializer(LrcLibRecord.serializer()), response.bodyAsText())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun fetchYandexOfficialLyrics(
        trackKey: String,
        cleanTrackId: String,
        durationMs: Long,
        format: String
    ): TrackLyrics? {
        return try {
            val timestampSec = getTimeMillis() / 1000L
            val sign = buildYandexLyricsSign(cleanTrackId, timestampSec)
            val response: HttpResponse = client.get("https://api.music.yandex.net/tracks/$cleanTrackId/lyrics") {
                with(context) { applyAuthHeaders() }
                parameter("format", format)
                parameter("timeStamp", timestampSec)
                parameter("sign", sign)
                if (durationMs > 0L) {
                    parameter("durationMs", durationMs)
                }
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status.value !in 200..299) return null
            val info = json.decodeFromString(YandexLyricsInfoResponse.serializer(), response.bodyAsText())
            val downloadUrl = info.result?.downloadUrl?.takeIf { it.isNotBlank() } ?: return null

            // Скачиваем текст без OAuth-заголовков Яндекса (подписанный S3 URL)
            val textResp: HttpResponse = client.get(downloadUrl) {
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (textResp.status.value !in 200..299) return null
            val rawText = textResp.bodyAsText().trim()
            if (rawText.isBlank()) return null

            if (format.equals("LRC", ignoreCase = true) || LrcParser.looksLikeLrc(rawText)) {
                val synced = LrcParser.parseLrc(rawText)
                if (synced.isNotEmpty()) {
                    return TrackLyrics(
                        trackKey = trackKey,
                        lines = synced,
                        isSynced = true,
                        source = LyricsSource.YANDEX_SYNC
                    )
                }
            }
            val plain = LrcParser.parsePlainLyrics(rawText)
            if (plain.isEmpty()) return null
            TrackLyrics(
                trackKey = trackKey,
                lines = plain,
                isSynced = false,
                source = LyricsSource.YANDEX_PLAIN
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchYandexSupplementLyrics(
        trackKey: String,
        cleanTrackId: String
    ): TrackLyrics? {
        return try {
            val response: HttpResponse = client.get("https://api.music.yandex.ru/tracks/$cleanTrackId/supplement") {
                with(context) { applyAuthHeaders() }
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status.value !in 200..299) return null
            val parsed = json.decodeFromString(YandexSupplementResponse.serializer(), response.bodyAsText())
            val lyricsObj = parsed.result?.lyrics ?: return null
            val rawText = (lyricsObj.fullLyrics ?: lyricsObj.lyrics)?.trim().orEmpty()
            if (rawText.isBlank()) return null

            if (LrcParser.looksLikeLrc(rawText)) {
                val synced = LrcParser.parseLrc(rawText)
                if (synced.isNotEmpty()) {
                    return TrackLyrics(
                        trackKey = trackKey,
                        lines = synced,
                        isSynced = true,
                        source = LyricsSource.YANDEX_SYNC
                    )
                }
            }
            val plain = LrcParser.parsePlainLyrics(rawText)
            if (plain.isEmpty()) return null
            TrackLyrics(
                trackKey = trackKey,
                lines = plain,
                isSynced = false,
                source = LyricsSource.YANDEX_PLAIN
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchLrcMuxLyrics(
        trackKey: String,
        title: String,
        artist: String,
        album: String?,
        durationSec: Double?
    ): TrackLyrics? {
        if (title.isBlank()) return null
        return try {
            val response: HttpResponse = client.get(LRCMUX_KPOE_URL) {
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                parameter("title", title)
                if (artist.isNotBlank()) {
                    parameter("artist", artist)
                }
                if (!album.isNullOrBlank()) {
                    parameter("album", album.trim())
                }
                if (durationSec != null && durationSec > 1.0) {
                    parameter("duration", durationSec.toInt())
                }
                timeout {
                    requestTimeoutMillis = 6_000
                    connectTimeoutMillis = 4_000
                    socketTimeoutMillis = 6_000
                }
            }
            if (response.status != HttpStatusCode.OK) return null
            parseKpoeResponse(trackKey, response.bodyAsText(), json)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchKuGouLyrics(
        trackKey: String,
        title: String,
        artist: String,
        durationMs: Long
    ): TrackLyrics? {
        val keyword = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ")
        if (keyword.isBlank()) return null
        return try {
            val searchResp: HttpResponse = client.get(KUGOU_SEARCH_URL) {
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                parameter("ver", 1)
                parameter("man", "yes")
                parameter("client", "mobi")
                parameter("keyword", keyword)
                if (durationMs > 0L) {
                    parameter("duration", durationMs)
                }
                timeout {
                    requestTimeoutMillis = 5_000
                    connectTimeoutMillis = 3_500
                    socketTimeoutMillis = 5_000
                }
            }
            if (searchResp.status != HttpStatusCode.OK) return null
            val parsedSearch = json.decodeFromString(KuGouSearchResponse.serializer(), searchResp.bodyAsText())
            val candidate = parsedSearch.candidates.firstOrNull { cand ->
                cand.id.isNotBlank() && cand.accesskey.isNotBlank() &&
                    (durationMs <= 0L || cand.duration <= 0L || abs(cand.duration - durationMs) <= 15_000L)
            } ?: return null

            val dlResp: HttpResponse = client.get(KUGOU_DOWNLOAD_URL) {
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                parameter("ver", 1)
                parameter("client", "pc")
                parameter("id", candidate.id)
                parameter("accesskey", candidate.accesskey)
                parameter("fmt", "lrc")
                parameter("charset", "utf8")
                timeout {
                    requestTimeoutMillis = 5_000
                    connectTimeoutMillis = 3_500
                    socketTimeoutMillis = 5_000
                }
            }
            if (dlResp.status != HttpStatusCode.OK) return null
            val dl = json.decodeFromString(KuGouDownloadResponse.serializer(), dlResp.bodyAsText())
            val content = dl.content?.takeIf { it.isNotBlank() } ?: return null
            val lines = decodeKuGouLrcContent(content)
            if (lines.isEmpty()) return null
            TrackLyrics(
                trackKey = trackKey,
                lines = lines,
                isSynced = true,
                source = LyricsSource.KUGOU_SYNC
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchLyricsOvh(
        trackKey: String,
        artist: String,
        title: String
    ): TrackLyrics? {
        return try {
            val response: HttpResponse = client.get(LYRICS_OVH_BASE_URL) {
                url {
                    appendPathSegments(artist, title)
                }
                header(HttpHeaders.UserAgent, EXTERNAL_USER_AGENT)
                timeout {
                    requestTimeoutMillis = 5_000
                    connectTimeoutMillis = 3_500
                    socketTimeoutMillis = 5_000
                }
            }
            if (response.status != HttpStatusCode.OK) return null
            val parsed = json.decodeFromString(LyricsOvhResponse.serializer(), response.bodyAsText())
            val raw = parsed.lyrics?.takeIf { it.isNotBlank() } ?: return null
            val lines = LrcParser.parsePlainLyrics(raw)
            if (lines.isEmpty()) return null
            TrackLyrics(
                trackKey = trackKey,
                lines = lines,
                isSynced = false,
                source = LyricsSource.LYRICS_OVH_PLAIN
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val EXTERNAL_USER_AGENT = "Omni/1.0 (https://github.com/flashpoint563-del/YamSync-Omni)"
        private const val YANDEX_LYRICS_SIGN_KEY = "p93jhgh689SBReK6ghtw62"
        private const val LRCLIB_GET_URL = "https://lrclib.net/api/get"
        private const val LRCLIB_SEARCH_URL = "https://lrclib.net/api/search"
        private const val LRCMUX_KPOE_URL = "https://api.lrcmux.dev/compat/kpoe/v2/lyrics/get"
        private const val KUGOU_SEARCH_URL = "https://krcs.kugou.com/search"
        private const val KUGOU_DOWNLOAD_URL = "https://lyrics.kugou.com/download"
        private const val LYRICS_OVH_BASE_URL = "https://api.lyrics.ovh/v1"

        private val FEAT_PARENS_REGEX = Regex("""\s*[\[(](?:feat\.?|ft\.?|featuring|with)\s+[^)\]]+[)\]]""", RegexOption.IGNORE_CASE)
        private val EDITION_PARENS_REGEX = Regex("""\s*[\[(](?:remaster(?:ed)?|explicit|deluxe|bonus track|radio edit|clean|dirty|single version|album version)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
        private val DASH_REMASTER_REGEX = Regex("""\s+-\s+(?:remaster(?:ed)?|radio edit|single version).*$""", RegexOption.IGNORE_CASE)
        private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|&|feat\.?|ft\.?|×|x\s+)\s*""", RegexOption.IGNORE_CASE)

        @OptIn(ExperimentalEncodingApi::class)
        fun buildYandexLyricsSign(trackId: String, timestampSec: Long): String {
            val digest = HmacSha256.sign(YANDEX_LYRICS_SIGN_KEY, "$trackId$timestampSec")
            return Base64.encode(digest)
        }

        @OptIn(ExperimentalEncodingApi::class)
        fun decodeKuGouLrcContent(base64Content: String): List<LyricLine> {
            return try {
                val decoded = Base64.decode(base64Content.trim()).decodeToString()
                LrcParser.parseLrc(decoded)
            } catch (_: Throwable) {
                emptyList()
            }
        }

        fun parseKpoeResponse(
            trackKey: String,
            jsonText: String,
            json: kotlinx.serialization.json.Json = kotlinx.serialization.json.Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
            }
        ): TrackLyrics? {
            return try {
                val parsed = json.decodeFromString(KpoeLyricsResponse.serializer(), jsonText)
                if (parsed.lyrics.isEmpty()) return null
                val typeLower = parsed.type?.trim()?.lowercase().orEmpty()
                val supportsSync = typeLower == "line" || typeLower == "word"
                if (supportsSync) {
                    val synced = parsed.lyrics.mapNotNull { item ->
                        val t = item.time
                        val txt = item.text?.trim().orEmpty()
                        if (t != null && t >= 0L && txt.isNotEmpty()) {
                            LyricLine(timeMs = t, text = txt)
                        } else {
                            null
                        }
                    }.sortedBy { it.timeMs }
                    if (synced.isNotEmpty()) {
                        return TrackLyrics(
                            trackKey = trackKey,
                            lines = synced,
                            isSynced = true,
                            source = LyricsSource.LRCMUX_SYNC
                        )
                    }
                }
                val plainRaw = parsed.lyrics.joinToString("\n") { it.text.orEmpty() }
                val plain = LrcParser.parsePlainLyrics(plainRaw)
                if (plain.isEmpty()) return null
                TrackLyrics(
                    trackKey = trackKey,
                    lines = plain,
                    isSynced = false,
                    source = LyricsSource.LRCMUX_PLAIN
                )
            } catch (_: Throwable) {
                null
            }
        }

        fun cleanTrackTitleForLyrics(title: String): String {
            return title
                .replace(FEAT_PARENS_REGEX, "")
                .replace(EDITION_PARENS_REGEX, "")
                .replace(DASH_REMASTER_REGEX, "")
                .trim()
                .ifBlank { title.trim() }
        }

        fun cleanArtistForLyrics(artist: String): String {
            val trimmed = artist.trim()
            if (trimmed.isBlank()) return ""
            val primary = trimmed.split(ARTIST_SPLIT_REGEX, limit = 2).firstOrNull()?.trim()
            return if (!primary.isNullOrBlank()) primary else trimmed
        }

        fun pickBestLrcLibMatch(
            candidates: List<LrcLibRecord>,
            targetTitle: String,
            targetArtist: String,
            durationSec: Double?
        ): LrcLibRecord? {
            if (candidates.isEmpty()) return null
            val normTitle = targetTitle.trim().lowercase()
            val normArtist = targetArtist.trim().lowercase()

            return candidates
                .asSequence()
                .filter { record ->
                    val recTitle = record.trackName?.trim()?.lowercase().orEmpty()
                    val recArtist = record.artistName?.trim()?.lowercase().orEmpty()
                    val titleMatches = recTitle.isNotEmpty() &&
                        (recTitle == normTitle || recTitle.contains(normTitle) || normTitle.contains(recTitle))
                    val artistMatches = normArtist.isEmpty() ||
                        (recArtist.isNotEmpty() && (recArtist == normArtist || recArtist.contains(normArtist) || normArtist.contains(recArtist)))
                    val durationOk = if (durationSec != null && durationSec > 5.0 && record.duration != null && record.duration > 5.0) {
                        abs(record.duration - durationSec) <= 15.0
                    } else {
                        true
                    }
                    titleMatches && artistMatches && durationOk
                }
                .maxByOrNull { record ->
                    var score = 0
                    if (!record.syncedLyrics.isNullOrBlank()) score += 100
                    else if (!record.plainLyrics.isNullOrBlank()) score += 30
                    else if (record.instrumental) score += 10

                    val recTitle = record.trackName?.trim()?.lowercase().orEmpty()
                    val recArtist = record.artistName?.trim()?.lowercase().orEmpty()
                    if (recTitle == normTitle) score += 40
                    else if (recTitle.contains(normTitle) || normTitle.contains(recTitle)) score += 20

                    if (normArtist.isNotBlank()) {
                        if (recArtist == normArtist) score += 40
                        else if (recArtist.contains(normArtist) || normArtist.contains(recArtist)) score += 20
                    }

                    if (durationSec != null && record.duration != null) {
                        val diff = abs(record.duration - durationSec)
                        score += when {
                            diff <= 2.0 -> 30
                            diff <= 5.0 -> 15
                            else -> 0
                        }
                    }
                    score
                }
        }
    }
}
