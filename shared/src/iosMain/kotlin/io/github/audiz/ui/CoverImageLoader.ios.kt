package io.github.audiz.ui

import androidx.compose.ui.graphics.ImageBitmap
import org.jetbrains.compose.resources.decodeToImageBitmap

internal actual fun decodeSampledImageBitmap(bytes: ByteArray, maxSizePx: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return runCatching { bytes.decodeToImageBitmap() }.getOrNull()
}
