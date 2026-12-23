package com.jarvis.assistant.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.jarvis.assistant.data.HudColorScheme
import kotlin.math.sin

enum class CouncilMember(
    val shortName: String,
    val displayTitle: String,
    val voiceName: String,
    val colorInt: Int
) {
    LOGIC("LOGIC", "LOGIC", "Orus", Color.parseColor("#00E5FF")),
    RISK("RISK", "DEVIL'S ADVOCATE", "Fenrir", Color.parseColor("#FF3B5C")),
    STRAT("STRAT", "STRATEGIST", "Aoede", Color.parseColor("#FFB300"))
}

enum class CouncilPhase {
    IDLE,
    THINKING,
    DEBATING,
    VERDICT
}

data class CouncilUiState(
    val phase: CouncilPhase = CouncilPhase.IDLE,
    val activeMember: CouncilMember? = null,
    val speakerLabel: String = "",
    val caption: String = "",
    val audioLevel: Float = 0f,
    val topic: String = ""
)

/**
 * Floating holographic top-band overlay displaying The Council: 3 colored mini-reactor orbs
 * (Logic / Cyan, Risk / Crimson, Strategist / Gold) that react to each voice's real-time audio
 * level and glide together into a unified Verdict core.
 *
 * Pure Android View + Canvas (no ComposeView in Service). Tap anywhere on the bar to dismiss.
 */
class CouncilOverlayManager(
    context: Context,
    private val onDismiss: () -> Unit
) {
    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: CouncilView? = null
    private var isAttached = false

    @Volatile
    private var state: CouncilUiState = CouncilUiState()
    @Volatile
    private var hudScheme: HudColorScheme = HudColorScheme.STARK_CYAN
    @Volatile
    private var mergeStartMs: Long = 0L

    fun updateTheme(scheme: HudColorScheme) {
        hudScheme = scheme
        overlayView?.postInvalidate()
    }

    fun updateState(newState: CouncilUiState) {
        val prevPhase = state.phase
        state = newState
        mainHandler.post {
            if (newState.phase == CouncilPhase.IDLE) {
                detachNow()
                return@post
            }
            if (newState.phase == CouncilPhase.VERDICT && prevPhase != CouncilPhase.VERDICT) {
                mergeStartMs = SystemClock.uptimeMillis()
            } else if (newState.phase != CouncilPhase.VERDICT) {
                mergeStartMs = 0L
            }
            if (!Settings.canDrawOverlays(appContext)) return@post
            ensureAttached()
            overlayView?.syncCaption(newState.caption)
            overlayView?.kickAnimation()
        }
    }

    fun hide() {
        state = CouncilUiState()
        mainHandler.post { detachNow() }
    }

    fun destroy() {
        hide()
    }

    private fun ensureAttached() {
        if (isAttached || !Settings.canDrawOverlays(appContext)) return
        val density = appContext.resources.displayMetrics.density
        val horizMargin = (12 * density).toInt()
        val widthPx = (appContext.resources.displayMetrics.widthPixels - horizMargin * 2)
            .coerceAtLeast((260 * density).toInt())

        val params = WindowManager.LayoutParams(
            widthPx,
            (PANEL_HEIGHT_DP * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (36 * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = CouncilView(appContext)
        runCatching {
            windowManager.addView(view, params)
            overlayView = view
            isAttached = true
            view.syncCaption(state.caption)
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
    private inner class CouncilView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val dm = context.resources.displayMetrics
        private val panelRect = RectF()
        private val arcRect = RectF()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f, dm)
        }
        private val orbLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 8.5f, dm)
            textAlign = Paint.Align.CENTER
        }
        private val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, dm)
        }

        private var cachedCaption = ""
        private var captionLayout: StaticLayout? = null
        private var lastCaptionWidth = 0
        private var animScheduled = false

        private var angle1 = 0f
        private var angle2 = 0f
        private var lastTickMs = 0L

        private val animRunnable = object : Runnable {
            override fun run() {
                animScheduled = false
                if (!isAttachedToWindow || state.phase == CouncilPhase.IDLE) return

                val now = SystemClock.uptimeMillis()
                val dt = if (lastTickMs == 0L) 0.016f else ((now - lastTickMs) / 1000f).coerceIn(0.008f, 0.05f)
                lastTickMs = now

                val speedBoost = if (state.phase == CouncilPhase.THINKING) 1.9f else 1.0f
                angle1 = (angle1 + 92f * speedBoost * dt) % 360f
                angle2 = (angle2 - 128f * speedBoost * dt) % 360f
                invalidate()

                animScheduled = true
                postDelayed(this, 16L)
            }
        }

        fun syncCaption(text: String) {
            val avail = (width - (28 * density).toInt()).coerceAtLeast((200 * density).toInt())
            if (text == cachedCaption && avail == lastCaptionWidth && captionLayout != null) return
            cachedCaption = text
            lastCaptionWidth = avail
            captionLayout = if (text.isBlank()) {
                null
            } else {
                StaticLayout.Builder.obtain(text, 0, text.length, captionPaint, avail)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(3)
                    .setIncludePad(false)
                    .build()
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
            lastTickMs = 0L
            kickAnimation()
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(animRunnable)
            animScheduled = false
            super.onDetachedFromWindow()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            syncCaption(state.caption)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val cur = state
            val now = SystemClock.uptimeMillis()
            val t = now / 1000f
            val isGold = hudScheme == HudColorScheme.JARVIS_GOLD
            val surfaceColor = if (isGold) COLOR_SURFACE_GOLD else COLOR_SURFACE_CYAN
            val accentColor = when {
                cur.phase == CouncilPhase.VERDICT -> COLOR_VERDICT
                cur.activeMember != null -> cur.activeMember.colorInt
                isGold -> CouncilMember.STRAT.colorInt
                else -> CouncilMember.LOGIC.colorInt
            }
            val textColor = if (isGold) COLOR_TEXT_GOLD else COLOR_TEXT_CYAN

            // Panel background & glowing border
            val corner = 12f * density
            panelRect.set(1.5f * density, 1.5f * density, w - 1.5f * density, h - 1.5f * density)
            fillPaint.color = withAlpha(surfaceColor, 232)
            canvas.drawRoundRect(panelRect, corner, corner, fillPaint)
            strokePaint.strokeWidth = 1.4f * density
            strokePaint.color = withAlpha(accentColor, 185)
            canvas.drawRoundRect(panelRect, corner, corner, strokePaint)

            // Header telemetry row
            val headerText = when (cur.phase) {
                CouncilPhase.THINKING -> "THE COUNCIL // CONVENING..."
                CouncilPhase.VERDICT -> "THE COUNCIL // FINAL VERDICT"
                CouncilPhase.DEBATING -> "THE COUNCIL // ${cur.speakerLabel.ifBlank { "SESSION" }}"
                CouncilPhase.IDLE -> ""
            }
            headerPaint.color = withAlpha(accentColor, 240)
            canvas.drawText(headerText, 14f * density, 20f * density, headerPaint)

            headerPaint.color = withAlpha(textColor, 165)
            val closeLabel = "TAP ×"
            val closeW = headerPaint.measureText(closeLabel)
            canvas.drawText(closeLabel, w - 14f * density - closeW, 20f * density, headerPaint)

            // 3 Council Orbs geometry
            val orbRowY = 66f * density
            val spread = (w * 0.27f).coerceAtMost(96f * density)
            val centerX = w * 0.5f

            val mergeProgress = if (cur.phase == CouncilPhase.VERDICT && mergeStartMs > 0L) {
                val raw = ((now - mergeStartMs) / 480f).coerceIn(0f, 1f)
                1f - (1f - raw) * (1f - raw)
            } else {
                0f
            }

            val members = CouncilMember.entries
            for (i in members.indices) {
                val member = members[i]
                val offsetIndex = i - 1 // -1, 0, +1
                val baseX = centerX + offsetIndex * spread
                val orbX = baseX + (centerX - baseX) * mergeProgress
                val isActive = cur.activeMember == member && cur.phase == CouncilPhase.DEBATING
                val isThinking = cur.phase == CouncilPhase.THINKING
                val isVerdict = cur.phase == CouncilPhase.VERDICT

                val audioBoost = if (isActive) cur.audioLevel * 8f * density else 0f
                val pulse = if (isThinking) 0.92f + 0.12f * sin(t * 5.2f + i * 1.3f) else 1f
                val baseRadius = (if (isActive) 22f else 17f) * density * pulse
                val alpha = when {
                    isVerdict -> ((1f - mergeProgress) * 180f).toInt()
                    isActive || isThinking -> 245
                    else -> 110
                }

                if (alpha > 8) {
                    drawMiniCouncilOrb(
                        canvas = canvas,
                        cx = orbX,
                        cy = orbRowY,
                        radius = baseRadius + audioBoost * 0.45f,
                        color = member.colorInt,
                        alpha = alpha,
                        spinOffset = i * 50f,
                        active = isActive || isThinking,
                        audio = if (isActive) cur.audioLevel else 0f
                    )
                }

                if (!isVerdict || mergeProgress < 0.65f) {
                    orbLabelPaint.color = withAlpha(member.colorInt, if (isActive) 255 else 155)
                    canvas.drawText(
                        member.shortName,
                        baseX,
                        orbRowY + 34f * density,
                        orbLabelPaint
                    )
                }

                // Active laser connector line pointing down to the live caption
                if (isActive && cur.caption.isNotBlank()) {
                    strokePaint.strokeWidth = 1.4f * density
                    strokePaint.color = withAlpha(member.colorInt, 180)
                    canvas.drawLine(
                        orbX,
                        orbRowY + baseRadius + 4f * density,
                        centerX,
                        108f * density,
                        strokePaint
                    )
                }
            }

            // Merged unified Verdict core once orbs converge
            if (cur.phase == CouncilPhase.VERDICT && mergeProgress > 0.25f) {
                val coreScale = ((mergeProgress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val coreR = (23f * density + cur.audioLevel * 7f * density) * (0.6f + 0.4f * coreScale)
                drawMiniCouncilOrb(
                    canvas = canvas,
                    cx = centerX,
                    cy = orbRowY,
                    radius = coreR,
                    color = COLOR_VERDICT,
                    alpha = (255 * coreScale).toInt(),
                    spinOffset = 0f,
                    active = true,
                    audio = cur.audioLevel
                )
            }

            // Subtle divider line above caption
            strokePaint.strokeWidth = 1f * density
            strokePaint.color = withAlpha(accentColor, 75)
            canvas.drawLine(14f * density, 110f * density, w - 14f * density, 110f * density, strokePaint)

            // Live caption block
            val layout = captionLayout
            if (layout != null) {
                captionPaint.color = withAlpha(textColor, 245)
                val textY = 118f * density + ((h - 126f * density - layout.height) * 0.5f).coerceAtLeast(0f)
                canvas.save()
                canvas.translate(14f * density, textY)
                layout.draw(canvas)
                canvas.restore()
            }
        }

        private fun drawMiniCouncilOrb(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            color: Int,
            alpha: Int,
            spinOffset: Float,
            active: Boolean,
            audio: Float
        ) {
            if (active && audio > 0.04f) {
                strokePaint.strokeWidth = 1.6f * density
                strokePaint.color = withAlpha(color, (alpha * (0.35f + audio * 0.45f)).toInt())
                canvas.drawCircle(cx, cy, radius + 6f * density * audio, strokePaint)
            }

            fillPaint.color = withAlpha(color, (alpha * 0.16f).toInt())
            canvas.drawCircle(cx, cy, radius, fillPaint)

            arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
            strokePaint.strokeWidth = (if (active) 2.4f else 1.6f) * density
            strokePaint.color = withAlpha(color, alpha)
            for (k in 0 until 3) {
                canvas.drawArc(arcRect, angle1 + spinOffset + k * 120f, 68f, false, strokePaint)
            }

            val rIn = radius * 0.62f
            arcRect.set(cx - rIn, cy - rIn, cx + rIn, cy + rIn)
            strokePaint.strokeWidth = 1.5f * density
            strokePaint.color = withAlpha(color, (alpha * 0.85f).toInt())
            for (k in 0 until 2) {
                canvas.drawArc(arcRect, angle2 - spinOffset + k * 180f, 95f, false, strokePaint)
            }

            fillPaint.color = withAlpha(color, alpha)
            canvas.drawCircle(cx, cy, radius * 0.28f, fillPaint)
            fillPaint.color = withAlpha(Color.WHITE, (alpha * 0.85f).toInt())
            canvas.drawCircle(cx, cy, radius * 0.12f, fillPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                onDismiss()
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
        private const val PANEL_HEIGHT_DP = 176f
        private val COLOR_SURFACE_CYAN = Color.parseColor("#061021")
        private val COLOR_SURFACE_GOLD = Color.parseColor("#181104")
        private val COLOR_TEXT_CYAN = Color.parseColor("#F0F9FF")
        private val COLOR_TEXT_GOLD = Color.parseColor("#FFFBEB")
        private val COLOR_VERDICT = Color.parseColor("#E0F2FE")
    }
}
