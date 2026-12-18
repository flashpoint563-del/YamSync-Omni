package io.github.audiz.ui

import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** All timers run in simulation seconds, so pauses also stop the choreography. */
internal class InkCurrent(seed: Int) {
    private val rng = Random(seed xor 0x713a)
    private fun between(a: Float, b: Float) = a + (b - a) * rng.nextFloat()


    private class Jet(val corner: Int, val offset: Float, val width: Float, val power: Float) {
        val left = corner == 1 || corner == 2
        val top = corner >= 2
        var gain = 0f
        var bend = 0f
        var pulse = 0f

        // Flat ends close the walls outside the inlet and its matching drain.
        fun stream(x: Float, y: Float): Float {
            val a = if (left) 1f - x else x
            val b = if (top) 1f - y else y
            val z = (a - b - offset - bend * a * (1f - a) * b * (1f - b))
            val t = (z / width).coerceIn(-1f, 1f)
            val gate = ((a + b - 1.38f) / .62f).coerceAtLeast(0f)
            val profile = width * t * (1f - t * t / 3f)
            // The incident jet hits a closed corner. Only two short slots,
            // well away from the impact, let paint escape along either wall.
            val interior = (1f - (.29f - a).coerceAtLeast(0f) / .29f) *
                (1f - (.29f - b).coerceAtLeast(0f) / .29f)
            val drains = width * (2f / 3f) *
                (smooth((a - .40f) / .27f) - smooth((b - .40f) / .27f))
            val split = drains + (profile - drains) * interior * (2f - interior)
            // Closed return lobes pull the two wall streams back into the bulk.
            val roll = (a - b) * a * b * (1f - a) * (1f - b) *
                (1f - (a + b) / .92f).coerceAtLeast(0f)
            return gain * (split * (1f + pulse * gate * gate) + 10f * roll)
        }
    }

    private enum class Style(val speed: Float, val mixing: Float, val curl: Float) {
        OIL(.71f, .52f, .65f), INK(1f, 2f, 1.2f), MARBLE(1f, 1f, 1f),
        ACRYLIC(.86f, .35f, .96f), EDDY(.76f, .85f, 1.86f), STILL(.42f, .6f, .44f)
    }

    // Clockwise coordinates along one wall. A compact inlet and a displaced
    // drain have equal flux. The normal taper turns the stream into the pool.
    private class SideJet(val zone: Int, val edge: Int, val center: Float, val power: Float, val width: Float) {
        fun stream(x: Float, y: Float): Float {
            val depth = when (edge) { 0 -> y; 1 -> 1f - x; 2 -> 1f - y; else -> x }
            if (depth >= .53f) return 0f
            val along = when (edge) { 0 -> x; 1 -> y; 2 -> 1f - x; else -> 1f - y }
            val drain = center + if (center < .5f) .32f else -.32f
            val feed = smooth((along - center) / width + .5f)
            val exit = smooth((along - drain) / .20f + .5f)
            return power * width * (exit - feed) * (1f - smooth(depth / .53f)) / 1.5f
        }
    }

    private val selector = Random(seed xor 0x37b2)
    private val stillness = FloatArray(12)
    private val motion = FloatArray(12)
    private val alignment = FloatArray(12)
    private val samples = IntArray(12)
    private var checkAt = 4.5f
    private var replaceAt = 12f
    private var switched = -5f
    private var side = SideJet(2, 0, .83f, .26f, .18f)
    private var previous: SideJet? = null
    private var previousZone = -1
    private var fade = 1f
    private var sideGain = 1f
    var detail = 1f
        private set
    val sideZone get() = side.zone

    fun observe(time: Float, w: Int, h: Int, u: FloatArray, v: FloatArray) {
        if (time < checkAt) return
        checkAt = time + 4f + 2f * selector.nextFloat()
        motion.fill(0f)
        alignment.fill(0f)
        samples.fill(0)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val z = (y - 1) * 4 / (h - 2) * 3 + (x - 1) * 3 / (w - 2)
            motion[z] += abs(u[i]) + abs(v[i])
            alignment[z] += when {
                z < 3 -> v[i]
                z >= 9 -> -v[i]
                z % 3 == 0 -> u[i]
                z % 3 == 2 -> -u[i]
                else -> 0f
            }
            samples[z]++
        }
        var best = -Float.MAX_VALUE
        var target = -1
        for (z in motion.indices) {
            val speed = motion[z] / samples[z].coerceAtLeast(1)
            stillness[z] = .65f * stillness[z] + .35f / (1f + 10f * speed)
            if (z == side.zone || z == previousZone) continue
            val x = (z % 3 + .5f) / 3f
            val y = (z / 3 + .5f) / 4f
            val distance = (if (jet.left) x else 1f - x) + (if (jet.top) y else 1f - y)
            if (distance < .55f) continue
            val score = stillness[z] + .16f * distance + .35f * alignment[z] / samples[z].coerceAtLeast(1)
            if (score > best) {
                best = score
                target = z
            }
        }
        if (time < replaceAt || target < 0 || colliding || fading != null) return
        val edge = when {
            target < 3 -> 0
            target >= 9 -> 2
            target % 3 == 0 -> 3
            target % 3 == 2 -> 1
            target == 4 -> 0
            else -> 2
        }
        val x = (target % 3 + .5f) / 3f
        val y = (target / 3 + .5f) / 4f
        val center = when (edge) { 0 -> x; 1 -> y; 2 -> 1f - x; else -> 1f - y }
        previousZone = side.zone
        previous = side
        side = SideJet(target, edge, center, .2f + selector.nextFloat() * .15f, .12f + selector.nextFloat() * .1f)
        switched = time
        replaceAt = time + 10f + selector.nextFloat() * 10f
    }

    private var jet = Jet(0, 0f, .39f, 1f)
    private var fading: Jet? = null
    private var opposing: Jet? = null
    private var lastCorner = -1
    private var changeAt = between(22f, 34f)
    private var rise = 0f
    private var fall = 0f
    private var born = -10f
    private var clashAt = -30f
    private var lastClash = false
    private var slow = 0f
    private var quick = 0f
    private var style = Style.MARBLE
    private var lastStyle = Style.OIL
    private var styleAt = between(13f, 20f)
    private var transition = 10f
    private var progress = 1f
    var mixing = 1f
        private set
    var curl = 1f
        private set
    var speed = 1f
        private set
    val corner get() = jet.corner
    val colliding get() = opposing != null
    val activeCount get() = 1 + (if (fading == null) 0 else 1) + (if (colliding) 1 else 0)

    fun update(time: Float, bass: Float, mids: Float) {
        val energy = bass * .55f + mids * .45f
        quick += .077f * (energy - quick)
        slow += .0075f * (energy - slow)
        if (time >= styleAt) {
            var next: Style
            do {
                next = Style.entries[rng.nextInt(Style.entries.size)]
            } while (next == style || next == lastStyle)
            lastStyle = style
            style = next
            progress = 0f
            transition = between(8f, 15f)
            styleAt = time + transition + between(9f, 23f)
        }
        progress = (progress + 1f / (20f * transition)).coerceAtMost(1f)
        val t = smooth(progress)
        mixing = lastStyle.mixing + t * (style.mixing - lastStyle.mixing)
        curl = lastStyle.curl + t * (style.curl - lastStyle.curl)
        speed = (lastStyle.speed + t * (style.speed - lastStyle.speed)) *
            (1f + .3f * (quick - slow).coerceIn(-.6f, .4f))

        if (time >= changeAt) {
            var next: Int
            do { next = rng.nextInt(4) } while (next == corner || next == lastCorner)
            lastCorner = corner
            fading = jet
            jet = Jet(next, between(-.22f, .22f), between(.26f, .43f), between(.78f, 1.02f))
            born = time
            rise = between(3f, 6f)
            fall = between(4f, 9f)
            changeAt = time + rise + between(12f, 35f)
            lastClash = false
        }
        val age = time - born
        if (age >= fall) fading = null
        if (!lastClash && age > 9f && time + 9f < changeAt && time - clashAt > 22f &&
            (quick - slow > .16f || rng.nextFloat() < .0022f)) {
            opposing = Jet((corner + 2) % 4, -.09f - jet.offset, .29f, .83f)
            lastClash = true
            clashAt = time
        }
        val elapsed = time - clashAt
        if (elapsed >= 9f) opposing = null
        val clash = smooth(elapsed / 3f) * smooth((9f - elapsed) / 4f)
        fade = smooth((time - switched) / 4f)
        if (fade >= 1f) previous = null
        sideGain = (1f + .14f * bass) * (1f - .42f * clash)
        val overlap = if (fading == null) 0f else smooth(age / rise) * (1f - smooth(age / fall))
        detail = (1f - .58f * clash - .45f * overlap - .13f * quick).coerceIn(.35f, 1f)
        fun drive(j: Jet, weight: Float) {
            j.gain = weight * j.power * (if (j.left == j.top) 1f else -1f)
            j.bend = .85f * sin(time * .27f + j.corner * 1.6f) + .45f * sin(time * .41f)
            j.pulse = .49f * bass
        }
        drive(jet, (if (born < 0f) 1f else smooth(age / rise)) * (1f - .29f * clash))
        fading?.let { drive(it, 1f - smooth(age / fall)) }
        opposing?.let { drive(it, clash) }
    }

    fun stream(x: Float, y: Float): Float = jet.stream(x, y) +
        (fading?.stream(x, y) ?: 0f) + (opposing?.stream(x, y) ?: 0f) + sideGain *
        (fade * side.stream(x, y) + (1f - fade) * (previous?.stream(x, y) ?: 0f))
}
