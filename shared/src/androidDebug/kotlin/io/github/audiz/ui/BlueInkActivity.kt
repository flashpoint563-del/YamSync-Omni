package io.github.audiz.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Launch with adb shell am start -n io.github.audiz.yandexdownloader/io.github.audiz.ui.BlueInkActivity */
class BlueInkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        val reactive = intent.getBooleanExtra("reactive", false)
        val seed = intent.getIntExtra("seed", 1035)
        setContent {
            // Samples from BlueInk at 1 s. The same renderer runs in the player.
            val colors = remember {
                listOf(Color(0xFF298393), Color(0xFF194FA8), Color(0xFF2FAFDE),
                    Color(0xFF2061C2), Color(0xFF163E75), Color(0xFF3098C2),
                    Color(0xFF1B4FBC), Color(0xFF3B90A4), Color(0xFF2894CD))
            }
            val motion = rememberLiquidMeshMotionState(
                isPlaying = true, preview = false, backgroundStyle = PlayerBackgroundStyle.FLUID_GLITTER
            )
            LiquidMeshSurface(
                colors = colors, baseColor = Color(0xFF123C68),
                phaseProvider = { motion.phase }, vibrancyProvider = { 1f },
                energyProvider = { if (reactive) motion.midsState.value else 0f },
                flowBlendProvider = { 1f }, intensityProvider = { 1f },
                inkSeed = seed, palette = remember { InkPalette(seed, colors) },
                bassProvider = { if (reactive) motion.bass else 0f },
                trebleProvider = { if (reactive) motion.trebleState.value else 0f },
                isDark = true, backgroundStyle = PlayerBackgroundStyle.FLUID_GLITTER
            )
        }
    }
}
