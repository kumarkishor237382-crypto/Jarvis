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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.jarvis.assistant.data.HudColorScheme
import kotlin.math.sin

/**
 * Compact floating Skydive live status pill pinned near the top of the screen while
 * run_autonomous_task executes. Only this small pill accepts touches (for the red STOP button),
 * leaving the rest of the screen completely pass-through.
 */
class SkydivePillOverlay(
    context: Context,
    private val onStopClicked: () -> Unit
) {
    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: PillView? = null
    private var isAttached = false

    @Volatile
    private var statusText: String = ""
    @Volatile
    private var hudScheme: HudColorScheme = HudColorScheme.STARK_CYAN

    fun updateTheme(scheme: HudColorScheme) {
        hudScheme = scheme
        overlayView?.postInvalidate()
    }

    fun showOrUpdate(step: Int, maxSteps: Int, thought: String) {
        if (!Settings.canDrawOverlays(appContext)) return
        val clean = thought.trim().ifBlank { "Executing" }.take(26)
        val label = "SKYDIVE // STEP $step/$maxSteps: $clean"
        mainHandler.post {
            statusText = label
            ensureAttached()
            overlayView?.kickAnimation()
        }
    }

    fun hide() {
        mainHandler.post {
            statusText = ""
            detachNow()
        }
    }

    fun destroy() {
        hide()
    }

    private fun ensureAttached() {
        if (isAttached || !Settings.canDrawOverlays(appContext)) return
        val density = appContext.resources.displayMetrics.density
        val widthPx = (appContext.resources.displayMetrics.widthPixels - (24 * density).toInt())
            .coerceAtLeast((240 * density).toInt())

        val params = WindowManager.LayoutParams(
            widthPx,
            (PILL_HEIGHT_DP * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (26 * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = PillView(appContext)
        runCatching {
            windowManager.addView(view, params)
            overlayView = view
            isAttached = true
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
    private inner class PillView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val dm = context.resources.displayMetrics
        private val pillPath = Path()
        private val stopRect = RectF()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f, dm)
        }
        private val stopTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f, dm)
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }

        private var animScheduled = false
        private val animRunnable = object : Runnable {
            override fun run() {
                animScheduled = false
                if (!isAttachedToWindow || statusText.isEmpty()) return
                invalidate()
                animScheduled = true
                postDelayed(this, 33L)
            }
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

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val accent = when (hudScheme) {
                HudColorScheme.JARVIS_GOLD -> COLOR_GOLD
                HudColorScheme.SHADOW_MONARCH -> COLOR_VIOLET
                HudColorScheme.MARK_85_CRIMSON -> COLOR_CRIMSON
                HudColorScheme.MAYA_ROSE -> COLOR_ROSE
                HudColorScheme.STARK_CYAN -> COLOR_CYAN
            }

            val cut = 8f * density
            val pad = 1.2f * density
            pillPath.rewind()
            pillPath.moveTo(pad + cut, pad)
            pillPath.lineTo(w - pad - cut, pad)
            pillPath.lineTo(w - pad, pad + cut)
            pillPath.lineTo(w - pad, h - pad - cut)
            pillPath.lineTo(w - pad - cut, h - pad)
            pillPath.lineTo(pad + cut, h - pad)
            pillPath.lineTo(pad, h - pad - cut)
            pillPath.lineTo(pad, pad + cut)
            pillPath.close()

            fillPaint.color = COLOR_BG
            canvas.drawPath(pillPath, fillPaint)
            strokePaint.strokeWidth = 1.4f * density
            strokePaint.color = withAlpha(accent, 215)
            canvas.drawPath(pillPath, strokePaint)

            // Pulsing live dot
            val pulse = 0.55f + 0.45f * sin(SystemClock.uptimeMillis() / 180f)
            val dotX = 16f * density
            val dotY = h * 0.5f
            fillPaint.color = withAlpha(accent, (140 + pulse * 115).toInt())
            canvas.drawCircle(dotX, dotY, 4.2f * density, fillPaint)

            // Stop button on right side
            val stopW = 54f * density
            val stopH = h - 12f * density
            val stopRight = w - 8f * density
            val stopLeft = stopRight - stopW
            val stopTop = (h - stopH) * 0.5f
            stopRect.set(stopLeft, stopTop, stopRight, stopTop + stopH)
            fillPaint.color = COLOR_STOP_BG
            canvas.drawRoundRect(stopRect, 5f * density, 5f * density, fillPaint)
            strokePaint.strokeWidth = 1.2f * density
            strokePaint.color = COLOR_CRIMSON
            canvas.drawRoundRect(stopRect, 5f * density, 5f * density, strokePaint)

            val stopBaseline = stopRect.centerY() - (stopTextPaint.descent() + stopTextPaint.ascent()) * 0.5f
            canvas.drawText("STOP", stopRect.centerX(), stopBaseline, stopTextPaint)

            // Monospace status text clipped cleanly before Stop button
            textPaint.color = Color.WHITE
            val textStartX = 28f * density
            val textBaseline = h * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
            canvas.save()
            canvas.clipRect(textStartX, 0f, stopLeft - 8f * density, h)
            canvas.drawText(statusText.uppercase(), textStartX, textBaseline, textPaint)
            canvas.restore()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                if (stopRect.contains(event.x, event.y) || event.x > width * 0.65f) {
                    onStopClicked()
                }
                return true
            }
            return true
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
        private const val PILL_HEIGHT_DP = 40f
        private val COLOR_BG = Color.parseColor("#E6060D16")
        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_GOLD = Color.parseColor("#FFB800")
        private val COLOR_VIOLET = Color.parseColor("#9D4EDD")
        private val COLOR_CRIMSON = Color.parseColor("#FF2A4B")
        private val COLOR_ROSE = Color.parseColor("#FF4DA6")
        private val COLOR_STOP_BG = Color.parseColor("#D9B81833")
    }
}
