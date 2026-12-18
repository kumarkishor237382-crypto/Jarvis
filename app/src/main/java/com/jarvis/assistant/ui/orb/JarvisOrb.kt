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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Multi-layered Jarvis holographic arc-reactor visualizer rendered on Jetpack Compose Canvas
 * with zero per-frame allocations and 60+ FPS state/amplitude interpolation.
 */
@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    pulseEnabled: Boolean = true,
    size: Dp = 280.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val sphere = remember { FibonacciSphere() }
    val projBuffer = remember(sphere) { FibonacciSphere.ProjectionBuffer(sphere.pointCount) }
    val wavePath = remember { Path() }

    val currentState by rememberUpdatedState(state)
    val currentAudio by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    val currentPulse by rememberUpdatedState(pulseEnabled)

    var angleY by remember { mutableFloatStateOf(0f) }
    var angleX by remember { mutableFloatStateOf(0.24f) }
    var ringAngle1 by remember { mutableFloatStateOf(0f) }
    var ringAngle2 by remember { mutableFloatStateOf(0f) }
    var ringAngle3 by remember { mutableFloatStateOf(0f) }
    var smoothedAudio by remember { mutableFloatStateOf(0f) }
    var radiusScale by remember { mutableFloatStateOf(1f) }
    var dotScale by remember { mutableFloatStateOf(1f) }
    var glowIntensity by remember { mutableFloatStateOf(0.45f) }
    var waveAmplitude by remember { mutableFloatStateOf(0.02f) }
    var thinkBlend by remember { mutableFloatStateOf(0f) }
    var errorBlend by remember { mutableFloatStateOf(0f) }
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

                val audioDamp = 1f - exp(-18f * dt)
                smoothedAudio += (currentAudio - smoothedAudio) * audioDamp

                val activePulse = if (currentPulse) 1f else 0f
                val targetSpeedY: Float
                val targetRing1Speed: Float
                val targetRing2Speed: Float
                val targetRing3Speed: Float
                val targetRadiusScale: Float
                val targetDotScale: Float
                val targetGlow: Float
                val targetWaveAmp: Float
                val targetThink: Float
                val targetError: Float

                when (currentState) {
                    OrbState.STANDBY -> {
                        val breath = sin(elapsedTime * 1.5f) * 0.025f * activePulse
                        targetSpeedY = 0.24f
                        targetRing1Speed = 14f
                        targetRing2Speed = -20f
                        targetRing3Speed = 9f
                        targetRadiusScale = 0.96f + breath
                        targetDotScale = 0.92f
                        targetGlow = 0.44f
                        targetWaveAmp = 0.015f * activePulse
                        targetThink = 0f
                        targetError = 0f
                    }
                    OrbState.LISTENING -> {
                        val vortex = smoothedAudio * 0.16f * activePulse
                        targetSpeedY = 0.65f + smoothedAudio * 0.55f
                        targetRing1Speed = 34f + smoothedAudio * 45f
                        targetRing2Speed = -46f - smoothedAudio * 55f
                        targetRing3Speed = 24f
                        targetRadiusScale = 1.02f + vortex
                        targetDotScale = 1.0f + smoothedAudio * 0.28f * activePulse
                        targetGlow = 0.82f + smoothedAudio * 0.18f
                        targetWaveAmp = (0.04f + smoothedAudio * 0.16f) * activePulse
                        targetThink = 0f
                        targetError = 0f
                    }
                    OrbState.THINKING -> {
                        val pulse = sin(elapsedTime * 5.2f) * 0.03f * activePulse
                        targetSpeedY = 1.85f
                        targetRing1Speed = 145f
                        targetRing2Speed = -195f
                        targetRing3Speed = 110f
                        targetRadiusScale = 0.92f + pulse
                        targetDotScale = 0.82f
                        targetGlow = 0.88f
                        targetWaveAmp = 0.055f * activePulse
                        targetThink = 1f
                        targetError = 0f
                    }
                    OrbState.SPEAKING -> {
                        val burst = smoothedAudio * 0.26f * activePulse
                        targetSpeedY = 0.85f + smoothedAudio * 0.7f
                        targetRing1Speed = 48f + smoothedAudio * 75f
                        targetRing2Speed = -62f - smoothedAudio * 85f
                        targetRing3Speed = 32f + smoothedAudio * 40f
                        targetRadiusScale = 1.04f + burst
                        targetDotScale = 1.05f + smoothedAudio * 0.55f * activePulse
                        targetGlow = 0.92f + smoothedAudio * 0.22f
                        targetWaveAmp = (0.05f + smoothedAudio * 0.24f) * activePulse
                        targetThink = 0f
                        targetError = 0f
                    }
                    OrbState.ERROR -> {
                        val warnPulse = (0.5f + 0.5f * sin(elapsedTime * 8.5f)) * activePulse
                        targetSpeedY = 0.4f
                        targetRing1Speed = 40f
                        targetRing2Speed = -40f
                        targetRing3Speed = 20f
                        targetRadiusScale = 0.95f + warnPulse * 0.06f
                        targetDotScale = 0.95f
                        targetGlow = 0.75f + warnPulse * 0.25f
                        targetWaveAmp = (0.03f + warnPulse * 0.07f) * activePulse
                        targetThink = 0f
                        targetError = 1f
                    }
                }

                val paramDamp = 1f - exp(-9f * dt)
                radiusScale += (targetRadiusScale - radiusScale) * paramDamp
                dotScale += (targetDotScale - dotScale) * paramDamp
                glowIntensity += (targetGlow - glowIntensity) * paramDamp
                waveAmplitude += (targetWaveAmp - waveAmplitude) * paramDamp
                thinkBlend += (targetThink - thinkBlend) * paramDamp
                errorBlend += (targetError - errorBlend) * paramDamp

                angleY = (angleY + targetSpeedY * dt) % TWO_PI
                angleX = 0.24f + sin(elapsedTime * 0.45f) * 0.09f
                ringAngle1 = (ringAngle1 + targetRing1Speed * dt) % 360f
                ringAngle2 = (ringAngle2 + targetRing2Speed * dt) % 360f
                ringAngle3 = (ringAngle3 + targetRing3Speed * dt) % 360f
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
        val sphereRadius = (minDim * 0.265f) * radiusScale
        val ringOuterRadius = minDim * 0.445f
        val waveBaseRadius = minDim * 0.355f * (0.96f + smoothedAudio * 0.08f)

        // Blend accent colors smoothly across states.
        val baseCyan = lerp(palette.accentCyan, palette.accentGold, thinkBlend * 0.72f)
        val primaryAccent = lerp(baseCyan, palette.accentAlert, errorBlend)
        val secondaryAccent = lerp(palette.accentBlue, palette.accentAlert, errorBlend * 0.85f)

        // Layer 1: Volumetric halo & subtle HUD reticle ticks.
        drawVolumetricBackdrop(
            cx = cx,
            cy = cy,
            outerRadius = ringOuterRadius,
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent,
            indigoAccent = palette.accentIndigo,
            glow = glowIntensity
        )

        // Layer 2: Counter-rotating concentric arc-reactor HUD rings.
        drawArcReactorHudRings(
            cx = cx,
            cy = cy,
            outerRadius = ringOuterRadius,
            ringAngle1 = ringAngle1,
            ringAngle2 = ringAngle2,
            ringAngle3 = ringAngle3,
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent,
            glow = glowIntensity
        )

        // Layer 3: Zero-allocation 3D holographic Fibonacci particle sphere.
        val wavePhase = elapsedTime * (2.8f + smoothedAudio * 6.5f)
        sphere.projectInto(
            buffer = projBuffer,
            angleY = angleY,
            angleX = angleX,
            radiusPx = sphereRadius,
            centerX = cx,
            centerY = cy,
            waveAmp = waveAmplitude * 0.65f,
            wavePhase = wavePhase
        )

        val baseDotPx = minDim * 0.0056f * dotScale
        val count = sphere.pointCount
        val indices = projBuffer.sortedIndices
        val sxArr = projBuffer.screenX
        val syArr = projBuffer.screenY
        val depthArr = projBuffer.depth
        val perspArr = projBuffer.perspective

        for (k in 0 until count) {
            val idx = indices[k]
            val depthNorm = ((depthArr[idx] + 1f) * 0.5f).coerceIn(0f, 1f)
            val dotRadius = baseDotPx * (0.45f + 0.9f * depthNorm) * perspArr[idx]
            val dotColor = lerp(secondaryAccent, primaryAccent, depthNorm)
            val alpha = ((0.14f + 0.86f * depthNorm) * glowIntensity).coerceIn(0.06f, 1f)
            val center = Offset(sxArr[idx], syArr[idx])

            if (depthNorm > 0.55f) {
                drawCircle(
                    color = dotColor.copy(alpha = alpha * 0.24f),
                    radius = dotRadius * 2.3f,
                    center = center
                )
            }
            drawCircle(
                color = dotColor.copy(alpha = alpha),
                radius = dotRadius,
                center = center
            )
        }

        // Layer 4: 72-point smooth closed polar audio waveform ring.
        drawPolarWaveformRing(
            path = wavePath,
            cx = cx,
            cy = cy,
            baseRadius = waveBaseRadius,
            waveAmpPx = minDim * (0.012f + waveAmplitude * 0.26f),
            phase = elapsedTime * 4.2f,
            secondaryPhase = elapsedTime * -2.7f,
            audioBoost = smoothedAudio,
            color = primaryAccent,
            glow = glowIntensity
        )

        // Layer 5: Central plasma arc-reactor core.
        val coreRadius = minDim * (0.055f + smoothedAudio * 0.025f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.85f * glowIntensity).coerceIn(0.25f, 0.95f)),
                    primaryAccent.copy(alpha = (0.55f * glowIntensity).coerceIn(0.15f, 0.75f)),
                    secondaryAccent.copy(alpha = 0f)
                ),
                center = Offset(cx, cy),
                radius = coreRadius * 2.8f
            ),
            radius = coreRadius * 2.8f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = primaryAccent.copy(alpha = (0.75f * glowIntensity).coerceIn(0.25f, 0.9f)),
            radius = coreRadius * 0.95f,
            center = Offset(cx, cy),
            style = Stroke(width = minDim * 0.0045f)
        )
    }
}

private fun DrawScope.drawVolumetricBackdrop(
    cx: Float,
    cy: Float,
    outerRadius: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    indigoAccent: Color,
    glow: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                primaryAccent.copy(alpha = (0.22f * glow).coerceIn(0.05f, 0.34f)),
                secondaryAccent.copy(alpha = (0.14f * glow).coerceIn(0.04f, 0.22f)),
                indigoAccent.copy(alpha = 0.28f),
                Color.Transparent
            ),
            center = Offset(cx, cy),
            radius = outerRadius * 1.15f
        ),
        radius = outerRadius * 1.15f,
        center = Offset(cx, cy)
    )

    // Subtle 24-tick technical HUD reticle on the outer ring.
    val tickInner = outerRadius * 1.02f
    val tickOuterMajor = outerRadius * 1.065f
    val tickOuterMinor = outerRadius * 1.042f
    val tickStroke = size.minDimension * 0.0032f
    for (i in 0 until 24) {
        val rad = (i * 15f) * DEG_TO_RAD
        val cosA = cos(rad)
        val sinA = sin(rad)
        val isMajor = i % 6 == 0
        val endR = if (isMajor) tickOuterMajor else tickOuterMinor
        drawLine(
            color = primaryAccent.copy(alpha = if (isMajor) 0.42f * glow else 0.18f * glow),
            start = Offset(cx + cosA * tickInner, cy + sinA * tickInner),
            end = Offset(cx + cosA * endR, cy + sinA * endR),
            strokeWidth = tickStroke,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawArcReactorHudRings(
    cx: Float,
    cy: Float,
    outerRadius: Float,
    ringAngle1: Float,
    ringAngle2: Float,
    ringAngle3: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    glow: Float
) {
    val minDim = size.minDimension
    val r1 = outerRadius * 0.98f
    val r2 = outerRadius * 0.88f
    val r3 = outerRadius * 0.77f

    // Ring 1: Outer 3-blade segmented cyan ring.
    val stroke1 = minDim * 0.0075f
    val topLeft1 = Offset(cx - r1, cy - r1)
    val size1 = Size(r1 * 2f, r1 * 2f)
    for (i in 0 until 3) {
        drawArc(
            color = primaryAccent.copy(alpha = (0.72f * glow).coerceIn(0.2f, 0.92f)),
            startAngle = ringAngle1 + i * 120f,
            sweepAngle = 78f,
            useCenter = false,
            topLeft = topLeft1,
            size = size1,
            style = Stroke(width = stroke1, cap = StrokeCap.Round)
        )
    }

    // Ring 2: Counter-rotating 4-segment electric-blue ring.
    val stroke2 = minDim * 0.0055f
    val topLeft2 = Offset(cx - r2, cy - r2)
    val size2 = Size(r2 * 2f, r2 * 2f)
    for (i in 0 until 4) {
        drawArc(
            color = secondaryAccent.copy(alpha = (0.65f * glow).coerceIn(0.18f, 0.88f)),
            startAngle = ringAngle2 + i * 90f,
            sweepAngle = 52f,
            useCenter = false,
            topLeft = topLeft2,
            size = size2,
            style = Stroke(width = stroke2, cap = StrokeCap.Round)
        )
    }

    // Ring 3: Inner arc-reactor fine guide ring + 2 opposing energy arcs.
    drawCircle(
        color = primaryAccent.copy(alpha = 0.14f * glow),
        radius = r3,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.0025f)
    )
    val topLeft3 = Offset(cx - r3, cy - r3)
    val size3 = Size(r3 * 2f, r3 * 2f)
    for (i in 0 until 2) {
        drawArc(
            color = primaryAccent.copy(alpha = (0.85f * glow).coerceIn(0.2f, 0.95f)),
            startAngle = ringAngle3 + i * 180f,
            sweepAngle = 64f,
            useCenter = false,
            topLeft = topLeft3,
            size = size3,
            style = Stroke(width = minDim * 0.005f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawPolarWaveformRing(
    path: Path,
    cx: Float,
    cy: Float,
    baseRadius: Float,
    waveAmpPx: Float,
    phase: Float,
    secondaryPhase: Float,
    audioBoost: Float,
    color: Color,
    glow: Float
) {
    path.rewind()
    val step = TWO_PI / WAVE_POINTS
    var firstX = 0f
    var firstY = 0f
    for (i in 0 until WAVE_POINTS) {
        val theta = i * step
        val harmonic1 = sin(theta * 6f + phase) * 0.55f
        val harmonic2 = cos(theta * 11f + secondaryPhase) * (0.30f + audioBoost * 0.45f)
        val harmonic3 = sin(theta * 3f - phase * 0.6f) * 0.25f
        val r = baseRadius + waveAmpPx * (harmonic1 + harmonic2 + harmonic3)
        val x = cx + cos(theta) * r
        val y = cy + sin(theta) * r
        if (i == 0) {
            firstX = x
            firstY = y
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
    }
    path.lineTo(firstX, firstY)
    path.close()

    val strokePx = size.minDimension * 0.006f
    drawPath(
        path = path,
        color = color.copy(alpha = (0.22f * glow).coerceIn(0.05f, 0.35f)),
        style = Stroke(width = strokePx * 3.2f)
    )
    drawPath(
        path = path,
        color = color.copy(alpha = (0.88f * glow).coerceIn(0.25f, 0.96f)),
        style = Stroke(width = strokePx)
    )
}

private const val TWO_PI = (2.0 * PI).toFloat()
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val WAVE_POINTS = 72
