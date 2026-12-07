package io.github.audiz.wave

import io.github.audiz.TrackPlaySource
import io.github.audiz.api.MusicRepository
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class WaveSkipAiTracksTest {

    private fun track(id: String, title: String = "Track $id") = FullTrackInfo(
        id = id,
        title = title,
        durationMs = 180_000L,
        artists = listOf(FullArtistInfo(id = id.toLongOrNull() ?: 1L, name = "Artist $id"))
    )

    @Test
    fun `skips cached AI tracks on play, next, natural finish, and candidate lookup without polluting past history`() {
        val aiIds = setOf("2", "4")
        val wave = WaveManager(
            scope = CoroutineScope(Dispatchers.Unconfined),
            repository = MusicRepository(),
            getAccessToken = { "" },
            isSkipAiTracksEnabled = { true },
            isTrackKnownAi = { t -> t.id in aiIds }
        )

        wave.waveTracks.addAll(listOf(track("2"), track("1"), track("4"), track("3"), track("5")))
        wave.playWaveTrack(0)

        // Track 2 (AI) skipped immediately before playback; starts at Track 1 without adding Track 2 to wavePastTracks
        assertEquals("1", wave.currentWaveTrack?.id)
        assertEquals(1, wave.waveCurrentIndex)
        assertTrue(wave.wavePastTracks.isEmpty())

        // Next candidate skips Track 4 (AI) and points to Track 3
        assertEquals("3", wave.getNextWaveTrackCandidate()?.id)

        // Skipping to next jumps over Track 4 (AI) to Track 3
        wave.playNextWaveTrack()
        assertEquals("3", wave.currentWaveTrack?.id)
        assertEquals(listOf("1"), wave.wavePastTracks.map { it.id })

        // Natural finish jumps to Track 5
        wave.onWaveTrackFinished()
        assertEquals("5", wave.currentWaveTrack?.id)
        assertEquals(listOf("1", "3"), wave.wavePastTracks.map { it.id })
    }

    @Test
    fun `async AI lookup skips uncached AI track before playback and records callback`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val aiIds = setOf("10")
            val skipped = mutableListOf<String>()
            val wave = WaveManager(
                scope = scope,
                repository = MusicRepository(),
                getAccessToken = { "" },
                isSkipAiTracksEnabled = { true },
                isTrackKnownAi = { null },
                checkTrackAi = { t ->
                    delay(30.milliseconds)
                    t.id in aiIds
                },
                onAiTrackSkipped = { skipped.add(it.id) }
            )

            wave.waveTracks.addAll(listOf(track("10"), track("11")))
            wave.playWaveTrack(0)

            val deadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < deadline && wave.currentWaveTrack?.id != "11") {
                delay(20.milliseconds)
            }

            assertEquals("11", wave.currentWaveTrack?.id)
            assertEquals(listOf("10"), skipped)
            assertTrue(wave.wavePastTracks.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `checkActiveWaveTrackAi and setting toggle skip currently active AI track without adding it to past history`() {
        var skipEnabled = false
        val aiIds = mutableSetOf<String>()
        val skipped = mutableListOf<String>()
        val wave = WaveManager(
            scope = CoroutineScope(Dispatchers.Unconfined),
            repository = MusicRepository(),
            getAccessToken = { "" },
            isSkipAiTracksEnabled = { skipEnabled },
            isTrackKnownAi = { t -> t.id in aiIds },
            onAiTrackSkipped = { skipped.add(it.id) }
        )

        wave.waveTracks.addAll(listOf(track("1"), track("2")))
        wave.playWaveTrack(0, source = TrackPlaySource.PLAY)
        assertEquals("1", wave.currentWaveTrack?.id)

        // Slopless flags track 1 as AI and user turns on skip setting mid-track
        aiIds.add("1")
        skipEnabled = true
        wave.onSkipAiTracksSettingChanged(true)

        assertEquals("2", wave.currentWaveTrack?.id)
        assertEquals(listOf("1"), skipped)
        assertTrue(wave.wavePastTracks.isEmpty())
    }

    @Test
    fun `all AI tracks in queue without session returns candidate null and does not crash`() {
        val wave = WaveManager(
            scope = CoroutineScope(Dispatchers.Unconfined),
            repository = MusicRepository(),
            getAccessToken = { "" },
            isSkipAiTracksEnabled = { true },
            isTrackKnownAi = { true }
        )
        wave.waveTracks.addAll(listOf(track("1"), track("2")))
        assertNull(wave.getNextWaveTrackCandidate())
        wave.playWaveTrack(0)
        // Does not crash and does not populate past tracks
        assertTrue(wave.wavePastTracks.isEmpty())
    }
}
