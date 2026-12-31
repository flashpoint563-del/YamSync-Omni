package io.github.audiz

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import io.github.audiz.api.TvCommand
import io.github.audiz.models.effectiveCoverUri
import kotlin.math.roundToInt
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Rating
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.audiz.auto.AndroidMediaRuntime
import io.github.audiz.auto.AutoArtworkContentProvider
import io.github.audiz.auto.AutoLogger
import io.github.audiz.auto.AutoMediaTreeProvider
import io.github.audiz.auto.PackageValidator
import io.github.audiz.models.SloplessPolicy
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.shared.R
import java.util.concurrent.ConcurrentHashMap
import kotlin.system.exitProcess

/**
 * Мост состояния воспроизведения между общей логикой KMP, системными кнопками и сервисом Media3.
 */
object MediaPlaybackBridge {
    var onPlay: (() -> Unit)? = null
    var onPause: (() -> Unit)? = null
    var onTogglePlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onSeek: ((Long) -> Unit)? = null
    var onToggleLike: (() -> Unit)? = null
    var onDislike: (() -> Unit)? = null
    var onCloseApp: (() -> Unit)? = null
    var closeAppHandler: (() -> Unit)? = null

    @Volatile var currentTitle: String = ""
    @Volatile var currentArtist: String = ""
    @Volatile var currentAlbum: String = ""
    @Volatile var currentTrackId: String? = null
    @Volatile var currentCoverUri: String? = null
    @Volatile var currentArtworkBitmap: android.graphics.Bitmap? = null
    @Volatile var currentPositionMs: Long = 0L
    @Volatile var durationMs: Long = 0L
    @Volatile var isPlaying: Boolean = false
    @Volatile var isPaused: Boolean = false
    @Volatile var isLiked: Boolean = false
}

/**
 * Единый сервис воспроизведения и медиа-библиотеки (Media3 MediaLibraryService).
 * Обслуживает стандартное системное медиа-уведомление (DefaultMediaNotificationProvider),
 * экран блокировки, Bluetooth-гарнитуры, а также Android Auto и Google Assistant.
 */
@OptIn(UnstableApi::class)
class MediaPlaybackService : MediaLibraryService() {

    enum class MediaServiceActionOutcome {
        START_FOREGROUND,
        STOP_SERVICE_ONLY,
        CLOSE_APPLICATION
    }

    companion object {
        const val ACTION_PLAY = "io.github.audiz.ACTION_PLAY"
        const val ACTION_PAUSE = "io.github.audiz.ACTION_PAUSE"
        const val ACTION_TOGGLE = "io.github.audiz.ACTION_TOGGLE"
        const val ACTION_NEXT = "io.github.audiz.ACTION_NEXT"
        const val ACTION_PREV = "io.github.audiz.ACTION_PREV"
        const val ACTION_REWIND = "io.github.audiz.ACTION_REWIND"
        const val ACTION_FAST_FORWARD = "io.github.audiz.ACTION_FAST_FORWARD"
        const val ACTION_TOGGLE_LIKE = "io.github.audiz.ACTION_TOGGLE_LIKE"
        const val ACTION_DISLIKE = "io.github.audiz.ACTION_DISLIKE"
        const val ACTION_TOGGLE_SAVE = "io.github.audiz.ACTION_TOGGLE_SAVE"
        const val ACTION_TOGGLE_SHUFFLE = "io.github.audiz.ACTION_TOGGLE_SHUFFLE"
        const val ACTION_CLOSE_APP = "io.github.audiz.ACTION_CLOSE_APP"
        const val ACTION_STOP = "io.github.audiz.ACTION_STOP"
        const val ACTION_UPDATE = "io.github.audiz.ACTION_UPDATE"

        fun resolveActionOutcome(action: String?, isPlaying: Boolean): MediaServiceActionOutcome {
            return when (action) {
                ACTION_CLOSE_APP -> MediaServiceActionOutcome.CLOSE_APPLICATION
                ACTION_STOP -> MediaServiceActionOutcome.STOP_SERVICE_ONLY
                null -> if (isPlaying) {
                    MediaServiceActionOutcome.START_FOREGROUND
                } else {
                    MediaServiceActionOutcome.STOP_SERVICE_ONLY
                }
                else -> MediaServiceActionOutcome.START_FOREGROUND
            }
        }

        fun shouldNotifyParentOnAiChange(parentId: String): Boolean {
            return when (parentId) {
                AutoMediaTreeProvider.ROOT_ID,
                AutoMediaTreeProvider.TAB_WAVE,
                AutoMediaTreeProvider.TAB_LIBRARY,
                AutoMediaTreeProvider.TAB_OFFLINE,
                AutoMediaTreeProvider.LIB_PERSONAL,
                AutoMediaTreeProvider.LIB_PLAYLISTS,
                AutoMediaTreeProvider.OFFLINE_LOCAL_PLAYLISTS,
                AutoMediaTreeProvider.OFFLINE_SOURCES -> false
                else -> true
            }
        }
    }

    private var librarySession: MediaLibrarySession? = null
    private var sessionPlayer: YamSessionPlayer? = null
    private var treeProvider: AutoMediaTreeProvider? = null
    private val subscribedParents = ConcurrentHashMap.newKeySet<String>()
    private val mainHandler = android.os.Handler(Looper.getMainLooper())
    private val notifyParentsRunnable = Runnable { notifySubscribedParentsChangedNow() }
    private var lastCustomLayoutSignature: String = ""

    override fun onCreate() {
        super.onCreate()
        AppContextHolder.ensureInitialized(this)
        AutoLogger.i("Service", "MediaPlaybackService.onCreate()")

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this).build().apply {
            val smallIcon = resources.getIdentifier("ic_notification_logo", "drawable", packageName)
                .takeIf { it != 0 }
                ?: R.drawable.ic_auto_wave
            setSmallIcon(smallIcon)
        }
        setMediaNotificationProvider(notificationProvider)

        val vm = AndroidMediaRuntime.getOrCreateViewModel(this)
        val tree = AutoMediaTreeProvider(this)
        treeProvider = tree

        val player = YamSessionPlayer(this)
        sessionPlayer = player

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val sessionBuilder = MediaLibrarySession.Builder(this, player, YamLibraryCallback(tree))
            .setId("YamSyncMediaSession")
            .setCustomLayout(buildCustomLayout(vm))

        if (launchIntent != null) {
            sessionBuilder.setSessionActivity(launchIntent)
        }

        librarySession = sessionBuilder.build()

        AndroidMediaRuntime.onPlaybackStateChanged = {
            refreshSessionAndLayout()
        }
        AndroidMediaRuntime.onAiStateChanged = {
            refreshSessionAndLayout()
            scheduleNotifySubscribedParentsChanged()
        }
        AutoLogger.i("Service", "MediaLibrarySession успешно создан")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        val decision = PackageValidator.isCallerAllowed(this, controllerInfo.packageName, controllerInfo.uid)
        if (!decision.allowed) {
            AutoLogger.w(
                "Service",
                "Отклонён onGetSession от ${controllerInfo.packageName} (uid=${controllerInfo.uid}, reason=${decision.reason})"
            )
            return null
        }
        AutoLogger.d("Service", "Выдана MediaLibrarySession клиенту ${controllerInfo.packageName}")
        return librarySession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != null) {
            AutoLogger.d("Service", "onStartCommand: action=$action")
        }
        val vm = AndroidMediaRuntime.getViewModelOrNull()
        val remote = vm?.remoteSession
        if (remote != null && action != ACTION_CLOSE_APP) {
            val command = when (action) {
                ACTION_TOGGLE, ACTION_PLAY -> {
                    vm.sendRemote(remote, TvCommand.Pause(action != ACTION_PLAY && remote.playing))
                    return START_NOT_STICKY
                }
                ACTION_STOP, ACTION_PAUSE -> TvCommand.Pause(true)
                ACTION_NEXT -> TvCommand.Skip(1)
                ACTION_PREV -> if (remote.canPrevious) TvCommand.Skip(-1) else TvCommand.Seek(0)
                ACTION_REWIND -> TvCommand.Seek((remote.position() - 15000).coerceAtLeast(0))
                ACTION_FAST_FORWARD -> TvCommand.Seek(remote.position() + 15000)
                ACTION_TOGGLE_LIKE, ACTION_DISLIKE, ACTION_TOGGLE_SAVE, ACTION_TOGGLE_SHUFFLE -> return START_NOT_STICKY
                else -> null
            }
            if (command != null) {
                vm.sendRemote(remote, command)
                return START_NOT_STICKY
            }
        }
        when (action) {
            ACTION_CLOSE_APP -> {
                closeApplication()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                AndroidMediaRuntime.getViewModelOrNull()?.stopPlayback()
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    } else {
                        @Suppress("DEPRECATION")
                        stopForeground(true)
                    }
                    stopSelf()
                } catch (_: Throwable) {}
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_LIKE -> AndroidMediaRuntime.getViewModelOrNull()?.toggleLikeCurrentTrack()
            ACTION_DISLIKE -> AndroidMediaRuntime.getViewModelOrNull()?.dislikeCurrentTrackAndSkip()
            ACTION_TOGGLE_SAVE -> AndroidMediaRuntime.getViewModelOrNull()?.toggleCurrentTrackSaveOrDelete()
            ACTION_TOGGLE_SHUFFLE -> AndroidMediaRuntime.getViewModelOrNull()?.toggleShuffle()
            ACTION_TOGGLE -> AndroidMediaRuntime.getViewModelOrNull()?.togglePlayPause()
            ACTION_NEXT -> AndroidMediaRuntime.getViewModelOrNull()?.playNextTrack()
            ACTION_PREV -> AndroidMediaRuntime.getViewModelOrNull()?.playPrevTrack()
            ACTION_PLAY -> {
                if (vm != null && !vm.playerIsPlaying) vm.togglePlayPause()
            }
            ACTION_PAUSE -> {
                if (vm != null && vm.playerIsPlaying && !vm.playerIsPaused) vm.togglePlayPause()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        AutoLogger.i("Service", "MediaPlaybackService.onDestroy()")
        mainHandler.removeCallbacks(notifyParentsRunnable)
        AndroidMediaRuntime.onPlaybackStateChanged = null
        AndroidMediaRuntime.onAiStateChanged = null
        subscribedParents.clear()
        treeProvider?.release()
        treeProvider = null
        librarySession?.let { session ->
            try {
                session.player.release()
                session.release()
            } catch (_: Throwable) {}
        }
        librarySession = null
        sessionPlayer = null
        super.onDestroy()
    }

    private fun refreshSessionAndLayout() {
        try {
            sessionPlayer?.notifyStateChanged()
            val session = librarySession ?: return
            val vm = AndroidMediaRuntime.getViewModelOrNull() ?: return
            val sig = "${vm.remoteSession?.device?.id}|${vm.isCurrentTrackLiked}|${vm.isCurrentTrackSavedToDisk}|${vm.isShuffleEnabled}|${vm.isCurrentTrackLocal}|${vm.playerTrackId}"
            if (sig != lastCustomLayoutSignature) {
                lastCustomLayoutSignature = sig
                session.setCustomLayout(buildCustomLayout(vm))
            }
        } catch (t: Throwable) {
            AutoLogger.w("Service", "Ошибка обновления состояния сессии: ${t.message}")
        }
    }

    private fun scheduleNotifySubscribedParentsChanged() {
        mainHandler.removeCallbacks(notifyParentsRunnable)
        mainHandler.postDelayed(notifyParentsRunnable, 600L)
    }

    private fun notifySubscribedParentsChangedNow() {
        val session = librarySession ?: return
        for (parentId in subscribedParents) {
            if (!shouldNotifyParentOnAiChange(parentId)) continue
            try {
                session.notifyChildrenChanged(parentId, Int.MAX_VALUE, null)
            } catch (t: Throwable) {
                AutoLogger.w("Service", "Ошибка notifyChildrenChanged($parentId): ${t.message}")
            }
        }
    }

    private fun closeApplication() {
        AutoLogger.i("Service", "Полное закрытие приложения по ACTION_CLOSE_APP")
        try {
            AndroidMediaRuntime.getViewModelOrNull()?.stopPlayback()
        } catch (_: Throwable) {}
        try {
            AndroidMediaRuntime.disconnectController()
        } catch (_: Throwable) {}
        try {
            MediaPlaybackBridge.closeAppHandler?.invoke()
        } catch (_: Throwable) {}
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
        } catch (_: Throwable) {}
        try {
            android.os.Process.killProcess(android.os.Process.myPid())
            exitProcess(0)
        } catch (_: Throwable) {}
    }

    private fun buildCustomLayout(vm: SearchViewModel): ImmutableList<CommandButton> {
        if (vm.remoteSession != null) return ImmutableList.of()
        val buttons = ImmutableList.Builder<CommandButton>()
        val isLocal = vm.isCurrentTrackLocal

        if (!isLocal) {
            val liked = vm.isCurrentTrackLiked
            val likeIconRes = resources.getIdentifier(
                if (liked) "ic_notification_heart_filled" else "ic_notification_heart_outline",
                "drawable",
                packageName
            ).takeIf { it != 0 } ?: R.drawable.ic_notification_heart_outline

            buttons.add(
                CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                    .setCustomIconResId(likeIconRes)
                    .setDisplayName(if (liked) "Убрать лайк" else "Мне нравится")
                    .setSessionCommand(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
                    .build()
            )
        }

        buttons.add(
            CommandButton.Builder(CommandButton.ICON_THUMB_DOWN_UNFILLED)
                .setCustomIconResId(R.drawable.ic_auto_dislike)
                .setDisplayName("Не нравится")
                .setSessionCommand(SessionCommand(ACTION_DISLIKE, Bundle.EMPTY))
                .build()
        )

        if (!isLocal) {
            val saved = vm.isCurrentTrackSavedToDisk
            val linkedOnly = !saved && vm.isCurrentTrackLocalSubstituted
            buttons.add(
                CommandButton.Builder(if (saved || linkedOnly) CommandButton.ICON_CHECK_CIRCLE_FILLED else CommandButton.ICON_PLUS_CIRCLE_UNFILLED)
                    .setCustomIconResId(if (saved || linkedOnly) R.drawable.ic_auto_saved else R.drawable.ic_auto_save)
                    .setDisplayName(when {
                        linkedOnly -> "Выбрать источник в YamSync"
                        saved -> "Удалить с устройства"
                        else -> "Сохранить офлайн"
                    })
                    .setSessionCommand(SessionCommand(ACTION_TOGGLE_SAVE, Bundle.EMPTY))
                    .build()
            )
        }

        val shuffle = vm.isShuffleEnabled
        buttons.add(
            CommandButton.Builder(if (shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                .setCustomIconResId(R.drawable.ic_auto_shuffle)
                .setDisplayName(if (shuffle) "Перемешивание вкл." else "Перемешать")
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .build()
        )

        return buttons.build()
    }

    private inner class YamLibraryCallback(
        private val tree: AutoMediaTreeProvider
    ) : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val decision = PackageValidator.isCallerAllowed(this@MediaPlaybackService, controller.packageName, controller.uid)
            if (!decision.allowed) {
                AutoLogger.w("Session", "onConnect REJECTED: pkg=${controller.packageName}, uid=${controller.uid}")
                return MediaSession.ConnectionResult.reject()
            }

            AutoLogger.i(
                "Session",
                "onConnect ACCEPTED: pkg=${controller.packageName}, uid=${controller.uid}, version=${controller.controllerVersion}"
            )
            val vm = AndroidMediaRuntime.getOrCreateViewModel(this@MediaPlaybackService)
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_DISLIKE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_TOGGLE_SAVE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setCustomLayout(buildCustomLayout(vm))
                .build()
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            val vm = AndroidMediaRuntime.getViewModelOrNull() ?: return
            session.setCustomLayout(controller, buildCustomLayout(vm))
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            AutoLogger.d("Session", "onDisconnected: pkg=${controller.packageName}")
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            val vm = AndroidMediaRuntime.getOrCreateViewModel(this@MediaPlaybackService)
            if (vm.remoteSession != null) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            AutoLogger.i("Session", "onCustomCommand: action=${customCommand.customAction}, pkg=${controller.packageName}")
            when (customCommand.customAction) {
                ACTION_TOGGLE_LIKE -> vm.toggleLikeCurrentTrack()
                ACTION_DISLIKE -> vm.dislikeCurrentTrackAndSkip()
                ACTION_TOGGLE_SAVE -> vm.toggleCurrentTrackSaveOrDelete()
                ACTION_TOGGLE_SHUFFLE -> vm.toggleShuffle()
                ACTION_CLOSE_APP -> closeApplication()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            refreshSessionAndLayout()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onSetRating(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            rating: Rating
        ): ListenableFuture<SessionResult> {
            val vm = AndroidMediaRuntime.getOrCreateViewModel(this@MediaPlaybackService)
            if (vm.remoteSession != null) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            AutoLogger.d("Session", "onSetRating: $rating, pkg=${controller.packageName}")
            vm.toggleLikeCurrentTrack()
            refreshSessionAndLayout()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onSetRating(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaId: String,
            rating: Rating
        ): ListenableFuture<SessionResult> {
            return onSetRating(session, controller, rating)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            AutoLogger.i("Library", "onGetLibraryRoot от ${browser.packageName}")
            subscribedParents.add(AutoMediaTreeProvider.ROOT_ID)
            return tree.getLibraryRoot(params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return tree.getItem(mediaId)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            subscribedParents.add(parentId)
            return tree.getChildren(parentId, page, pageSize, params)
        }

        override fun onSubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            subscribedParents.add(parentId)
            AutoLogger.d("Library", "onSubscribe: parentId=$parentId, pkg=${browser.packageName}")
            return super.onSubscribe(session, browser, parentId, params)
        }

        override fun onUnsubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String
        ): ListenableFuture<LibraryResult<Void>> {
            subscribedParents.remove(parentId)
            return super.onUnsubscribe(session, browser, parentId)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            return tree.search(session, browser, query, params)
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return tree.getSearchResult(query, page, pageSize, params)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            return tree.resolveAndPlayMediaItems(mediaItems)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            return tree.resolvePlaybackResumption()
        }
    }

    private inner class YamSessionPlayer(
        private val service: MediaPlaybackService
    ) : SimpleBasePlayer(Looper.getMainLooper()) {

        fun notifyStateChanged() {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                invalidateState()
            } else {
                android.os.Handler(Looper.getMainLooper()).post { invalidateState() }
            }
        }

        override fun getState(): State {
            val vm = AndroidMediaRuntime.getViewModelOrNull()
                ?: AndroidMediaRuntime.getOrCreateViewModel(service)

            val remote = vm.remoteSession
            val trackId = if (remote != null) remote.trackId?.ifBlank { "remote" } ?: "remote" else vm.playerTrackId ?: MediaPlaybackBridge.currentTrackId
            val isPlaying = remote?.playing ?: vm.playerIsPlaying
            val isPaused = remote?.paused ?: vm.playerIsPaused
            val isLoading = remote == null && (vm.isPlayTrackLoading || vm.isNextTrackLoading || vm.isPrevTrackLoading)
            val hasActiveTrack = if (remote != null) remote.connected && (remote.playing || !remote.track?.title.isNullOrBlank())
                else trackId != null || isPlaying || isPaused || isLoading

            val availableCommands = Player.Commands.Builder()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_PREPARE)
                .add(Player.COMMAND_STOP)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_FORWARD)
                .add(Player.COMMAND_SEEK_BACK)
                .add(Player.COMMAND_SET_SHUFFLE_MODE)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_TIMELINE)
                .add(Player.COMMAND_GET_METADATA)
                .add(Player.COMMAND_SET_MEDIA_ITEM)
                .add(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .apply {
                    if (remote != null) {
                        remove(Player.COMMAND_SET_SHUFFLE_MODE)
                        if (!remote.canNext) {
                            remove(Player.COMMAND_SEEK_TO_NEXT)
                            remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        }
                        if (!remote.canPrevious && !remote.canSeek) {
                            remove(Player.COMMAND_SEEK_TO_PREVIOUS)
                            remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        }
                        if (!remote.canSeek) {
                            remove(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                            remove(Player.COMMAND_SEEK_FORWARD)
                            remove(Player.COMMAND_SEEK_BACK)
                        }
                        if (remote.volume != null) {
                            add(Player.COMMAND_GET_DEVICE_VOLUME)
                            add(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
                            add(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
                        }
                    }
                }
                .build()

            if (!hasActiveTrack) {
                return State.Builder()
                    .setAvailableCommands(availableCommands)
                    .setPlayWhenReady(false, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    .setPlaybackState(STATE_IDLE)
                    .setShuffleModeEnabled(vm.isShuffleEnabled)
                    .setPlaylist(emptyList())
                    .build()
            }

            val currentInfo = if (remote != null) remote.track else vm.getCurrentPlayingTrackInfo()
            val useBridge = remote == null && vm.playerTrackId == null && trackId != null && trackId == MediaPlaybackBridge.currentTrackId
            val rawTitle = if (remote != null) currentInfo?.title.orEmpty().ifBlank { "Яндекс Музыка" }
                else vm.playerTrackTitle.ifBlank { currentInfo?.title ?: MediaPlaybackBridge.currentTitle.takeIf { useBridge }.orEmpty() }
            val rawArtist = (if (remote == null) vm.playerArtistName else remote.artist).ifBlank {
                currentInfo?.artists?.joinToString { it.name } ?: MediaPlaybackBridge.currentArtist.takeIf { useBridge }.orEmpty()
            }
            val albumTitle = currentInfo?.albums?.firstOrNull()?.title?.takeIf { it.isNotBlank() }
                ?: MediaPlaybackBridge.currentAlbum.takeIf { useBridge && it.isNotBlank() }
                ?: "Omni"

            val cleanNumericId = SloplessPolicy.normalizeYandexNumericId(trackId ?: currentInfo?.id)
            val artistIds = currentInfo?.artists?.map { it.id }.orEmpty()
            if (cleanNumericId != null || artistIds.any { it > 0L }) {
                vm.aiLabelingManager.prefetchTrack(cleanNumericId, artistIds)
            }
            val isAi = vm.aiLabelingManager.getTrackAiStatus(cleanNumericId, artistIds).hasAny
            val displayTitle = AutoMediaTreeProvider.formatAutoTrackTitle(
                title = rawTitle,
                isAi = isAi,
                showAiLabels = vm.showAiLabels
            )

            val coverUri = if (remote != null) currentInfo?.effectiveCoverUri else vm.playerCoverUri ?: currentInfo?.coverUri ?: MediaPlaybackBridge.currentCoverUri.takeIf { useBridge }
            val artworkUri = AutoArtworkContentProvider.buildCoverUri(service, coverUri, trackId ?: currentInfo?.id)
            val durationMs = remote?.duration ?: vm.playerDurationMs.takeIf { it > 0L }
                ?: currentInfo?.durationMs?.takeIf { it > 0L }
                ?: MediaPlaybackBridge.durationMs
            val positionMs = remote?.position?.invoke() ?: vm.playerPositionMs.coerceAtLeast(0L)
            val isLocal = isLocalTrackId(trackId ?: currentInfo?.id)

            val metadataBuilder = MediaMetadata.Builder()
                .setTitle(displayTitle)
                .setArtist(rawArtist.ifBlank { "Неизвестный исполнитель" })
                .setAlbumTitle(albumTitle)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)

            if (artworkUri != null) {
                metadataBuilder.setArtworkUri(artworkUri)
            }
            if (durationMs > 0L) {
                metadataBuilder.setDurationMs(durationMs)
            }
            if (!isLocal && remote == null) {
                metadataBuilder.setUserRating(HeartRating(vm.isCurrentTrackLiked))
            }

            val currentMediaItem = MediaItem.Builder()
                .setMediaId(trackId ?: "current_playing")
                .setMediaMetadata(metadataBuilder.build())
                .build()

            val playlistData = listOf(
                MediaItemData.Builder(currentMediaItem.mediaId)
                    .setMediaItem(currentMediaItem)
                    .setDurationUs(if (durationMs > 0L) durationMs * 1000L else C.TIME_UNSET)
                    .build()
            )

            val playbackState = when {
                isLoading && !isPlaying -> STATE_BUFFERING
                isPlaying || isPaused -> STATE_READY
                else -> STATE_READY
            }
            val playWhenReady = isPlaying && !isPaused

            return State.Builder()
                .setAvailableCommands(availableCommands)
                .setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(playbackState)
                .setShuffleModeEnabled(remote == null && vm.isShuffleEnabled)
                .apply {
                    if (remote != null) {
                        val volume = remote.volume
                        setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
                            .setMaxVolume(if (volume == null) 0 else 100).build())
                        setDeviceVolume(((volume ?: 0f) * 100).roundToInt())
                        setIsDeviceMuted(volume == 0f)
                    }
                }
                .setPlaylist(playlistData)
                .setContentPositionMs(positionMs)
                .build()
        }

        override fun handlePrepare(): ListenableFuture<*> {
            return Futures.immediateVoidFuture()
        }

        override fun handleSetMediaItems(
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<*> {
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> {
            AutoLogger.d("Player", "handleStop")
            val vm = AndroidMediaRuntime.getViewModelOrNull()
            val remote = vm?.remoteSession
            if (remote != null) vm.sendRemote(remote, TvCommand.Pause(true)) else vm?.stopPlayback()
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            val vm = AndroidMediaRuntime.getOrCreateViewModel(service)
            vm.remoteSession?.let { remote ->
                vm.sendRemote(remote, TvCommand.Pause(!playWhenReady))
                return Futures.immediateVoidFuture()
            }
            AutoLogger.d("Player", "handleSetPlayWhenReady($playWhenReady): playing=${vm.playerIsPlaying}, paused=${vm.playerIsPaused}, loading=${vm.isPlayTrackLoading}")
            if (playWhenReady) {
                if (vm.playerIsPaused || (!vm.playerIsPlaying && !vm.isPlayTrackLoading)) {
                    vm.togglePlayPause()
                }
            } else {
                if (vm.playerIsPlaying && !vm.playerIsPaused) {
                    vm.togglePlayPause()
                }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
            val vm = AndroidMediaRuntime.getOrCreateViewModel(service)
            if (vm.isShuffleEnabled != shuffleModeEnabled) {
                vm.toggleShuffle()
            }
            return Futures.immediateVoidFuture()
        }

        private var mutedVolume: Pair<String, Float>? = null

        private fun changeVolume(transform: (Float) -> Float): ListenableFuture<*> {
            val vm = AndroidMediaRuntime.getViewModelOrNull()
            val remote = vm?.remoteSession
            remote?.volume?.let { volume ->
                vm.sendRemote(remote, TvCommand.Volume(transform(volume).coerceIn(0f, 1f)))
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSetDeviceVolume(volume: Int, flags: Int) = changeVolume { volume / 100f }
        private fun adjustVolume(direction: Int): ListenableFuture<*> {
            if (AndroidMediaRuntime.handleStationVolume(direction, true)) return Futures.immediateVoidFuture()
            return changeVolume { it + direction * 0.02f }
        }

        override fun handleIncreaseDeviceVolume(flags: Int) = adjustVolume(1)
        override fun handleDecreaseDeviceVolume(flags: Int) = adjustVolume(-1)
        override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> {
            val session = AndroidMediaRuntime.getViewModelOrNull()?.remoteSession
                ?: return Futures.immediateVoidFuture()
            val volume = session.volume ?: return Futures.immediateVoidFuture()
            if (muted && volume > 0f) {
                mutedVolume = session.device.id to volume
                return changeVolume { 0f }
            }
            val restore = mutedVolume?.takeIf { it.first == session.device.id }?.second
            if (!muted && volume == 0f && restore != null) {
                mutedVolume = null
                return changeVolume { restore }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int
        ): ListenableFuture<*> {
            val vm = AndroidMediaRuntime.getOrCreateViewModel(service)
            vm.remoteSession?.let { remote ->
                val command = when (seekCommand) {
                    COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> TvCommand.Skip(1)
                    COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                        if (remote.canPrevious) TvCommand.Skip(-1) else TvCommand.Seek(0L)
                    COMMAND_SEEK_FORWARD -> TvCommand.Seek(remote.position() + 15_000L)
                    COMMAND_SEEK_BACK -> TvCommand.Seek((remote.position() - 15_000L).coerceAtLeast(0))
                    else -> TvCommand.Seek(positionMs.coerceAtLeast(0))
                }
                vm.sendRemote(remote, command)
                return Futures.immediateVoidFuture()
            }
            when (seekCommand) {
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> vm.playNextTrack()
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> vm.playPrevTrack()
                COMMAND_SEEK_FORWARD -> vm.seekPlayer(vm.playerPositionMs + 15_000L)
                COMMAND_SEEK_BACK -> vm.seekPlayer((vm.playerPositionMs - 15_000L).coerceAtLeast(0L))
                else -> vm.seekPlayer(positionMs)
            }
            return Futures.immediateVoidFuture()
        }
    }
}
