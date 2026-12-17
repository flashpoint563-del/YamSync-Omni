package io.github.audiz.wave

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

internal expect fun localWaveHour(): Int

internal fun waveGenre(hour: Int, code: Int?): String {
    val wet = code != null && code in 51..99
    return when (hour) {
        in 6..10 -> if (wet) "indie" else "pop"
        in 11..17 -> if (wet) "jazz" else "funk"
        in 18..22 -> if (wet) "lofi" else "rnb"
        else -> if (wet) "ambient" else "lofi"
    }
}

internal suspend fun fetchWeatherCode(city: String): Int? = withTimeoutOrNull(8_000L) {
    val client = HttpClient { expectSuccess = true }
    try {
        val places = client.get("https://geocoding-api.open-meteo.com/v1/search") {
            parameter("name", city)
            parameter("count", 1)
        }.bodyAsText()
        val place = Json.parseToJsonElement(places).jsonObject["results"]
            ?.jsonArray?.firstOrNull()?.jsonObject ?: return@withTimeoutOrNull null
        val weather = client.get("https://api.open-meteo.com/v1/forecast") {
            parameter("latitude", place.getValue("latitude").jsonPrimitive.double)
            parameter("longitude", place.getValue("longitude").jsonPrimitive.double)
            parameter("current", "weather_code")
        }.bodyAsText()
        Json.parseToJsonElement(weather).jsonObject["current"]?.jsonObject
            ?.get("weather_code")?.jsonPrimitive?.intOrNull
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } finally {
        client.close()
    }
}
