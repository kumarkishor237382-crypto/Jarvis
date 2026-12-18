package com.jarvis.assistant.ui.orb

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pre-computes evenly distributed unit-sphere coordinates and projects them into a
 * reusable primitive buffer with zero per-frame heap allocations.
 */
class FibonacciSphere(val pointCount: Int = DEFAULT_POINT_COUNT) {

    class ProjectionBuffer(val size: Int) {
        val screenX = FloatArray(size)
        val screenY = FloatArray(size)
        val depth = FloatArray(size)
        val perspective = FloatArray(size)
        val sortedIndices = IntArray(size) { it }
    }

    private val baseX = FloatArray(pointCount)
    private val baseY = FloatArray(pointCount)
    private val baseZ = FloatArray(pointCount)
    private val waveSeed = FloatArray(pointCount)

    init {
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        val denom = (pointCount - 1).coerceAtLeast(1).toDouble()
        for (i in 0 until pointCount) {
            val y = 1.0 - (i.toDouble() / denom) * 2.0
            val r = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * i
            baseX[i] = (cos(theta) * r).toFloat()
            baseY[i] = y.toFloat()
            baseZ[i] = (sin(theta) * r).toFloat()
            waveSeed[i] = ((theta * 2.0 + y * 5.0) % (2.0 * PI)).toFloat()
        }
    }

    fun projectInto(
        buffer: ProjectionBuffer,
        angleY: Float,
        angleX: Float,
        radiusPx: Float,
        centerX: Float,
        centerY: Float,
        waveAmp: Float,
        wavePhase: Float
    ) {
        val cosY = cos(angleY)
        val sinY = sin(angleY)
        val cosX = cos(angleX)
        val sinX = sin(angleX)

        val sxArr = buffer.screenX
        val syArr = buffer.screenY
        val depthArr = buffer.depth
        val perspArr = buffer.perspective
        val indices = buffer.sortedIndices

        for (i in 0 until pointCount) {
            val bx = baseX[i]
            val by = baseY[i]
            val bz = baseZ[i]

            val radialBoost = if (waveAmp > 0.001f) {
                1f + waveAmp * sin(wavePhase + waveSeed[i] + by * 4.2f)
            } else {
                1f
            }

            val px = bx * radialBoost
            val py = by * radialBoost
            val pz = bz * radialBoost

            val x1 = px * cosY + pz * sinY
            val z1 = -px * sinY + pz * cosY
            val y2 = py * cosX - z1 * sinX
            val z2 = py * sinX + z1 * cosX

            val persp = 2.8f / (2.8f - z2 * 0.6f)
            sxArr[i] = centerX + x1 * radiusPx * persp
            syArr[i] = centerY + y2 * radiusPx * persp
            depthArr[i] = z2
            perspArr[i] = persp
        }

        // Insertion sort on nearly-sorted frame-to-frame depth indices: O(N) typical, 0 allocations.
        for (i in 1 until pointCount) {
            val keyIdx = indices[i]
            val keyDepth = depthArr[keyIdx]
            var j = i - 1
            while (j >= 0 && depthArr[indices[j]] > keyDepth) {
                indices[j + 1] = indices[j]
                j--
            }
            indices[j + 1] = keyIdx
        }
    }

    companion object {
        const val DEFAULT_POINT_COUNT = 560
    }
}
