package io.github.audiz.ui

import androidx.compose.runtime.Composable

data class PredictiveBackGestureState(
    val inProgress: Boolean = false,
    val progress: Float = 0f,
    val isFromLeftEdge: Boolean = true
)

@Composable
expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)

@Composable
expect fun PredictiveBackHandler(
    enabled: Boolean = true,
    onProgressChange: (PredictiveBackGestureState) -> Unit,
    onBack: () -> Unit
)
