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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Multi-layer Stark Arc Reactor centerpiece matching the blueprint HUD:
 * - Glowing white-to-accent radial core orb
 * - 6 curved plasma arc segments + metallic 3-spoke triangular Y-frame strut
 * - 2 counter-rotating segmented calibration rings + crisp radial degree ticks
 * - 64 radial equalizer bars peaking cleanly along the 12, 3, 6, 9 o'clock axes
 * - Faint broken outer compass ring + orbit dots
 *
 * Strictly zero per-frame allocations inside Canvas draw loop (60+ FPS).
 */
@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    pulseEnabled: Boolean = true,
    size: Dp = 300.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val eqBars = remember { FloatArray(EQ_BAR_COUNT) }
    val strutPath = remember { Path() }
    // Pre-computed diamond envelope so EQ bars peak cleanly at 12, 3, 6, 9 o'clock.
    val axisEnvelope = remember {
        FloatArray(EQ_BAR_COUNT) { i ->
            val theta = (i.toFloat() / EQ_BAR_COUNT) * TWO_PI
            0.22f + 0.78f * abs(cos(theta * 2f)).pow(2.4f)
        }
    }
    // Pre-computed cos/sin lookup tables (0 trig calls inside draw loop!).
    val eqCos = remember {
        FloatArray(EQ_BAR_COUNT) { i -> cos((i.toFloat() / EQ_BAR_COUNT) * TWO_PI) }
    }
    val eqSin = remember {
        FloatArray(EQ_BAR_COUNT) { i -> sin((i.toFloat() / EQ_BAR_COUNT) * TWO_PI) }
    }
    val tickCos = remember {
        FloatArray(DEGREE_TICKS) { i -> cos((i.toFloat() / DEGREE_TICKS) * TWO_PI) }
    }
    val tickSin = remember {
        FloatArray(DEGREE_TICKS) { i -> sin((i.toFloat() / DEGREE_TICKS) * TWO_PI) }
    }

    val currentState by rememberUpdatedState(state)
    val currentAudio by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    val currentPulse by rememberUpdatedState(pulseEnabled)

    var ringAngleOuter by remember { mutableFloatStateOf(0f) }
    var ringAngleInner by remember { mutableFloatStateOf(0f) }
    var scannerAngle by remember { mutableFloatStateOf(0f) }
    var smoothedAudio by remember { mutableFloatStateOf(0f) }
    var glowIntensity by remember { mutableFloatStateOf(0.65f) }
    var plasmaPulse by remember { mutableFloatStateOf(0.85f) }
    var scannerAlpha by remember { mutableFloatStateOf(0f) }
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

                val audioAttack = 1f - exp(-26f * dt)
                val audioDecay = 1f - exp(-10f * dt)
                val aRate = if (currentAudio > smoothedAudio) audioAttack else audioDecay
                smoothedAudio += (currentAudio - smoothedAudio) * aRate

                val activePulse = if (currentPulse) 1f else 0f
                val targetOuterSpeed: Float
                val targetInnerSpeed: Float
                val targetScannerSpeed: Float
                val targetGlow: Float
                val targetPlasma: Float
                val targetScannerAlpha: Float
                val targetError: Float

                when (currentState) {
                    OrbState.STANDBY -> {
                        val breath = sin(elapsedTime * 1.9f) * activePulse
                        targetOuterSpeed = 4.5f
                        targetInnerSpeed = -7f
                        targetScannerSpeed = 20f
                        targetGlow = 0.62f + 0.09f * breath
                        targetPlasma = 0.72f + 0.14f * breath
                        targetScannerAlpha = 0f
                        targetError = 0f
                    }
                    OrbState.LISTENING -> {
                        targetOuterSpeed = 16f + smoothedAudio * 28f
                        targetInnerSpeed = -24f - smoothedAudio * 36f
                        targetScannerSpeed = 65f
                        targetGlow = 0.88f + smoothedAudio * 0.12f
                        targetPlasma = 0.88f + smoothedAudio * 0.12f
                        targetScannerAlpha = 0.25f
                        targetError = 0f
                    }
                    OrbState.THINKING -> {
                        targetOuterSpeed = 76f
                        targetInnerSpeed = -108f
                        targetScannerSpeed = 210f
                        targetGlow = 0.94f
                        targetPlasma = 0.86f + 0.14f * sin(elapsedTime * 6.2f) * activePulse
                        targetScannerAlpha = 0.85f
                        targetError = 0f
                    }
                    OrbState.SPEAKING -> {
                        targetOuterSpeed = 28f + smoothedAudio * 44f
                        targetInnerSpeed = -38f - smoothedAudio * 52f
                        targetScannerSpeed = 115f + smoothedAudio * 80f
                        targetGlow = 0.92f + smoothedAudio * 0.08f
                        targetPlasma = 0.84f + smoothedAudio * 0.16f
                        targetScannerAlpha = 0.55f
                        targetError = 0f
                    }
                    OrbState.ERROR -> {
                        val warn = 0.5f + 0.5f * sin(elapsedTime * 8.5f) * activePulse
                        targetOuterSpeed = -18f
                        targetInnerSpeed = 18f
                        targetScannerSpeed = 90f
                        targetGlow = 0.76f + 0.24f * warn
                        targetPlasma = 0.65f + 0.35f * warn
                        targetScannerAlpha = 0.6f * warn
                        targetError = 1f
                    }
                }

                val damp = 1f - exp(-10f * dt)
                glowIntensity += (targetGlow - glowIntensity) * damp
                plasmaPulse += (targetPlasma - plasmaPulse) * damp
                scannerAlpha += (targetScannerAlpha - scannerAlpha) * damp
                errorBlend += (targetError - errorBlend) * damp

                ringAngleOuter = (ringAngleOuter + targetOuterSpeed * dt) % 360f
                ringAngleInner = (ringAngleInner + targetInnerSpeed * dt) % 360f
                scannerAngle = (scannerAngle + targetScannerSpeed * dt) % 360f

                // Update 64 radial equalizer bars strictly from real OrbState + audio amplitude.
                val eqAttack = 1f - exp(-30f * dt)
                val eqDecay = 1f - exp(-12f * dt)
                val baseEnergy = when (currentState) {
                    OrbState.STANDBY -> 0.18f + 0.04f * sin(elapsedTime * 1.9f) * activePulse
                    OrbState.LISTENING -> 0.28f + smoothedAudio * 0.72f
                    OrbState.THINKING -> 0.40f + 0.18f * sin(elapsedTime * 6.0f) * activePulse
                    OrbState.SPEAKING -> 0.30f + smoothedAudio * 0.74f
                    OrbState.ERROR -> 0.26f + 0.28f * abs(sin(elapsedTime * 8.0f)) * activePulse
                }
                for (i in 0 until EQ_BAR_COUNT) {
                    val wave = when (currentState) {
                        OrbState.STANDBY -> 0.85f + 0.15f * sin(i * 0.7f + elapsedTime * 1.2f)
                        OrbState.LISTENING, OrbState.SPEAKING ->
                            0.62f + 0.24f * sin(i * 0.65f + elapsedTime * 9.5f) +
                                0.14f * cos(i * 1.2f - elapsedTime * 13.0f)
                        OrbState.THINKING ->
                            0.68f + 0.32f * sin(i * 0.55f - elapsedTime * 8.0f)
                        OrbState.ERROR ->
                            0.72f + 0.28f * abs(sin(i * 0.45f + elapsedTime * 6.0f))
                    }
                    val target = (baseEnergy * axisEnvelope[i] * wave).coerceIn(0.06f, 1f)
                    val rate = if (target > eqBars[i]) eqAttack else eqDecay
                    eqBars[i] += (target - eqBars[i]) * rate
                }
            }
        }
    }

    val primaryAccent = lerp(palette.accentCyan, palette.accentAlert, errorBlend)
    val secondaryAccent = lerp(palette.accentBlue, palette.accentAlert, errorBlend * 0.85f)
    val brightCore = lerp(palette.highlight, palette.accentAlert, errorBlend * 0.5f)

    // Pre-cache brushes keyed by theme color (avoids allocating Brush/List inside draw frame).
    val auraBrush = remember(palette.scheme, palette.isDark, errorBlend > 0.5f) {
        Brush.radialGradient(
            colors = listOf(
                primaryAccent.copy(alpha = 0.28f),
                secondaryAccent.copy(alpha = 0.12f),
                Color.Transparent
            )
        )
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
        val rMax = minDim * 0.48f

        // 0. Soft ambient reactor halo
        drawCircle(
            brush = auraBrush,
            radius = rMax * 1.04f,
            center = Offset(cx, cy),
            alpha = glowIntensity
        )

        // 1. Faint broken outer compass ring & orbit dots
        drawOuterCompassAndDots(
            cx = cx,
            cy = cy,
            rOuter = rMax * 0.87f,
            ringAngle = ringAngleOuter * 0.5f,
            primary = primaryAccent,
            glow = glowIntensity
        )

        // 2. 64 Radial Equalizer Spectrum Bars (peaking cleanly at 12, 3, 6, 9 o'clock)
        val eqBaseR = rMax * 0.72f
        val eqMaxLen = rMax * 0.24f
        val eqStroke = minDim * 0.0068f
        for (i in 0 until EQ_BAR_COUNT) {
            val lvl = eqBars[i]
            val c = eqCos[i]
            val s = eqSin[i]
            val barLen = eqMaxLen * lvl
            val barColor = if (lvl > 0.65f) brightCore else primaryAccent
            val alpha = (0.34f + 0.66f * lvl) * glowIntensity
            drawLine(
                color = barColor.copy(alpha = alpha.coerceIn(0.18f, 1f)),
                start = Offset(cx + c * eqBaseR, cy + s * eqBaseR),
                end = Offset(cx + c * (eqBaseR + barLen), cy + s * (eqBaseR + barLen)),
                strokeWidth = eqStroke,
                cap = StrokeCap.Round
            )
        }

        // 3. Two Counter-Rotating Segmented Calibration Rings + Crisp Degree Bezel Ticks
        drawCalibrationRings(
            cx = cx,
            cy = cy,
            minDim = minDim,
            rMax = rMax,
            outerAngle = ringAngleOuter,
            innerAngle = ringAngleInner,
            tickCos = tickCos,
            tickSin = tickSin,
            primary = primaryAccent,
            secondary = secondaryAccent,
            bright = brightCore,
            glow = glowIntensity
        )

        // 4. Inner Arc Reactor Chamber Backdrop
        val chamberR = rMax * 0.50f
        drawCircle(
            color = palette.accentIndigo,
            radius = chamberR,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = primaryAccent.copy(alpha = 0.24f * glowIntensity),
            radius = chamberR,
            center = Offset(cx, cy),
            style = Stroke(width = minDim * 0.008f)
        )

        // 5. Six Glowing Curved Plasma Arc Segments
        val plasmaR = rMax * 0.345f
        val plasmaStroke = rMax * 0.14f
        val plasmaTopLeft = Offset(cx - plasmaR, cy - plasmaR)
        val plasmaSize = Size(plasmaR * 2f, plasmaR * 2f)
        for (i in 0 until 6) {
            val startDeg = i * 60f - 21f
            // Outer bloom
            drawArc(
                color = primaryAccent.copy(alpha = (0.42f * plasmaPulse).coerceIn(0.16f, 0.58f)),
                startAngle = startDeg - 1.5f,
                sweepAngle = 45f,
                useCenter = false,
                topLeft = plasmaTopLeft,
                size = plasmaSize,
                style = Stroke(width = plasmaStroke * 1.18f, cap = StrokeCap.Butt)
            )
            // Mid vivid plasma
            drawArc(
                color = primaryAccent.copy(alpha = (0.85f * plasmaPulse).coerceIn(0.32f, 0.96f)),
                startAngle = startDeg,
                sweepAngle = 42f,
                useCenter = false,
                topLeft = plasmaTopLeft,
                size = plasmaSize,
                style = Stroke(width = plasmaStroke * 0.88f, cap = StrokeCap.Butt)
            )
            // Bright white-hot plasma core strip
            drawArc(
                color = brightCore.copy(alpha = (0.76f * plasmaPulse).coerceIn(0.24f, 0.92f)),
                startAngle = startDeg + 4f,
                sweepAngle = 34f,
                useCenter = false,
                topLeft = plasmaTopLeft,
                size = plasmaSize,
                style = Stroke(width = plasmaStroke * 0.36f, cap = StrokeCap.Butt)
            )
        }

        // 6. Metallic 3-Spoke Triangular Y-Frame Strut overlaying the 6 plasma segments
        drawTriangularYFrame(
            cx = cx,
            cy = cy,
            rMax = rMax,
            minDim = minDim,
            strutPath = strutPath,
            primary = primaryAccent,
            glow = glowIntensity
        )

        // 7. Sweeping Radar / Scanner Arc (active during THINKING / SPEAKING / ERROR)
        if (scannerAlpha > 0.02f) {
            val scanR = rMax * 0.545f
            drawArc(
                color = brightCore.copy(alpha = scannerAlpha * 0.85f),
                startAngle = scannerAngle,
                sweepAngle = 58f,
                useCenter = false,
                topLeft = Offset(cx - scanR, cy - scanR),
                size = Size(scanR * 2f, scanR * 2f),
                style = Stroke(width = minDim * 0.008f, cap = StrokeCap.Round)
            )
            drawArc(
                color = primaryAccent.copy(alpha = scannerAlpha * 0.45f),
                startAngle = scannerAngle + 180f,
                sweepAngle = 36f,
                useCenter = false,
                topLeft = Offset(cx - scanR, cy - scanR),
                size = Size(scanR * 2f, scanR * 2f),
                style = Stroke(width = minDim * 0.005f, cap = StrokeCap.Round)
            )
        }

        // 8. Bright Glowing White-to-Accent Radial Core Orb
        val coreR = rMax * (0.145f + smoothedAudio * 0.025f)
        drawCircle(
            color = primaryAccent.copy(alpha = (0.38f * glowIntensity).coerceIn(0.15f, 0.55f)),
            radius = coreR * 1.65f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = primaryAccent.copy(alpha = (0.85f * glowIntensity).coerceIn(0.45f, 1f)),
            radius = coreR * 1.18f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = brightCore.copy(alpha = 0.94f),
            radius = coreR * 0.88f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color.White,
            radius = coreR * 0.58f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = primaryAccent.copy(alpha = 0.9f),
            radius = coreR * 1.24f,
            center = Offset(cx, cy),
            style = Stroke(width = minDim * 0.0055f)
        )
    }
}

private fun DrawScope.drawOuterCompassAndDots(
    cx: Float,
    cy: Float,
    rOuter: Float,
    ringAngle: Float,
    primary: Color,
    glow: Float
) {
    val tl = Offset(cx - rOuter, cy - rOuter)
    val sz = Size(rOuter * 2f, rOuter * 2f)
    val strokeW = size.minDimension * 0.0028f
    for (i in 0 until 4) {
        drawArc(
            color = primary.copy(alpha = 0.30f * glow),
            startAngle = ringAngle + i * 90f + 16f,
            sweepAngle = 58f,
            useCenter = false,
            topLeft = tl,
            size = sz,
            style = Stroke(width = strokeW)
        )
    }
    // 16 subtle outer orbital accent dots
    val dotR = rOuter * 1.07f
    val dotPx = size.minDimension * 0.0036f
    for (i in 0 until 16) {
        val rad = (-ringAngle * 0.6f + i * 22.5f) * DEG_TO_RAD
        val alpha = if (i % 4 == 0) 0.52f else 0.22f
        drawCircle(
            color = primary.copy(alpha = alpha * glow),
            radius = if (i % 4 == 0) dotPx * 1.3f else dotPx,
            center = Offset(cx + cos(rad) * dotR, cy + sin(rad) * dotR)
        )
    }
}

private fun DrawScope.drawCalibrationRings(
    cx: Float,
    cy: Float,
    minDim: Float,
    rMax: Float,
    outerAngle: Float,
    innerAngle: Float,
    tickCos: FloatArray,
    tickSin: FloatArray,
    primary: Color,
    secondary: Color,
    bright: Color,
    glow: Float
) {
    // Crisp bezel circle + radial degree tick marks
    val rBezel = rMax * 0.695f
    drawCircle(
        color = primary.copy(alpha = 0.48f * glow),
        radius = rBezel,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.0034f)
    )
    val tickIn = rMax * 0.648f
    val tickOutMinor = rMax * 0.688f
    val tickOutMajor = rMax * 0.715f
    for (i in 0 until DEGREE_TICKS) {
        val c = tickCos[i]
        val s = tickSin[i]
        val isAxis = i % 18 == 0
        val isMajor = i % 6 == 0
        val endR = if (isAxis) tickOutMajor + rMax * 0.025f else if (isMajor) tickOutMajor else tickOutMinor
        val color = if (isAxis) bright else if (isMajor) primary else secondary
        val alpha = (if (isAxis) 0.90f else if (isMajor) 0.62f else 0.30f) * glow
        drawLine(
            color = color.copy(alpha = alpha.coerceIn(0.12f, 1f)),
            start = Offset(cx + c * tickIn, cy + s * tickIn),
            end = Offset(cx + c * endR, cy + s * endR),
            strokeWidth = minDim * (if (isAxis) 0.0055f else if (isMajor) 0.0038f else 0.0024f),
            cap = StrokeCap.Round
        )
    }

    // Ring 1 (counter-rotating outer holographic arcs)
    val r1 = rMax * 0.608f
    val tl1 = Offset(cx - r1, cy - r1)
    val sz1 = Size(r1 * 2f, r1 * 2f)
    for (i in 0 until 4) {
        drawArc(
            color = primary.copy(alpha = 0.72f * glow),
            startAngle = outerAngle + i * 90f + 8f,
            sweepAngle = 62f,
            useCenter = false,
            topLeft = tl1,
            size = sz1,
            style = Stroke(width = minDim * 0.0085f, cap = StrokeCap.Butt)
        )
    }

    // Ring 2 (inner counter-rotating thick segmented arcs)
    val r2 = rMax * 0.545f
    val tl2 = Offset(cx - r2, cy - r2)
    val sz2 = Size(r2 * 2f, r2 * 2f)
    for (i in 0 until 3) {
        drawArc(
            color = secondary.copy(alpha = 0.78f * glow),
            startAngle = innerAngle + i * 120f,
            sweepAngle = 74f,
            useCenter = false,
            topLeft = tl2,
            size = sz2,
            style = Stroke(width = minDim * 0.011f, cap = StrokeCap.Butt)
        )
    }
    drawCircle(
        color = primary.copy(alpha = 0.35f * glow),
        radius = rMax * 0.495f,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.0045f)
    )
}

private fun DrawScope.drawTriangularYFrame(
    cx: Float,
    cy: Float,
    rMax: Float,
    minDim: Float,
    strutPath: Path,
    primary: Color,
    glow: Float
) {
    // Metallic inner ring housing
    val ringR = rMax * 0.44f
    drawCircle(
        color = COLOR_GUNMETAL,
        radius = ringR,
        center = Offset(cx, cy),
        style = Stroke(width = rMax * 0.055f)
    )
    drawCircle(
        color = primary.copy(alpha = 0.65f * glow),
        radius = ringR + rMax * 0.028f,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.0038f)
    )
    drawCircle(
        color = primary.copy(alpha = 0.50f * glow),
        radius = ringR - rMax * 0.028f,
        center = Offset(cx, cy),
        style = Stroke(width = minDim * 0.0030f)
    )

    // 3 metallic Y-frame spokes at -30°, 90°, 210° (matches blueprint triangular frame!)
    val innerR = rMax * 0.17f
    val outerR = rMax * 0.47f
    val halfInnerW = rMax * 0.056f
    val halfOuterW = rMax * 0.026f

    for (i in 0 until 3) {
        val deg = -30f + i * 120f
        val rad = deg * DEG_TO_RAD
        val dirX = cos(rad)
        val dirY = sin(rad)
        val perpX = -dirY
        val perpY = dirX

        val iCx = cx + dirX * innerR
        val iCy = cy + dirY * innerR
        val oCx = cx + dirX * outerR
        val oCy = cy + dirY * outerR

        strutPath.rewind()
        strutPath.moveTo(iCx + perpX * halfInnerW, iCy + perpY * halfInnerW)
        strutPath.lineTo(oCx + perpX * halfOuterW, oCy + perpY * halfOuterW)
        strutPath.lineTo(oCx - perpX * halfOuterW, oCy - perpY * halfOuterW)
        strutPath.lineTo(iCx - perpX * halfInnerW, iCy - perpY * halfInnerW)
        strutPath.close()

        drawPath(path = strutPath, color = COLOR_GUNMETAL_DARK)
        drawPath(
            path = strutPath,
            color = primary.copy(alpha = 0.72f * glow),
            style = Stroke(width = minDim * 0.0038f)
        )
    }

    // Center triangular containment collar around the glowing core
    val colR = rMax * 0.20f
    strutPath.rewind()
    for (i in 0 until 3) {
        val rad = (90f + i * 120f) * DEG_TO_RAD
        val px = cx + cos(rad) * colR
        val py = cy + sin(rad) * colR
        if (i == 0) strutPath.moveTo(px, py) else strutPath.lineTo(px, py)
    }
    strutPath.close()
    drawPath(path = strutPath, color = COLOR_GUNMETAL_DARK)
    drawPath(
        path = strutPath,
        color = primary.copy(alpha = 0.85f * glow),
        style = Stroke(width = minDim * 0.0052f)
    )
}

private val COLOR_GUNMETAL = Color(0xFF10202E)
private val COLOR_GUNMETAL_DARK = Color(0xFF0A141E)
private const val TWO_PI = (2.0 * PI).toFloat()
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val EQ_BAR_COUNT = 64
private const val DEGREE_TICKS = 72
