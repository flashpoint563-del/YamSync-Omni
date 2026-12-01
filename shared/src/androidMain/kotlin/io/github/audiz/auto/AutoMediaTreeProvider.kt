package io.github.audiz.auto

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.audiz.DispatcherIO
import io.github.audiz.SearchViewModel
import io.github.audiz.loadPlaylistTracksCache
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.LastPlaybackSession
import io.github.audiz.models.LastPlaybackType
import io.github.audiz.models.LocalSourceType
import io.github.audiz.models.SloplessPolicy
import io.github.audiz.models.ThematicWavePreset
import io.github.audiz.models.isLocal
import io.github.audiz.savePlaylistTracksCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Провайдер иерархии медиатеки, поиска, голосовых запросов и восстановления сессии для Android Auto.
 */
@OptIn(UnstableApi::class)
class AutoMediaTreeProvider(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cachedCollections = ConcurrentHashMap<String, List<FullTrackInfo>>()
    private val cachedCollectionTimestamps = ConcurrentHashMap<String, Long>()
    private val cachedSearchResults = ConcurrentHashMap<String, List<MediaItem>>()

    companion object {
        private const val COLLECTION_CACHE_TTL_MS = 15_000L
        const val ROOT_ID = "yamsync_root"
        const val TAB_WAVE = "tab:wave"
        const val TAB_LIBRARY = "tab:library"
        const val TAB_OFFLINE = "tab:offline"
        const val TAB_QUEUE = "tab:queue"

        const val PLAY_WAVE_DEFAULT = "play:wave:default"
        const val WAVE_PRESET_PREFIX = "play:wave:preset:"

        const val LIB_LIKES = "lib:likes"
        const val LIB_PERSONAL = "lib:personal"
        const val LIB_PLAYLISTS = "lib:playlists"
        const val LIB_HISTORY = "lib:history"
        const val LIB_PERSONAL_UUID_PREFIX = "lib:personal:uuid:"
        const val LIB_PERSONAL_UID_KIND_PREFIX = "lib:personal:uk:"
        const val LIB_PLAYLIST_PREFIX = "lib:playlist:"
        const val LIB_PLAYLIST_UUID_PREFIX = "lib:playlist:uuid:"

        const val PLAY_OFFLINE_ALL = "play:offline:all"
        const val OFFLINE_TRACKS = "offline:tracks"
        const val OFFLINE_LOCAL_PLAYLISTS = "offline:local_playlists"
        const val OFFLINE_SOURCES = "offline:sources"
        const val OFFLINE_LOCAL_PLAYLIST_PREFIX = "offline:local_playlist:"
        const val OFFLINE_SOURCE_PREFIX = "offline:source:"

        const val TRACK_ID_PREFIX = "track:"
        private const val TRACK_DELIMITER = "@@"
        private const val PRESET_DELIMITER = "@@"

        fun formatAutoTrackTitle(title: String, isAi: Boolean, showAiLabels: Boolean): String {
            val clean = title.trim().ifBlank { "Без названия" }
            return if (showAiLabels && isAi) "[ИИ] $clean" else clean
        }

        fun encodeTrackMediaId(contextKey: String, trackId: String): String {
            return "$TRACK_ID_PREFIX$contextKey$TRACK_DELIMITER$trackId"
        }

        fun decodeTrackMediaId(mediaId: String): Pair<String, String>? {
            if (!mediaId.startsWith(TRACK_ID_PREFIX)) return null
            val payload = mediaId.removePrefix(TRACK_ID_PREFIX)
            val idx = payload.indexOf(TRACK_DELIMITER)
            if (idx <= 0 || idx + TRACK_DELIMITER.length >= payload.length) return null
            val ctx = payload.substring(0, idx)
            val id = payload.substring(idx + TRACK_DELIMITER.length)
            return ctx to id
        }

        fun encodeWavePresetMediaId(title: String, seeds: List<String>): String {
            val encodedTitle = URLEncoder.encode(title, "UTF-8")
            val encodedSeeds = seeds.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
            return "$WAVE_PRESET_PREFIX$encodedTitle$PRESET_DELIMITER$encodedSeeds"
        }

        fun decodeWavePresetMediaId(mediaId: String): Pair<String, List<String>>? {
            if (!mediaId.startsWith(WAVE_PRESET_PREFIX)) return null
            val payload = mediaId.removePrefix(WAVE_PRESET_PREFIX)
            val idx = payload.indexOf(PRESET_DELIMITER)
            if (idx < 0) return null
            val title = URLDecoder.decode(payload.substring(0, idx), "UTF-8")
            val seedsRaw = payload.substring(idx + PRESET_DELIMITER.length)
            val seeds = seedsRaw.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { URLDecoder.decode(it, "UTF-8") }
            if (seeds.isEmpty()) return null
            return title to seeds
        }
    }

    fun release() {
        scope.cancel()
    }

    fun getLibraryRoot(params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> {
        val extras = params?.extras
        val browsableOnly = extras?.getBoolean(MediaConstants.EXTRA_KEY_ROOT_CHILDREN_BROWSABLE_ONLY, false) ?: false
        val rootLimit = extras?.getInt(MediaConstants.EXTRAS_KEY_ROOT_CHILDREN_LIMIT, -1) ?: -1
        AutoLogger.d("Tree", "getLibraryRoot: browsableOnly=$browsableOnly, rootLimit=$rootLimit")

        val rootExtras = Bundle().apply {
            putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }

        val rootItem = MediaItem.Builder()
            .setMediaId(ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("YamSync")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(rootExtras)
                    .build()
            )
            .build()

        val resultParams = LibraryParams.Builder()
            .setExtras(rootExtras)
            .build()

        return Futures.immediateFuture(LibraryResult.ofItem(rootItem, resultParams))
    }

    fun getItem(mediaId: String): ListenableFuture<LibraryResult<MediaItem>> {
        val vm = AndroidMediaRuntime.getOrCreateViewModel(context)
        val item = resolveItemSync(vm, mediaId)
        if (item != null) {
            return Futures.immediateFuture(LibraryResult.ofItem(item, null))
        }
        val decoded = decodeTrackMediaId(mediaId)
        if (decoded != null) {
            val (ctxKey, trackId) = decoded
            val track = cachedCollections[ctxKey]?.firstOrNull { it.id == trackId || it.realId == trackId }
            if (track != null) {
                return Futures.immediateFuture(LibraryResult.ofItem(buildTrackMediaItem(vm, ctxKey, track), null))
            }
        }
        return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
    }

    fun getChildren(
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val safePage = page.coerceAtLeast(0)
        val safePageSize = pageSize.coerceAtLeast(1)
        val vm = AndroidMediaRuntime.getOrCreateViewModel(context)
        AutoLogger.d("Tree", "getChildren: parentId=$parentId, page=$safePage, pageSize=$safePageSize")

        val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
        scope.launch {
            try {
                val allItems = loadChildrenForParent(vm, parentId, forceRefresh = safePage == 0)
                val paged = paginate(allItems, safePage, safePageSize)
                AutoLogger.d("Tree", "getChildren($parentId) -> ${paged.size}/${allItems.size} items")
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
            } catch (t: Throwable) {
                AutoLogger.e("Tree", "Ошибка getChildren($parentId)", t)
                future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
            }
        }
        return future
    }

    fun search(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        val cleanQuery = query.trim()
        AutoLogger.i("Search", "onSearch: query='$cleanQuery', pkg=${browser.packageName}")
        if (cleanQuery.isBlank()) {
            session.notifySearchResultChanged(browser, query, 0, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        val vm = AndroidMediaRuntime.getOrCreateViewModel(context)
        val future = SettableFuture.create<LibraryResult<Void>>()
        scope.launch {
            try {
                val tracks = searchTracksInternal(vm, cleanQuery)
                cachedCollections["search"] = tracks
                val mediaItems = tracks.map { buildTrackMediaItem(vm, "search", it) }
                cachedSearchResults[cleanQuery] = mediaItems
                session.notifySearchResultChanged(browser, query, mediaItems.size, params)
                future.set(LibraryResult.ofVoid())
            } catch (t: Throwable) {
                AutoLogger.e("Search", "Ошибка поиска '$cleanQuery'", t)
                session.notifySearchResultChanged(browser, query, 0, params)
                future.set(LibraryResult.ofVoid())
            }
        }
        return future
    }

    fun getSearchResult(
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val cleanQuery = query.trim()
        val safePage = page.coerceAtLeast(0)
        val safePageSize = pageSize.coerceAtLeast(1)
        val vm = AndroidMediaRuntime.getOrCreateViewModel(context)

        cachedSearchResults[cleanQuery]?.let { cached ->
            val paged = paginate(cached, safePage, safePageSize)
            AutoLogger.d("Search", "getSearchResult(cached) '$cleanQuery' -> ${paged.size}/${cached.size}")
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
        }

        val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
        scope.launch {
            try {
                val tracks = searchTracksInternal(vm, cleanQuery)
                cachedCollections["search"] = tracks
                val mediaItems = tracks.map { buildTrackMediaItem(vm, "search", it) }
                cachedSearchResults[cleanQuery] = mediaItems
                val paged = paginate(mediaItems, safePage, safePageSize)
                AutoLogger.d("Search", "getSearchResult '$cleanQuery' -> ${paged.size}/${mediaItems.size}")
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
            } catch (t: Throwable) {
                AutoLogger.e("Search", "Ошибка getSearchResult '$cleanQuery'", t)
                future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
            }
        }
        return future
    }

    fun resolveAndPlayMediaItems(
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        val vm = AndroidMediaRuntime.getOrCreateViewModel(context)
        val future = SettableFuture.create<List<MediaItem>>()

        if (mediaItems.isEmpty()) {
            scope.launch {
                withContext(Dispatchers.Main.immediate) {
                    val session = vm.playbackSessionManager.loadSession()
                    if (session != null && vm.playerTrackId == null) {
                        vm.resumeLastSession(session)
                    } else {
                        vm.togglePlayPause()
                    }
                }
                future.set(emptyList())
            }
            return future
        }

        val first = mediaItems.first()
        val mediaId = first.mediaId
        val searchQuery = first.requestMetadata.searchQuery?.trim()
        AutoLogger.i("Playback", "resolveAndPlay: mediaId='$mediaId', searchQuery='$searchQuery'")

        scope.launch {
            try {
                val resolvedItem = dispatchPlayRequest(vm, mediaId, searchQuery) ?: first
                future.set(listOf(resolvedItem))
            } catch (t: Throwable) {
                AutoLogger.e("Playback", "Ошибка запуска mediaId='$mediaId'", t)
                future.set(listOf(first))
            }
        }
        return future
    }

    fun resolvePlaybackResumption(): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val vm = AndroidMediaRuntime.getOrCreateViewModel(context)
        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()

        scope.launch {
            try {
                val current = withContext(Dispatchers.Main.immediate) {
                    vm.getCurrentPlayingTrackInfo()
                }
                val session = vm.playbackSessionManager.loadSession()
                val restoredTrack = current ?: session?.lastTrackInfo
                AutoLogger.i(
                    "Resumption",
                    "onPlaybackResumption: current=${current?.id}, sessionType=${session?.type}, restored=${restoredTrack?.title}"
                )

                withContext(Dispatchers.Main.immediate) {
                    if (vm.playerIsPaused) {
                        vm.togglePlayPause()
                    } else if (!vm.playerIsPlaying) {
                        if (session != null) {
                            vm.resumeLastSession(session)
                        } else {
                            vm.loadInitialWave(autoPlay = true)
                        }
                    }
                }

                val item = if (restoredTrack != null) {
                    buildTrackMediaItem(vm, "queue", restoredTrack)
                } else {
                    buildCategoryItem(
                        id = PLAY_WAVE_DEFAULT,
                        title = "Моя Волна",
                        subtitle = "YamSync",
                        iconName = "ic_auto_wave",
                        isBrowsable = false,
                        isPlayable = true,
                        mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
                    )
                }
                val posMs = withContext(Dispatchers.Main.immediate) { vm.playerPositionMs.coerceAtLeast(0L) }
                future.set(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, posMs))
            } catch (t: Throwable) {
                AutoLogger.e("Resumption", "Ошибка playback resumption", t)
                future.setException(t)
            }
        }
        return future
    }

    private suspend fun dispatchPlayRequest(
        vm: SearchViewModel,
        mediaId: String,
        searchQuery: String?
    ): MediaItem? {
        if (!searchQuery.isNullOrBlank()) {
            val matches = searchTracksInternal(vm, searchQuery)
            if (matches.isNotEmpty()) {
                val target = matches.first()
                withContext(Dispatchers.Main.immediate) {
                    vm.playExternalCollection(
                        tracks = matches,
                        startTrackId = target.id,
                        collectionTitle = "Поиск: $searchQuery"
                    )
                }
                return buildTrackMediaItem(vm, "search", target)
            }
        }

        if (mediaId.isBlank()) {
            withContext(Dispatchers.Main.immediate) {
                val session = vm.playbackSessionManager.loadSession()
                if (vm.playerTrackId == null && session != null) {
                    vm.resumeLastSession(session)
                } else {
                    vm.togglePlayPause()
                }
            }
            return null
        }

        if (mediaId == PLAY_WAVE_DEFAULT || mediaId == TAB_WAVE) {
            withContext(Dispatchers.Main.immediate) {
                vm.loadInitialWave(autoPlay = true)
            }
            return resolveItemSync(vm, PLAY_WAVE_DEFAULT)
        }

        decodeWavePresetMediaId(mediaId)?.let { (title, seeds) ->
            withContext(Dispatchers.Main.immediate) {
                vm.startThematicWave(title, seeds, autoPlay = true)
            }
            return buildCategoryItem(
                id = mediaId,
                title = title,
                subtitle = "Волна",
                iconName = "ic_auto_wave",
                isBrowsable = false,
                isPlayable = true,
                mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
            )
        }

        if (mediaId == PLAY_OFFLINE_ALL || mediaId == OFFLINE_TRACKS || mediaId == TAB_OFFLINE) {
            val tracks = loadCollectionTracks(vm, "offline", forceRefresh = false)
            if (tracks.isNotEmpty()) {
                withContext(Dispatchers.Main.immediate) {
                    vm.playExternalCollection(
                        tracks = tracks,
                        startTrackId = tracks.first().id,
                        collectionTitle = "Скачанные треки",
                        isDownloaded = true,
                        session = LastPlaybackSession(type = LastPlaybackType.DOWNLOADED, title = "Загруженная музыка")
                    )
                }
                return buildTrackMediaItem(vm, "offline", tracks.first())
            }
            return null
        }

        if (mediaId == LIB_LIKES || mediaId == LIB_HISTORY ||
            mediaId.startsWith(LIB_PLAYLIST_PREFIX) ||
            mediaId.startsWith(LIB_PERSONAL_UUID_PREFIX) ||
            mediaId.startsWith(LIB_PERSONAL_UID_KIND_PREFIX) ||
            mediaId.startsWith(OFFLINE_LOCAL_PLAYLIST_PREFIX) ||
            mediaId.startsWith(OFFLINE_SOURCE_PREFIX)
        ) {
            val ctxKey = collectionKeyForParentId(mediaId) ?: return null
            val tracks = loadCollectionTracks(vm, ctxKey, forceRefresh = false)
            if (tracks.isNotEmpty()) {
                playTrackFromContext(vm, ctxKey, tracks.first().id, tracks)
                return buildTrackMediaItem(vm, ctxKey, tracks.first())
            }
            return null
        }

        val decodedTrack = decodeTrackMediaId(mediaId)
        if (decodedTrack != null) {
            val (ctxKey, trackId) = decodedTrack
            val tracks = loadCollectionTracks(vm, ctxKey, forceRefresh = false)
            playTrackFromContext(vm, ctxKey, trackId, tracks)
            val target = tracks.firstOrNull { it.id == trackId || it.realId == trackId }
            return target?.let { buildTrackMediaItem(vm, ctxKey, it) }
        }

        // Fallback: прямой ID трека без префикса
        withContext(Dispatchers.Main.immediate) {
            vm.playTrackByExternalId(mediaId)
        }
        return null
    }

    private suspend fun playTrackFromContext(
        vm: SearchViewModel,
        ctxKey: String,
        trackId: String,
        tracks: List<FullTrackInfo>
    ) {
        withContext(Dispatchers.Main.immediate) {
            when {
                ctxKey == "wave" -> {
                    val idx = vm.waveTracks.indexOfFirst { it.id == trackId }
                    if (idx >= 0) {
                        vm.playWaveTrack(idx)
                    } else {
                        val t = tracks.firstOrNull { it.id == trackId }
                        if (t != null) {
                            vm.playTrack(t.id, t.title, t.artists.joinToString { it.name }, t.albums.firstOrNull()?.id)
                        }
                    }
                }
                ctxKey == "queue" -> {
                    val waveIdx = if (vm.isWaveMode) vm.waveTracks.indexOfFirst { it.id == trackId } else -1
                    if (waveIdx >= 0) {
                        vm.playWaveTrack(waveIdx)
                    } else {
                        val t = tracks.firstOrNull { it.id == trackId || it.realId == trackId }
                            ?: vm.upNextState.pending.firstOrNull { it.track.id == trackId }?.track
                        if (t != null) {
                            vm.playTrack(t.id, t.title, t.artists.joinToString { it.name }, t.albums.firstOrNull()?.id)
                        }
                    }
                }
                ctxKey.startsWith("lp:") -> {
                    val id = ctxKey.removePrefix("lp:")
                    val pl = vm.localPlaylists.firstOrNull { it.id == id }
                    if (pl != null) {
                        vm.openLocalPlaylist(pl, restoreTrackId = trackId, autoPlayFirst = true)
                    } else if (tracks.isNotEmpty()) {
                        vm.playExternalCollection(tracks, trackId, "Локальный плейлист", isDownloaded = true)
                    }
                }
                ctxKey.startsWith("src:") -> {
                    val id = ctxKey.removePrefix("src:")
                    val src = vm.customMediaSources.firstOrNull { it.id == id }
                    val target = tracks.firstOrNull { it.id == trackId || it.realId == trackId }
                    if (src != null && target != null) {
                        vm.playSingleLocalTrack(
                            track = target,
                            folderTracks = tracks,
                            folderName = src.name,
                            folderPath = src.path,
                            source = src
                        )
                    } else if (tracks.isNotEmpty()) {
                        vm.playExternalCollection(tracks, trackId, src?.name ?: "Папка", isDownloaded = true)
                    }
                }
                else -> {
                    val title = when {
                        ctxKey == "likes" -> "Мне нравится"
                        ctxKey == "history" -> "Недавно прослушано"
                        ctxKey == "offline" -> "Загруженная музыка"
                        ctxKey == "search" -> "Результаты поиска"
                        ctxKey.startsWith("yp:") -> {
                            val parts = ctxKey.removePrefix("yp:").split(":")
                            val kind = parts.getOrNull(1)?.toLongOrNull()
                            vm.userPlaylists.firstOrNull { it.kind == kind }?.title ?: "Плейлист"
                        }
                        ctxKey.startsWith("ypu:") -> {
                            val uuid = ctxKey.removePrefix("ypu:")
                            vm.personalPlaylists.firstOrNull { it.playlist?.playlistUuid == uuid }?.displayTitle
                                ?: vm.userPlaylists.firstOrNull { it.playlistUuid == uuid }?.title
                                ?: "Подборка"
                        }
                        else -> "YamSync"
                    }
                    val isOffline = ctxKey == "offline"
                    val session = when {
                        ctxKey == "likes" -> LastPlaybackSession(type = LastPlaybackType.YANDEX_LIKES, title = title)
                        ctxKey == "history" -> LastPlaybackSession(type = LastPlaybackType.YANDEX_HISTORY, title = title)
                        ctxKey == "offline" -> LastPlaybackSession(type = LastPlaybackType.DOWNLOADED, title = title)
                        ctxKey.startsWith("yp:") -> {
                            val parts = ctxKey.removePrefix("yp:").split(":")
                            LastPlaybackSession(
                                type = LastPlaybackType.YANDEX_USER_PLAYLIST,
                                uid = parts.getOrNull(0)?.toLongOrNull(),
                                kind = parts.getOrNull(1)?.toLongOrNull(),
                                title = title
                            )
                        }
                        ctxKey.startsWith("ypu:") -> LastPlaybackSession(
                            type = LastPlaybackType.YANDEX_UUID,
                            uuid = ctxKey.removePrefix("ypu:"),
                            title = title
                        )
                        else -> null
                    }
                    if (tracks.isNotEmpty()) {
                        vm.playExternalCollection(
                            tracks = tracks,
                            startTrackId = trackId,
                            collectionTitle = title,
                            isDownloaded = isOffline,
                            session = session
                        )
                    } else {
                        vm.playTrackByExternalId(trackId)
                    }
                }
            }
        }
    }

    private fun resolveItemSync(vm: SearchViewModel, mediaId: String): MediaItem? {
        return when {
            mediaId == ROOT_ID -> MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("YamSync")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build()
                ).build()
            mediaId == TAB_WAVE -> buildCategoryItem(TAB_WAVE, "Моя Волна", vm.currentWaveTitle ?: "Персональный поток", "ic_auto_wave", isBrowsable = true, isPlayable = false)
            mediaId == TAB_LIBRARY -> buildCategoryItem(TAB_LIBRARY, "Медиатека", "Избранное, подборки и плейлисты", "ic_auto_library", isBrowsable = true, isPlayable = false)
            mediaId == TAB_OFFLINE -> buildCategoryItem(TAB_OFFLINE, "Офлайн", "Скачанные треки и папки", "ic_auto_offline", isBrowsable = true, isPlayable = false)
            mediaId == TAB_QUEUE -> buildCategoryItem(TAB_QUEUE, "Очередь", "Текущее воспроизведение и далее", "ic_auto_queue", isBrowsable = true, isPlayable = false)
            mediaId == PLAY_WAVE_DEFAULT -> buildCategoryItem(PLAY_WAVE_DEFAULT, "Запустить Мою Волну", vm.currentWaveTitle ?: "Бесконечный поток под ваш вкус", "ic_auto_wave", isBrowsable = false, isPlayable = true, mediaType = MediaMetadata.MEDIA_TYPE_MUSIC)
            mediaId == LIB_LIKES -> buildCategoryItem(LIB_LIKES, "Мне нравится", "Любимые треки", "ic_auto_favorites", isBrowsable = true, isPlayable = false)
            mediaId == LIB_PERSONAL -> buildCategoryItem(LIB_PERSONAL, "Подборки для вас", "Плейлист дня, Премьера, Дежавю", "ic_auto_ai", isBrowsable = true, isPlayable = false, childrenGrid = true)
            mediaId == LIB_PLAYLISTS -> buildCategoryItem(LIB_PLAYLISTS, "Плейлисты Яндекс Музыки", "Ваши плейлисты", "ic_auto_playlists", isBrowsable = true, isPlayable = false, childrenGrid = true)
            mediaId == LIB_HISTORY -> buildCategoryItem(LIB_HISTORY, "Недавно прослушано", "История воспроизведения", "ic_auto_history", isBrowsable = true, isPlayable = false)
            mediaId == PLAY_OFFLINE_ALL -> buildCategoryItem(PLAY_OFFLINE_ALL, "Играть все скачанные", "Запустить офлайн-библиотеку", "ic_auto_offline", isBrowsable = false, isPlayable = true, mediaType = MediaMetadata.MEDIA_TYPE_MUSIC)
            mediaId == OFFLINE_TRACKS -> buildCategoryItem(OFFLINE_TRACKS, "Скачанные треки", "Сохранённые аудиофайлы", "ic_auto_offline", isBrowsable = true, isPlayable = false)
            mediaId == OFFLINE_LOCAL_PLAYLISTS -> buildCategoryItem(OFFLINE_LOCAL_PLAYLISTS, "Локальные плейлисты", "Офлайн-плейлисты на устройстве", "ic_auto_playlists", isBrowsable = true, isPlayable = false)
            mediaId == OFFLINE_SOURCES -> buildCategoryItem(OFFLINE_SOURCES, "Мои папки и M3U", "Пользовательские источники", "ic_auto_library", isBrowsable = true, isPlayable = false)
            mediaId.startsWith(LIB_PLAYLIST_PREFIX) ||
                mediaId.startsWith(LIB_PLAYLIST_UUID_PREFIX) ||
                mediaId.startsWith(LIB_PERSONAL_UUID_PREFIX) ||
                mediaId.startsWith(LIB_PERSONAL_UID_KIND_PREFIX) ||
                mediaId.startsWith(OFFLINE_LOCAL_PLAYLIST_PREFIX) ||
                mediaId.startsWith(OFFLINE_SOURCE_PREFIX) -> {
                buildCategoryItem(mediaId, "Плейлист", null, "ic_auto_playlists", isBrowsable = true, isPlayable = false)
            }
            else -> null
        }
    }

    private suspend fun loadChildrenForParent(
        vm: SearchViewModel,
        parentId: String,
        forceRefresh: Boolean
    ): List<MediaItem> {
        return when {
            parentId == ROOT_ID -> listOf(
                resolveItemSync(vm, TAB_WAVE)!!,
                resolveItemSync(vm, TAB_LIBRARY)!!,
                resolveItemSync(vm, TAB_OFFLINE)!!,
                resolveItemSync(vm, TAB_QUEUE)!!
            )

            parentId == TAB_WAVE -> buildWaveChildren(vm)

            parentId == TAB_LIBRARY -> listOf(
                resolveItemSync(vm, LIB_LIKES)!!,
                resolveItemSync(vm, LIB_PERSONAL)!!,
                resolveItemSync(vm, LIB_PLAYLISTS)!!,
                resolveItemSync(vm, LIB_HISTORY)!!
            )

            parentId == TAB_OFFLINE -> {
                val localCount = vm.getCachedLocalTracks().size
                listOf(
                    buildCategoryItem(
                        PLAY_OFFLINE_ALL,
                        "Играть все скачанные",
                        if (localCount > 0) "$localCount треков на устройстве" else "Нет скачанных треков",
                        "ic_auto_offline",
                        isBrowsable = false,
                        isPlayable = localCount > 0,
                        mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
                    ),
                    buildCategoryItem(
                        OFFLINE_TRACKS,
                        "Скачанные треки",
                        "$localCount треков",
                        "ic_auto_offline",
                        isBrowsable = true,
                        isPlayable = false
                    ),
                    buildCategoryItem(
                        OFFLINE_LOCAL_PLAYLISTS,
                        "Локальные плейлисты",
                        "${vm.localPlaylists.size} плейлистов",
                        "ic_auto_playlists",
                        isBrowsable = true,
                        isPlayable = false
                    ),
                    buildCategoryItem(
                        OFFLINE_SOURCES,
                        "Мои папки и M3U",
                        "${vm.customMediaSources.size} источников",
                        "ic_auto_library",
                        isBrowsable = true,
                        isPlayable = false
                    )
                )
            }

            parentId == TAB_QUEUE -> buildQueueChildren(vm)

            parentId == LIB_PERSONAL -> buildPersonalPlaylistsChildren(vm)

            parentId == LIB_PLAYLISTS -> buildUserPlaylistsChildren(vm)

            parentId == OFFLINE_LOCAL_PLAYLISTS -> {
                val list = withContext(Dispatchers.Main.immediate) { vm.localPlaylists.toList() }
                if (list.isEmpty()) {
                    listOf(buildEmptyItem("empty:lp", "Локальных плейлистов пока нет", "Создайте их в мобильном приложении"))
                } else {
                    list.map { pl ->
                        buildCategoryItem(
                            id = "$OFFLINE_LOCAL_PLAYLIST_PREFIX${pl.id}",
                            title = pl.title,
                            subtitle = "${pl.trackCount} треков",
                            iconName = "ic_auto_playlists",
                            isBrowsable = true,
                            isPlayable = false,
                            mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                        )
                    }
                }
            }

            parentId == OFFLINE_SOURCES -> {
                val sources = withContext(Dispatchers.Main.immediate) { vm.customMediaSources.toList() }
                if (sources.isEmpty()) {
                    listOf(buildEmptyItem("empty:src", "Источники не добавлены", "Добавьте папки или M3U в YamSync"))
                } else {
                    sources.map { src ->
                        if (src.type == LocalSourceType.SINGLE_FILE) {
                            val tracks = loadCollectionTracks(vm, "src:${src.id}", forceRefresh = false)
                            val track = tracks.firstOrNull()
                            if (track != null) {
                                buildTrackMediaItem(vm, "src:${src.id}", track)
                            } else {
                                buildEmptyItem("empty:src:${src.id}", src.name, "Файл недоступен")
                            }
                        } else {
                            buildCategoryItem(
                                id = "$OFFLINE_SOURCE_PREFIX${src.id}",
                                title = src.name,
                                subtitle = "${src.trackCount} треков",
                                iconName = "ic_auto_library",
                                isBrowsable = true,
                                isPlayable = false,
                                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                            )
                        }
                    }
                }
            }

            else -> {
                val ctxKey = collectionKeyForParentId(parentId)
                if (ctxKey != null) {
                    val tracks = loadCollectionTracks(vm, ctxKey, forceRefresh)
                    if (tracks.isEmpty()) {
                        val hint = if (ctxKey != "offline" && !ctxKey.startsWith("lp:") && !ctxKey.startsWith("src:") && vm.currentAccessToken.isBlank()) {
                            "Войдите в аккаунт Яндекс Музыки в приложении YamSync"
                        } else {
                            "Список пока пуст"
                        }
                        listOf(buildEmptyItem("empty:$ctxKey", "Нет треков", hint))
                    } else {
                        prefetchAiIfNeeded(vm, tracks)
                        tracks.map { buildTrackMediaItem(vm, ctxKey, it) }
                    }
                } else {
                    emptyList()
                }
            }
        }
    }

    private suspend fun buildWaveChildren(vm: SearchViewModel): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val activeTitle = withContext(Dispatchers.Main.immediate) { vm.currentWaveTitle }
        val hasToken = withContext(Dispatchers.Main.immediate) { vm.currentAccessToken.isNotBlank() }

        items.add(
            buildCategoryItem(
                id = PLAY_WAVE_DEFAULT,
                title = "Запустить Мою Волну",
                subtitle = if (!hasToken) "Требуется авторизация" else activeTitle ?: "Бесконечный поток музыки",
                iconName = "ic_auto_wave",
                isBrowsable = false,
                isPlayable = true,
                mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
            )
        )

        val (recent, defaults, allPresets) = withContext(Dispatchers.Main.immediate) {
            Triple(
                vm.recentThematicWaves.toList(),
                vm.defaultThematicWaves.toList(),
                vm.thematicWavePresets.toList()
            )
        }

        val seenKeys = HashSet<String>()
        fun addPresets(presets: List<ThematicWavePreset>, groupTitle: String) {
            for (preset in presets) {
                val key = preset.seeds.joinToString(",")
                if (!seenKeys.add(key)) continue
                val extras = Bundle().apply {
                    putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
                }
                items.add(
                    buildCategoryItem(
                        id = encodeWavePresetMediaId(preset.title, preset.seeds),
                        title = preset.title,
                        subtitle = preset.subTitle ?: "Волна по стилю",
                        iconName = "ic_auto_wave",
                        isBrowsable = false,
                        isPlayable = true,
                        mediaType = MediaMetadata.MEDIA_TYPE_MUSIC,
                        extraBundle = extras
                    )
                )
            }
        }

        addPresets(recent, "Недавние стили")
        addPresets(defaults + allPresets, "Стили Волны")
        return items
    }

    private suspend fun buildQueueChildren(vm: SearchViewModel): List<MediaItem> {
        val (current, pending, activeQueueTracks, isWave) = withContext(Dispatchers.Main.immediate) {
            val cur = vm.getCurrentPlayingTrackInfo()
            val upNext = vm.upNextState.pending.map { it.track }
            val list = if (vm.isWaveMode) vm.waveTracks.toList() else vm.loadedTracks.toList()
            Quad(cur, upNext, list, vm.isWaveMode)
        }

        val queueTracks = mutableListOf<FullTrackInfo>()
        val items = mutableListOf<MediaItem>()

        if (current != null) {
            queueTracks.add(current)
            items.add(
                buildTrackMediaItem(
                    vm,
                    "queue",
                    current,
                    groupTitle = "Сейчас играет"
                )
            )
        }

        for (track in pending) {
            queueTracks.add(track)
            items.add(buildTrackMediaItem(vm, "queue", track, groupTitle = "Далее"))
        }

        val currentIdx = current?.let { c ->
            activeQueueTracks.indexOfFirst { it.id == c.id || (c.realId != null && it.realId == c.realId) }
        } ?: -1
        val tail = if (currentIdx >= 0 && currentIdx + 1 < activeQueueTracks.size) {
            activeQueueTracks.subList(currentIdx + 1, activeQueueTracks.size)
        } else if (currentIdx < 0) {
            activeQueueTracks
        } else {
            emptyList()
        }

        val tailLabel = if (isWave) "Моя Волна" else "Очередь"
        for (track in tail.take(80)) {
            queueTracks.add(track)
            items.add(buildTrackMediaItem(vm, "queue", track, groupTitle = tailLabel))
        }

        cachedCollections["queue"] = queueTracks
        prefetchAiIfNeeded(vm, queueTracks)

        if (items.isEmpty()) {
            return listOf(buildEmptyItem("empty:queue", "Очередь пуста", "Запустите Мою Волну или выберите плейлист"))
        }
        return items
    }

    private suspend fun buildPersonalPlaylistsChildren(vm: SearchViewModel): List<MediaItem> {
        var list = withContext(Dispatchers.Main.immediate) { vm.personalPlaylists.toList() }
        if (list.isEmpty() && vm.currentAccessToken.isNotBlank()) {
            list = try {
                vm.repositoryForAuto().getPersonalPlaylists()
            } catch (_: Throwable) {
                emptyList()
            }
        }
        if (list.isEmpty()) {
            val hint = if (vm.currentAccessToken.isBlank()) "Войдите в аккаунт Яндекс Музыки" else "Подборки не найдены"
            return listOf(buildEmptyItem("empty:personal", "Нет персональных подборок", hint))
        }
        return list.mapNotNull { item ->
            val pl = item.playlist ?: return@mapNotNull null
            if (!pl.canOpen) return@mapNotNull null
            val mediaId = if (pl.playlistUuid.isNotBlank()) {
                "$LIB_PERSONAL_UUID_PREFIX${pl.playlistUuid}"
            } else {
                "$LIB_PERSONAL_UID_KIND_PREFIX${pl.uid}:${pl.kind}"
            }
            val artwork = AutoArtworkContentProvider.buildCoverUri(context, pl.cover?.uri, null)
                ?: AutoArtworkContentProvider.buildIconUri(context, "ic_auto_playlists")
            MediaItem.Builder()
                .setMediaId(mediaId)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.displayTitle)
                        .setSubtitle(item.description ?: "Подборка Яндекс Музыки")
                        .setArtworkUri(artwork)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                        .build()
                )
                .build()
        }
    }

    private suspend fun buildUserPlaylistsChildren(vm: SearchViewModel): List<MediaItem> {
        var list = withContext(Dispatchers.Main.immediate) { vm.userPlaylists.toList() }
        if (list.isEmpty() && vm.currentAccessToken.isNotBlank()) {
            list = try {
                vm.repositoryForAuto().getUserPlaylists()
            } catch (_: Throwable) {
                emptyList()
            }
        }
        if (list.isEmpty()) {
            val hint = if (vm.currentAccessToken.isBlank()) "Войдите в аккаунт Яндекс Музыки" else "Плейлисты не найдены"
            return listOf(buildEmptyItem("empty:playlists", "Нет плейлистов", hint))
        }
        return list.map { pl ->
            val mediaId = when {
                pl.kind != null && pl.kind!! > 0L && pl.uid > 0L -> "$LIB_PLAYLIST_PREFIX${pl.uid}:${pl.kind}"
                !pl.playlistUuid.isNullOrBlank() -> "$LIB_PLAYLIST_UUID_PREFIX${pl.playlistUuid}"
                else -> "$LIB_PLAYLIST_PREFIX${pl.uid}:${pl.kind ?: 0L}"
            }
            val artwork = AutoArtworkContentProvider.buildCoverUri(context, pl.coverUri, null)
                ?: AutoArtworkContentProvider.buildIconUri(context, "ic_auto_playlists")
            MediaItem.Builder()
                .setMediaId(mediaId)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(pl.title.ifBlank { "Плейлист" })
                        .setSubtitle("${pl.trackCount} треков")
                        .setArtworkUri(artwork)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                        .build()
                )
                .build()
        }
    }

    private fun collectionKeyForParentId(parentId: String): String? = when {
        parentId == LIB_LIKES -> "likes"
        parentId == LIB_HISTORY -> "history"
        parentId == OFFLINE_TRACKS || parentId == PLAY_OFFLINE_ALL -> "offline"
        parentId == TAB_QUEUE -> "queue"
        parentId.startsWith(LIB_PERSONAL_UUID_PREFIX) -> "ypu:${parentId.removePrefix(LIB_PERSONAL_UUID_PREFIX)}"
        parentId.startsWith(LIB_PERSONAL_UID_KIND_PREFIX) -> "yp:${parentId.removePrefix(LIB_PERSONAL_UID_KIND_PREFIX)}"
        parentId.startsWith(LIB_PLAYLIST_UUID_PREFIX) -> "ypu:${parentId.removePrefix(LIB_PLAYLIST_UUID_PREFIX)}"
        parentId.startsWith(LIB_PLAYLIST_PREFIX) -> "yp:${parentId.removePrefix(LIB_PLAYLIST_PREFIX)}"
        parentId.startsWith(OFFLINE_LOCAL_PLAYLIST_PREFIX) -> "lp:${parentId.removePrefix(OFFLINE_LOCAL_PLAYLIST_PREFIX)}"
        parentId.startsWith(OFFLINE_SOURCE_PREFIX) -> "src:${parentId.removePrefix(OFFLINE_SOURCE_PREFIX)}"
        else -> null
    }

    private suspend fun loadCollectionTracks(
        vm: SearchViewModel,
        ctxKey: String,
        forceRefresh: Boolean
    ): List<FullTrackInfo> {
        val isLiveDynamicList = ctxKey == "queue" || ctxKey == "wave"
        val now = System.currentTimeMillis()
        val cachedAt = cachedCollectionTimestamps[ctxKey] ?: 0L
        val isCacheFresh = !isLiveDynamicList && (now - cachedAt) < COLLECTION_CACHE_TTL_MS
        if (!forceRefresh || isCacheFresh) {
            cachedCollections[ctxKey]?.let { return it }
        }
        val repo = vm.repositoryForAuto()
        val storagePath = vm.musicStoragePath

        val tracks: List<FullTrackInfo> = when {
            ctxKey == "offline" -> withContext(DispatcherIO) { vm.getCachedLocalTracks() }

            ctxKey == "queue" -> withContext(Dispatchers.Main.immediate) {
                val cur = vm.getCurrentPlayingTrackInfo()
                val pending = vm.upNextState.pending.map { it.track }
                val active = if (vm.isWaveMode) vm.waveTracks.toList() else vm.loadedTracks.toList()
                (listOfNotNull(cur) + pending + active).distinctBy { it.realId ?: it.id }
            }

            ctxKey == "wave" -> withContext(Dispatchers.Main.immediate) { vm.waveTracks.toList() }

            ctxKey.startsWith("lp:") -> {
                val id = ctxKey.removePrefix("lp:")
                val pl = withContext(Dispatchers.Main.immediate) { vm.localPlaylists.firstOrNull { it.id == id } }
                if (pl != null) {
                    withContext(DispatcherIO) { io.github.audiz.getTracksFromLocalPaths(pl.trackPaths) }
                } else emptyList()
            }

            ctxKey.startsWith("src:") -> {
                val id = ctxKey.removePrefix("src:")
                val src = withContext(Dispatchers.Main.immediate) { vm.customMediaSources.firstOrNull { it.id == id } }
                if (src != null) {
                    withContext(DispatcherIO) { vm.localMediaManager.getTracksForSource(src) }
                } else emptyList()
            }

            ctxKey == "likes" -> fetchRemoteOrCached(storagePath, "likes") {
                val uuid = repo.getLikesPlaylistUuid()
                val (ids, rich) = repo.getPlaylistWithTracksByUuid(uuid)
                resolvePlaylistTracks(repo, ids, rich)
            }

            ctxKey == "history" -> fetchRemoteOrCached(storagePath, "history") {
                val ids = repo.getHistoryTrackIds()
                if (ids.isEmpty()) emptyList() else repo.getTracksDetails(ids.take(100)).result
            }

            ctxKey.startsWith("ypu:") -> {
                val uuid = ctxKey.removePrefix("ypu:")
                fetchRemoteOrCached(storagePath, "playlist_$uuid") {
                    val (ids, rich) = repo.getPlaylistWithTracksByUuid(uuid)
                    resolvePlaylistTracks(repo, ids, rich)
                }
            }

            ctxKey.startsWith("yp:") -> {
                val parts = ctxKey.removePrefix("yp:").split(":")
                val uid = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                val kind = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                fetchRemoteOrCached(storagePath, "playlist_${uid}_$kind") {
                    val (ids, rich) = repo.getPlaylistWithTracksByUidKind(uid, kind)
                    resolvePlaylistTracks(repo, ids, rich)
                }
            }

            else -> emptyList()
        }

        cachedCollections[ctxKey] = tracks
        cachedCollectionTimestamps[ctxKey] = System.currentTimeMillis()
        return tracks
    }

    private suspend fun resolvePlaylistTracks(
        repo: io.github.audiz.api.MusicRepository,
        ids: List<String>,
        rich: List<FullTrackInfo>
    ): List<FullTrackInfo> {
        if (rich.isNotEmpty()) return rich
        if (ids.isEmpty()) return emptyList()
        return repo.getTracksDetails(ids.take(100)).result
    }

    private suspend fun fetchRemoteOrCached(
        storagePath: String,
        cacheKey: String,
        remoteLoader: suspend () -> List<FullTrackInfo>
    ): List<FullTrackInfo> {
        val loaded = try {
            withContext(DispatcherIO) { remoteLoader() }
        } catch (t: Throwable) {
            AutoLogger.w("Tree", "Сетевая ошибка для $cacheKey (${t.message}), пробуем офлайн-кэш")
            emptyList()
        }
        if (loaded.isNotEmpty()) {
            try {
                withContext(DispatcherIO) { savePlaylistTracksCache(storagePath, cacheKey, loaded) }
            } catch (_: Throwable) {}
            return loaded
        }
        return try {
            withContext(DispatcherIO) { loadPlaylistTracksCache(storagePath, cacheKey) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun searchTracksInternal(vm: SearchViewModel, query: String): List<FullTrackInfo> {
        val qLower = query.lowercase()
        val words = qLower.split(" ", "-", "_").filter { it.isNotBlank() }
        val localMatches = withContext(DispatcherIO) {
            vm.getCachedLocalTracks().filter { t ->
                val title = t.title.lowercase()
                val artists = t.artists.joinToString(" ") { it.name }.lowercase()
                val album = t.albums.joinToString(" ") { it.title }.lowercase()
                title.contains(qLower) || artists.contains(qLower) || album.contains(qLower) ||
                    (words.size > 1 && words.all { w -> title.contains(w) || artists.contains(w) })
            }
        }

        val onlineMatches = if (vm.currentAccessToken.isNotBlank()) {
            try {
                withContext(DispatcherIO) {
                    vm.repositoryForAuto().searchInstant(query).result?.results
                        ?.filter { it.type == "track" }
                        ?.mapNotNull { it.track?.toFullTrackInfo() }
                        .orEmpty()
                }
            } catch (t: Throwable) {
                AutoLogger.w("Search", "Ошибка онлайн-поиска '$query': ${t.message}")
                emptyList()
            }
        } else {
            emptyList()
        }

        val combined = (localMatches + onlineMatches).distinctBy { it.realId ?: it.id }
        prefetchAiIfNeeded(vm, combined)
        return combined
    }

    private fun prefetchAiIfNeeded(vm: SearchViewModel, tracks: List<FullTrackInfo>) {
        if (tracks.isEmpty()) return
        vm.aiLabelingManager.prefetchTracks(tracks, limit = 60)
    }

    private fun buildTrackMediaItem(
        vm: SearchViewModel,
        contextKey: String,
        track: FullTrackInfo,
        groupTitle: String? = null
    ): MediaItem {
        val cleanId = SloplessPolicy.normalizeYandexNumericId(track.id) ?: track.id
        val artistIds = track.artists.map { it.id }
        val isAi = vm.aiLabelingManager.getTrackAiStatus(cleanId, artistIds).hasAny
        val displayTitle = formatAutoTrackTitle(track.title, isAi = isAi, showAiLabels = vm.showAiLabels)
        val artistName = track.artists.joinToString { it.name }.ifBlank { "Неизвестный исполнитель" }
        val albumTitle = track.albums.firstOrNull()?.title.orEmpty()
        val isDownloaded = track.isLocal || vm.isTrackDownloaded(artistName, track.title)
        val artwork = AutoArtworkContentProvider.buildCoverUri(context, track.coverUri, track.id)
            ?: AutoArtworkContentProvider.buildIconUri(context, "ic_auto_wave")

        val extras = Bundle().apply {
            putLong(
                MediaConstants.EXTRAS_KEY_DOWNLOAD_STATUS,
                if (isDownloaded) MediaConstants.EXTRAS_VALUE_STATUS_DOWNLOADED
                else MediaConstants.EXTRAS_VALUE_STATUS_NOT_DOWNLOADED
            )
            if (!groupTitle.isNullOrBlank()) {
                putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
            }
        }

        val metaBuilder = MediaMetadata.Builder()
            .setTitle(displayTitle)
            .setArtist(artistName)
            .setAlbumTitle(albumTitle.ifBlank { "YamSync" })
            .setArtworkUri(artwork)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
        if (track.durationMs > 0L) {
            metaBuilder.setDurationMs(track.durationMs)
        }

        return MediaItem.Builder()
            .setMediaId(encodeTrackMediaId(contextKey, track.id))
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun buildCategoryItem(
        id: String,
        title: String,
        subtitle: String?,
        iconName: String,
        isBrowsable: Boolean,
        isPlayable: Boolean,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        childrenGrid: Boolean = false,
        extraBundle: Bundle? = null
    ): MediaItem {
        val extras = Bundle().apply {
            extraBundle?.let { putAll(it) }
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            if (childrenGrid) {
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }

        val metaBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtworkUri(AutoArtworkContentProvider.buildIconUri(context, iconName))
            .setIsBrowsable(isBrowsable)
            .setIsPlayable(isPlayable)
            .setMediaType(mediaType)
            .setExtras(extras)
        if (!subtitle.isNullOrBlank()) {
            metaBuilder.setSubtitle(subtitle)
        }

        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun buildEmptyItem(id: String, title: String, subtitle: String): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(false)
                    .setIsPlayable(false)
                    .build()
            )
            .build()
    }

    private fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
        val fromIndex = page * pageSize
        if (fromIndex >= items.size) return emptyList()
        val toIndex = (fromIndex + pageSize).coerceAtMost(items.size)
        return items.subList(fromIndex, toIndex)
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
