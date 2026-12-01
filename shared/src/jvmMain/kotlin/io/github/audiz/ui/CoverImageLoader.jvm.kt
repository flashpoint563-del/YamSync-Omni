package io.github.audiz.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.compose.resources.decodeToImageBitmap
import java.awt.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

internal actual fun decodeSampledImageBitmap(bytes: ByteArray, maxSizePx: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val target = maxSizePx.coerceAtLeast(32)
    try {
        val buffered = ImageIO.read(ByteArrayInputStream(bytes))
        if (buffered != null && buffered.width > 0 && buffered.height > 0) {
            val maxDim = maxOf(buffered.width, buffered.height)
            if (maxDim <= (target * 3) / 2) {
                return buffered.toComposeImageBitmap()
            }
            val scale = target.toFloat() / maxDim.toFloat()
            val dstW = (buffered.width * scale).toInt().coerceAtLeast(1)
            val dstH = (buffered.height * scale).toInt().coerceAtLeast(1)
            val scaled = BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_ARGB)
            val g = scaled.createGraphics()
            try {
                g.drawImage(buffered.getScaledInstance(dstW, dstH, Image.SCALE_SMOOTH), 0, 0, null)
            } finally {
                g.dispose()
            }
            return scaled.toComposeImageBitmap()
        }
    } catch (_: Throwable) {
    }
    return runCatching { bytes.decodeToImageBitmap() }.getOrNull()
}
