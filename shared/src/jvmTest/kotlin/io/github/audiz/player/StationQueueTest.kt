package io.github.audiz.player

import io.github.audiz.models.FullTrackInfo
import kotlin.test.*

class StationQueueTest {
    private fun track(id: Int) = FullTrackInfo(id.toString())
    private val queue = StationQueue(Any(), "Test", (1..4).map(::track), 1)
    private fun StationQueue.ids() = ordered.map { it.id.toInt() }

    @Test fun stationCanSendIdleFrameBeforeItsNativeTransition() {
        assertEquals(StationTransition.WAIT, stationEndTransition(-3935, false, null, 0))
        assertEquals(StationTransition.ADVANCE, stationEndTransition(-1467, true, "7", 1149))
        assertEquals(StationTransition.RELEASE, stationEndTransition(-20000, true, "7", 0))
        assertEquals(StationTransition.RELEASE, stationEndTransition(10000, true, "7", 0))
        assertEquals(StationTransition.RELEASE, stationEndTransition(null, true, "7", 0))
    }

    @Test fun insertMoveAndReturnToPlaylist() {
        val added = queue.edit { add(track(5)); add(track(6), first = true) }
        assertEquals(listOf(1, 2, 6, 5, 3, 4), added.ids())
        val reordered = added.reorder(2, 3)
        assertEquals(listOf(1, 2, 5, 6, 3, 4), reordered.ids())
        val next = requireNotNull(reordered.select(2))
        assertEquals("5", next.current.id)
        assertEquals("6", next.inserts.pending.single().track.id)
        val returned = requireNotNull(next.select(4))
        assertTrue(returned.inserts.pending.isEmpty())
        assertEquals("3", returned.current.id)
        assertEquals(reordered.ids(), returned.ids())
    }

    @Test fun editsProtectHistoryAndCurrentTrack() {
        val added = queue.edit { add(track(5)) }
        assertSame(added, added.reorder(0, null))
        assertSame(added, added.reorder(1, 2))
        assertSame(added, added.reorder(2, 1))
        assertEquals(listOf(1, 2, 5, 4), added.reorder(3, null).ids())
        assertEquals(queue.ids(), added.reorder(2, null).ids())
        assertEquals(listOf(1, 2, 3, 5, 4), added.reorder(3, 2).ids())
    }

    @Test fun duplicateTracksUsePositionAndPreserveWave() {
        val wave = queue.copy(seeds = listOf("radio"), radioId = "session")
        val duplicate = wave.edit { add(track(2)) }
        val next = requireNotNull(duplicate.select(2))
        assertEquals(2, next.index)
        assertEquals("2", next.current.id)
        assertEquals("session", next.radioId)
        assertEquals(wave.seeds, next.seeds)
        val end = requireNotNull(next.select(4))
        assertFalse(end.canNext)
        assertNull(end.select(5))
    }
}
