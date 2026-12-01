package io.github.audiz.auto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AutoMediaTreeProviderTest {

    @Test
    fun formatAutoTrackTitleAddsAiPrefixOnlyWhenEnabledAndAi() {
        assertEquals("[ИИ] Track Name", AutoMediaTreeProvider.formatAutoTrackTitle("Track Name", isAi = true, showAiLabels = true))
        assertEquals("Track Name", AutoMediaTreeProvider.formatAutoTrackTitle("Track Name", isAi = true, showAiLabels = false))
        assertEquals("Track Name", AutoMediaTreeProvider.formatAutoTrackTitle("Track Name", isAi = false, showAiLabels = true))
        assertEquals("Без названия", AutoMediaTreeProvider.formatAutoTrackTitle("   ", isAi = false, showAiLabels = true))
        assertEquals("[ИИ] Без названия", AutoMediaTreeProvider.formatAutoTrackTitle("", isAi = true, showAiLabels = true))
    }

    @Test
    fun encodeAndDecodeTrackMediaIdPreservesColonsAndDelimiters() {
        val localId = "local:/storage/emulated/0/Music/Artist: Song.mp3"
        val encodedLocal = AutoMediaTreeProvider.encodeTrackMediaId(AutoMediaTreeProvider.OFFLINE_TRACKS, localId)
        assertEquals(Pair(AutoMediaTreeProvider.OFFLINE_TRACKS, localId), AutoMediaTreeProvider.decodeTrackMediaId(encodedLocal))

        val yandexId = "123456:7890"
        val encodedYandex = AutoMediaTreeProvider.encodeTrackMediaId(AutoMediaTreeProvider.LIB_LIKES, yandexId)
        assertEquals(Pair(AutoMediaTreeProvider.LIB_LIKES, yandexId), AutoMediaTreeProvider.decodeTrackMediaId(encodedYandex))

        assertNull(AutoMediaTreeProvider.decodeTrackMediaId("tab:wave"))
        assertNull(AutoMediaTreeProvider.decodeTrackMediaId("track:missing_delimiter"))
    }

    @Test
    fun encodeAndDecodeWavePresetMediaIdRoundTripsSeeds() {
        val title = "Энергия и драйв"
        val seeds = listOf("mood:energetic", "activity:driving")
        val encoded = AutoMediaTreeProvider.encodeWavePresetMediaId(title, seeds)
        val decoded = AutoMediaTreeProvider.decodeWavePresetMediaId(encoded)
        assertEquals(title to seeds, decoded)
        assertNull(AutoMediaTreeProvider.decodeWavePresetMediaId("play:wave:default"))
    }
}
