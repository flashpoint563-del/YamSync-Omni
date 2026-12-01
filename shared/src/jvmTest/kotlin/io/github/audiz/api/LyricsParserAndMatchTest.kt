package io.github.audiz.api

import io.github.audiz.models.LrcParser
import io.github.audiz.models.LyricLine
import io.github.audiz.models.LyricsSource
import io.github.audiz.ui.findTopAnchorIndex
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsParserAndMatchTest {

    @Test
    fun parseLrcHandlesStandardMultiTimestampsAndEnhancedWordTags() {
        val raw = """
            [ti:Test Song]
            [ar:Test Artist]
            [00:05.25]First line
            [00:10.500][01:20.1]Chorus <00:10.80>line
            [00:15:30]Colon millis
            [00:20]No fraction
        """.trimIndent()

        assertTrue(LrcParser.looksLikeLrc(raw))
        val parsed = LrcParser.parseLrc(raw)
        assertEquals(
            listOf(
                LyricLine(5250L, "First line"),
                LyricLine(10500L, "Chorus line"),
                LyricLine(15300L, "Colon millis"),
                LyricLine(20000L, "No fraction"),
                LyricLine(80100L, "Chorus line")
            ),
            parsed
        )
    }

    @Test
    fun parseLrcAppliesOffsetAndSkipsBlankLines() {
        val raw = """
            [offset:500]
            [00:01.00]Start
            [00:02.00]
            [00:03.50]Next
        """.trimIndent()

        val parsed = LrcParser.parseLrc(raw)
        assertEquals(
            listOf(
                LyricLine(500L, "Start"),
                LyricLine(3000L, "Next")
            ),
            parsed
        )
    }

    @Test
    fun findActiveLineIndexTracksTimestampsAccurately() {
        val lines = listOf(
            LyricLine(5000L, "Line 1"),
            LyricLine(12000L, "Line 2"),
            LyricLine(20000L, "Line 3")
        )

        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 0L))
        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 4999L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 5000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 11999L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 12000L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 45000L))
    }

    @Test
    fun parsePlainLyricsCollapsesExtraBlankLines() {
        val raw = "\n\nVerse 1\nLine 2\n\n\nChorus\n\n"
        val parsed = LrcParser.parsePlainLyrics(raw)
        assertFalse(LrcParser.looksLikeLrc(raw))
        assertEquals(
            listOf(
                LyricLine(-1L, "Verse 1"),
                LyricLine(-1L, "Line 2"),
                LyricLine(-1L, ""),
                LyricLine(-1L, "Chorus")
            ),
            parsed
        )
        assertEquals(-1, LrcParser.findActiveLineIndex(parsed, 1000L))
    }

    @Test
    fun cleanHelpersStripFeatAndRemasterTags() {
        assertEquals(
            "My Song",
            LyricsClient.cleanTrackTitleForLyrics("My Song (feat. Someone) [Remastered 2021]")
        )
        assertEquals(
            "Another Track",
            LyricsClient.cleanTrackTitleForLyrics("Another Track - Remastered")
        )
        assertEquals(
            "Artist One",
            LyricsClient.cleanArtistForLyrics("Artist One, Artist Two & Artist Three")
        )
    }

    @Test
    fun yandexLyricsSignMatchesExpectedHmacSha256Base64() {
        val yandexSign = LyricsClient.buildYandexLyricsSign("565378", 1668329814L)
        assertEquals("tNv3p9w458vwJtXEDPbEV9JtBlm7Mo3N8/Y1iKTU5Mw=", yandexSign)
    }

    @Test
    fun parseKpoeResponseHandlesSyncedAndPlainResponses() {
        val syncedJson = """
            {
              "KpoeTools": "lrcmux",
              "type": "Line",
              "lyrics": [
                {"time": 24620, "duration": 3290, "text": "With a name like that Rose"},
                {"time": 27910, "duration": 3380, "text": "What did you expect?"}
              ]
            }
        """.trimIndent()
        val synced = LyricsClient.parseKpoeResponse("key1", syncedJson)
        assertNotNull(synced)
        assertTrue(synced.isSynced)
        assertEquals(LyricsSource.LRCMUX_SYNC, synced.source)
        assertEquals(2, synced.lines.size)
        assertEquals(24620L, synced.lines[0].timeMs)

        val plainJson = """
            {
              "KpoeTools": "lrcmux",
              "type": "None",
              "lyrics": [
                {"text": "Я будто бы в самом начале"},
                {"text": ""},
                {"text": "Никто"}
              ]
            }
        """.trimIndent()
        val plain = LyricsClient.parseKpoeResponse("key2", plainJson)
        assertNotNull(plain)
        assertFalse(plain.isSynced)
        assertEquals(LyricsSource.LRCMUX_PLAIN, plain.source)
        assertEquals(listOf("Я будто бы в самом начале", "", "Никто"), plain.lines.map { it.text })
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun decodeKuGouLrcContentDecodesBase64Utf8() {
        val sampleLrc = "[00:12.34]Привет мир\n[00:16.00]Вторая строка"
        val encoded = Base64.encode(sampleLrc.encodeToByteArray())
        val parsed = LyricsClient.decodeKuGouLrcContent(encoded)
        assertEquals(
            listOf(
                LyricLine(12340L, "Привет мир"),
                LyricLine(16000L, "Вторая строка")
            ),
            parsed
        )
    }

    @Test
    fun pickBestLrcLibMatchRejectsUnrelatedTracks() {
        val candidates = listOf(
            LrcLibRecord(
                id = 1L,
                trackName = "Completely Different Song",
                artistName = "Other Artist",
                duration = 257.0,
                syncedLyrics = "[00:01.00]Wrong"
            ),
            LrcLibRecord(
                id = 2L,
                trackName = "Никто",
                artistName = "Нигатив",
                duration = 257.0,
                plainLyrics = "Я будто бы в самом начале"
            )
        )
        val matched = LyricsClient.pickBestLrcLibMatch(candidates, "Никто", "Нигатив", 257.0)
        assertEquals(2L, matched?.id)

        val none = LyricsClient.pickBestLrcLibMatch(listOf(candidates[0]), "Никто", "Нигатив", 257.0)
        assertNull(none)
    }

    @Test
    fun findTopAnchorIndexPlacesActiveLineSecondBelowPreviousNonEmptyLine() {
        val lines = listOf(
            LyricLine(1000L, "Line 0"),
            LyricLine(2000L, "Line 1"),
            LyricLine(3000L, ""),
            LyricLine(4000L, "Line 2"),
            LyricLine(5000L, "Line 3"),
            LyricLine(6000L, "Line 4")
        )
        assertEquals(0, findTopAnchorIndex(emptyList(), 2))
        assertEquals(0, findTopAnchorIndex(lines, -1))
        assertEquals(0, findTopAnchorIndex(lines, 0))
        assertEquals(0, findTopAnchorIndex(lines, 1))
        assertEquals(1, findTopAnchorIndex(lines, 3))
        assertEquals(3, findTopAnchorIndex(lines, 4))
        assertEquals(4, findTopAnchorIndex(lines, 5))
        assertEquals(4, findTopAnchorIndex(lines, 99))
    }
}
