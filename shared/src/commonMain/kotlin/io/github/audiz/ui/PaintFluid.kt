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
    val fresh = FloatArray(size) { 1f }
    private val nextFresh = FloatArray(size)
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
    val fleckLight = FloatArray(flecks.size / 2)
    // At most two physics steps separate published frames. A byte also
    // distinguishes particles that leave and re-enter on consecutive steps.
    val fleckGeneration = ByteArray(fleckLight.size)
    val exchangedMass = DoubleArray(pigments.size)

    init {
        // Start midway through a pour. The same continuous source supplies both inlets.
        interior { i, x, y -> source(i, x, y) }
        composition()
        for (index in fleckLight.indices) {
            val x = 1f + flecks[2 * index] * (width - 3)
            val y = 1f + flecks[2 * index + 1] * (height - 3)
            fleckLight[index] = fleckOpacity(index, fleckDeposit(x, y))
        }
    }

    private fun fleckDeposit(x: Float, y: Float) = (sample(interfaceStrength, x, y) * 1.65f).coerceAtMost(1f)

    private fun fleckOpacity(index: Int, deposit: Float): Float = when (index % 20) {
        in 0..6 -> .20f + .28f * deposit
        in 7..17 -> .24f + .70f * deposit
        else -> .32f + .38f * deposit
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

    fun advance(seconds: Float) {
        accumulator += seconds.coerceIn(0f, .10f)
        while (accumulator >= STEP) {
            accumulator -= STEP
            time += STEP
            travel += .01f
            current.observe(time, width, height, flowX, flowY)
            current.update(time)
            feed()
            channel()
            composition()
            velocity()
            var peakFlow = 0f
            var peakLag = 0f
            interior { i, x, y ->
                flowX[i] += u[i]
                flowY[i] += v[i]
                val response = if (time <= STEP) 1f else .14f - .06f * density[i]
                lagX[i] += response * (flowX[i] - lagX[i])
                lagY[i] += response * (flowY[i] - lagY[i])
                // Left and top faces live in the halo. Right and bottom are already updated.
                if (x == 1) lagX[i - 1] += response * (flowX[i - 1] - lagX[i - 1])
                if (y == 1) lagY[i - width] += response * (flowY[i - width] - lagY[i - width])
                peakFlow = maxOf(peakFlow, outflow(flowX, flowY, i))
                peakLag = maxOf(peakLag, outflow(lagX, lagY, i))
            }
            carryDetails()
            carryFlecks()
            pigments.forEachIndexed { index, dye ->
                val thick = viscosity[index]
                val mobility = 1.15f - .37f * thick
                val inertia = .87f * thick
                // The weighted peaks bound the outgoing flux even if the maxima are
                // in different cells. Keep at least two steps for fourth-order diffusion.
                val bound = mobility * ((1f - inertia) * peakFlow + inertia * peakLag)
                val steps = maxOf(2, kotlin.math.ceil(bound / MAX_COURANT).toInt())
                val dt = 1f / steps
                repeat(steps) { transport(dye, index, dt, mobility * dt, inertia) }
                dampInkChecks(dye, width, height, scratch, .085f)
                dampInkStripes(dye, width, height, scratch)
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

    private fun carryDetails() {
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
            scratch[i] = sampleFibers(sx, sy)
            val old = sample(fresh, sx, sy)
            nextFresh[i] = old + (1f - old) * .009f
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
        }
    }

    private fun carryFlecks() {
        for (k in flecks.indices step 2) {
            val x = 1f + flecks[k] * (width - 3)
            val y = 1f + flecks[k + 1] * (height - 3)
            val i = y.toInt() * width + x.toInt()
            val dx = sample(flowX, x, y)
            val dy = sample(flowY, x, y)
            // Seven grains follow the carrier, eleven collect along interfaces,
            // and two heavier flakes lag behind the current.
            val index = k / 2
            val group = index % 20
            val response = when {
                group < 7 -> 1f
                group < 18 -> .42f
                else -> .16f
            }
            momentum[k] += response * (dx - momentum[k])
            momentum[k + 1] += response * (dy - momentum[k + 1])
            val deposit = fleckDeposit(x, y)
            val wall = minOf(x - 1f, width - 2f - x, y - 1f, height - 2f - y)
            val lift = (release + dx * dx + dy * dy).coerceIn(0f, 1f)
            val drag = (1f - wall * .4f).coerceAtLeast(0f) * .8f
            // Vary drift and attraction within each seam so neighbouring
            // grains do not converge onto the same trajectory.
            val mobility = when {
                group < 7 -> 1f
                group < 18 -> .9f - .22f * deposit + .012f * (group - 12)
                else -> .34f - .18f * hold[i]
            }
            val speed = (mobility + (1f - mobility) * lift * .75f) * (1f - drag * (1f - lift))
            var pullX = 0f
            var pullY = 0f
            if (group in 7..17) {
                // A centred gradient avoids snapping to the nearest grid node.
                val capture = (.20f + .024f * (group - 7)) * (1f - .75f * lift)
                pullX = capture * (sample(interfaceStrength, x + .75f, y) - sample(interfaceStrength, x - .75f, y))
                pullY = capture * (sample(interfaceStrength, x, y + .75f) - sample(interfaceStrength, x, y - .75f))
            }
            val target = fleckOpacity(index, deposit)
            fleckLight[index] += .35f * (target - fleckLight[index])
            flecks[k] += (momentum[k] * speed + pullX) / (width - 3)
            flecks[k + 1] += (momentum[k + 1] * speed + pullY) / (height - 3)
            if (flecks[k] !in 0f..1f || flecks[k + 1] !in 0f..1f) {
                val bottom = random.nextBoolean()
                val side = .65f + .35f * random.nextFloat()
                val fx = if (bottom) side else 1f
                val fy = if (bottom) 1f else side
                flecks[k] = if (current.corner in 1..2) 1f - fx else fx
                flecks[k + 1] = if (current.corner >= 2) 1f - fy else fy
                fleckGeneration[index]++
                fleckLight[index] = 0f
                momentum[k] = 0f
                momentum[k + 1] = 0f
            }
        }
    }

    // Only the optical tracer needs the sharper interpolation. Bound both
    // axes to the central pair so a sharp fold cannot create a new extremum.
    private fun sampleFibers(x: Float, y: Float): Float {
        val col = x.toInt()
        val row = y.toInt()
        if (col == 0 || row == 0 || col >= width - 2 || row >= height - 2) {
            return sample(fibers, x, y)
        }
        val i = row * width + col
        val fx = x - col
        return boundedCubic(
            fiberRow(i - width, fx), fiberRow(i, fx),
            fiberRow(i + width, fx), fiberRow(i + 2 * width, fx), y - row
        )
    }

    private fun fiberRow(i: Int, t: Float) =
        boundedCubic(fibers[i - 1], fibers[i], fibers[i + 1], fibers[i + 2], t)

    private fun boundedCubic(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
        val linear = b + t * (c - b)
        val curvature = (1f - t) * (a - 2f * b + c) + t * (b - 2f * c + d)
        return (linear - .35f * t * (1f - t) * curvature).coerceIn(minOf(b, c), maxOf(b, c))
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
        val rate = .40f * (scale / 32f).coerceIn(.5f, 1.25f) * h * current.speed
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
                stream[i] = rate * (base + (pool - base) * hold[i] * .36f)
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

    private fun velocity() {
        // A broad shear carries smaller counter-rotating vortices past the frame.
        val drive = .009f * current.curl * (.68f + .32f * current.detail)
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
            // Concentrate rotation where adjacent pigments slide past each other.
            val shearDrive = drive * (.48f + .72f * interfaceStrength[i])
            val torque = shearDrive * radius / (radius2 + dx * dx + dy * dy)
            val counter = shearDrive * radius * .65f / (.32f * radius2 + ax * ax + ay * ay)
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
                    val i = y * width + x
                    val spin = force * taper * taper * (.25f + 5f * interfaceStrength[i])
                    nextU[i] -= spin * dy
                    nextV[i] += spin * dx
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
            val mobility = 1f - .36f * hold[i]
            nextU[i] = scratch[i] * mobility
            nextV[i] = transported[i] * mobility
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

    private fun outflow(horizontal: FloatArray, vertical: FloatArray, i: Int): Float =
        maxOf(0f, horizontal[i]) + maxOf(0f, -horizontal[i - 1]) +
            maxOf(0f, vertical[i]) + maxOf(0f, -vertical[i - width])

    private fun transport(dye: FloatArray, index: Int, dt: Float, mobility: Float, inertia: Float) {
        val thick = viscosity[index]
        val cohesion = .031f + .015f * thick
        val tension = .0125f + .0045f * thick
        val diffusion = .00256f * (1f - thick) * current.mixing
        fun speed(now: Float, lag: Float) = mobility * (now + inertia * (lag - now))
        // Cahn-Hilliard chemical potential. Diffusion smooths the interface while
        // the double well keeps pigment-rich regions distinct over long runs.
        interior { i, _, _ ->
            val c = dye[i]
            scratch[i] = dt * (diffusion * c + cohesion * c * (1f - c) * (1f - 2f * c) -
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
            boundary(index, left, left - 1, speed(flowX[left - 1], lagX[left - 1]), dye)
            boundary(index, right, right + 1, -speed(flowX[right], lagX[right]), dye)
        }
        for (x in 1 until width - 1) {
            val top = width + x
            val bottom = (height - 2) * width + x
            boundary(index, top, top - width, speed(flowY[top - width], lagY[top - width]), dye)
            boundary(index, bottom, bottom + width, -speed(flowY[bottom], lagY[bottom]), dye)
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
        const val MAX_COURANT = .8f
    }
}

internal fun inkElapsed(delta: Float): Float =
    ((if (delta < -31f) delta + 32f else delta) / FLUID_BASE_FLOW_SPEED).coerceIn(0f, .10f)


// Publish position and brightness together. Rendering never reads a live solver array.
internal class InkFleckFrame(fluid: PaintFluid) {
    val positions = fluid.flecks.copyOf()
    val light = fluid.fleckLight.copyOf()
    val generation = fluid.fleckGeneration.copyOf()

    fun capture(fluid: PaintFluid) {
        fluid.flecks.copyInto(positions)
        fluid.fleckLight.copyInto(light)
        fluid.fleckGeneration.copyInto(generation)
    }

    inline fun drawFrom(
        previous: InkFleckFrame,
        blend: Float,
        count: Int = light.size,
        draw: (Float, Float, Float) -> Unit
    ) {
        for (index in 0 until count) {
            val i = index * 2
            // A recycled grain can already be bright again after two steps.
            val recycled = generation[index] != previous.generation[index]
            val t = if (recycled) 1f else blend
            val x = previous.positions[i] + (positions[i] - previous.positions[i]) * t
            val y = previous.positions[i + 1] + (positions[i + 1] - previous.positions[i + 1]) * t
            val start = if (recycled) 0f else previous.light[index]
            val opacity = start + (light[index] - start) * blend
            draw(x, y, opacity * inkFleckFade(x, y))
        }
    }
}

// A particle reaches zero opacity before its position wraps to an inlet.
internal fun inkFleckFade(x: Float, y: Float): Float {
    val t = (minOf(x, y, 1f - x, 1f - y) * 24f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Require three alternating pairs along one axis. A single seam or a narrow
// ribbon cannot trigger the filter. All exchanges use the same unmodified field.
internal fun dampInkStripes(field: FloatArray, width: Int, height: Int, delta: FloatArray) {
    delta.fill(0f)
    fun check(start: Int, stride: Int) {
        val a = field[start]
        val b = field[start + stride]
        val c = field[start + 2 * stride]
        if ((a - b) * (c - b) <= 0f) return
        val d = field[start + 3 * stride]
        val e = field[start + 4 * stride]
        val f = field[start + 5 * stride]
        val gap = if (a > b) minOf(a, c, e) - maxOf(b, d, f)
            else minOf(b, d, f) - maxOf(a, c, e)
        if (gap <= 0f) return
        // At most six windows per axis touch each cell. 12 * .04 < .5.
        val transfer = if (a > b) .04f * gap else -.04f * gap
        for (pair in 0..2) {
            val i = start + 2 * pair * stride
            delta[i] -= transfer
            delta[i + stride] += transfer
        }
    }
    for (y in 1 until height - 1) for (x in 1 until width - 6) check(y * width + x, 1)
    for (y in 1 until height - 6) for (x in 1 until width - 1) check(y * width + x, width)
    for (y in 1 until height - 1) for (x in 1 until width - 1) {
        val i = y * width + x
        field[i] += delta[i]
    }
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
