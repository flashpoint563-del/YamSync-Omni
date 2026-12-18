package io.github.audiz.ui

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.delay

internal actual fun isOpaqueInkCover(image: ImageBitmap): Boolean = !image.asAndroidBitmap().hasAlpha()

@Composable
internal actual fun rememberInkLimits(): InkLimits {
    val view = LocalView.current
    val power = remember(view) { view.context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var visible by remember(view) { mutableStateOf(false) }
    var limits by remember(view) { mutableStateOf(InkLimits()) }
    DisposableEffect(view) {
        val lifecycle = view.findViewTreeLifecycleOwner()?.lifecycle
        fun refresh() {
            visible = lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != false
        }
        val observer = LifecycleEventObserver { _, _ -> refresh() }
        lifecycle?.addObserver(observer)
        refresh()
        onDispose { lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(view, visible) {
        if (!visible) return@LaunchedEffect
        var coolSamples = 0
        while (true) {
            val thermal = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
            val target = when {
                thermal >= PowerManager.THERMAL_STATUS_SEVERE -> .42f
                power.isPowerSaveMode -> .62f
                thermal >= PowerManager.THERMAL_STATUS_MODERATE -> .75f
                else -> 1f
            }
            coolSamples = if (target > limits.scale) coolSamples + 1 else 0
            val scale = when {
                target <= limits.scale -> target
                coolSamples >= 3 -> minOf(target, limits.scale + .1f)
                else -> limits.scale
            }
            limits = InkLimits(power.isInteractive && view.windowVisibility == View.VISIBLE, scale, scale < .7f)
            delay(3000)
        }
    }
    return if (visible) limits else InkLimits(visible = false)
}
