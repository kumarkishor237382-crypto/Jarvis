package com.jarvis.assistant.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.data.HudColorScheme
import com.jarvis.assistant.ui.orb.OrbState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Lightweight pure-Canvas floating mini-orb overlay (no ComposeView, avoiding
 * ViewTreeLifecycleOwner / SavedStateRegistryOwner crashes inside background services).
 */
class JarvisOverlayManager(
    context: Context,
    private val onTapToggle: () -> Unit
) {

    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: MiniOrbView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null
    private var isShowing = false

    @Volatile
    private var currentState: OrbState = OrbState.STANDBY
    @Volatile
    private var currentAudioLevel: Float = 0f
    @Volatile
    private var currentScheme: HudColorScheme = HudColorScheme.STARK_CYAN
    @Volatile
    private var isAutomating: Boolean = false
    @Volatile
    private var isScreenWatch: Boolean = false

    fun updateVisuals(
        state: OrbState,
        audioLevel: Float,
        scheme: HudColorScheme,
        automating: Boolean = isAutomating,
        screenWatch: Boolean = isScreenWatch
    ) {
        currentState = state
        currentAudioLevel = audioLevel.coerceIn(0f, 1f)
        currentScheme = scheme
        isAutomating = automating
        isScreenWatch = screenWatch
        overlayView?.postInvalidate()
    }

    fun show() {
        mainHandler.post {
            if (isShowing) return@post
            if (!Settings.canDrawOverlays(appContext)) return@post

            val density = appContext.resources.displayMetrics.density
            val sizePx = (MINI_ORB_DP * density).toInt()
            val screenW = appContext.resources.displayMetrics.widthPixels
            val screenH = appContext.resources.displayMetrics.heightPixels

            val params = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = screenW - sizePx - (12 * density).toInt()
                y = (screenH * 0.35f).toInt()
            }

            val view = MiniOrbView(appContext, params)
            runCatching {
                windowManager.addView(view, params)
                overlayView = view
                layoutParams = params
                isShowing = true
            }
        }
    }

    fun hide() {
        mainHandler.post {
            snapAnimator?.cancel()
            snapAnimator = null
            val view = overlayView
            overlayView = null
            layoutParams = null
            isShowing = false
            if (view != null) {
                runCatching { windowManager.removeView(view) }
            }
        }
    }

    private fun openMainActivity() {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { appContext.startActivity(intent) }
    }

    private fun snapToNearestEdge(view: View, params: WindowManager.LayoutParams) {
        val density = appContext.resources.displayMetrics.density
        val screenW = appContext.resources.displayMetrics.widthPixels
        val margin = (8 * density).toInt()
        val targetX = if (params.x + view.width / 2 < screenW / 2) {
            margin
        } else {
            (screenW - view.width - margin).coerceAtLeast(margin)
        }
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val currentView = overlayView ?: return@addUpdateListener
                val currentParams = layoutParams ?: return@addUpdateListener
                currentParams.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(currentView, currentParams) }
            }
            start()
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class MiniOrbView(
        context: Context,
        private val params: WindowManager.LayoutParams
    ) : View(context) {

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val arcRect = RectF()
        private val innerArcRect = RectF()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private var angle1 = 0f
        private var angle2 = 0f
        private var lastTickMs = 0L

        private var downRawX = 0f
        private var downRawY = 0f
        private var downParamX = 0
        private var downParamY = 0
        private var isDragging = false
        private var longPressTriggered = false

        private val longPressRunnable = Runnable {
            if (!isDragging) {
                longPressTriggered = true
                openMainActivity()
            }
        }

        private val animRunnable = object : Runnable {
            override fun run() {
                if (!isAttachedToWindow) return
                val now = SystemClock.uptimeMillis()
                val dt = if (lastTickMs == 0L) 0.016f else ((now - lastTickMs) / 1000f).coerceIn(0.008f, 0.05f)
                lastTickMs = now

                val (s1, s2, delayMs) = when {
                    isAutomating -> Triple(190f, -240f, 16L)
                    currentState == OrbState.STANDBY && !isScreenWatch -> Triple(22f, -30f, 33L)
                    currentState == OrbState.LISTENING -> Triple(85f, -110f, 16L)
                    currentState == OrbState.THINKING -> Triple(210f, -260f, 16L)
                    currentState == OrbState.SPEAKING -> Triple(120f + currentAudioLevel * 90f, -145f, 16L)
                    currentState == OrbState.ERROR -> Triple(70f, -70f, 20L)
                    else -> Triple(55f, -72f, 20L)
                }
                angle1 = (angle1 + s1 * dt) % 360f
                angle2 = (angle2 + s2 * dt) % 360f
                invalidate()
                postDelayed(this, delayMs)
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            lastTickMs = 0L
            post(animRunnable)
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(animRunnable)
            removeCallbacks(longPressRunnable)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width * 0.5f
            val cy = height * 0.5f
            val minDim = minOf(width, height).toFloat()
            val t = SystemClock.uptimeMillis() / 1000f
            val audio = currentAudioLevel

            val isGold = currentScheme == HudColorScheme.JARVIS_GOLD
            val primaryColor = when (currentState) {
                OrbState.ERROR -> COLOR_ALERT
                else -> if (isGold) COLOR_GOLD else COLOR_CYAN
            }
            val secondaryColor = when (currentState) {
                OrbState.ERROR -> COLOR_ALERT
                else -> if (isGold) COLOR_GOLD_SECONDARY else COLOR_CYAN_SECONDARY
            }
            val bgColor = if (isGold) COLOR_GOLD_BG else COLOR_CYAN_BG
            val automating = isAutomating
            val screenWatch = isScreenWatch

            // Pulsing outer alert/watch halo ring when automating or streaming screen
            if (automating || screenWatch) {
                val haloColor = if (automating) COLOR_ALERT else primaryColor
                val haloPulse = 0.5f + 0.5f * sin(t * if (automating) 6.0f else 3.2f)
                val haloR = minDim * (0.435f + haloPulse * 0.045f)
                ringPaint.color = withAlpha(haloColor, (110 + haloPulse * 130).toInt())
                ringPaint.strokeWidth = minDim * 0.032f
                canvas.drawCircle(cx, cy, haloR, ringPaint)
            }

            // Backdrop disk
            val outerR = minDim * 0.41f
            bgPaint.color = bgColor
            canvas.drawCircle(cx, cy, outerR, bgPaint)

            // Outer border guide
            ringPaint.color = withAlpha(primaryColor, 95)
            ringPaint.strokeWidth = minDim * 0.025f
            canvas.drawCircle(cx, cy, outerR, ringPaint)

            // Counter-rotating outer arc segments
            val r1 = minDim * 0.34f
            arcRect.set(cx - r1, cy - r1, cx + r1, cy + r1)
            ringPaint.color = withAlpha(primaryColor, if (currentState == OrbState.STANDBY) 165 else 235)
            ringPaint.strokeWidth = minDim * 0.052f
            for (i in 0 until 3) {
                canvas.drawArc(arcRect, angle1 + i * 120f, 70f, false, ringPaint)
            }

            // Counter-rotating inner arcs
            val r2 = minDim * 0.225f
            innerArcRect.set(cx - r2, cy - r2, cx + r2, cy + r2)
            ringPaint.color = withAlpha(secondaryColor, 220)
            ringPaint.strokeWidth = minDim * 0.04f
            for (i in 0 until 2) {
                canvas.drawArc(innerArcRect, angle2 + i * 180f, 88f, false, ringPaint)
            }

            // Pulsing central core
            val pulse = when (currentState) {
                OrbState.STANDBY -> 0.85f + 0.15f * sin(t * 2.2f)
                OrbState.ERROR -> 0.72f + 0.28f * abs(sin(t * 8.5f))
                OrbState.THINKING -> 0.90f + 0.18f * sin(t * 6.5f)
                OrbState.LISTENING, OrbState.SPEAKING -> 0.88f + audio * 0.42f
            }
            val coreR = minDim * 0.125f * pulse
            corePaint.color = withAlpha(primaryColor, if (currentState == OrbState.STANDBY) 140 else 230)
            canvas.drawCircle(cx, cy, coreR, corePaint)

            corePaint.color = withAlpha(Color.WHITE, 210)
            canvas.drawCircle(cx, cy, coreR * 0.45f, corePaint)

            // Tiny red stop square badge when automation is actively running
            if (automating) {
                val badgeCx = width - minDim * 0.18f
                val badgeCy = minDim * 0.18f
                val badgeR = minDim * 0.135f
                corePaint.color = COLOR_ALERT
                canvas.drawCircle(badgeCx, badgeCy, badgeR, corePaint)
                ringPaint.color = withAlpha(Color.WHITE, 210)
                ringPaint.strokeWidth = minDim * 0.02f
                canvas.drawCircle(badgeCx, badgeCy, badgeR, ringPaint)

                val sqHalf = badgeR * 0.40f
                corePaint.color = Color.WHITE
                canvas.drawRect(
                    badgeCx - sqHalf,
                    badgeCy - sqHalf,
                    badgeCx + sqHalf,
                    badgeCy + sqHalf,
                    corePaint
                )
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downParamX = params.x
                    downParamY = params.y
                    isDragging = false
                    longPressTriggered = false
                    postDelayed(longPressRunnable, LONG_PRESS_MS)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && hypot(dx, dy) > touchSlop) {
                        isDragging = true
                        removeCallbacks(longPressRunnable)
                    }
                    if (isDragging) {
                        params.x = (downParamX + dx).toInt()
                        params.y = (downParamY + dy).toInt().coerceAtLeast(0)
                        runCatching { windowManager.updateViewLayout(this, params) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPressRunnable)
                    if (isDragging) {
                        snapToNearestEdge(this, params)
                    } else if (!longPressTriggered && event.actionMasked == MotionEvent.ACTION_UP) {
                        onTapToggle()
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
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
        private const val MINI_ORB_DP = 56f
        private const val LONG_PRESS_MS = 500L

        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_CYAN_SECONDARY = Color.parseColor("#007BFF")
        private val COLOR_CYAN_BG = Color.parseColor("#DE030712")
        private val COLOR_GOLD = Color.parseColor("#FFB300")
        private val COLOR_GOLD_SECONDARY = Color.parseColor("#FF6F00")
        private val COLOR_GOLD_BG = Color.parseColor("#DE0B0702")
        private val COLOR_ALERT = Color.parseColor("#FF3B5C")
    }
}
