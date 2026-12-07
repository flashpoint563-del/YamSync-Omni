package io.github.audiz.api

import io.github.audiz.core.CoreLogger
import io.github.audiz.models.FCK_CENSOR_CLIENT_VERSION
import io.github.audiz.models.FCK_CENSOR_DEFAULT_LIST_URL
import io.github.audiz.models.FckCensorDatabase
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException

data class FckCensorFetchResult(
    val rawJson: String,
    val database: FckCensorDatabase
)

/**
 * HTTP-клиент загрузки и разбора удалённой базы подмен FckCensor (list_v2.json).
 */
class FckCensorClient(
    private val context: ApiSessionContext,
    val listUrl: String = FCK_CENSOR_DEFAULT_LIST_URL,
    private val clientVersion: String = FCK_CENSOR_CLIENT_VERSION
) {
    suspend fun fetchRemoteList(overrideUrl: String? = null): FckCensorFetchResult {
        val initialUrl = (overrideUrl?.takeIf { it.isNotBlank() } ?: listUrl).trim()
        val response = getWithRedirects(initialUrl)
        if (response.status.value !in 200..299) {
            throw IllegalStateException("FckCensor list fetch failed: HTTP ${response.status.value}")
        }
        val rawJson = response.bodyAsText()
        if (rawJson.isBlank()) {
            throw IllegalStateException("FckCensor list response is empty")
        }
        val database = FckCensorDatabase.parseListV2(rawJson, clientVersion = clientVersion)
        CoreLogger.i(
            "FckCensorClient",
            "Loaded list_v2: tracks=${database.tracksCount}, albums=${database.albumsCount}, artists=${database.artistsCount}, audio=${database.audioReplacementsCount}"
        )
        return FckCensorFetchResult(rawJson = rawJson, database = database)
    }

    private suspend fun getWithRedirects(initialUrl: String, maxRedirects: Int = 5): HttpResponse {
        var currentUrl = initialUrl
        var redirectsLeft = maxRedirects
        while (true) {
            val response = try {
                context.client.get(currentUrl) {
                    headers.remove(HttpHeaders.Authorization)
                    header(HttpHeaders.Accept, "application/json")
                    timeout {
                        requestTimeoutMillis = 15_000
                        connectTimeoutMillis = 10_000
                        socketTimeoutMillis = 15_000
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
            if (response.status.value in 300..399 && redirectsLeft > 0) {
                val location = response.headers[HttpHeaders.Location]?.trim()
                if (!location.isNullOrBlank()) {
                    currentUrl = resolveRedirectUrl(currentUrl, location)
                    redirectsLeft--
                    continue
                }
            }
            return response
        }
    }

    companion object {
        internal fun resolveRedirectUrl(baseUrl: String, location: String): String {
            if (location.startsWith("http://", ignoreCase = true) || location.startsWith("https://", ignoreCase = true)) {
                return location
            }
            if (location.startsWith("//")) {
                val scheme = baseUrl.substringBefore("://", "https")
                return "$scheme:$location"
            }
            val schemeEnd = baseUrl.indexOf("://")
            if (schemeEnd < 0) return "https://${location.trimStart('/')}"
            val hostStart = schemeEnd + 3
            val pathStart = baseUrl.indexOf('/', hostStart)
            val origin = if (pathStart >= 0) baseUrl.substring(0, pathStart) else baseUrl
            return if (location.startsWith("/")) {
                "$origin$location"
            } else {
                val baseDir = baseUrl.substringBeforeLast('/')
                "$baseDir/$location"
            }
        }
    }
}
