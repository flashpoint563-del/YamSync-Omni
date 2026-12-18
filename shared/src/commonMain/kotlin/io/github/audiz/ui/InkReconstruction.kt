package io.github.audiz.ui

// Insert Catmull-Rom midpoints along each axis. Keep the original samples
// and bound each midpoint to its neighbours to avoid halos at sharp edges.
internal class InkReconstruction(private val w: Int, private val h: Int) {
    val width = 2 * w - 1
    val height = 2 * h - 1
    private val rows = FloatArray(width * h)
    private val filtered = FloatArray(w * h)
    private val delta = FloatArray(w * h)

    private fun midpoint(a: Float, b: Float, c: Float, d: Float): Float =
        ((9f * (b + c) - a - d) / 16f).coerceIn(minOf(b, c), maxOf(b, c))

    fun expand(samples: FloatArray, dst: FloatArray, suppressChecks: Boolean = false) {
        val src = if (suppressChecks) {
            samples.copyInto(filtered)
            dampInkChecks(filtered, w, h, delta, .10f)
            filtered
        } else samples

        for (y in 0 until h) {
            val row = y * width
            for (x in 0 until w - 1) {
                val i = y * w + x
                rows[row + 2 * x] = src[i]
                rows[row + 2 * x + 1] = midpoint(
                    src[if (x == 0) i else i - 1], src[i], src[i + 1],
                    src[if (x == w - 2) i + 1 else i + 2]
                )
            }
            rows[row + width - 1] = src[y * w + w - 1]
        }
        for (y in 0 until h - 1) {
            val row = y * width
            val top = maxOf(0, y - 1) * width
            val bottom = minOf(h - 1, y + 2) * width
            rows.copyInto(dst, 2 * row, row, row + width)
            for (x in 0 until width) {
                dst[2 * row + width + x] = midpoint(
                    rows[top + x], rows[row + x], rows[row + width + x], rows[bottom + x]
                )
            }
        }
        rows.copyInto(dst, dst.size - width, rows.size - width)
    }
}
