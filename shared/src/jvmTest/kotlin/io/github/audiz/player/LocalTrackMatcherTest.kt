package io.github.audiz.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalTrackMatcherTest {

    @Test
    fun testNormalizationAndBracketsMatch() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/custom/01. Король и Шут - Мёртвый анархист (Remastered 2021).flac",
                    artist = "Король и Шут",
                    title = "01. Мёртвый анархист (Remastered 2021)",
                    durationMs = 247_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE,
                    sourceName = "Моя папка"
                )
            )
        )

        val result = index.findBestMatch(
            queries = listOf(
                TrackMatchQuery(
                    trackId = "12345",
                    artist = "Король и Шут",
                    title = "Мертвый анархист (Explicit)",
                    durationMs = 246_500L
                )
            )
        )

        assertNotNull(result)
        assertEquals(LocalMatchSource.CUSTOM_SOURCE, result.source)
        assertEquals(LocalMatchQuality.NORMALIZED, result.matchQuality)
        assertEquals("Моя папка", result.sourceName)
    }

    @Test
    fun testCollaborationsAndExtraSymbols() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/custom/Oxxxymiron & LSP - Bezumna.mp3",
                    artist = "Oxxxymiron & ЛСП",
                    title = "Безумие!",
                    durationMs = 200_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE,
                    sourceName = "Фонотека"
                )
            )
        )

        val result = index.findBestMatch(
            queries = listOf(
                TrackMatchQuery(
                    artist = "Oxxxymiron",
                    title = "Безумие (feat. ЛСП)",
                    durationMs = 201_000L
                )
            )
        )

        assertNotNull(result)
        assertEquals("/custom/Oxxxymiron & LSP - Bezumna.mp3", result.filePath)
    }

    @Test
    fun testCensoredWildcardMatchesUncensoredLocalFile() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/custom/Artist - Нецензурный хит.flac",
                    artist = "Test Artist",
                    title = "Слово ебать внутри",
                    durationMs = 180_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE,
                    sourceName = "Uncensored"
                )
            )
        )

        val result = index.findBestMatch(
            queries = listOf(
                TrackMatchQuery(
                    artist = "Test Artist",
                    title = "Слово е**ть внутри",
                    durationMs = 180_500L
                )
            )
        )

        assertNotNull(result)
        assertEquals("/custom/Artist - Нецензурный хит.flac", result.filePath)
        assertTrue(result.score >= LocalTrackMatcher.FUZZY_MATCH_THRESHOLD)
    }

    @Test
    fun testVersionModifierGuardPreventsRemixMismatch() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/custom/Artist - Track (Slowed & Reverb).mp3",
                    artist = "Artist",
                    title = "Track (Slowed & Reverb)",
                    durationMs = 210_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE
                )
            )
        )

        val originalQueryResult = index.findBestMatch(
            queries = listOf(
                TrackMatchQuery(
                    artist = "Artist",
                    title = "Track",
                    durationMs = 190_000L
                )
            )
        )
        assertNull(originalQueryResult, "Slowed/Remix local file must not substitute original track")

        val matchingRemix = index.findBestMatch(
            queries = listOf(
                TrackMatchQuery(
                    artist = "Artist",
                    title = "Track (Slowed)",
                    durationMs = 210_000L
                )
            )
        )
        assertNotNull(matchingRemix)
    }

    @Test
    fun testDurationMismatchRejectsWrongTrack() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/custom/Queen - Intro.mp3",
                    artist = "Queen",
                    title = "Bohemian Rhapsody",
                    durationMs = 60_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE
                )
            )
        )

        val result = index.findBestMatch(
            queries = listOf(
                TrackMatchQuery(
                    artist = "Queen",
                    title = "Bohemian Rhapsody",
                    durationMs = 354_000L
                )
            )
        )

        assertNull(result)
    }

    @Test
    fun testFuzzyToggleAndTransliteration() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/custom/Kino - Gruppa krovi.flac",
                    artist = "Кино",
                    title = "Группа крови",
                    durationMs = 284_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE
                )
            )
        )

        val query = listOf(
            TrackMatchQuery(
                artist = "Kino",
                title = "Gruppa krovi",
                durationMs = 284_000L
            )
        )

        val fuzzyOn = index.findBestMatch(queries = query, allowFuzzy = true)
        assertNotNull(fuzzyOn)
        assertEquals(LocalMatchQuality.FUZZY, fuzzyOn.matchQuality)

        val fuzzyOff = index.findBestMatch(queries = query, allowFuzzy = false)
        assertNull(fuzzyOff)
    }

    @Test
    fun testCustomSourcePriorityOverDownloadedLibrary() {
        val index = LocalTrackMatcher.LocalLibraryMatchIndex(
            listOf(
                LocalTrackCandidate(
                    filePath = "/storage/HQ/Artist/Artist — Song.m4a",
                    artist = "Artist",
                    title = "Song",
                    durationMs = 200_000L,
                    source = LocalMatchSource.DOWNLOADED_LIBRARY,
                    sourceOrder = 10_000,
                    qualityRank = LocalTrackMatcher.qualityRankForPath("/storage/HQ/Artist/Artist — Song.m4a")
                ),
                LocalTrackCandidate(
                    filePath = "/my_folder/Artist - Song.flac",
                    artist = "Artist",
                    title = "Song",
                    durationMs = 200_000L,
                    source = LocalMatchSource.CUSTOM_SOURCE,
                    sourceName = "FLAC Коллекция",
                    sourceOrder = 0,
                    qualityRank = LocalTrackMatcher.qualityRankForPath("/my_folder/Artist - Song.flac")
                )
            )
        )

        val query = listOf(TrackMatchQuery(trackId = "999", artist = "Artist", title = "Song", durationMs = 200_000L))

        val prioritized = index.findBestMatch(queries = query, prioritizeCustomSources = true)
        assertNotNull(prioritized)
        assertEquals(LocalMatchSource.CUSTOM_SOURCE, prioritized.source)
        assertEquals("/my_folder/Artist - Song.flac", prioritized.filePath)

        val standardFirst = index.findBestMatch(queries = query, prioritizeCustomSources = false)
        assertNotNull(standardFirst)
        assertEquals(LocalMatchSource.DOWNLOADED_LIBRARY, standardFirst.source)
        assertEquals("/storage/HQ/Artist/Artist — Song.m4a", standardFirst.filePath)
    }
}
