package io.github.audiz.auto

import android.content.ComponentName
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.audiz.AppContextHolder
import io.github.audiz.MediaPlaybackService
import io.github.audiz.SearchViewModel
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.Volatile

/**
 * Общий headless-рантайм для Android Auto, уведомления и UI.
 * Удерживает singleton SearchViewModel (releaseOnCleared = false), чтобы MainActivity
 * и MediaPlaybackService работали с одной и той же сессией, плеером, очередью и AI-кэшем.
 */
object AndroidMediaRuntime {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var sharedViewModel: SearchViewModel? = null

    @Volatile
    private var controllerFuture: ListenableFuture<MediaController>? = null

    @Volatile
    private var activeController: MediaController? = null

    @Volatile
    var onPlaybackStateChanged: (() -> Unit)? = null

    @Volatile
    var onAiStateChanged: (() -> Unit)? = null

    fun handleStationVolume(direction: Int, pressed: Boolean): Boolean =
        sharedViewModel?.handleStationVolume(direction, pressed) == true

    fun getViewModelOrNull(): SearchViewModel? = sharedViewModel

    fun getOrCreateViewModel(context: Context): SearchViewModel {
        val appCtx = AppContextHolder.ensureInitialized(context)
        sharedViewModel?.let { return it }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            return kotlin.synchronized(lock) {
                sharedViewModel ?: createViewModelLocked(appCtx)
            }
        }

        val future = CompletableFuture<SearchViewModel>()
        mainHandler.post {
            try {
                val vm = kotlin.synchronized(lock) {
                    sharedViewModel ?: createViewModelLocked(appCtx)
                }
                future.complete(vm)
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return future.get()
    }

    private fun createViewModelLocked(appContext: Context): SearchViewModel {
        AppContextHolder.ensureInitialized(appContext)
        val vm = SearchViewModel(releaseOnCleared = false)
        vm.aiLabelingManager.onAiStateChanged = {
            notifyAiStateChanged()
        }
        sharedViewModel = vm
        // The service reads the selected source directly. Keep the local bridge intact for switching back.
        vm.viewModelScope.launch {
            snapshotFlow { vm.remoteSession }.collect { remote ->
                notifyStateChanged(appContext, isPlaybackActiveOrPaused = remote?.connected == true)
            }
        }
        AutoLogger.i("Runtime", "Инициализирован общий SearchViewModel (releaseOnCleared=false)")
        return vm
    }

    /**
     * Уведомляет MediaPlaybackService о смене состояния плеера и при активном воспроизведении
     * подключает MediaController через SessionToken (безопасный bind без ручного startForegroundService).
     */
    fun notifyStateChanged(context: Context? = null, isPlaybackActiveOrPaused: Boolean = false) {
        val ctx = context?.let { AppContextHolder.ensureInitialized(it) } ?: AppContextHolder.getOrNull()
        if (isPlaybackActiveOrPaused && ctx != null) {
            ensureMediaControllerConnected(ctx)
        }
        val callback = onPlaybackStateChanged ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback.invoke()
        } else {
            mainHandler.post { onPlaybackStateChanged?.invoke() }
        }
    }

    fun notifyAiStateChanged() {
        val callback = onAiStateChanged ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback.invoke()
        } else {
            mainHandler.post { onAiStateChanged?.invoke() }
        }
    }

    /**
     * Привязывается к MediaPlaybackService через Media3 SessionToken.
     * MediaLibraryService + DefaultMediaNotificationProvider сами управляют startForeground/stopForeground
     * в зависимости от состояния проигрывателя, исключая ForegroundServiceDidNotStartInTimeException.
     */
    fun ensureMediaControllerConnected(context: Context) {
        val appCtx = AppContextHolder.ensureInitialized(context)
        if (activeController != null || controllerFuture != null) return

        mainHandler.post {
            if (activeController != null || controllerFuture != null) return@post
            try {
                val token = SessionToken(appCtx, ComponentName(appCtx, MediaPlaybackService::class.java))
                val future = MediaController.Builder(appCtx, token).buildAsync()
                controllerFuture = future
                future.addListener({
                    try {
                        val controller = future.get()
                        activeController = controller
                        AutoLogger.d("Runtime", "MediaController подключён к MediaPlaybackService")
                    } catch (t: Throwable) {
                        AutoLogger.w("Runtime", "Не удалось подключить MediaController: ${t.message}")
                        controllerFuture = null
                    }
                }, ContextCompat.getMainExecutor(appCtx))
            } catch (t: Throwable) {
                AutoLogger.e("Runtime", "Ошибка привязки MediaController к MediaPlaybackService", t)
                controllerFuture = null
            }
        }
    }

    fun disconnectController() {
        mainHandler.post {
            try {
                activeController?.release()
            } catch (_: Throwable) {}
            activeController = null
            controllerFuture?.let { future ->
                try {
                    MediaController.releaseFuture(future)
                } catch (_: Throwable) {}
            }
            controllerFuture = null
        }
    }
}
