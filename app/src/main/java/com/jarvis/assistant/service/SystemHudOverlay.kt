package com.jarvis.assistant.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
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
import com.jarvis.assistant.data.SystemPopupEvent
import java.util.ArrayDeque

/**
 * Strictly pass-through floating Solo Leveling / Stark "System" notification card
 * displaying +XP, QUEST COMPLETE, and LEVEL UP popups above any app.
 */
class SystemHudOverlay(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val queue = ArrayDeque<SystemPopupEvent>(6)
    private var activePopup: SystemPopupEvent? = null
    private var popupStartMs: Long = 0L
    private var popupDurationMs: Long = NORMAL_DURATION_MS

    private var overlayView: PopupView? = null
    private var isAttached = false

    @Volatile
    private var hudScheme: HudColorScheme = HudColorScheme.STARK_CYAN

    fun updateTheme(scheme: HudColorScheme) {
        hudScheme = scheme
        overlayView?.postInvalidate()
    }

    fun showPopup(event: SystemPopupEvent) {
        if (!Settings.canDrawOverlays(appContext)) return
        mainHandler.post {
            if (queue.size >= 5) queue.removeFirst()
            queue.addLast(event)
            if (activePopup == null) {
                presentNext()
            }
        }
    }

    fun destroy() {
        mainHandler.post {
            queue.clear()
            activePopup = null
            detachNow()
        }
    }

    private fun presentNext() {
        val next = queue.pollFirst()
        if (next == null) {
            activePopup = null
            detachNow()
            return
        }
        if (!Settings.canDrawOverlays(appContext)) {
            activePopup = null
            queue.clear()
            detachNow()
            return
        }
        activePopup = next
        popupStartMs = SystemClock.uptimeMillis()
        popupDurationMs = if (next.isLevelUp) LEVEL_UP_DURATION_MS else NORMAL_DURATION_MS
        ensureAttached()
        overlayView?.kickAnimation()
    }

    private fun ensureAttached() {
        if (isAttached || !Settings.canDrawOverlays(appContext)) return
        val density = appContext.resources.displayMetrics.density
        val widthPx = (appContext.resources.displayMetrics.widthPixels - (32 * density).toInt())
            .coerceAtLeast((240 * density).toInt())

        val params = WindowManager.LayoutParams(
            widthPx,
            (CARD_HEIGHT_DP * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (28 * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = PopupView(appContext)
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
    private inner class PopupView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val dm = context.resources.displayMetrics
        private val cardPath = Path()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, dm)
        }
        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12.5f, dm)
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f, dm)
        }

        private var animScheduled = false

        private val animRunnable = object : Runnable {
            override fun run() {
                animScheduled = false
                if (!isAttachedToWindow) return
                val cur = activePopup ?: run {
                    detachNow()
                    return
                }
                val elapsed = SystemClock.uptimeMillis() - popupStartMs
                if (elapsed >= popupDurationMs) {
                    presentNext()
                    return
                }
                invalidate()
                animScheduled = true
                postDelayed(this, 16L)
                // Keep cur referenced cleanly.
                if (cur.title.isEmpty()) return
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
            val event = activePopup ?: return
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val elapsed = (SystemClock.uptimeMillis() - popupStartMs).coerceAtLeast(0L)
            val remaining = (popupDurationMs - elapsed).coerceAtLeast(0L)
            val enterT = (elapsed.toFloat() / 220f).coerceIn(0f, 1f)
            val exitT = (remaining.toFloat() / 260f).coerceIn(0f, 1f)
            val env = minOf(enterT, exitT)
            val slideY = (1f - enterT) * (-22f * density) - (1f - exitT) * (16f * density)

            val isGold = hudScheme == HudColorScheme.JARVIS_GOLD
            val accent = when {
                event.isLevelUp -> COLOR_LEVEL_UP
                isGold -> COLOR_GOLD
                else -> COLOR_CYAN
            }
            val surface = if (isGold) COLOR_SURFACE_GOLD else COLOR_SURFACE_CYAN
            val primaryText = if (isGold) COLOR_TEXT_GOLD else COLOR_TEXT_CYAN

            canvas.save()
            canvas.translate(0f, slideY)

            // Chamfered Solo Leveling / Stark notification frame
            val cut = 10f * density
            val pad = 1.5f * density
            cardPath.rewind()
            cardPath.moveTo(pad + cut, pad)
            cardPath.lineTo(w - pad, pad)
            cardPath.lineTo(w - pad, h - pad - cut)
            cardPath.lineTo(w - pad - cut, h - pad)
            cardPath.lineTo(pad, h - pad)
            cardPath.lineTo(pad, pad + cut)
            cardPath.close()

            fillPaint.color = withAlpha(surface, (238f * env).toInt())
            canvas.drawPath(cardPath, fillPaint)

            strokePaint.strokeWidth = (if (event.isLevelUp) 2.2f else 1.4f) * density
            strokePaint.color = withAlpha(accent, (230f * env).toInt())
            canvas.drawPath(cardPath, strokePaint)

            // Glowing left vertical accent bar
            fillPaint.color = withAlpha(accent, (255f * env).toInt())
            canvas.drawRect(pad + 4f * density, pad + cut * 0.8f, pad + 7.5f * density, h - pad - 8f * density, fillPaint)

            val textX = 18f * density
            tagPaint.color = withAlpha(accent, (250f * env).toInt())
            canvas.drawText("[ ${event.tag} ]", textX, 19f * density, tagPaint)

            titlePaint.color = withAlpha(primaryText, (255f * env).toInt())
            canvas.drawText(event.title.take(30), textX, 39f * density, titlePaint)

            subPaint.color = withAlpha(accent, (215f * env).toInt())
            canvas.drawText(event.subtitle.take(40), textX, 55f * density, subPaint)

            canvas.restore()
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
        private const val CARD_HEIGHT_DP = 68f
        private const val NORMAL_DURATION_MS = 2_800L
        private const val LEVEL_UP_DURATION_MS = 3_600L

        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_GOLD = Color.parseColor("#FFB300")
        private val COLOR_LEVEL_UP = Color.parseColor("#FFD700")
        private val COLOR_SURFACE_CYAN = Color.parseColor("#071122")
        private val COLOR_SURFACE_GOLD = Color.parseColor("#181104")
        private val COLOR_TEXT_CYAN = Color.parseColor("#F0F9FF")
        private val COLOR_TEXT_GOLD = Color.parseColor("#FFFBEB")
    }
}
