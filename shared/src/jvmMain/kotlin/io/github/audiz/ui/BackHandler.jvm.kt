package io.github.audiz.ui

import androidx.compose.runtime.Composable

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    // В Desktop нет системной кнопки Назад
}

@Composable
actual fun PredictiveBackHandler(
    enabled: Boolean,
    onProgressChange: (PredictiveBackGestureState) -> Unit,
    onBack: () -> Unit
) {
    // В Desktop нет системного свайпа Назад
}
