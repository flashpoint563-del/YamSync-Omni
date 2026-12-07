package io.github.audiz.ui

import io.github.audiz.models.TypedResult
import io.github.audiz.models.YandexMusicResponse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Доступные вкладки-фильтры результатов поиска.
 */
enum class SearchResultFilter(
    val label: String,
    val shortLabel: String,
    val apiType: String?
) {
    ALL(label = "Все", shortLabel = "ALL", apiType = null),
    TRACKS(label = "Треки", shortLabel = "TRK", apiType = "track"),
    ARTISTS(label = "Исполнители", shortLabel = "ART", apiType = "artist"),
    ALBUMS(label = "Альбомы", shortLabel = "ALB", apiType = "album"),
    PLAYLISTS(label = "Плейлисты", shortLabel = "PL", apiType = "playlist"),
    WAVES(label = "Волны", shortLabel = "WAVE", apiType = "wave")
}

/**
 * Логические секции сгруппированной поисковой выдачи в режиме «Все».
 */
enum class SearchSectionKind(
    val title: String,
    val dejaVuTitle: String
) {
    BEST(title = "Лучший результат", dejaVuTitle = "BEST MATCH"),
    TRACKS(title = "Треки", dejaVuTitle = "TRACKS"),
    ARTISTS(title = "Исполнители", dejaVuTitle = "ARTISTS"),
    ALBUMS(title = "Альбомы", dejaVuTitle = "ALBUMS"),
    PLAYLISTS(title = "Плейлисты", dejaVuTitle = "PLAYLISTS"),
    WAVES(title = "Мои волны", dejaVuTitle = "WAVES")
}

data class SearchFilterOption(
    val filter: SearchResultFilter,
    val count: Int
)

sealed interface SearchDisplayRow {
    val key: String
    val contentType: String

    data class SectionHeader(
        override val key: String,
        val kind: SearchSectionKind,
        val count: Int
    ) : SearchDisplayRow {
        override val contentType: String get() = "section_header"
    }

    data class ResultItem(
        override val key: String,
        val item: TypedResult,
        val isBestResult: Boolean = false
    ) : SearchDisplayRow {
        override val contentType: String
            get() = when {
                isBestResult -> "best_${item.type}"
                item.type == "track" -> "track"
                item.type == "wave" -> "wave"
                else -> "entity_${item.type}"
            }
    }
}

internal fun extractValidSearchItems(result: YandexMusicResponse): List<TypedResult> {
    return result.result?.results?.filter { item ->
        when (item.type) {
            "track" -> item.track != null
            "artist" -> item.artist != null
            "playlist" -> item.playlist != null
            "album" -> item.album != null
            "wave" -> item.wave != null
            else -> false
        }
    } ?: emptyList()
}

internal fun buildSearchFilterOptions(items: List<TypedResult>): List<SearchFilterOption> {
    if (items.isEmpty()) return emptyList()
    var tracks = 0
    var artists = 0
    var albums = 0
    var playlists = 0
    var waves = 0
    items.forEach { item ->
        when (item.type) {
            "track" -> tracks++
            "artist" -> artists++
            "album" -> albums++
            "playlist" -> playlists++
            "wave" -> waves++
        }
    }
    val nonEmptyCount = listOf(tracks, artists, albums, playlists, waves).count { it > 0 }
    if (nonEmptyCount < 2) return emptyList()

    return buildList {
        add(SearchFilterOption(SearchResultFilter.ALL, items.size))
        if (tracks > 0) add(SearchFilterOption(SearchResultFilter.TRACKS, tracks))
        if (artists > 0) add(SearchFilterOption(SearchResultFilter.ARTISTS, artists))
        if (albums > 0) add(SearchFilterOption(SearchResultFilter.ALBUMS, albums))
        if (playlists > 0) add(SearchFilterOption(SearchResultFilter.PLAYLISTS, playlists))
        if (waves > 0) add(SearchFilterOption(SearchResultFilter.WAVES, waves))
    }
}

internal fun buildSearchDisplayRows(
    result: YandexMusicResponse,
    filter: SearchResultFilter
): List<SearchDisplayRow> {
    val validItems = extractValidSearchItems(result)
    if (validItems.isEmpty()) return emptyList()

    val bestLookup = extractBestResultLookup(result.result?.bestResults.orEmpty())
    val usedKeys = HashSet<String>(validItems.size + 8)

    fun uniqueKey(base: String): String {
        if (usedKeys.add(base)) return base
        var suffix = 2
        while (!usedKeys.add("$base#$suffix")) {
            suffix++
        }
        return "$base#$suffix"
    }

    if (filter != SearchResultFilter.ALL) {
        val targetType = filter.apiType ?: return emptyList()
        return validItems
            .filter { it.type == targetType }
            .map { item ->
                val isBest = bestLookup.matches(item)
                SearchDisplayRow.ResultItem(
                    key = uniqueKey("filtered:${typedResultBaseKey(item)}"),
                    item = item,
                    isBestResult = isBest
                )
            }
    }

    // Режим «Все»: сверху «Лучший результат» (если есть), затем секции, начиная с треков.
    val matchedBestIndices = LinkedHashSet<Int>()
    val bestItems = mutableListOf<TypedResult>()
    if (bestLookup.orderedMatchers.isNotEmpty()) {
        for (matcher in bestLookup.orderedMatchers) {
            val foundIdx = validItems.indexOfFirst { item -> matcher(item) }
            if (foundIdx >= 0 && matchedBestIndices.add(foundIdx)) {
                bestItems.add(validItems[foundIdx])
            }
        }
    }

    val tracks = mutableListOf<TypedResult>()
    val artists = mutableListOf<TypedResult>()
    val albums = mutableListOf<TypedResult>()
    val playlists = mutableListOf<TypedResult>()
    val waves = mutableListOf<TypedResult>()

    validItems.forEachIndexed { index, item ->
        if (index in matchedBestIndices) return@forEachIndexed
        when (item.type) {
            "track" -> tracks.add(item)
            "artist" -> artists.add(item)
            "album" -> albums.add(item)
            "playlist" -> playlists.add(item)
            "wave" -> waves.add(item)
        }
    }

    return buildList {
        fun appendSection(kind: SearchSectionKind, sectionItems: List<TypedResult>, isBest: Boolean) {
            if (sectionItems.isEmpty()) return
            add(
                SearchDisplayRow.SectionHeader(
                    key = uniqueKey("header:${kind.name}"),
                    kind = kind,
                    count = sectionItems.size
                )
            )
            sectionItems.forEach { item ->
                val prefix = if (isBest) "best" else kind.name.lowercase()
                add(
                    SearchDisplayRow.ResultItem(
                        key = uniqueKey("$prefix:${typedResultBaseKey(item)}"),
                        item = item,
                        isBestResult = isBest
                    )
                )
            }
        }

        appendSection(SearchSectionKind.BEST, bestItems, isBest = true)
        appendSection(SearchSectionKind.TRACKS, tracks, isBest = false)
        appendSection(SearchSectionKind.ARTISTS, artists, isBest = false)
        appendSection(SearchSectionKind.ALBUMS, albums, isBest = false)
        appendSection(SearchSectionKind.PLAYLISTS, playlists, isBest = false)
        appendSection(SearchSectionKind.WAVES, waves, isBest = false)
    }
}

private fun typedResultBaseKey(item: TypedResult): String {
    return when (item.type) {
        "track" -> "track:${item.track?.id ?: item.hashCode()}"
        "artist" -> "artist:${item.artist?.id ?: item.hashCode()}"
        "album" -> "album:${item.album?.id ?: item.hashCode()}"
        "playlist" -> {
            val p = item.playlist
            "playlist:${p?.uid}:${p?.kind ?: p?.playlistUuid ?: p?.title}"
        }
        "wave" -> {
            val w = item.wave
            "wave:${w?.id?.tag ?: w?.title ?: item.hashCode()}"
        }
        else -> "${item.type}:${item.hashCode()}"
    }
}

private class BestResultLookup(
    val orderedMatchers: List<(TypedResult) -> Boolean>
) {
    fun matches(item: TypedResult): Boolean = orderedMatchers.any { it(item) }
}

private fun extractBestResultLookup(bestResults: List<JsonElement>): BestResultLookup {
    if (bestResults.isEmpty()) return BestResultLookup(emptyList())
    val matchers = mutableListOf<(TypedResult) -> Boolean>()
    for (element in bestResults) {
        val obj = element as? JsonObject ?: continue
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: continue
        when (type) {
            "best_result_artist" -> {
                val id = obj["best_result_artist"]
                    ?.let { it as? JsonObject }
                    ?.get("artist")
                    ?.let { it as? JsonObject }
                    ?.get("id")
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                if (id != null) {
                    matchers.add { it.type == "artist" && it.artist?.id == id }
                }
            }
            "best_result_track" -> {
                val id = obj["best_result_track"]
                    ?.let { it as? JsonObject }
                    ?.get("track")
                    ?.let { it as? JsonObject }
                    ?.get("id")
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                if (id != null) {
                    matchers.add { it.type == "track" && it.track?.id == id }
                }
            }
            "best_result_album" -> {
                val id = obj["best_result_album"]
                    ?.let { it as? JsonObject }
                    ?.get("album")
                    ?.let { it as? JsonObject }
                    ?.get("id")
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.toLongOrNull()
                if (id != null) {
                    matchers.add { it.type == "album" && it.album?.id == id }
                }
            }
            "best_result_playlist" -> {
                val playlistObj = obj["best_result_playlist"]
                    ?.let { it as? JsonObject }
                    ?.get("playlist")
                    ?.let { it as? JsonObject }
                val uid = playlistObj?.get("uid")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                val kind = playlistObj?.get("kind")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                val uuid = playlistObj?.get("playlistUuid")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                if (uid != null && kind != null) {
                    matchers.add { it.type == "playlist" && it.playlist?.uid == uid && it.playlist?.kind == kind }
                } else if (uuid != null) {
                    matchers.add { it.type == "playlist" && it.playlist?.playlistUuid == uuid }
                }
            }
            "best_result_wave" -> {
                val wrapper = obj["best_result_wave"] as? JsonObject
                val stationId = wrapper?.get("stationId")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val title = wrapper?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                if (stationId != null || title != null) {
                    matchers.add {
                        it.type == "wave" && (
                            (stationId != null && it.wave?.id?.tag == stationId) ||
                                (title != null && it.wave?.title == title)
                            )
                    }
                }
            }
        }
    }
    return BestResultLookup(matchers)
}
