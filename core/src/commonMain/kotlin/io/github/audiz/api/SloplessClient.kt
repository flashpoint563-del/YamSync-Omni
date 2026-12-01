package io.github.audiz.api

import io.github.audiz.models.SloplessArtistData
import io.github.audiz.models.SloplessLookupResult
import io.github.audiz.models.SloplessPolicy
import io.github.audiz.models.SloplessTrackData
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException

/**
 * Клиент публичного API Slopless (https://slopless.art) для определения
 * треков и исполнителей, сгенерированных с помощью ИИ.
 */
class SloplessClient(
    private val context: ApiSessionContext,
    private val baseUrl: String = DEFAULT_BASE_URL
) {
    private val client get() = context.client
    private val json get() = context.json

    suspend fun getArtist(artistId: String): SloplessLookupResult<SloplessArtistData> {
        val cleanId = SloplessPolicy.normalizeYandexNumericId(artistId)
            ?: return SloplessLookupResult.NotFound
        return fetchJson("$baseUrl/api/artist/$cleanId") { body ->
            json.decodeFromString(SloplessArtistData.serializer(), body)
        }
    }

    suspend fun getTrack(trackId: String): SloplessLookupResult<SloplessTrackData> {
        val cleanId = SloplessPolicy.normalizeYandexNumericId(trackId)
            ?: return SloplessLookupResult.NotFound
        return fetchJson("$baseUrl/api/track/$cleanId") { body ->
            json.decodeFromString(SloplessTrackData.serializer(), body)
        }
    }

    private suspend inline fun <T> fetchJson(
        url: String,
        decode: (String) -> T
    ): SloplessLookupResult<T> {
        return try {
            val response = client.get(url) {
                header(HttpHeaders.Accept, "application/json")
                timeout {
                    connectTimeoutMillis = 4_000L
                    requestTimeoutMillis = 5_000L
                    socketTimeoutMillis = 5_000L
                }
            }
            when {
                response.status == HttpStatusCode.OK -> {
                    val body = response.bodyAsText()
                    if (body.isBlank()) {
                        SloplessLookupResult.NotFound
                    } else {
                        SloplessLookupResult.Found(decode(body))
                    }
                }
                response.status == HttpStatusCode.NotFound -> SloplessLookupResult.NotFound
                else -> SloplessLookupResult.NetworkError
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            SloplessLookupResult.NetworkError
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://slopless.art"
    }
}
