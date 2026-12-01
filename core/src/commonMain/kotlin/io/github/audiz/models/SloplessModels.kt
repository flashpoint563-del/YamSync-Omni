package io.github.audiz.models

import kotlinx.serialization.Serializable

@Serializable
data class SloplessYandexAiTrack(
    val id: Long = 0L,
    val title: String = "",
    val status: Int = 0
)

@Serializable
data class SloplessArtistData(
    val id: Long = 0L,
    val name: String = "",
    val aiTracks: Int = 0,
    val totalTracks: Int = 0,
    val yandexAiTracks: Int = 0,
    val yandexCheckedTracks: Int = 0,
    val yandexAiTrackList: List<SloplessYandexAiTrack> = emptyList()
)

@Serializable
data class SloplessTrackData(
    val id: Long = 0L,
    val score: Double? = null,
    val scoreYandex: Int? = null
)

data class AiLabelDecision(
    val isAi: Boolean,
    val fromSlopless: Boolean = false,
    val fromYandex: Boolean = false
) {
    companion object {
        val NONE = AiLabelDecision(isAi = false)
    }
}

sealed interface SloplessLookupResult<out T> {
    data class Found<T>(val data: T) : SloplessLookupResult<T>
    data object NotFound : SloplessLookupResult<Nothing>
    data object NetworkError : SloplessLookupResult<Nothing>
}

/**
 * Правила определения ИИ-артистов и ИИ-треков по стандарту проекта Slopless:
 * - Артист помечается, если >= 5% треков определены как ИИ (Slopless или Яндекс).
 * - Трек помечается, если score Slopless > 0.5 или scoreYandex в диапазоне 1..3.
 */
object SloplessPolicy {
    const val AI_ARTIST_THRESHOLD: Double = 0.05
    const val AI_TRACK_THRESHOLD: Double = 0.5

    fun decideArtist(
        artist: SloplessArtistData,
        useSlopless: Boolean = true,
        useYandex: Boolean = true
    ): AiLabelDecision {
        val slopless = useSlopless &&
            artist.totalTracks > 0 &&
            (artist.aiTracks.toDouble() / artist.totalTracks.toDouble()) >= AI_ARTIST_THRESHOLD
        val yandex = useYandex &&
            artist.yandexCheckedTracks > 0 &&
            (artist.yandexAiTracks.toDouble() / artist.yandexCheckedTracks.toDouble()) >= AI_ARTIST_THRESHOLD
        return AiLabelDecision(
            isAi = slopless || yandex,
            fromSlopless = slopless,
            fromYandex = yandex
        )
    }

    fun decideTrack(
        track: SloplessTrackData,
        useSlopless: Boolean = true,
        useYandex: Boolean = true
    ): AiLabelDecision {
        val slopless = useSlopless &&
            track.score != null &&
            track.score > AI_TRACK_THRESHOLD
        val yandex = useYandex &&
            track.scoreYandex != null &&
            track.scoreYandex in 1..3
        return AiLabelDecision(
            isAi = slopless || yandex,
            fromSlopless = slopless,
            fromYandex = yandex
        )
    }

    fun normalizeYandexNumericId(rawId: String?): String? {
        if (rawId.isNullOrBlank()) return null
        val trimmed = rawId.trim()
        if (isLocalTrackId(trimmed)) return null
        val candidate = trimmed.substringBefore(":").trim()
        if (candidate.isEmpty() || candidate == "0") return null
        return if (candidate.all { it.isDigit() }) candidate else null
    }
}
