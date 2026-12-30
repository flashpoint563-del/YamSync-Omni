package io.github.audiz.player

import io.github.audiz.models.FullTrackInfo

/** Samsung returns at most 200 entries. Leave room for "Up next" and keep both directions available. */
internal data class TvQueueWindow(
    val tracks: List<FullTrackInfo>,
    val offset: Int,
    val size: Int
) {
    val page get() = tracks.subList(offset, offset + size)

    // A renderer can return a shorter page after accepting an edit. Keep the unplayed
    // tail on the phone, but never attach it to an unrelated queue from another client.
    fun reconcile(ids: List<String>): TvQueueWindow? {
        if (ids.isEmpty() || ids.size > size) return null
        val sent = page
        if (ids.indices.all { ids[it] == sent[it].id }) return copy(size = ids.size)
        if (ids.size == size) return null
        val kept = mutableListOf<FullTrackInfo>()
        var cursor = 0
        for (id in ids) {
            while (cursor < size && sent[cursor].id != id) cursor++
            if (cursor == size) return null
            kept.add(sent[cursor++])
        }
        // Some TV clients skip individual unavailable tracks rather than just trimming the end.
        return copy(tracks = tracks.take(offset) + kept + tracks.drop(offset + cursor), size = kept.size)
    }

    fun needsMove(index: Int): Boolean =
        (index < 10 && offset > 0) || (index >= size - 10 && offset + size < tracks.size)

    fun move(index: Int) = around(tracks, offset + index)

    fun edit(at: Int, remove: Int, insert: List<FullTrackInfo>): TvQueueWindow {
        val updated = tracks.toMutableList()
        updated.subList(offset + at, offset + at + remove).clear()
        updated.addAll(offset + at, insert)
        return copy(tracks = updated, size = size + insert.size - remove)
    }

    companion object {
        fun around(tracks: List<FullTrackInfo>, index: Int): TvQueueWindow {
            require(index in tracks.indices)
            val size = minOf(120, tracks.size)
            val offset = (index - 35).coerceIn(0, tracks.size - size)
            return TvQueueWindow(tracks, offset, size)
        }
    }
}
