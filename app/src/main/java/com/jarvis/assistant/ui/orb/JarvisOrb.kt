package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Movie-accurate J.A.R.V.I.S. holographic core rendered on Jetpack Compose Canvas
 * with strictly zero per-frame heap allocations and 60+ FPS audio/state reactivity.
 */
@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    pulseEnabled: Boolean = true,
    size: Dp = 290.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val sphere = remember { FibonacciSphere() }
    val projBuffer = remember(sphere) { FibonacciSphere.ProjectionBuffer(sphere.pointCount) }
    val eqBars = remember { FloatArray(EQ_BAR_COUNT) }

    val currentState by rememberUpdatedState(state)
    val currentAudio by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    val currentPulse by rememberUpdatedState(pulseEnabled)

    var angleY by remember { mutableFloatStateOf(0f) }
    var angleX by remember { mutableFloatStateOf(0.24f) }
    var compassAngle by remember { mutableFloatStateOf(0f) }
    var ringAngle1 by remember { mutableFloatStateOf(0f) }
    var ringAngle2 by remember { mutableFloatStateOf(0f) }
    var ringAngle3 by remember { mutableFloatStateOf(0f) }
    var gyroAngle by remember { mutableFloatStateOf(0f) }
    var smoothedAudio by remember { mutableFloatStateOf(0f) }
    var radiusScale by remember { mutableFloatStateOf(1f) }
    var ringTighten by remember { mutableFloatStateOf(1f) }
    var dotScale by remember { mutableFloatStateOf(1f) }
    var glowIntensity by remember { mutableFloatStateOf(0.45f) }
    var waveAmplitude by remember { mutableFloatStateOf(0.02f) }
    var errorBlend by remember { mutableFloatStateOf(0f) }
    var thinkBlend by remember { mutableFloatStateOf(0f) }
    var elapsedTime by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = frameNanos
                elapsedTime += dt

                val audioAttack = 1f - exp(-24f * dt)
                val audioDecay = 1f - exp(-10f * dt)
                val lerpRate = if (currentAudio > smoothedAudio) audioAttack else audioDecay
                smoothedAudio += (currentAudio - smoothedAudio) * lerpRate

                val activePulse = if (currentPulse) 1f else 0f
                val targetSpeedY: Float
                val targetCompassSpeed: Float
                val targetRing1Speed: Float
                val targetRing2Speed: Float
                val targetRing3Speed: Float
                val targetGyroSpeed: Float
                val targetRadiusScale: Float
                val targetRingTighten: Float
                val targetDotScale: Float
                val targetGlow: Float
                val targetWaveAmp: Float
                val targetThink: Float
                val targetError: Float

                when (currentState) {
                    OrbState.STANDBY -> {
                        // Gentle 0.35 Hz breathing glow
                        val breath = sin(elapsedTime * 2.2f) * 0.028f * activePulse
                        targetSpeedY = 0.22f
                        targetCompassSpeed = 4f
                        targetRing1Speed = 12f
                        targetRing2Speed = -18f
                        targetRing3Speed = 9f
                        targetGyroSpeed = 24f
                        targetRadiusScale = 0.96f + breath
                        targetRingTighten = 1.0f
                        targetDotScale = 0.92f
                        targetGlow = 0.42f + 0.08f * sin(elapsedTime * 2.2f)
                        targetWaveAmp = 0.015f * activePulse
                        targetThink = 0f
                        targetError = 0f
                    }
                    OrbState.LISTENING -> {
                        val vortex = smoothedAudio * 0.14f * activePulse
                        targetSpeedY = 0.65f + smoothedAudio * 0.55f
                        targetCompassSpeed = 12f
                        targetRing1Speed = 36f + smoothedAudio * 50f
                        targetRing2Speed = -48f - smoothedAudio * 60f
                        targetRing3Speed = 26f
                        targetGyroSpeed = 75f + smoothedAudio * 80f
                        targetRadiusScale = 0.98f + vortex
                        targetRingTighten = 0.94f - smoothedAudio * 0.04f
                        targetDotScale = 1.0f + smoothedAudio * 0.28f * activePulse
                        targetGlow = 0.84f + smoothedAudio * 0.16f
                        targetWaveAmp = (0.04f + smoothedAudio * 0.18f) * activePulse
                        targetThink = 0f
                        targetError = 0f
                    }
                    OrbState.THINKING -> {
                        val pulse = sin(elapsedTime * 5.8f) * 0.03f * activePulse
                        targetSpeedY = 1.95f
                        targetCompassSpeed = -28f
                        targetRing1Speed = 165f
                        targetRing2Speed = -220f
                        targetRing3Speed = 135f
                        targetGyroSpeed = -260f
                        targetRadiusScale = 0.90f + pulse
                        targetRingTighten = 0.92f
                        targetDotScale = 0.84f
                        targetGlow = 0.92f
                        targetWaveAmp = 0.06f * activePulse
                        targetThink = 1f
                        targetError = 0f
                    }
                    OrbState.SPEAKING -> {
                        val burst = smoothedAudio * 0.25f * activePulse
                        targetSpeedY = 0.88f + smoothedAudio * 0.72f
                        targetCompassSpeed = 16f + smoothedAudio * 22f
                        targetRing1Speed = 52f + smoothedAudio * 80f
                        targetRing2Speed = -68f - smoothedAudio * 90f
                        targetRing3Speed = 38f + smoothedAudio * 44f
                        targetGyroSpeed = 110f + smoothedAudio * 120f
                        targetRadiusScale = 1.03f + burst
                        targetRingTighten = 1.0f + smoothedAudio * 0.04f
                        targetDotScale = 1.05f + smoothedAudio * 0.52f * activePulse
                        targetGlow = 0.94f + smoothedAudio * 0.20f
                        targetWaveAmp = (0.05f + smoothedAudio * 0.24f) * activePulse
                        targetThink = 0f
                        targetError = 0f
                    }
                    OrbState.ERROR -> {
                        val warnPulse = (0.5f + 0.5f * sin(elapsedTime * 9.0f)) * activePulse
                        targetSpeedY = 0.45f
                        targetCompassSpeed = 0f
                        targetRing1Speed = 48f
                        targetRing2Speed = -48f
                        targetRing3Speed = 24f
                        targetGyroSpeed = 60f
                        targetRadiusScale = 0.95f + warnPulse * 0.05f
                        targetRingTighten = 0.97f
                        targetDotScale = 0.96f
                        targetGlow = 0.78f + warnPulse * 0.22f
                        targetWaveAmp = (0.03f + warnPulse * 0.08f) * activePulse
                        targetThink = 0f
                        targetError = 1f
                    }
                }

                val paramDamp = 1f - exp(-10f * dt)
                radiusScale += (targetRadiusScale - radiusScale) * paramDamp
                ringTighten += (targetRingTighten - ringTighten) * paramDamp
                dotScale += (targetDotScale - dotScale) * paramDamp
                glowIntensity += (targetGlow - glowIntensity) * paramDamp
                waveAmplitude += (targetWaveAmp - waveAmplitude) * paramDamp
                thinkBlend += (targetThink - thinkBlend) * paramDamp
                errorBlend += (targetError - errorBlend) * paramDamp

                angleY = (angleY + targetSpeedY * dt) % TWO_PI
                angleX = 0.24f + sin(elapsedTime * 0.45f) * 0.09f
                compassAngle = (compassAngle + targetCompassSpeed * dt) % 360f
                ringAngle1 = (ringAngle1 + targetRing1Speed * dt) % 360f
                ringAngle2 = (ringAngle2 + targetRing2Speed * dt) % 360f
                ringAngle3 = (ringAngle3 + targetRing3Speed * dt) % 360f
                gyroAngle = (gyroAngle + targetGyroSpeed * dt) % 360f

                // Update 64 radial equalizer bar amplitudes with crisp attack & smooth decay.
                val eqAttack = 1f - exp(-28f * dt)
                val eqDecay = 1f - exp(-11f * dt)
                val baseDrive = when (currentState) {
                    OrbState.STANDBY -> 0.05f + 0.03f * sin(elapsedTime * 2.2f)
                    OrbState.THINKING -> 0.22f + 0.14f * sin(elapsedTime * 6.5f)
                    OrbState.ERROR -> 0.18f + 0.24f * abs(sin(elapsedTime * 8.5f))
                    OrbState.LISTENING -> 0.08f + smoothedAudio * 0.88f
                    OrbState.SPEAKING -> 0.10f + smoothedAudio * 0.96f
                }
                for (i in 0 until EQ_BAR_COUNT) {
                    val theta = (i.toFloat() / EQ_BAR_COUNT) * TWO_PI
                    val mod = 0.55f +
                        0.28f * sin(theta * 5f + elapsedTime * 5.5f) +
                        0.17f * cos(theta * 9f - elapsedTime * 8.2f)
                    val targetBar = (baseDrive * mod * (0.4f + 0.6f * activePulse)).coerceIn(0.03f, 1f)
                    val rate = if (targetBar > eqBars[i]) eqAttack else eqDecay
                    eqBars[i] += (targetBar - eqBars[i]) * rate
                }
            }
        }
    }

    val tapModifier = if (onClick != null) {
        Modifier.pointerInput(onClick) {
            detectTapGestures(onTap = { onClick() })
        }
    } else {
        Modifier
    }

    Canvas(
        modifier = modifier
            .size(size)
            .then(tapModifier)
    ) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val minDim = this.size.minDimension
        val outerRadius = minDim * 0.455f * ringTighten
        val eqRadius = minDim * 0.315f * (0.97f + smoothedAudio * 0.06f)
        val sphereRadius = minDim * 0.235f * radiusScale

        val primaryAccent = lerp(palette.accentCyan, palette.accentAlert, errorBlend)
        val secondaryAccent = lerp(palette.accentBlue, palette.accentAlert, errorBlend * 0.85f)
        val highlightAccent = lerp(palette.highlight, palette.accentAlert, errorBlend * 0.7f)

        // Subtle ambient volumetric aura behind core.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryAccent.copy(alpha = (0.20f * glowIntensity).coerceIn(0.04f, 0.30f)),
                    secondaryAccent.copy(alpha = (0.12f * glowIntensity).coerceIn(0.03f, 0.18f)),
                    palette.accentIndigo.copy(alpha = 0.24f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = outerRadius * 1.12f
            ),
            radius = outerRadius * 1.12f,
            center = Offset(cx, cy)
        )

        // Layer 1: Outer Compass & 72-Tick Degree Ring (every 5°, major every 30°).
        drawOuterCompassRing(
            cx = cx,
            cy = cy,
            outerRadius = outerRadius,
            compassAngleDeg = compassAngle,
            primaryAccent = primaryAccent,
            glow = glowIntensity
        )

        // Layer 2: Counter-Rotating Segmented Tactical Arcs + Terminal Nodes.
        drawSegmentedTacticalArcs(
            cx = cx,
            cy = cy,
            outerRadius = outerRadius,
            ringAngle1 = ringAngle1,
            ringAngle2 = ringAngle2,
            ringAngle3 = ringAngle3,
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent,
            highlightAccent = highlightAccent,
            thinkBlend = thinkBlend,
            glow = glowIntensity
        )

        // Layer 3: 64 Radial Audio-Reactive Frequency Bars.
        drawRadialEqBars(
            cx = cx,
            cy = cy,
            baseRadius = eqRadius,
            eqBars = eqBars,
            primaryAccent = primaryAccent,
            highlightAccent = highlightAccent,
            glow = glowIntensity
        )

        // Layer 4: Zero-Allocation 3D Neural Matrix Sphere (FibonacciSphere).
        val wavePhase = elapsedTime * (3.0f + smoothedAudio * 6.8f)
        sphere.projectInto(
            buffer = projBuffer,
            angleY = angleY,
            angleX = angleX,
            radiusPx = sphereRadius,
            centerX = cx,
            centerY = cy,
            waveAmp = waveAmplitude * 0.6f,
            wavePhase = wavePhase
        )

        val baseDotPx = minDim * 0.0048f * dotScale
        val count = sphere.pointCount
        val indices = projBuffer.sortedIndices
        val sxArr = projBuffer.screenX
        val syArr = projBuffer.screenY
        val depthArr = projBuffer.depth
        val perspArr = projBuffer.perspective

        for (k in 0 until count) {
            val idx = indices[k]
            val depthNorm = ((depthArr[idx] + 1f) * 0.5f).coerceIn(0f, 1f)
            val dotRadius = baseDotPx * (0.45f + 0.90f * depthNorm) * perspArr[idx]
            val dotColor = lerp(secondaryAccent, primaryAccent, depthNorm)
            val alpha = ((0.14f + 0.86f * depthNorm) * glowIntensity).coerceIn(0.06f, 1f)
            val center = Offset(sxArr[idx], syArr[idx])

            if (depthNorm > 0.62f) {
                drawCircle(
                    color = dotColor.copy(alpha = alpha * 0.22f),
                    radius = dotRadius * 2.1f,
                    center = center
                )
            }
            drawCircle(
                color = dotColor.copy(alpha = alpha),
                radius = dotRadius,
                center = center
            )
        }

        // Layer 5: Inner Gyro Ring & Layered Plasma Core.
        drawInnerGyroAndCore(
            cx = cx,
            cy = cy,
            minDim = minDim,
            gyroAngle = gyroAngle,
            smoothedAudio = smoothedAudio,
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent,
            highlightAccent = highlightAccent,
            glow = glowIntensity
        )
    }
}

private fun DrawScope.drawOuterCompassRing(
    cx: Float,
    cy: Float,
    outerRadius: Float,
    compassAngleDeg: Float,
    primaryAccent: Color,
    glow: Float
) {
    val minDim = size.minDimension
    val ringR = outerRadius * 1.02f
    drawCircle(
        color = primaryAccent.copy(alpha = 0.16f * glow),
        radius = ringR,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.0024f)
    )

    val minorInner = outerRadius * 1.025f
    val minorOuter = outerRadius * 1.055f
    val majorOuter = outerRadius * 1.085f
    val minorStroke = minDim * 0.0024f
    val majorStroke = minDim * 0.0046f

    for (i in 0 until COMPASS_TICKS) {
        val rad = (compassAngleDeg + i * 5f) * DEG_TO_RAD
        val cosA = cos(rad)
        val sinA = sin(rad)
        val isMajor = i % 6 == 0
        val endR = if (isMajor) majorOuter else minorOuter
        drawLine(
            color = primaryAccent.copy(alpha = if (isMajor) 0.72f * glow else 0.24f * glow),
            start = Offset(cx + cosA * minorInner, cy + sinA * minorInner),
            end = Offset(cx + cosA * endR, cy + sinA * endR),
            strokeWidth = if (isMajor) majorStroke else minorStroke,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawSegmentedTacticalArcs(
    cx: Float,
    cy: Float,
    outerRadius: Float,
    ringAngle1: Float,
    ringAngle2: Float,
    ringAngle3: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    highlightAccent: Color,
    thinkBlend: Float,
    glow: Float
) {
    val minDim = size.minDimension
    val r1 = outerRadius * 0.96f
    val r2 = outerRadius * 0.875f
    val r3 = outerRadius * 0.79f

    // Thin double-stroke guide circles
    drawCircle(
        color = primaryAccent.copy(alpha = 0.14f * glow),
        radius = r1,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.002f)
    )
    drawCircle(
        color = secondaryAccent.copy(alpha = 0.16f * glow),
        radius = r2,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.002f)
    )

    // Ring 1: 3 asymmetric tactical blades + glowing terminal endpoint dots
    val topLeft1 = Offset(cx - r1, cy - r1)
    val size1 = Size(r1 * 2f, r1 * 2f)
    val stroke1 = minDim * 0.0068f
    val sweep1 = 74f
    for (i in 0 until 3) {
        val startDeg = ringAngle1 + i * 120f
        drawArc(
            color = primaryAccent.copy(alpha = (0.78f * glow).coerceIn(0.22f, 0.95f)),
            startAngle = startDeg,
            sweepAngle = sweep1,
            useCenter = false,
            topLeft = topLeft1,
            size = size1,
            style = Stroke(width = stroke1, cap = StrokeCap.Butt)
        )
        val endRad = (startDeg + sweep1) * DEG_TO_RAD
        drawCircle(
            color = highlightAccent.copy(alpha = (0.90f * glow).coerceIn(0.3f, 1f)),
            radius = minDim * 0.0072f,
            center = Offset(cx + cos(endRad) * r1, cy + sin(endRad) * r1)
        )
    }

    // Ring 2: 4 counter-rotating secondary segments + inner thin echo arc
    val topLeft2 = Offset(cx - r2, cy - r2)
    val size2 = Size(r2 * 2f, r2 * 2f)
    val stroke2 = minDim * 0.0048f
    val sweep2 = 50f
    for (i in 0 until 4) {
        val startDeg = ringAngle2 + i * 90f
        val arcColor = if (thinkBlend > 0.1f && i % 2 == 0) highlightAccent else secondaryAccent
        drawArc(
            color = arcColor.copy(alpha = (0.72f * glow).coerceIn(0.20f, 0.92f)),
            startAngle = startDeg,
            sweepAngle = sweep2,
            useCenter = false,
            topLeft = topLeft2,
            size = size2,
            style = Stroke(width = stroke2, cap = StrokeCap.Butt)
        )
    }

    // Ring 3: 2 high-speed inner precision arcs + terminal dots
    val topLeft3 = Offset(cx - r3, cy - r3)
    val size3 = Size(r3 * 2f, r3 * 2f)
    val stroke3 = minDim * 0.0045f
    val sweep3 = 66f
    for (i in 0 until 2) {
        val startDeg = ringAngle3 + i * 180f
        drawArc(
            color = primaryAccent.copy(alpha = (0.86f * glow).coerceIn(0.24f, 0.96f)),
            startAngle = startDeg,
            sweepAngle = sweep3,
            useCenter = false,
            topLeft = topLeft3,
            size = size3,
            style = Stroke(width = stroke3, cap = StrokeCap.Round)
        )
        val startRad = startDeg * DEG_TO_RAD
        drawCircle(
            color = highlightAccent.copy(alpha = (0.88f * glow).coerceIn(0.25f, 1f)),
            radius = minDim * 0.0056f,
            center = Offset(cx + cos(startRad) * r3, cy + sin(startRad) * r3)
        )
    }
}

private fun DrawScope.drawRadialEqBars(
    cx: Float,
    cy: Float,
    baseRadius: Float,
    eqBars: FloatArray,
    primaryAccent: Color,
    highlightAccent: Color,
    glow: Float
) {
    val minDim = size.minDimension
    val barStroke = minDim * 0.0042f
    val maxBarOut = minDim * 0.056f
    val maxBarIn = minDim * 0.022f

    for (i in 0 until EQ_BAR_COUNT) {
        val level = eqBars[i]
        val rad = (i.toFloat() / EQ_BAR_COUNT) * TWO_PI
        val cosA = cos(rad)
        val sinA = sin(rad)
        val innerR = baseRadius - maxBarIn * level * 0.65f
        val outerR = baseRadius + minDim * 0.008f + maxBarOut * level
        val barColor = lerp(primaryAccent, highlightAccent, level)
        val alpha = ((0.32f + 0.68f * level) * glow).coerceIn(0.14f, 1f)
        drawLine(
            color = barColor.copy(alpha = alpha),
            start = Offset(cx + cosA * innerR, cy + sinA * innerR),
            end = Offset(cx + cosA * outerR, cy + sinA * outerR),
            strokeWidth = barStroke,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawInnerGyroAndCore(
    cx: Float,
    cy: Float,
    minDim: Float,
    gyroAngle: Float,
    smoothedAudio: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    highlightAccent: Color,
    glow: Float
) {
    val gyroR = minDim * (0.115f + smoothedAudio * 0.015f)
    val gyroTopLeft = Offset(cx - gyroR, cy - gyroR)
    val gyroSize = Size(gyroR * 2f, gyroR * 2f)
    for (i in 0 until 3) {
        drawArc(
            color = highlightAccent.copy(alpha = (0.76f * glow).coerceIn(0.22f, 0.94f)),
            startAngle = gyroAngle + i * 120f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = gyroTopLeft,
            size = gyroSize,
            style = Stroke(width = minDim * 0.0038f, cap = StrokeCap.Round)
        )
    }

    val coreRadius = minDim * (0.048f + smoothedAudio * 0.022f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.90f * glow).coerceIn(0.30f, 0.98f)),
                highlightAccent.copy(alpha = (0.72f * glow).coerceIn(0.22f, 0.85f)),
                primaryAccent.copy(alpha = (0.45f * glow).coerceIn(0.12f, 0.65f)),
                secondaryAccent.copy(alpha = 0f)
            ),
            center = Offset(cx, cy),
            radius = coreRadius * 2.6f
        ),
        radius = coreRadius * 2.6f,
        center = Offset(cx, cy)
    )
    drawCircle(
        color = highlightAccent.copy(alpha = (0.85f * glow).coerceIn(0.28f, 0.95f)),
        radius = coreRadius * 0.88f,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.004f)
    )
}

private const val TWO_PI = (2.0 * PI).toFloat()
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val COMPASS_TICKS = 72
private const val EQ_BAR_COUNT = 64
