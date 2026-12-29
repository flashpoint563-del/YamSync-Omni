package io.github.audiz.ui

import androidx.compose.ui.graphics.Color

internal data class InkForeground(val darkHeader: Boolean, val darkMetadata: Boolean)

internal fun inkForeground(
    palette: AmbilightPalette,
    isDark: Boolean,
    previous: InkForeground?
): InkForeground? {
    if (palette.meshColors.size != 9) return null
    val base = if (isDark) Color(0xFF0E0E13) else Color(0xFFF3F4F8)
    val zones = palette.meshColors.map { enhanceFluidMeshColor(it, base, isDark) }
    val paint = buildFluidMeshGrid(zones, palette.fluidAccents, base, isDark)

    fun brightness(color: Color) = .299f * color.red + .587f * color.green + .114f * color.blue

    // Accent insertion can replace a neutral tile entirely. Keep the cover's
    // spatial layout dominant when predicting the colour behind the controls.
    val level = FloatArray(9) { i -> .8f * brightness(zones[i]) + .2f * brightness(paint[i]) }
    fun row(start: Int, nextWeight: Float): Float {
        val samples = FloatArray(3) { column ->
            val i = start + column
            level[i] + nextWeight * (level[i + 3] - level[i])
        }
        return .60f * samples.sum() / 3f + .25f * samples.min() + .15f * samples.max()
    }

    // Approximate the vertical fade at the header and the track information.
    val header = row(0, .10f)
    val metadata = row(3, .50f)
    return InkForeground(
        darkHeader = useDarkInkContent(header, previous?.darkHeader),
        darkMetadata = useDarkInkContent(
            if (isDark) metadata * .92f else metadata + .10f * (1f - metadata),
            previous?.darkMetadata
        )
    )
}

internal fun useDarkInkContent(brightness: Float, previous: Boolean?): Boolean = when {
    brightness >= .75f -> true
    brightness <= .62f -> false
    else -> previous ?: (brightness >= .685f)
}
