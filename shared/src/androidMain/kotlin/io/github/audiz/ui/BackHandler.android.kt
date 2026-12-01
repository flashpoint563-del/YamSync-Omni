package io.github.audiz.ui

import androidx.activity.BackEventCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import io.github.audiz.util.AppLogger
import kotlinx.coroutines.CancellationException

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = enabled) {
        try {
            onBack()
        } catch (e: Throwable) {
            AppLogger.e("BackHandler", "Перехвачено исключение в onBack(): ${e.message}")
        }
    }
}

@Composable
actual fun PredictiveBackHandler(
    enabled: Boolean,
    onProgressChange: (PredictiveBackGestureState) -> Unit,
    onBack: () -> Unit
) {
    val currentOnProgressChange by rememberUpdatedState(onProgressChange)
    val currentOnBack by rememberUpdatedState(onBack)

    androidx.activity.compose.PredictiveBackHandler(enabled = enabled) { progressFlow ->
        var lastProgress = 0f
        var lastIsFromLeft = true
        try {
            progressFlow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                lastIsFromLeft = backEvent.swipeEdge == BackEventCompat.EDGE_LEFT
                currentOnProgressChange(
                    PredictiveBackGestureState(
                        inProgress = true,
                        progress = lastProgress,
                        isFromLeftEdge = lastIsFromLeft
                    )
                )
            }
            currentOnProgressChange(
                PredictiveBackGestureState(
                    inProgress = false,
                    progress = lastProgress,
                    isFromLeftEdge = lastIsFromLeft
                )
            )
            currentOnBack()
        } catch (_: CancellationException) {
            currentOnProgressChange(PredictiveBackGestureState(inProgress = false, progress = 0f))
        } catch (e: Throwable) {
            currentOnProgressChange(PredictiveBackGestureState(inProgress = false, progress = 0f))
            AppLogger.e("PredictiveBackHandler", "Перехвачено исключение в onBack(): ${e.message}")
        }
    }
}
