package io.github.audiz.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

internal actual fun decodeSampledImageBitmap(bytes: ByteArray, maxSizePx: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val target = maxSizePx.coerceAtLeast(32)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) return null

    var inSampleSize = 1
    if (srcW > target || srcH > target) {
        val halfW = srcW / 2
        val halfH = srcH / 2
        while ((halfW / inSampleSize) >= target && (halfH / inSampleSize) >= target) {
            inSampleSize *= 2
        }
    }

    val decodeOpts = BitmapFactory.Options().apply {
        this.inSampleSize = inSampleSize
        this.inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
    val maxDim = maxOf(decoded.width, decoded.height)
    if (maxDim > (target * 3) / 2) {
        val scale = target.toFloat() / maxDim.toFloat()
        val dstW = (decoded.width * scale).toInt().coerceAtLeast(1)
        val dstH = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, dstW, dstH, true)
        if (scaled !== decoded) {
            decoded.recycle()
        }
        if (target >= 800) scaled.prepareToDraw()
        return scaled.asImageBitmap()
    }
    if (target >= 800) decoded.prepareToDraw()
    return decoded.asImageBitmap()
}
