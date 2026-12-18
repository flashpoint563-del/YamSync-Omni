package io.github.audiz.ui

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * A divergence-free disturbance on top of a diagonal through-flow.
 * Velocities are measured in grid cells per fixed step. The outer ring is a halo.
 */
internal class PaintFluid(val width: Int, val height: Int, seed: Int) {
    private val size = width * height
    private val u = FloatArray(size)
    private val v = FloatArray(size)
    private val nextU = FloatArray(size)
    private val nextV = FloatArray(size)
    private val pressure = FloatArray(size)
    private val divergence = FloatArray(size)
    private val transported = FloatArray(size)
    private val scratch = FloatArray(size)
    val pigments = Array(9) { FloatArray(size) }
    private var time = 0f
    private var accumulator = 0f
    private var strength = 0f
    private val scale = minOf(width, height).toFloat()

    private val origin = Random(seed).nextFloat() * 6.28f
    var travel = 0f
        private set
    val current = InkCurrent(seed)
    val fraction get() = (accumulator / STEP).coerceIn(0f, 1f)
    private val stream = FloatArray(size)
    private val hold = FloatArray(size)
    private val flowX = FloatArray(size)
    private val flowY = FloatArray(size)
    private val lagX = FloatArray(size)
    private val lagY = FloatArray(size)
    private val viscosity = floatArrayOf(.85f, .22f, .53f, .08f, .4f, .94f, .32f, .68f, .14f)
    private var shear = 0f
    val cells = FloatArray(size)
    val fresh = FloatArray(size) { 1f }
    private val nextCells = FloatArray(size)
    private val nextFresh = FloatArray(size)
    private var bloomAt = 7f
    private var growUntil = 0f
    private var pearlAt = 15f
    var release = 0f
        private set
    private var paletteKey: Any? = null
    private var initialized = false

    fun palette(key: Any?) {
        if (initialized && key != paletteKey) {
            interior { i, _, _ -> fresh[i] = 0f }
        }
        initialized = true
        paletteKey = key
    }

    // Optical tracers share one pressure solve. No colour data enters the solver.
    val deep = FloatArray(size)
    val surface = FloatArray(size)
    val folds = FloatArray(size)
    val interfaceStrength = FloatArray(size)
    private val nextDeep = FloatArray(size)
    private val nextSurface = FloatArray(size)
    private val nextFolds = FloatArray(size)
    private val resistance = FloatArray(size)
    private val density = FloatArray(size)
    val fibers = FloatArray(size)
    private val random = Random(seed)
    val flecks = FloatArray(if (width >= 32) 2400 else 640) { random.nextFloat() }
    private val momentum = FloatArray(flecks.size)
    val exchangedMass = DoubleArray(pigments.size)

    init {
        // Start midway through a pour. The same continuous source supplies both inlets.
        interior { i, x, y -> source(i, x, y) }
    }

    private fun source(i: Int, x: Int, y: Int) {
        val px = x / scale + travel * .38f
        val py = y / scale + travel
        val cross = px - .38f * py
        val bend = .24f * sin(3.2f * py + 1.7f * cross + origin) +
            .09f * sin(5.1f * cross - 2.3f * py + origin)
        val strand = cross + bend + .042f * sin(12f * (bend + cross) + py * 3f)
        val zone = (1f - x / (width - 1f)) + 2f * (1f - y / (height - 1f))
        val position = strand * 2.85f + py * .56f + origin + (if (time > 0f) zone * 2f else 0f)
        fibers[i] = .5f + .3f * sin(strand * 19f + py) + .2f * sin(position * 11f)
        deep[i] = .5f + .5f * sin(position * 1.63f + origin)
        surface[i] = .5f + .5f * sin(strand * 15f - py * 2.7f + origin)
        val lane = kotlin.math.floor(position).toInt()
        val fraction = position - lane
        val t = fraction * fraction * (3f - 2f * fraction)
        val first = (lane.mod(9) * 5) % 9
        val second = (first + 5) % 9
        for (dye in pigments) dye[i] = 0f
        pigments[first][i] = 1f - t
        pigments[second][i] = t
    }

    private fun feed() {
        for (x in 1 until width - 1) {
            source(x, x, 0)
            source((height - 1) * width + x, x, height - 1)
        }
        for (y in 1 until height - 1) source(y * width, 0, y)
        for (y in 1 until height - 1) source(y * width + width - 1, width - 1, y)
    }

    private inline fun interior(block: (Int, Int, Int) -> Unit) {
        for (y in 1 until height - 1) for (x in 1 until width - 1) block(y * width + x, x, y)
    }

    fun needsStep(seconds: Float) = accumulator + seconds >= STEP

    fun advance(seconds: Float, bass: Float, energy: Float) {
        accumulator += seconds.coerceIn(0f, .10f)
        while (accumulator >= STEP) {
            accumulator -= STEP
            strength += (bass - strength) * .216f
            time += STEP
            shear += (energy - shear) * .175f
            travel += (.32f + .11f * strength) / 32f
            current.observe(time, width, height, flowX, flowY)
            current.update(time, strength, shear)
            feed()
            channel()
            composition()
            velocity(shear)
            interior { i, _, _ ->
                flowX[i] += u[i]
                flowY[i] += v[i]
                val response = if (time <= STEP) 1f else .14f - .06f * density[i]
                lagX[i] += response * (flowX[i] - lagX[i])
                lagY[i] += response * (flowY[i] - lagY[i])
            }
            carryDetails()
            // Two half steps keep diagonal advection and fourth-order diffusion
            // stable at the fastest part of the inlet.
            pigments.forEachIndexed { index, dye ->
                transport(dye, index)
                transport(dye, index)
                dampInkChecks(dye, width, height, scratch, .085f)
            }
        }
    }

    private fun composition() {
        interior { i, _, _ ->
            var mass = 0f
            var viscous = 0f
            var square = 0f
            var gradient = 0f
            for (k in pigments.indices) {
                val dye = pigments[k]
                val c = dye[i]
                mass += c
                viscous += c * viscosity[k]
                square += c * c
                gradient += kotlin.math.abs(dye[i + 1] - dye[i - 1]) +
                    kotlin.math.abs(dye[i + width] - dye[i - width])
            }
            density[i] = (mass * .63f).coerceIn(0f, 1f)
            val mixing = (1f - square / (mass * mass + .001f)).coerceIn(0f, 1f)
            resistance[i] = (.72f * viscous / mass.coerceAtLeast(.01f) + .28f * mixing).coerceIn(0f, 1f)
            interfaceStrength[i] = (gradient * .48f * (.65f + mixing)).coerceIn(0f, 1f)
        }
    }

    private fun bloom() {
        // Seed adjacent droplets in a quiet pocket. The same flow stretches
        // their shared concentration field and ultimately erodes the neck.
        var best = -1f
        var center = 0
        for (k in 0..15) {
            val i = random.nextInt(4, height - 4) * width + random.nextInt(4, width - 4)
            val score = hold[i] - flowX[i] * flowX[i] - flowY[i] * flowY[i] - cells[i]
            if (score > best) {
                best = score
                center = i
            }
        }
        if (center == 0) return
        val radius = (scale * .054f).coerceAtLeast(2.15f)
        for (y in -3..3) for (x in -3..3) {
            val i = center + y * width + x
            val dx = kotlin.math.abs(x.toFloat()) - radius * .62f
            val drop = (1f - (dx * dx + y * y) / (radius * radius)).coerceAtLeast(0f)
            cells[i] = maxOf(cells[i], drop * .21f)
        }
    }

    private fun carryDetails() {
        if (time >= bloomAt && current.detail > .76f && width > 9 && height > 9) {
            bloom()
            growUntil = time + 3.8f
            bloomAt = time + 9f + random.nextFloat() * 15f
        }
        if (time >= pearlAt && current.detail > .76f) {
            release = 1f
            pearlAt = time + 18f + random.nextFloat() * 28f
        }
        release *= .967f
        interior { i, x, y ->
            val sx = (x - flowX[i]).coerceIn(.01f, width - 1.01f)
            val sy = (y - flowY[i]).coerceIn(.01f, height - 1.01f)
            val slip = 1.13f - .12f * resistance[i]
            val dx = (x - lagX[i] * .72f).coerceIn(.01f, width - 1.01f)
            val dy = (y - lagY[i] * .72f).coerceIn(.01f, height - 1.01f)
            nextDeep[i] = sample(deep, dx, dy)
            nextSurface[i] = sample(surface,
                (x - flowX[i] * slip).coerceIn(.01f, width - 1.01f),
                (y - flowY[i] * slip).coerceIn(.01f, height - 1.01f))
            // Retain strain along moving interfaces. Rigid rotation contributes no strain.
            val shearRate = flowX[i + width] - flowX[i - width] + flowY[i + 1] - flowY[i - 1]
            val stretch = flowX[i + 1] - flowX[i - 1] - flowY[i + width] + flowY[i - width]
            val strain = kotlin.math.sqrt(shearRate * shearRate + stretch * stretch)
            nextFolds[i] = (sample(folds, sx, sy) * .949f +
                strain * (.066f + .22f * interfaceStrength[i])).coerceIn(0f, 1f)
            scratch[i] = sample(fibers, sx, sy)
            val old = sample(fresh, sx, sy)
            nextFresh[i] = old + (1f - old) * .009f
            val c = sample(cells, sx, sy)
            val growth = if (time > growUntil) -.022f else .046f
            nextCells[i] = (c + .016f * laplacian(cells, i) +
                c * (growth * (1f - c) - .009f)).coerceIn(0f, 1f)
        }
        for (y in 1 until height - 1) {
            val row = y * width
            scratch.copyInto(fibers, row + 1, row + 1, row + width - 1)
        }
        interior { i, _, _ ->
            deep[i] = nextDeep[i]
            surface[i] = nextSurface[i]
            folds[i] = nextFolds[i] + .075f * laplacian(nextFolds, i)
            fresh[i] = nextFresh[i]
            cells[i] = nextCells[i]
        }
        for (k in flecks.indices step 2) {
            val x = 1f + flecks[k] * (width - 3)
            val y = 1f + flecks[k + 1] * (height - 3)
            val i = y.toInt() * width + x.toInt()
            val dx = sample(flowX, x, y)
            val dy = sample(flowY, x, y)
            // Per twenty grains: ten suspended, seven drawn into seams, three coarse.
            val group = k / 2 % 20
            val response = if (group < 10) 1f else .12f
            momentum[k] += response * (dx - momentum[k])
            momentum[k + 1] += response * (dy - momentum[k + 1])
            val mobility = when (group) {
                in 0..9 -> 1f
                in 10..16 -> .74f
                else -> .095f * (1f - hold[i])
            }
            var peak = 0f
            for (dye in pigments) peak = maxOf(peak, dye[i])
            val edge = maxOf(interfaceStrength[i], 1f - kotlin.math.abs(peak - .5f) * 4f)
            val wall = minOf(x - 1f, width - 2f - x, y - 1f, height - 2f - y)
            val lift = (release + .65f * strength + dx * dx + dy * dy).coerceIn(0f, 1f)
            val drag = (1f - wall * .4f).coerceAtLeast(0f) * .8f
            val speed = (mobility + (1f - mobility) * lift * (if (group >= 17) .38f else .78f)) *
                (1f - maxOf(.81f * edge, drag) * (1f - lift))
            val capture = if (group in 10..16) .15f * (1f - lift) else 0f
            val pullX = capture * (interfaceStrength[i + 1] - interfaceStrength[i - 1])
            val pullY = capture * (interfaceStrength[i + width] - interfaceStrength[i - width])
            flecks[k] += (momentum[k] * speed + pullX) / (width - 3)
            flecks[k + 1] += (momentum[k + 1] * speed + pullY) / (height - 3)
            if (flecks[k] !in 0f..1f || flecks[k + 1] !in 0f..1f) {
                val bottom = random.nextBoolean()
                val side = .65f + .35f * random.nextFloat()
                val fx = if (bottom) side else 1f
                val fy = if (bottom) 1f else side
                flecks[k] = if (current.corner in 1..2) 1f - fx else fx
                flecks[k + 1] = if (current.corner >= 2) 1f - fy else fy
                momentum[k] = 0f
                momentum[k + 1] = 0f
            }
        }
    }

    private fun sample(field: FloatArray, x: Float, y: Float): Float {
        val i = y.toInt() * width + x.toInt()
        val fx = x - x.toInt()
        val fy = y - y.toInt()
        val a = field[i] + fx * (field[i + 1] - field[i])
        val b = field[i + width] + fx * (field[i + width + 1] - field[i + width])
        return a + fy * (b - a)
    }

    // Differences of a stream function give balanced face fluxes even where
    // the channel narrows. Flattening it around a pool diverts flow around it.
    private fun channel() {
        val w = width - 2f
        val h = height - 2f
        val rate = .36f * (scale / 32f).coerceIn(.5f, 1.25f) * h * current.speed
        val phase = origin + time * .115f
        val left = .30f + .14f * sin(phase)
        val right = .70f + .14f * cos(phase * .82f)
        val ay = .39f + .09f * sin(phase * .75f)
        val by = .62f + .10f * cos(phase)
        val poolA = current.stream(left, ay)
        val poolB = current.stream(right, by)
        val growA = .67f + .33f * cos(phase * 1.7f)
        val growB = .69f - .31f * sin(phase * 1.3f)
        for (y in 0 until height - 1) {
            val fy = y / h
            for (x in 0 until width - 1) {
                val fx = x / w
                val i = y * width + x
                val a = (fx - left) * (fx - left) * 24f + (fy - ay) * (fy - ay) * 53f
                val b = (fx - right) * (fx - right) * 24f + (fy - by) * (fy - by) * 53f
                val ma = (growA - a).coerceAtLeast(0f)
                val mb = (growB - b).coerceAtLeast(0f)
                val wall = (minOf(fx, 1f - fx, fy, 1f - fy) * 12f).coerceIn(0f, 1f)
                val mask = (ma + mb).coerceAtMost(1f)
                hold[i] = mask * mask * (3f - 2f * mask) * wall
                val base = current.stream(fx, fy)
                val pool = (ma * poolA + mb * poolB) / (ma + mb).coerceAtLeast(.0001f)
                stream[i] = rate * (base + (pool - base) * hold[i] * .83f)
            }
        }
        // Smooth the potential, preserving both the wall flux and zero divergence.
        stream.copyInto(scratch)
        for (y in 1 until height - 2) for (x in 1 until width - 2) {
            val i = y * width + x
            stream[i] += .14f * laplacian(scratch, i)
        }
        for (y in 0 until height - 1) for (x in 0 until width - 1) {
            val i = y * width + x
            if (y > 0) flowX[i] = stream[i] - stream[i - width]
            if (x > 0) flowY[i] = stream[i - 1] - stream[i]
        }
    }

    private fun velocity(energy: Float) {
        // A broad shear carries smaller counter-rotating vortices past the frame.
        val drive = (.005f + .009f * energy) * current.curl * (.68f + .32f * current.detail)
        val phase = time * .17f + origin
        val cx = width * (.50f + .31f * sin(phase))
        val cy = height * (.53f + .32f * cos(phase * .81f))
        val radius = scale * .31f
        val radius2 = radius * radius
        val sideX = width * (.52f - .32f * sin(phase + .75f))
        val sideY = height * (.52f - .35f * cos(phase))
        interior { i, x, y ->
            val dx = x - cx
            val dy = y - cy
            val ax = x - sideX
            val ay = y - sideY
            val torque = drive * radius / (radius2 + dx * dx + dy * dy)
            val counter = drive * radius * .65f / (.32f * radius2 + ax * ax + ay * ay)
            val sx = (x - u[i] - flowX[i]).coerceIn(.01f, width - 1.01f)
            val sy = (y - v[i] - flowY[i]).coerceIn(.01f, height - 1.01f)
            nextU[i] = sample(u, sx, sy) * .969f + .042f * laplacian(u, i) - torque * dy + counter * ay
            nextV[i] = sample(v, sx, sy) * .969f + .042f * laplacian(v, i) + torque * dx - counter * ax
        }
        for (k in 0..1) {
            val age = (time * .075f + k * .5f) % 1f
            val sign = if (k % 2 == 0) 1f else -1f
            val centerX = width * (.66f - age * .38f + .29f * sin(phase + k * 2.4f))
            val centerY = height * (1f - age)
            val r = scale * (.15f + .032f * k)
            val force = .65f * current.detail * sign * drive * sin(age * 3.141593f) / r
            for (y in maxOf(1, (centerY - r).toInt())..minOf(height - 2, (centerY + r).toInt())) {
                for (x in maxOf(1, (centerX - r).toInt())..minOf(width - 2, (centerX + r).toInt())) {
                    val dx = x - centerX
                    val dy = y - centerY
                    val taper = (1f - (dx * dx + dy * dy) / (r * r)).coerceAtLeast(0f)
                    val spin = force * taper * taper * 3f
                    nextU[y * width + x] -= spin * dy
                    nextV[y * width + x] += spin * dx
                }
            }
        }
        // Filter short spatial ripples before projection, never across a wall.
        interior { i, _, _ ->
            val viscosity = .074f + .063f * resistance[i]
            val drag = 1f - .012f * density[i] * resistance[i]
            scratch[i] = nextU[i] * drag + viscosity * laplacian(nextU, i)
            transported[i] = nextV[i] * drag + viscosity * laplacian(nextV, i)
        }
        // Face velocities use the same discrete divergence as the pressure solve.
        interior { i, x, y ->
            nextU[i] = scratch[i] * (1f - .55f * hold[i])
            nextV[i] = transported[i] * (1f - .55f * hold[i])
            // Partial slip. Redirect incident momentum along closed walls.
            if (x == 1 || x == width - 2) {
                val side = if (x == 1) -1f else 1f
                val impact = (side * flowX[if (x == 1) i else i - 1]).coerceAtLeast(0f)
                nextV[i] = .83f * nextV[i] + impact * (flowY[i + width] - flowY[i - width]) * .35f
            }
            if (y == 1 || y == height - 2) {
                val side = if (y == 1) -1f else 1f
                val impact = (side * flowY[if (y == 1) i else i - width]).coerceAtLeast(0f)
                nextU[i] = .83f * nextU[i] + impact * (flowX[i + 1] - flowX[i - 1]) * .35f
            }
            if (x == width - 2) nextU[i] = 0f
            if (y == height - 2) nextV[i] = 0f
        }
        // Filter before projection so the pressure solve accounts for the correction.
        dampInkChecks(nextU, width - 1, height, scratch, .045f, width)
        dampInkChecks(nextV, width, height - 1, scratch, .045f)
        interior { i, _, _ ->
            divergence[i] = nextU[i] - nextU[i - 1] + nextV[i] - nextV[i - width]
        }
        dampInkChecks(pressure, width, height, scratch, .04f)
        // Warm-start the pressure solve from the previous frame.
        repeat(8) {
            interior { i, x, y ->
                val left = if (x == 1) i else i - 1
                val right = if (x == width - 2) i else i + 1
                val top = if (y == 1) i else i - width
                val bottom = if (y == height - 2) i else i + width
                pressure[i] = .25f * (pressure[left] + pressure[right] + pressure[top] +
                    pressure[bottom] - divergence[i])
            }
        }
        interior { i, x, y ->
            u[i] = if (x == width - 2) 0f else
                (nextU[i] - (pressure[i + 1] - pressure[i])).coerceIn(-.164f, .164f)
            v[i] = if (y == height - 2) 0f else
                (nextV[i] - (pressure[i + width] - pressure[i])).coerceIn(-.164f, .164f)
        }
    }

    private fun laplacian(field: FloatArray, i: Int) =
        field[i - 1] + field[i + 1] + field[i - width] + field[i + width] - 4f * field[i]

    private fun transport(dye: FloatArray, index: Int) {
        val thick = viscosity[index]
        val mobility = .5f * (1.09f - .24f * thick)
        val inertia = .62f * thick
        val cohesion = .031f + .015f * thick
        val tension = .0125f + .0045f * thick
        val diffusion = .004f * (1f - thick) * current.mixing
        fun speed(now: Float, lag: Float) = mobility * (now + inertia * (lag - now))
        // Cahn-Hilliard chemical potential. Diffusion smooths the interface while
        // the double well keeps pigment-rich regions distinct over long runs.
        interior { i, _, _ ->
            val c = dye[i]
            scratch[i] = .5f * (diffusion * c + cohesion * c * (1f - c) * (1f - 2f * c) -
                tension * (.92f + .16f * resistance[i]) * laplacian(dye, i))
            transported[i] = c
        }
        interior { i, x, y ->
            if (x < width - 2) flux(dye, i, i + 1, speed(flowX[i], lagX[i]))
            if (y < height - 2) flux(dye, i, i + width, speed(flowY[i], lagY[i]))
        }
        // Open boundaries: count only the amount actually admitted or drained.
        for (y in 1 until height - 1) {
            val left = y * width + 1
            val right = left + width - 3
            boundary(index, left, left - 1, flowX[left - 1] * mobility, dye)
            boundary(index, right, right + 1, -flowX[right] * mobility, dye)
        }
        for (x in 1 until width - 1) {
            val top = width + x
            val bottom = (height - 2) * width + x
            boundary(index, top, top - width, flowY[top - width] * mobility, dye)
            boundary(index, bottom, bottom + width, -flowY[bottom] * mobility, dye)
        }
        for (y in 1 until height - 1) {
            val offset = y * width
            transported.copyInto(dye, offset + 1, offset + 1, offset + width - 1)
        }
    }

    private fun boundary(index: Int, i: Int, outer: Int, speed: Float, dye: FloatArray) {
        val delta = speed * dye[if (speed > 0f) outer else i]
        val previous = transported[i]
        transported[i] = (previous + delta).coerceIn(0f, 1f)
        exchangedMass[index] += (transported[i] - previous).toDouble()
    }

    // Shared face flux keeps the integrated mass of each pigment constant.
    private fun flux(dye: FloatArray, i: Int, j: Int, speed: Float) {
        val a = transported[i]
        val b = transported[j]
        // A limited second-order face value avoids smearing narrow pigment trails.
        val stride = j - i
        val gradient = dye[j] - dye[i]
        val upstream = if (speed >= 0f) dye[i] - dye[i - stride] else dye[j + stride] - dye[j]
        val slope = when {
            gradient * upstream <= 0f -> 0f
            gradient > 0f -> minOf(gradient, upstream)
            else -> maxOf(gradient, upstream)
        }
        val face = if (speed >= 0f) dye[i] + .5f * (1f - speed) * slope
            else dye[j] - .5f * (1f + speed) * slope
        val amount = (speed * face + scratch[i] - scratch[j])
            .coerceIn(-minOf(b, 1f - a), minOf(a, 1f - b))
        transported[i] = (a - amount).coerceIn(0f, 1f)
        transported[j] = (b + amount).coerceIn(0f, 1f)
    }

    private companion object {
        const val STEP = 1f / 20f
    }
}

internal fun inkElapsed(delta: Float): Float =
    ((if (delta < -31f) delta + 32f else delta) / FLUID_BASE_FLOW_SPEED).coerceIn(0f, .10f)


// A particle reaches zero opacity before its position wraps to an inlet.
internal fun inkFleckFade(x: Float, y: Float): Float {
    val t = (minOf(x, y, 1f - x, 1f - y) * 24f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Only exchange the gap between strictly separated diagonals. Each cell belongs
// to at most four blocks, so a gain <= 1/8 cannot reverse a uniform checkerboard.
internal fun dampInkChecks(
    field: FloatArray, width: Int, height: Int, delta: FloatArray, gain: Float, stride: Int = width
) {
    delta.fill(0f)
    for (y in 1 until height - 2) for (x in 1 until width - 2) {
        val i = y * stride + x
        val j = i + stride
        val a = field[i]
        val b = field[i + 1]
        val c = field[j]
        val d = field[j + 1]
        val gap = if (a > b) minOf(a, d) - maxOf(b, c) else minOf(b, c) - maxOf(a, d)
        if (gap <= 0f) continue
        val transfer = if (a > b) gain * gap else -gain * gap
        delta[i] -= transfer
        delta[j + 1] -= transfer
        delta[i + 1] += transfer
        delta[j] += transfer
    }
    for (y in 1 until height - 1) for (x in 1 until width - 1) {
        val i = y * stride + x
        field[i] += delta[i]
    }
}
