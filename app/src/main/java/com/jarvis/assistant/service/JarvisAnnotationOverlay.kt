package com.jarvis.assistant.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.jarvis.assistant.data.HudColorScheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Strictly pass-through WindowManager overlay (FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE)
 * rendering Stark-style targeting reticles, tap ripples, and the Live Screen Watch privacy border.
 * Never intercepts user touches on underlying apps.
 */
class JarvisAnnotationOverlay(context: Context) {

    private data class TapRipple(
        val screenX: Float,
        val screenY: Float,
        val startUptimeMs: Long
    )

    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: AnnotationView? = null
    private var isAttached = false

    @Volatile
    private var currentScheme: HudColorScheme = HudColorScheme.STARK_CYAN

    @Volatile
    private var liveWatchBorderActive: Boolean = false

    // Active pointer state guarded by mainHandler thread writes and volatile reads.
    @Volatile
    private var pointerActive: Boolean = false
    @Volatile
    private var pointerNormX: Int = 500
    @Volatile
    private var pointerNormY: Int = 500
    @Volatile
    private var pointerLabel: String = ""
    @Volatile
    private var pointerStartMs: Long = 0L
    @Volatile
    private var pointerDurationMs: Long = DEFAULT_POINTER_DURATION_MS

    private val ripples = ArrayList<TapRipple>(MAX_RIPPLES)

    fun updateTheme(scheme: HudColorScheme) {
        currentScheme = scheme
        overlayView?.postInvalidate()
    }

    /**
     * Shows a glowing targeting reticle + callout pill at normalized (0..1000) coordinates.
     * Returns false if SYSTEM_ALERT_WINDOW overlay permission is not granted.
     */
    fun showPointer(
        normX: Int,
        normY: Int,
        label: String,
        durationMs: Long = DEFAULT_POINTER_DURATION_MS
    ): Boolean {
        if (!Settings.canDrawOverlays(appContext)) return false
        val safeX = normX.coerceIn(0, 1000)
        val safeY = normY.coerceIn(0, 1000)
        val safeLabel = label.trim().take(MAX_LABEL_CHARS).ifEmpty { "HERE" }
        val safeDuration = durationMs.coerceIn(MIN_POINTER_DURATION_MS, MAX_POINTER_DURATION_MS)

        mainHandler.post {
            pointerNormX = safeX
            pointerNormY = safeY
            pointerLabel = safeLabel
            pointerStartMs = SystemClock.uptimeMillis()
            pointerDurationMs = safeDuration
            pointerActive = true
            ensureAttached()
            overlayView?.preparePointerText(safeLabel)
            overlayView?.kickAnimation()
        }
        return true
    }

    fun showTapRipple(pixelX: Float, pixelY: Float) {
        if (!Settings.canDrawOverlays(appContext)) return
        mainHandler.post {
            val now = SystemClock.uptimeMillis()
            if (ripples.size >= MAX_RIPPLES) {
                ripples.removeAt(0)
            }
            ripples.add(TapRipple(pixelX, pixelY, now))
            ensureAttached()
            overlayView?.kickAnimation()
        }
    }

    fun setLiveWatchBorder(active: Boolean) {
        liveWatchBorderActive = active
        mainHandler.post {
            if (active) {
                if (!Settings.canDrawOverlays(appContext)) return@post
                ensureAttached()
                overlayView?.kickAnimation()
            } else {
                overlayView?.invalidate()
                detachIfIdle()
            }
        }
    }

    fun clearPointer() {
        mainHandler.post {
            pointerActive = false
            pointerLabel = ""
            overlayView?.invalidate()
            detachIfIdle()
        }
    }

    fun clear() {
        liveWatchBorderActive = false
        mainHandler.post {
            pointerActive = false
            pointerLabel = ""
            ripples.clear()
            detachNow()
        }
    }

    fun destroy() {
        clear()
    }

    private fun ensureAttached() {
        if (isAttached) return
        if (!Settings.canDrawOverlays(appContext)) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = AnnotationView(appContext)
        runCatching {
            windowManager.addView(view, params)
            overlayView = view
            isAttached = true
            if (pointerActive) {
                view.preparePointerText(pointerLabel)
            }
        }
    }

    private fun detachIfIdle() {
        if (!liveWatchBorderActive && !pointerActive && ripples.isEmpty()) {
            detachNow()
        }
    }

    private fun detachNow() {
        val view = overlayView
        overlayView = null
        isAttached = false
        if (view != null) {
            runCatching { windowManager.removeView(view) }
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class AnnotationView(context: Context) : View(context) {

        private val density = context.resources.displayMetrics.density
        private val viewLocation = IntArray(2)
        private val arcRect = RectF()
        private val pillRect = RectF()
        private val leaderPath = Path()

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                12f,
                context.resources.displayMetrics
            )
        }

        private var cachedLabel = ""
        private var cachedLabelWidth = 0f
        private var animScheduled = false

        private val animRunnable = object : Runnable {
            override fun run() {
                animScheduled = false
                if (!isAttachedToWindow) return

                val now = SystemClock.uptimeMillis()
                pruneExpiredState(now)
                invalidate()

                if (liveWatchBorderActive || pointerActive || ripples.isNotEmpty()) {
                    val delayMs = if (pointerActive || ripples.isNotEmpty()) 16L else 33L
                    animScheduled = true
                    postDelayed(this, delayMs)
                } else {
                    detachIfIdle()
                }
            }
        }

        fun preparePointerText(label: String) {
            cachedLabel = label.uppercase()
            cachedLabelWidth = textPaint.measureText(cachedLabel)
        }

        fun kickAnimation() {
            if (!animScheduled && isAttachedToWindow) {
                animScheduled = true
                post(animRunnable)
            } else {
                invalidate()
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            kickAnimation()
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(animRunnable)
            animScheduled = false
            super.onDetachedFromWindow()
        }

        private fun pruneExpiredState(now: Long) {
            if (pointerActive && now - pointerStartMs >= pointerDurationMs) {
                pointerActive = false
                pointerLabel = ""
            }
            var i = ripples.size - 1
            while (i >= 0) {
                if (now - ripples[i].startUptimeMs >= RIPPLE_DURATION_MS) {
                    ripples.removeAt(i)
                }
                i--
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val now = SystemClock.uptimeMillis()
            val accentColor = when (currentScheme) {
                HudColorScheme.JARVIS_GOLD -> COLOR_GOLD
                HudColorScheme.SHADOW_MONARCH -> COLOR_VIOLET
                HudColorScheme.MARK_85_CRIMSON -> COLOR_CRIMSON
                HudColorScheme.MAYA_ROSE -> COLOR_ROSE
                HudColorScheme.STARK_CYAN -> COLOR_CYAN
            }
            val secondaryColor = when (currentScheme) {
                HudColorScheme.JARVIS_GOLD -> COLOR_GOLD_SECONDARY
                HudColorScheme.SHADOW_MONARCH -> COLOR_VIOLET_SECONDARY
                HudColorScheme.MARK_85_CRIMSON -> COLOR_CRIMSON_SECONDARY
                HudColorScheme.MAYA_ROSE -> COLOR_ROSE_SECONDARY
                HudColorScheme.STARK_CYAN -> COLOR_CYAN_SECONDARY
            }
            val surfaceColor = when (currentScheme) {
                HudColorScheme.JARVIS_GOLD -> COLOR_GOLD_SURFACE
                HudColorScheme.SHADOW_MONARCH -> COLOR_VIOLET_SURFACE
                HudColorScheme.MARK_85_CRIMSON -> COLOR_CRIMSON_SURFACE
                HudColorScheme.MAYA_ROSE -> COLOR_ROSE_SURFACE
                HudColorScheme.STARK_CYAN -> COLOR_CYAN_SURFACE
            }
            val textColor = when (currentScheme) {
                HudColorScheme.JARVIS_GOLD -> COLOR_GOLD_TEXT
                else -> COLOR_CYAN_TEXT
            }

            getLocationOnScreen(viewLocation)
            val offsetX = viewLocation[0].toFloat()
            val offsetY = viewLocation[1].toFloat()

            // 1. Live Continuous Screen Watch razor-thin privacy border
            if (liveWatchBorderActive) {
                drawLiveWatchBorder(canvas, w, h, now, accentColor)
            }

            // 2. Fast expanding tap ripples
            if (ripples.isNotEmpty()) {
                for (i in 0 until ripples.size) {
                    drawTapRipple(canvas, ripples[i], offsetX, offsetY, now, accentColor)
                }
            }

            // 3. Targeting reticle + callout pill pointer
            if (pointerActive) {
                drawPointer(
                    canvas = canvas,
                    viewW = w,
                    viewH = h,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    now = now,
                    accentColor = accentColor,
                    secondaryColor = secondaryColor,
                    surfaceColor = surfaceColor,
                    textColor = textColor
                )
            }
        }

        private fun drawLiveWatchBorder(
            canvas: Canvas,
            w: Float,
            h: Float,
            now: Long,
            accentColor: Int
        ) {
            val t = now / 1000f
            val pulse = 0.5f + 0.5f * sin(t * 2.4f)
            val strokePx = 2.5f * density
            val inset = strokePx * 0.5f

            // Razor-thin glowing perimeter
            borderPaint.strokeWidth = strokePx
            borderPaint.color = withAlpha(accentColor, (125 + pulse * 80).toInt())
            canvas.drawRect(inset, inset, w - inset, h - inset, borderPaint)

            // Crisp corner reinforcements
            val cornerArm = 26f * density
            borderPaint.strokeWidth = 3.2f * density
            borderPaint.color = withAlpha(accentColor, (185 + pulse * 65).toInt())
            // Top-left
            canvas.drawLine(inset, inset, cornerArm, inset, borderPaint)
            canvas.drawLine(inset, inset, inset, cornerArm, borderPaint)
            // Top-right
            canvas.drawLine(w - cornerArm, inset, w - inset, inset, borderPaint)
            canvas.drawLine(w - inset, inset, w - inset, cornerArm, borderPaint)
            // Bottom-left
            canvas.drawLine(inset, h - cornerArm, inset, h - inset, borderPaint)
            canvas.drawLine(inset, h - inset, cornerArm, h - inset, borderPaint)
            // Bottom-right
            canvas.drawLine(w - cornerArm, h - inset, w - inset, h - inset, borderPaint)
            canvas.drawLine(w - inset, h - cornerArm, w - inset, h - inset, borderPaint)
        }

        private fun drawTapRipple(
            canvas: Canvas,
            ripple: TapRipple,
            offsetX: Float,
            offsetY: Float,
            now: Long,
            accentColor: Int
        ) {
            val elapsed = (now - ripple.startUptimeMs).coerceAtLeast(0L)
            val p = (elapsed.toFloat() / RIPPLE_DURATION_MS.toFloat()).coerceIn(0f, 1f)
            // Decelerate expansion
            val eased = 1f - (1f - p) * (1f - p)
            val cx = ripple.screenX - offsetX
            val cy = ripple.screenY - offsetY
            val radius = (8f + eased * 28f) * density
            val alpha = ((1f - p) * 240f).toInt()

            strokePaint.strokeWidth = (3.0f - p * 1.8f) * density
            strokePaint.color = withAlpha(accentColor, alpha)
            canvas.drawCircle(cx, cy, radius, strokePaint)

            if (p < 0.35f) {
                val coreAlpha = ((1f - p / 0.35f) * 190f).toInt()
                fillPaint.color = withAlpha(Color.WHITE, coreAlpha)
                canvas.drawCircle(cx, cy, (5f + p * 6f) * density, fillPaint)
            }
        }

        private fun drawPointer(
            canvas: Canvas,
            viewW: Float,
            viewH: Float,
            offsetX: Float,
            offsetY: Float,
            now: Long,
            accentColor: Int,
            secondaryColor: Int,
            surfaceColor: Int,
            textColor: Int
        ) {
            val elapsed = (now - pointerStartMs).coerceAtLeast(0L)
            val remaining = (pointerDurationMs - elapsed).coerceAtLeast(0L)
            val fadeIn = (elapsed.toFloat() / 180f).coerceIn(0f, 1f)
            val fadeOut = (remaining.toFloat() / 320f).coerceIn(0f, 1f)
            val envAlpha = min(fadeIn, fadeOut)
            if (envAlpha <= 0.01f) return

            val dm = resources.displayMetrics
            val screenX = (pointerNormX / 1000f) * dm.widthPixels.toFloat()
            val screenY = (pointerNormY / 1000f) * dm.heightPixels.toFloat()
            val cx = (screenX - offsetX).coerceIn(12f * density, (viewW - 12f * density).coerceAtLeast(12f * density))
            val cy = (screenY - offsetY).coerceIn(12f * density, (viewH - 12f * density).coerceAtLeast(12f * density))

            val t = elapsed / 1000f
            val pulseWave = (t * 1.3f) % 1f
            val spinDeg = (t * 72f) % 360f

            // Expanding pulsing halo ring
            val haloR = (18f + pulseWave * 24f) * density
            strokePaint.strokeWidth = (2.0f - pulseWave * 0.9f) * density
            strokePaint.color = withAlpha(accentColor, ((1f - pulseWave) * 195f * envAlpha).toInt())
            canvas.drawCircle(cx, cy, haloR, strokePaint)

            // Outer rotating segmented reticle arcs
            val rArc = 22f * density
            arcRect.set(cx - rArc, cy - rArc, cx + rArc, cy + rArc)
            strokePaint.strokeWidth = 2.4f * density
            strokePaint.color = withAlpha(accentColor, (240f * envAlpha).toInt())
            for (i in 0 until 4) {
                canvas.drawArc(arcRect, spinDeg + i * 90f, 48f, false, strokePaint)
            }

            // Inner subtle secondary ring + bullseye
            val rInner = 11f * density
            strokePaint.strokeWidth = 1.4f * density
            strokePaint.color = withAlpha(secondaryColor, (215f * envAlpha).toInt())
            canvas.drawCircle(cx, cy, rInner, strokePaint)

            // 4 crisp crosshair ticks
            val tickIn = 6f * density
            val tickOut = 15f * density
            for (i in 0 until 4) {
                val rad = (i * 90.0 * PI / 180.0).toFloat()
                val cosA = cos(rad)
                val sinA = sin(rad)
                canvas.drawLine(
                    cx + cosA * tickIn,
                    cy + sinA * tickIn,
                    cx + cosA * tickOut,
                    cy + sinA * tickOut,
                    strokePaint
                )
            }

            fillPaint.color = withAlpha(accentColor, (235f * envAlpha).toInt())
            canvas.drawCircle(cx, cy, 4f * density, fillPaint)
            fillPaint.color = withAlpha(Color.WHITE, (245f * envAlpha).toInt())
            canvas.drawCircle(cx, cy, 1.8f * density, fillPaint)

            // Sleek dark monospace callout pill with smart edge clamping
            val displayText = cachedLabel.ifEmpty { pointerLabel.uppercase() }
            val textW = if (cachedLabelWidth > 0f) cachedLabelWidth else textPaint.measureText(displayText)
            val padH = 11f * density
            val padV = 7f * density
            val pillW = (textW + padH * 2f).coerceAtMost(viewW - 24f * density)
            val pillH = textPaint.textSize + padV * 2f
            val margin = 12f * density
            val gapY = 36f * density

            val placeAbove = cy > viewH * 0.62f
            val pillTop = if (placeAbove) {
                (cy - gapY - pillH).coerceAtLeast(margin)
            } else {
                (cy + gapY).coerceAtMost((viewH - pillH - margin).coerceAtLeast(margin))
            }
            val pillLeft = (cx - pillW * 0.5f).coerceIn(margin, (viewW - pillW - margin).coerceAtLeast(margin))
            val pillAnchorY = if (placeAbove) pillTop + pillH else pillTop
            val pillAnchorX = cx.coerceIn(pillLeft + 10f * density, pillLeft + pillW - 10f * density)

            // Leader line from reticle edge to callout pill
            val startY = if (placeAbove) cy - rArc else cy + rArc
            leaderPath.rewind()
            leaderPath.moveTo(cx, startY)
            leaderPath.lineTo(pillAnchorX, pillAnchorY)
            strokePaint.strokeWidth = 1.6f * density
            strokePaint.color = withAlpha(accentColor, (220f * envAlpha).toInt())
            canvas.drawPath(leaderPath, strokePaint)

            pillRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            val radius = 6f * density
            fillPaint.color = withAlpha(surfaceColor, (232f * envAlpha).toInt())
            canvas.drawRoundRect(pillRect, radius, radius, fillPaint)

            strokePaint.strokeWidth = 1.4f * density
            strokePaint.color = withAlpha(accentColor, (225f * envAlpha).toInt())
            canvas.drawRoundRect(pillRect, radius, radius, strokePaint)

            textPaint.color = withAlpha(textColor, (255f * envAlpha).toInt())
            val baselineY = pillTop + pillH * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
            canvas.drawText(displayText, pillLeft + padH, baselineY, textPaint)
        }

        private fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(
                alpha.coerceIn(0, 255),
                Color.red(color),
                Color.green(color),
                Color.blue(color)
            )
        }
    }

    companion object {
        private const val DEFAULT_POINTER_DURATION_MS = 4_500L
        private const val MIN_POINTER_DURATION_MS = 800L
        private const val MAX_POINTER_DURATION_MS = 15_000L
        private const val RIPPLE_DURATION_MS = 450L
        private const val MAX_RIPPLES = 4
        private const val MAX_LABEL_CHARS = 34

        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_CYAN_SECONDARY = Color.parseColor("#007BFF")
        private val COLOR_CYAN_SURFACE = Color.parseColor("#091326")
        private val COLOR_CYAN_TEXT = Color.parseColor("#F0F9FF")

        private val COLOR_GOLD = Color.parseColor("#FFB800")
        private val COLOR_GOLD_SECONDARY = Color.parseColor("#CC7A00")
        private val COLOR_GOLD_SURFACE = Color.parseColor("#140D03")
        private val COLOR_GOLD_TEXT = Color.parseColor("#FFFBEB")

        private val COLOR_VIOLET = Color.parseColor("#9D4EDD")
        private val COLOR_VIOLET_SECONDARY = Color.parseColor("#00D4FF")
        private val COLOR_VIOLET_SURFACE = Color.parseColor("#0E071A")

        private val COLOR_CRIMSON = Color.parseColor("#FF2A4B")
        private val COLOR_CRIMSON_SECONDARY = Color.parseColor("#FFB800")
        private val COLOR_CRIMSON_SURFACE = Color.parseColor("#19070B")

        private val COLOR_ROSE = Color.parseColor("#FF4DA6")
        private val COLOR_ROSE_SECONDARY = Color.parseColor("#C026D3")
        private val COLOR_ROSE_SURFACE = Color.parseColor("#180814")
    }
}
