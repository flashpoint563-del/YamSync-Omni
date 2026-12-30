package io.github.audiz.tracklist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.models.LastPlaybackSession

/** Хранит просмотр плейлиста, папки или артиста отдельно от списка, из которого продолжает играть музыка. */
internal class TrackListNavigation<T>(initial: T) {
    private var nextKey = 1L
    private var activeKey by mutableStateOf(nextKey++)

    var active by mutableStateOf(initial)
        private set
    private var previewStack by mutableStateOf<List<Preview<T>>>(emptyList())

    val displayed: T get() = previewStack.lastOrNull()?.list ?: active
    val displayedKey: Long get() = previewStack.lastOrNull()?.key ?: activeKey
    val isPreview: Boolean get() = previewStack.isNotEmpty()
    val hasParent: Boolean get() = previewStack.lastOrNull()?.returnToParent == true
    val previous: T?
        get() = if (!hasParent) null
        else if (previewStack.size >= 2) previewStack[previewStack.lastIndex - 1].list
        else active
    val previousKey: Long?
        get() = if (!hasParent) null
        else if (previewStack.size >= 2) previewStack[previewStack.lastIndex - 1].key
        else activeKey

    fun browse(list: T, session: LastPlaybackSession?) {
        previewStack = listOf(Preview(list = list, session = session, key = nextKey++, returnToParent = false))
    }

    fun push(list: T, session: LastPlaybackSession) {
        previewStack = previewStack + Preview(list = list, session = session, key = nextKey++, returnToParent = true)
    }

    fun selectTrack(): LastPlaybackSession? = selectTrackWithDiscarded()?.session

    fun selectTrackWithDiscarded(): SelectionResult<T>? {
        val selected = previewStack.lastOrNull() ?: return null
        // Remote queues are previews only and cannot become a saved local session.
        val session = selected.session ?: return null
        val discarded = buildList {
            add(active)
            for (i in 0 until previewStack.lastIndex) {
                add(previewStack[i].list)
            }
        }
        val discardedKeys = buildList {
            add(activeKey)
            for (i in 0 until previewStack.lastIndex) {
                add(previewStack[i].key)
            }
        }
        active = selected.list
        activeKey = selected.key
        previewStack = emptyList()
        return SelectionResult(session = session, discarded = discarded, discardedKeys = discardedKeys)
    }

    fun popPreview(): PopResult<T>? {
        val last = previewStack.lastOrNull() ?: return null
        previewStack = previewStack.dropLast(1)
        return PopResult(closed = last.list, returnToParent = last.returnToParent, key = last.key)
    }

    fun closePreview(): T? = popPreview()?.closed

    fun clearPreviewsWithKeys(): List<ClosedPreview<T>> {
        if (previewStack.isEmpty()) return emptyList()
        val closed = previewStack.map { ClosedPreview(list = it.list, key = it.key) }
        previewStack = emptyList()
        return closed
    }

    fun clearPreviews(): List<T> = clearPreviewsWithKeys().map { it.list }

    fun allLists(): List<T> = buildList {
        add(active)
        previewStack.forEach { add(it.list) }
    }

    data class ClosedPreview<T>(val list: T, val key: Long)
    data class PopResult<T>(val closed: T, val returnToParent: Boolean, val key: Long = -1L)
    data class SelectionResult<T>(
        val session: LastPlaybackSession,
        val discarded: List<T>,
        val discardedKeys: List<Long> = emptyList()
    )
    private data class Preview<T>(
        val list: T,
        val session: LastPlaybackSession?,
        val key: Long,
        val returnToParent: Boolean = false
    )
}

/** Однократная прокрутка к треку при открытии очереди из плеера или альбома. */
data class TrackListScrollRequest(
    val requestId: Long,
    val trackId: String,
    val fallbackTitle: String? = null
)
