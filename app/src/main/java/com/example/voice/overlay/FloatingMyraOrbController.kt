package com.example.voice.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import androidx.core.graphics.withRotation
import com.example.voice.session.VoiceSessionPhase
import com.example.voice.wakeword.WakeListenerState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Manages the system-wide floating "MYRA" orb overlay AND the 4-edge animated RGB screen glow
 * rendered over other apps via WindowManager when active in the background.
 */
class FloatingMyraOrbController(
    private val context: Context,
    private val onOrbTapped: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Volatile private var orbView: FloatingOrbView? = null
    @Volatile private var layoutParams: WindowManager.LayoutParams? = null
    @Volatile private var attached = false
    @Volatile private var desiredVisible = false

    @Volatile private var edgeGlowView: ScreenEdgeRgbGlowView? = null
    @Volatile private var edgeGlowAttached = false
    @Volatile private var desiredEdgeGlowVisible = false

    @Volatile private var latestState: WakeListenerState = WakeListenerState.OFF
    @Volatile private var latestPhase: VoiceSessionPhase = VoiceSessionPhase.STANDBY
    @Volatile private var operationToken: Long = 0L
    private var pendingLifecycleRunnable: Runnable? = null

    fun isVisible(): Boolean = attached && desiredVisible

    fun isEdgeGlowVisible(): Boolean = edgeGlowAttached && desiredEdgeGlowVisible

    fun attachIfPermitted(
        state: WakeListenerState,
        sessionPhase: VoiceSessionPhase = VoiceSessionPhase.ACTIVATING,
        showScreenEdgeGlow: Boolean = false
    ) {
        if (!Settings.canDrawOverlays(context)) {
            detach()
            return
        }
        desiredVisible = true
        desiredEdgeGlowVisible = showScreenEdgeGlow
        latestState = state
        latestPhase = sessionPhase
        val token = ++operationToken
        val runnable = Runnable {
            if (!desiredVisible || token != operationToken) {
                return@Runnable
            }

            // Attach or update the 4-edge touch-passthrough RGB screen glow underneath the orb
            if (desiredEdgeGlowVisible) {
                attachEdgeGlowLocked()
            } else {
                detachEdgeGlowLocked()
            }

            if (attached && orbView != null) {
                orbView?.updateWakeState(latestState)
                orbView?.updateSessionPhase(latestPhase)
                return@Runnable
            }
            try {
                val density = context.resources.displayMetrics.density
                val orbPx = (82f * density).roundToInt()
                val screenWidth = context.resources.displayMetrics.widthPixels
                val screenHeight = context.resources.displayMetrics.heightPixels

                val params = WindowManager.LayoutParams(
                    orbPx,
                    orbPx,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = (screenWidth - orbPx - (14f * density).roundToInt()).coerceAtLeast(0)
                    y = (screenHeight * 0.36f).roundToInt()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        fitInsetsTypes = 0
                        fitInsetsSides = 0
                    }
                }

                val view = FloatingOrbView(context, params, windowManager, onOrbTapped).apply {
                    updateWakeState(latestState)
                    updateSessionPhase(latestPhase)
                }
                windowManager.addView(view, params)
                orbView = view
                layoutParams = params
                attached = true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to attach floating MYRA orb: ${e.message}")
                attached = false
                orbView = null
                layoutParams = null
            }
        }
        scheduleLifecycleRunnable(runnable)
    }

    private fun attachEdgeGlowLocked() {
        if (edgeGlowAttached && edgeGlowView != null) {
            edgeGlowView?.updateSessionPhase(latestPhase)
            return
        }
        try {
            val edgeParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    fitInsetsTypes = 0
                    fitInsetsSides = 0
                }
            }

            val glow = ScreenEdgeRgbGlowView(context).apply {
                updateSessionPhase(latestPhase)
            }
            windowManager.addView(glow, edgeParams)
            edgeGlowView = glow
            edgeGlowAttached = true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to attach 4-edge RGB screen glow: ${e.message}")
            edgeGlowView = null
            edgeGlowAttached = false
        }
    }

    private fun detachEdgeGlowLocked() {
        val glow = edgeGlowView
        if (glow != null && edgeGlowAttached) {
            runCatching {
                glow.stopAnimations()
                if (glow.isAttachedToWindow) {
                    windowManager.removeViewImmediate(glow)
                } else {
                    windowManager.removeView(glow)
                }
            }
        }
        edgeGlowView = null
        edgeGlowAttached = false
    }

    fun updateState(state: WakeListenerState, flashRejected: Boolean = false) {
        if (state == latestState && !flashRejected) return
        latestState = state
        if (orbView == null && !attached) return
        mainHandler.post {
            orbView?.updateWakeState(state, flashRejected)
        }
    }

    fun updateSessionPhase(phase: VoiceSessionPhase, flashRejected: Boolean = false) {
        if (phase == latestPhase && !flashRejected) return
        latestPhase = phase
        if (orbView == null && edgeGlowView == null && !attached) return
        mainHandler.post {
            orbView?.updateSessionPhase(phase, flashRejected)
            edgeGlowView?.updateSessionPhase(phase)
        }
    }

    fun updateAudioLevel(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        if (orbView == null && !attached) return
        mainHandler.post {
            orbView?.updateAudioLevel(clamped)
        }
    }

    fun detach() {
        desiredVisible = false
        desiredEdgeGlowVisible = false
        val token = ++operationToken
        val runnable = Runnable {
            if (desiredVisible || token != operationToken) {
                return@Runnable
            }
            val view = orbView
            if (view != null && attached) {
                runCatching {
                    view.stopAnimations()
                    if (view.isAttachedToWindow) {
                        windowManager.removeViewImmediate(view)
                    } else {
                        windowManager.removeView(view)
                    }
                }
            }
            orbView = null
            layoutParams = null
            attached = false
            detachEdgeGlowLocked()
        }
        scheduleLifecycleRunnable(runnable)
    }

    private fun scheduleLifecycleRunnable(runnable: Runnable) {
        pendingLifecycleRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingLifecycleRunnable = runnable
        mainHandler.post(runnable)
    }

    /**
     * Full-screen touch-passthrough overlay rendering a smooth, rotating multi-layer RGB light glow
     * along all 4 edges (top, right, bottom, left) whenever MYRA is active in the background.
     */
    private class ScreenEdgeRgbGlowView(
        context: Context
    ) : View(context) {

        private var sessionPhase: VoiceSessionPhase = VoiceSessionPhase.ACTIVATING
        private var rgbAngle: Float = 0f
        private var pulseFraction: Float = 0f

        private var cachedWidth: Int = -1
        private var cachedHeight: Int = -1
        private var sweepShader: SweepGradient? = null
        private val shaderMatrix = Matrix()

        private val outerAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val midAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val innerCrispPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val outerRect = RectF()
        private val midRect = RectF()
        private val crispRect = RectF()

        private val rgbAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1800L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                pulseFraction = anim.animatedValue as Float
                val speed = when (sessionPhase) {
                    VoiceSessionPhase.SPEAKING, VoiceSessionPhase.ANNOUNCING -> 4.2f
                    VoiceSessionPhase.USER_SPEAKING -> 3.6f
                    VoiceSessionPhase.THINKING, VoiceSessionPhase.PROCESSING -> 5.0f
                    else -> 2.4f
                }
                rgbAngle = (rgbAngle + speed) % 360f
                invalidate()
            }
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isFocusable = false
            rgbAnimator.start()
        }

        fun updateSessionPhase(phase: VoiceSessionPhase) {
            sessionPhase = phase
            invalidate()
        }

        fun stopAnimations() {
            rgbAnimator.cancel()
        }

        private fun ensureShadersAndGeometry(w: Int, h: Int) {
            if (w <= 0 || h <= 0) return
            if (w == cachedWidth && h == cachedHeight && sweepShader != null) return
            cachedWidth = w
            cachedHeight = h

            val density = resources.displayMetrics.density
            val cx = w / 2f
            val cy = h / 2f

            val rgbColors = intArrayOf(
                Color.rgb(0, 245, 255),   // Neon Cyan
                Color.rgb(59, 130, 246),  // Electric Blue
                Color.rgb(168, 85, 247),  // Vivid Violet
                Color.rgb(236, 72, 153),  // Magenta Pink
                Color.rgb(249, 115, 22),  // Warm Coral
                Color.rgb(16, 235, 168),  // Emerald Mint
                Color.rgb(0, 245, 255)    // Seamless wrap
            )
            val positions = floatArrayOf(0f, 0.17f, 0.34f, 0.52f, 0.68f, 0.85f, 1f)
            val shader = SweepGradient(cx, cy, rgbColors, positions)
            sweepShader = shader
            outerAuraPaint.shader = shader
            midAuraPaint.shader = shader
            innerCrispPaint.shader = shader

            val outerStroke = 18f * density
            val midStroke = 9f * density
            val crispStroke = 3.2f * density

            outerAuraPaint.strokeWidth = outerStroke
            midAuraPaint.strokeWidth = midStroke
            innerCrispPaint.strokeWidth = crispStroke

            outerRect.set(outerStroke * 0.35f, outerStroke * 0.35f, w - outerStroke * 0.35f, h - outerStroke * 0.35f)
            midRect.set(midStroke * 0.45f, midStroke * 0.45f, w - midStroke * 0.45f, h - midStroke * 0.45f)
            crispRect.set(crispStroke * 0.55f, crispStroke * 0.55f, w - crispStroke * 0.55f, h - crispStroke * 0.55f)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width
            val h = height
            if (w <= 0 || h <= 0) return

            ensureShadersAndGeometry(w, h)
            val shader = sweepShader ?: return
            val density = resources.displayMetrics.density
            val cornerR = 26f * density

            shaderMatrix.reset()
            shaderMatrix.setRotate(rgbAngle, w / 2f, h / 2f)
            shader.setLocalMatrix(shaderMatrix)

            val boost = when (sessionPhase) {
                VoiceSessionPhase.SPEAKING, VoiceSessionPhase.ANNOUNCING, VoiceSessionPhase.USER_SPEAKING -> 1.0f
                VoiceSessionPhase.THINKING, VoiceSessionPhase.PROCESSING -> 0.95f
                else -> 0.82f
            }

            outerAuraPaint.alpha = ((46 + pulseFraction * 36) * boost).roundToInt().coerceIn(0, 255)
            midAuraPaint.alpha = ((95 + pulseFraction * 55) * boost).roundToInt().coerceIn(0, 255)
            innerCrispPaint.alpha = ((205 + pulseFraction * 50) * boost).roundToInt().coerceIn(0, 255)

            canvas.drawRoundRect(outerRect, cornerR, cornerR, outerAuraPaint)
            canvas.drawRoundRect(midRect, cornerR, cornerR, midAuraPaint)
            canvas.drawRoundRect(crispRect, cornerR, cornerR, innerCrispPaint)
        }
    }

    private class FloatingOrbView(
        context: Context,
        private val params: WindowManager.LayoutParams,
        private val windowManager: WindowManager,
        private val onOrbTapped: () -> Unit
    ) : View(context) {

        private data class OrbPalette(
            val primary: Int,
            val secondary: Int,
            val tertiary: Int,
            val deep: Int
        )

        private var wakeState: WakeListenerState = WakeListenerState.OFF
        private var sessionPhase: VoiceSessionPhase = VoiceSessionPhase.STANDBY
        private var rejectedFlashUntilMs: Long = 0L
        private var targetAudioLevel: Float = 0f
        private var smoothAudioLevel: Float = 0f

        private var phase: Float = 0f
        private var driftPhase: Float = 0f
        private var rotationDeg: Float = 0f
        private var rippleProgress: Float = 0f
        private var breath: Float = 1f
        private var lastFrameMs: Long = System.currentTimeMillis()

        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val outerWavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        private val orbitalArcPaintA = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val orbitalArcPaintB = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val baseSpherePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val lobePaintA = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
        private val lobePaintB = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
        private val lobePaintC = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
        private val lobePaintD = Paint(Paint.ANTI_ALIAS_FLAG)
        private val causticPaintA = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val causticPaintB = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val innerSheenArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val bouncePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fresnelRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val emblemGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val emblemSolidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        private val outerWavePath = Path()
        private val spherePath = Path()
        private val causticPath = Path()
        private val sparklePath = Path()
        private val miniSparklePath = Path()
        private val arcRect = RectF()
        private val innerArcRect = RectF()
        private val barRect = RectF()
        private val shaderMatrix = Matrix()

        private var unitLobeShaderA: RadialGradient? = null
        private var unitLobeShaderB: RadialGradient? = null
        private var unitLobeShaderC: RadialGradient? = null
        private var unitLobeShaderD: RadialGradient? = null
        private var bounceShader: RadialGradient? = null
        private var specularShader: RadialGradient? = null

        private var cachedWidth: Int = -1
        private var cachedHeight: Int = -1
        private var cachedPalette: OrbPalette? = null

        private val motionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = System.currentTimeMillis()
                val dtSec = ((now - lastFrameMs).coerceIn(0L, 64L)) / 1000f
                lastFrameMs = now
                advanceMotion(dtSec)
                invalidate()
            }
        }

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var initialX = 0
        private var initialY = 0
        private var initialTouchX = 0f
        private var initialTouchY = 0f
        private var moved = false

        init {
            contentDescription = "MYRA Floating Assistant Orb"
            isClickable = true
            lastFrameMs = System.currentTimeMillis()
            motionAnimator.start()
        }

        private fun advanceMotion(dtSec: Float) {
            smoothAudioLevel += (targetAudioLevel - smoothAudioLevel) * (dtSec * 12f).coerceIn(0f, 1f)
            val isSpeaking = sessionPhase == VoiceSessionPhase.SPEAKING || sessionPhase == VoiceSessionPhase.ANNOUNCING
            val isThinking = sessionPhase == VoiceSessionPhase.THINKING || sessionPhase == VoiceSessionPhase.PROCESSING
            val isActivating = sessionPhase == VoiceSessionPhase.ACTIVATING
            val isListening = sessionPhase == VoiceSessionPhase.LISTENING ||
                sessionPhase == VoiceSessionPhase.USER_SPEAKING ||
                sessionPhase == VoiceSessionPhase.WAITING_FOR_USER

            val phasePeriod = when {
                isSpeaking -> 1.7f
                isThinking -> 1.9f
                isActivating -> 1.6f
                isListening -> 2.4f
                else -> 5.4f
            }
            val driftPeriod = when {
                isThinking || isActivating -> 3.8f
                isSpeaking -> 4.2f
                else -> 8.8f
            }
            val rotPeriod = when {
                isActivating -> 2.1f
                isThinking -> 2.6f
                isSpeaking -> 5.6f
                else -> 12.0f
            }
            val ripplePeriod = when {
                isSpeaking -> 1.5f
                isListening -> 1.9f
                isActivating -> 1.7f
                else -> 3.2f
            }

            phase = (phase + (TWO_PI / phasePeriod) * dtSec) % TWO_PI
            driftPhase = (driftPhase + (TWO_PI / driftPeriod) * dtSec) % TWO_PI
            rotationDeg = (rotationDeg + (360f / rotPeriod) * dtSec) % 360f
            rippleProgress = (rippleProgress + dtSec / ripplePeriod) % 1f
            breath = 1f + 0.035f * sin((System.currentTimeMillis() % 4600L) / 4600f * TWO_PI)
        }

        fun updateWakeState(state: WakeListenerState, flashRejected: Boolean = false) {
            wakeState = state
            if (flashRejected) {
                rejectedFlashUntilMs = System.currentTimeMillis() + 1400L
            }
            invalidate()
        }

        fun updateSessionPhase(phase: VoiceSessionPhase, flashRejected: Boolean = false) {
            sessionPhase = phase
            contentDescription = "MYRA Floating Assistant Orb: ${phase.displayLabel}"
            if (flashRejected) {
                rejectedFlashUntilMs = System.currentTimeMillis() + 1400L
            }
            invalidate()
        }

        fun updateAudioLevel(level: Float) {
            targetAudioLevel = level.coerceIn(0f, 1f)
        }

        fun stopAnimations() {
            motionAnimator.cancel()
        }

        override fun onConfigurationChanged(newConfig: Configuration?) {
            super.onConfigurationChanged(newConfig)
            val metrics = resources.displayMetrics
            val orbW = if (width > 0) width else params.width
            val orbH = if (height > 0) height else params.height
            params.x = params.x.coerceIn(0, (metrics.widthPixels - orbW).coerceAtLeast(0))
            params.y = params.y.coerceIn(0, (metrics.heightPixels - orbH).coerceAtLeast(0))
            runCatching { windowManager.updateViewLayout(this, params) }
        }

        private fun resolvePalette(isRejectedFlash: Boolean): OrbPalette {
            return when {
                isRejectedFlash -> OrbPalette(
                    primary = Color.rgb(251, 191, 36),   // Amber warning
                    secondary = Color.rgb(251, 113, 133), // Coral danger
                    tertiary = Color.rgb(192, 132, 252),  // Violet shimmer
                    deep = lerpColor(Color.rgb(251, 113, 133), Color.BLACK, 0.56f)
                )
                sessionPhase == VoiceSessionPhase.ANNOUNCING || sessionPhase == VoiceSessionPhase.SPEAKING -> OrbPalette(
                    primary = Color.rgb(56, 189, 248),    // Sky Cyan
                    secondary = Color.rgb(192, 132, 252), // Violet
                    tertiary = Color.rgb(125, 211, 252),  // Glacier light
                    deep = Color.rgb(2, 132, 199)         // Deep cobalt
                )
                sessionPhase == VoiceSessionPhase.THINKING || sessionPhase == VoiceSessionPhase.PROCESSING -> OrbPalette(
                    primary = Color.rgb(192, 132, 252),   // Cosmic Violet
                    secondary = Color.rgb(129, 140, 248), // Indigo
                    tertiary = Color.rgb(56, 189, 248),   // Sky Azure
                    deep = lerpColor(Color.rgb(192, 132, 252), Color.BLACK, 0.55f)
                )
                sessionPhase == VoiceSessionPhase.LISTENING ||
                    sessionPhase == VoiceSessionPhase.USER_SPEAKING ||
                    sessionPhase == VoiceSessionPhase.WAITING_FOR_USER -> OrbPalette(
                    primary = Color.rgb(52, 211, 153),    // Emerald
                    secondary = Color.rgb(56, 189, 248),  // Sky Azure
                    tertiary = Color.rgb(125, 211, 252),  // Glacier light
                    deep = lerpColor(Color.rgb(52, 211, 153), Color.rgb(2, 132, 199), 0.52f)
                )
                sessionPhase == VoiceSessionPhase.ACTIVATING -> OrbPalette(
                    primary = Color.rgb(129, 140, 248),   // Indigo
                    secondary = Color.rgb(56, 189, 248),  // Sky Azure
                    tertiary = Color.rgb(125, 211, 252),  // Glacier light
                    deep = Color.rgb(14, 72, 152)
                )
                wakeState == WakeListenerState.VERIFIED -> OrbPalette(
                    primary = Color.rgb(52, 211, 153),    // Emerald
                    secondary = Color.rgb(56, 189, 248),  // Sky Azure
                    tertiary = Color.rgb(125, 211, 252),  // Glacier light
                    deep = Color.rgb(6, 95, 70)
                )
                wakeState == WakeListenerState.PAUSED_FOR_LIVE -> OrbPalette(
                    primary = Color.rgb(192, 132, 252),   // Violet
                    secondary = Color.rgb(56, 189, 248),  // Sky Azure
                    tertiary = Color.rgb(125, 211, 252),  // Glacier light
                    deep = Color.rgb(59, 7, 100)
                )
                wakeState == WakeListenerState.ARMED -> OrbPalette(
                    primary = Color.rgb(129, 140, 248),   // Indigo
                    secondary = Color.rgb(52, 211, 153),  // Emerald
                    tertiary = Color.rgb(56, 189, 248),   // Sky Azure
                    deep = Color.rgb(18, 52, 118)
                )
                wakeState == WakeListenerState.BOOT_STANDBY || wakeState == WakeListenerState.BLOCKED_NO_MIC -> OrbPalette(
                    primary = Color.rgb(251, 191, 36),    // Amber
                    secondary = Color.rgb(129, 140, 248), // Indigo
                    tertiary = Color.rgb(56, 189, 248),   // Sky Azure
                    deep = Color.rgb(92, 52, 12)
                )
                else -> OrbPalette(
                    primary = Color.rgb(56, 189, 248),    // Sky Azure
                    secondary = Color.rgb(125, 211, 252), // Glacier light
                    tertiary = Color.rgb(129, 140, 248),  // Indigo
                    deep = Color.rgb(2, 132, 199)
                )
            }
        }

        private fun ensureShaders(w: Int, h: Int, palette: OrbPalette) {
            if (w <= 0 || h <= 0) return
            if (w == cachedWidth && h == cachedHeight && palette == cachedPalette) return
            cachedWidth = w
            cachedHeight = h
            cachedPalette = palette

            val density = resources.displayMetrics.density
            val cx = w / 2f
            val cy = h / 2f
            val halfDim = minOf(w, h) / 2f
            val baseCoreR = halfDim * 0.56f

            // 1. Wide multi-stop atmospheric glow
            auraPaint.shader = RadialGradient(
                cx,
                cy,
                halfDim,
                intArrayOf(
                    withAlpha(palette.primary, 0.50f),
                    withAlpha(palette.secondary, 0.30f),
                    withAlpha(palette.tertiary, 0.12f),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.0f, 0.44f, 0.74f, 1.0f),
                Shader.TileMode.CLAMP
            )

            // 2. Outer organic wave contour sweep gradient
            outerWavePaint.shader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    withAlpha(palette.primary, 0.72f),
                    withAlpha(palette.secondary, 0.85f),
                    withAlpha(Color.WHITE, 0.78f),
                    withAlpha(palette.tertiary, 0.70f),
                    withAlpha(palette.primary, 0.72f)
                ),
                null
            )

            // 3. Orbital processing arcs
            orbitalArcPaintA.strokeWidth = 2.0f * density
            orbitalArcPaintA.shader = SweepGradient(
                cx,
                cy,
                intArrayOf(Color.TRANSPARENT, withAlpha(palette.secondary, 0.88f), Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, 0.15f, 0.28f, 0.38f)
            )
            orbitalArcPaintB.strokeWidth = 1.5f * density
            orbitalArcPaintB.shader = SweepGradient(
                cx,
                cy,
                intArrayOf(Color.TRANSPARENT, withAlpha(palette.primary, 0.78f), withAlpha(palette.tertiary, 0.86f), Color.TRANSPARENT),
                floatArrayOf(0.50f, 0.62f, 0.74f, 0.84f)
            )

            // 4. Deep volumetric sphere base
            baseSpherePaint.shader = RadialGradient(
                cx - baseCoreR * 0.22f,
                cy - baseCoreR * 0.26f,
                baseCoreR * 1.48f,
                intArrayOf(
                    lerpColor(palette.secondary, Color.WHITE, 0.25f),
                    withAlpha(palette.primary, 0.94f),
                    withAlpha(palette.deep, 0.98f),
                    lerpColor(palette.deep, Color.BLACK, 0.45f)
                ),
                floatArrayOf(0.0f, 0.36f, 0.74f, 1.0f),
                Shader.TileMode.CLAMP
            )

            // 5. Unit radial shaders for zero-allocation drifting aurora lobes
            unitLobeShaderA = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(withAlpha(palette.primary, 0.78f), withAlpha(palette.secondary, 0.38f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            lobePaintA.shader = unitLobeShaderA

            unitLobeShaderB = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(withAlpha(palette.tertiary, 0.74f), withAlpha(palette.primary, 0.34f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            lobePaintB.shader = unitLobeShaderB

            unitLobeShaderC = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(withAlpha(Color.WHITE, 0.44f), withAlpha(palette.secondary, 0.28f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            lobePaintC.shader = unitLobeShaderC

            unitLobeShaderD = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(withAlpha(palette.deep, 0.70f), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            lobePaintD.shader = unitLobeShaderD

            // 6. Caustic ribbon horizontal gradients
            val span = baseCoreR * 2.15f
            causticPaintA.shader = LinearGradient(
                cx - span / 2f, cy, cx + span / 2f, cy,
                intArrayOf(withAlpha(Color.WHITE, 0.06f), withAlpha(Color.WHITE, 0.62f), withAlpha(Color.WHITE, 0.06f)),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            causticPaintB.shader = LinearGradient(
                cx - span / 2f, cy, cx + span / 2f, cy,
                intArrayOf(
                    withAlpha(palette.secondary, 0.08f),
                    withAlpha(lerpColor(palette.secondary, Color.WHITE, 0.65f), 0.54f),
                    withAlpha(palette.secondary, 0.08f)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )

            // 7. Inner refractive sheen arc
            innerSheenArcPaint.strokeWidth = 1.8f * density
            innerSheenArcPaint.shader = SweepGradient(
                cx, cy,
                intArrayOf(Color.TRANSPARENT, withAlpha(Color.WHITE, 0.58f), withAlpha(palette.secondary, 0.36f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.16f, 0.34f, 0.45f)
            )

            // 8. Soft bottom-right bounce & top-left glass specular sheen
            bounceShader = RadialGradient(
                cx + baseCoreR * 0.42f, cy + baseCoreR * 0.44f, baseCoreR * 0.64f,
                intArrayOf(withAlpha(Color.WHITE, 0.24f), withAlpha(palette.secondary, 0.16f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            bouncePaint.shader = bounceShader

            specularShader = RadialGradient(
                cx - baseCoreR * 0.34f, cy - baseCoreR * 0.38f, baseCoreR * 0.55f,
                intArrayOf(withAlpha(Color.WHITE, 0.50f), withAlpha(Color.WHITE, 0.12f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            specularPaint.shader = specularShader

            // 9. Luminous Fresnel rim stroke
            fresnelRimPaint.strokeWidth = 1.35f * density
            fresnelRimPaint.shader = LinearGradient(
                cx - baseCoreR, cy - baseCoreR, cx + baseCoreR, cy + baseCoreR,
                intArrayOf(
                    withAlpha(Color.WHITE, 0.90f),
                    withAlpha(palette.secondary, 0.36f),
                    withAlpha(palette.primary, 0.56f),
                    withAlpha(Color.WHITE, 0.70f)
                ),
                null,
                Shader.TileMode.CLAMP
            )

            // 10. Crisp MYRA label scaled to match MyraVoiceOrb proportions
            textPaint.textSize = (baseCoreR * 0.31f).coerceAtLeast(8f * density)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                textPaint.letterSpacing = 0.18f
            }
            textPaint.setShadowLayer(6f * density, 0f, 1f * density, withAlpha(palette.deep, 0.92f))
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width
            val h = height
            if (w <= 0 || h <= 0) return

            val density = resources.displayMetrics.density
            val cx = w / 2f
            val cy = h / 2f
            val halfDim = minOf(w, h) / 2f

            val isRejectedFlash = System.currentTimeMillis() < rejectedFlashUntilMs
            val palette = resolvePalette(isRejectedFlash)
            ensureShaders(w, h, palette)

            val isSpeaking = sessionPhase == VoiceSessionPhase.SPEAKING || sessionPhase == VoiceSessionPhase.ANNOUNCING
            val isThinking = sessionPhase == VoiceSessionPhase.THINKING || sessionPhase == VoiceSessionPhase.PROCESSING
            val isActivating = sessionPhase == VoiceSessionPhase.ACTIVATING
            val isListening = sessionPhase == VoiceSessionPhase.LISTENING ||
                sessionPhase == VoiceSessionPhase.USER_SPEAKING ||
                sessionPhase == VoiceSessionPhase.WAITING_FOR_USER
            val isWakeStandbyActive = sessionPhase == VoiceSessionPhase.STANDBY &&
                (wakeState == WakeListenerState.ARMED || wakeState == WakeListenerState.VERIFIED)

            val stateEnergy = when {
                isRejectedFlash -> 0.60f
                isSpeaking -> 0.94f
                isThinking -> 0.80f
                isListening -> 0.72f
                isActivating -> 0.62f
                wakeState == WakeListenerState.VERIFIED -> 0.34f
                wakeState == WakeListenerState.ARMED -> 0.26f
                else -> 0.16f
            }

            val baseRadius = halfDim * 0.56f
            val levelBoost = 1f + smoothAudioLevel * 0.14f + stateEnergy * 0.045f
            val coreRadius = (baseRadius * breath * levelBoost).coerceAtMost(halfDim * 0.70f)

            // 1. Ambient atmospheric glow
            auraPaint.alpha = ((0.76f + stateEnergy * 0.24f) * 255).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, halfDim, auraPaint)

            // 2. Soft expanding sonar ripples
            val showRipples = isSpeaking || isListening || isActivating || isRejectedFlash || isWakeStandbyActive
            if (showRipples) {
                val rippleCount = if (isSpeaking || isListening) 2 else 1
                for (idx in 0 until rippleCount) {
                    val t = (rippleProgress + idx * 0.5f) % 1f
                    val easedT = 1f - (1f - t) * (1f - t)
                    val maxExpand = (halfDim - coreRadius) * (0.78f + smoothAudioLevel * 0.14f)
                    val ringRadius = coreRadius * 1.02f + easedT * maxExpand
                    val ringAlpha = (1f - easedT) * (if (isWakeStandbyActive) 0.32f else 0.48f + smoothAudioLevel * 0.2f)
                    ripplePaint.color = withAlpha(lerpColor(palette.primary, palette.secondary, easedT), ringAlpha)
                    ripplePaint.strokeWidth = (1.1f + (1f - easedT) * 1.0f) * density
                    canvas.drawCircle(cx, cy, ringRadius, ripplePaint)
                }
            }

            // 3. Organic outer harmonic energy contour ring
            val waveAmplitude = when {
                isSpeaking -> (1.6f + smoothAudioLevel * 3.8f) * density
                isListening -> (1.2f + smoothAudioLevel * 3.2f) * density
                isThinking -> 2.1f * density
                isActivating -> 1.5f * density
                isRejectedFlash -> 2.8f * density
                isWakeStandbyActive -> 1.1f * density
                else -> 0.6f * density
            }.coerceAtMost(halfDim * 0.10f)
            buildOrganicOrbPath(
                target = outerWavePath,
                cx = cx,
                cy = cy,
                baseRadius = (coreRadius * (1.13f + smoothAudioLevel * 0.06f)).coerceAtMost(halfDim * 0.94f),
                amplitude = waveAmplitude,
                phase = phase * 1.4f,
                driftPhase = driftPhase,
                harmonicA = 3f,
                harmonicB = 5f
            )
            outerWavePaint.strokeWidth = (1.15f + smoothAudioLevel * 0.9f) * density
            outerWavePaint.alpha = ((0.42f + stateEnergy * 0.56f) * 255).roundToInt().coerceIn(0, 255)
            canvas.drawPath(outerWavePath, outerWavePaint)

            // 4. Counter-rotating orbital arcs for ACTIVATING / THINKING / PROCESSING
            if (isActivating || isThinking) {
                val arcR = coreRadius * 1.24f
                arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
                canvas.withRotation(rotationDeg * 1.35f, cx, cy) {
                    drawArc(arcRect, 0f, 115f, false, orbitalArcPaintA)
                }
                canvas.withRotation(-rotationDeg * 0.9f, cx, cy) {
                    drawArc(arcRect, 180f, 90f, false, orbitalArcPaintB)
                }
            }

            // 5. Organic liquid morphing sphere silhouette
            val morphAmount = when {
                isSpeaking -> coreRadius * (0.042f + smoothAudioLevel * 0.045f)
                isListening -> coreRadius * (0.028f + smoothAudioLevel * 0.035f)
                isThinking -> coreRadius * 0.036f
                isRejectedFlash -> coreRadius * 0.048f
                isActivating -> coreRadius * 0.024f
                else -> coreRadius * 0.015f
            }
            buildOrganicOrbPath(
                target = spherePath,
                cx = cx,
                cy = cy,
                baseRadius = coreRadius,
                amplitude = morphAmount,
                phase = phase,
                driftPhase = driftPhase,
                harmonicA = 2f,
                harmonicB = 3f
            )

            // 6. Clipped volumetric sphere interior (offscreen layer keeps SCREEN blending strictly on sphere base)
            val saveCount = canvas.save()
            canvas.clipPath(spherePath)
            val layerPad = coreRadius * 1.15f
            val layerSave = canvas.saveLayer(
                cx - layerPad,
                cy - layerPad,
                cx + layerPad,
                cy + layerPad,
                null
            )

            canvas.drawCircle(cx, cy, coreRadius * 1.15f, baseSpherePaint)

            val lobeOrbit = coreRadius * (0.34f + stateEnergy * 0.14f + smoothAudioLevel * 0.08f)
            drawTransformedLobe(
                canvas = canvas,
                shader = unitLobeShaderA,
                paint = lobePaintA,
                cx = cx + cos(phase) * lobeOrbit,
                cy = cy + sin(phase * 1.05f + driftPhase * 0.3f) * lobeOrbit * 0.85f,
                radius = coreRadius * (0.86f + smoothAudioLevel * 0.14f)
            )
            drawTransformedLobe(
                canvas = canvas,
                shader = unitLobeShaderB,
                paint = lobePaintB,
                cx = cx + cos(-driftPhase + 2.1f) * lobeOrbit * 0.92f,
                cy = cy + sin(-phase * 0.9f + 1.4f) * lobeOrbit,
                radius = coreRadius * (0.80f + smoothAudioLevel * 0.12f)
            )
            drawTransformedLobe(
                canvas = canvas,
                shader = unitLobeShaderC,
                paint = lobePaintC,
                cx = cx + sin(driftPhase * 1.2f + 0.8f) * lobeOrbit * 0.65f,
                cy = cy + cos(phase * 1.3f - 0.5f) * lobeOrbit * 0.72f,
                radius = coreRadius * (0.68f + smoothAudioLevel * 0.16f)
            )
            drawTransformedLobe(
                canvas = canvas,
                shader = unitLobeShaderD,
                paint = lobePaintD,
                cx = cx + cos(driftPhase + 4.2f) * lobeOrbit * 0.7f,
                cy = cy + sin(driftPhase + 3.6f) * lobeOrbit * 0.75f,
                radius = coreRadius * 0.85f
            )

            // Fluid internal caustic ribbons
            causticPaintA.strokeWidth = (1.15f + smoothAudioLevel * 0.8f) * density
            drawCausticRibbon(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = coreRadius,
                phase = phase,
                amplitude = coreRadius * (0.14f + smoothAudioLevel * 0.14f + stateEnergy * 0.06f),
                verticalOffset = -coreRadius * 0.06f,
                paint = causticPaintA
            )
            causticPaintB.strokeWidth = (0.85f + smoothAudioLevel * 0.6f) * density
            drawCausticRibbon(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = coreRadius,
                phase = -phase * 1.15f + 1.8f,
                amplitude = coreRadius * (0.11f + smoothAudioLevel * 0.12f + stateEnergy * 0.05f),
                verticalOffset = coreRadius * 0.10f,
                paint = causticPaintB
            )

            // Rotating internal sheen arc
            val sheenR = coreRadius * 0.88f
            innerArcRect.set(cx - sheenR, cy - sheenR, cx + sheenR, cy + sheenR)
            canvas.withRotation(rotationDeg * 0.6f, cx, cy) {
                drawArc(innerArcRect, 15f, 140f, false, innerSheenArcPaint)
            }

            // Bottom-right bounce light & top-left specular sheen
            canvas.drawCircle(cx + coreRadius * 0.42f, cy + coreRadius * 0.44f, coreRadius * 0.64f, bouncePaint)
            canvas.drawCircle(cx - coreRadius * 0.34f, cy - coreRadius * 0.38f, coreRadius * 0.55f, specularPaint)

            canvas.restoreToCount(layerSave)
            canvas.restoreToCount(saveCount)

            // 7. Outer luminous Fresnel rim stroke
            canvas.drawPath(spherePath, fresnelRimPaint)

            // 8. Center 5-bar voice equalizer (active phases) OR 4-point AI sparkle star (standby/idle)
            val emblemCenterY = cy - coreRadius * 0.18f
            val isVoiceWaveActive = isSpeaking || isListening || isThinking || isActivating
            if (isVoiceWaveActive) {
                drawCenterEqualizer(
                    canvas = canvas,
                    cx = cx,
                    cy = emblemCenterY,
                    coreRadius = coreRadius,
                    isSpeaking = isSpeaking,
                    isListening = isListening,
                    isThinking = isThinking,
                    density = density
                )
            } else {
                drawCenterSparkle(
                    canvas = canvas,
                    cx = cx,
                    cy = emblemCenterY,
                    starR = coreRadius * 0.24f * (0.95f + 0.07f * sin(phase))
                )
            }

            // 9. Crisp centered "MYRA" label inside lower half of sphere
            val metrics = textPaint.fontMetrics
            val labelY = cy + coreRadius * 0.42f - (metrics.ascent + metrics.descent) / 2f
            canvas.drawText("MYRA", cx, labelY, textPaint)
        }

        private fun buildOrganicOrbPath(
            target: Path,
            cx: Float,
            cy: Float,
            baseRadius: Float,
            amplitude: Float,
            phase: Float,
            driftPhase: Float,
            harmonicA: Float,
            harmonicB: Float,
            points: Int = 56
        ) {
            target.reset()
            for (i in 0..points) {
                val angle = (i.toFloat() / points) * TWO_PI
                val wave = sin(angle * harmonicA + phase) * 0.56f +
                    cos(angle * harmonicB - driftPhase * 1.2f) * 0.30f +
                    sin(angle * (harmonicA + harmonicB) + phase * 0.7f) * 0.14f
                val r = baseRadius + wave * amplitude
                val px = cx + r * cos(angle)
                val py = cy + r * sin(angle)
                if (i == 0) target.moveTo(px, py) else target.lineTo(px, py)
            }
            target.close()
        }

        private fun drawTransformedLobe(
            canvas: Canvas,
            shader: RadialGradient?,
            paint: Paint,
            cx: Float,
            cy: Float,
            radius: Float
        ) {
            shader ?: return
            shaderMatrix.reset()
            shaderMatrix.setScale(radius, radius)
            shaderMatrix.postTranslate(cx, cy)
            shader.setLocalMatrix(shaderMatrix)
            canvas.drawCircle(cx, cy, radius, paint)
        }

        private fun drawCausticRibbon(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            phase: Float,
            amplitude: Float,
            verticalOffset: Float,
            paint: Paint
        ) {
            val steps = 22
            val span = radius * 2.15f
            val startX = cx - span / 2f
            causticPath.reset()
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val x = startX + t * span
                val envelope = sin(t * PI.toFloat())
                val y = cy + verticalOffset + sin(t * TWO_PI * 1.35f + phase) * amplitude * envelope
                if (i == 0) causticPath.moveTo(x, y) else causticPath.lineTo(x, y)
            }
            canvas.drawPath(causticPath, paint)
        }

        private fun drawCenterEqualizer(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            coreRadius: Float,
            isSpeaking: Boolean,
            isListening: Boolean,
            isThinking: Boolean,
            density: Float
        ) {
            val barCount = 5
            val barWidth = (coreRadius * 0.088f).coerceAtLeast(1.8f * density)
            val gap = barWidth * 0.90f
            val totalWidth = barCount * barWidth + (barCount - 1) * gap
            val startX = cx - totalWidth / 2f
            val maxBarHeight = coreRadius * when {
                isSpeaking -> 0.54f
                isListening -> 0.46f
                isThinking -> 0.36f
                else -> 0.30f
            }
            val minBarHeight = barWidth * 1.15f

            emblemGlowPaint.color = withAlpha(Color.WHITE, 0.24f)
            canvas.drawCircle(cx, cy, coreRadius * 0.42f, emblemGlowPaint)

            for (i in 0 until barCount) {
                val centerWeight = 1f - (abs(i - 2) / 2.6f)
                val wave = sin(phase * (if (isSpeaking) 2.6f else 1.8f) + i * 0.95f) * 0.5f + 0.5f
                val energy = when {
                    isSpeaking -> (0.30f + wave * 0.46f + smoothAudioLevel * 0.50f).coerceIn(0.22f, 1f)
                    isListening -> (0.24f + wave * 0.36f + smoothAudioLevel * 0.58f).coerceIn(0.20f, 1f)
                    isThinking -> (0.26f + wave * 0.56f).coerceIn(0.20f, 0.90f)
                    else -> (0.20f + wave * 0.40f).coerceIn(0.18f, 0.72f)
                }
                val h = (minBarHeight + (maxBarHeight - minBarHeight) * energy * centerWeight)
                    .coerceAtLeast(minBarHeight)
                val x = startX + i * (barWidth + gap)
                barRect.set(x, cy - h / 2f, x + barWidth, cy + h / 2f)
                emblemSolidPaint.alpha = 242
                canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, emblemSolidPaint)
            }
        }

        private fun drawCenterSparkle(canvas: Canvas, cx: Float, cy: Float, starR: Float) {
            emblemGlowPaint.color = withAlpha(Color.WHITE, 0.34f)
            canvas.drawCircle(cx, cy, starR * 1.75f, emblemGlowPaint)

            sparklePath.reset()
            sparklePath.moveTo(cx, cy - starR)
            sparklePath.quadTo(cx, cy, cx + starR, cy)
            sparklePath.quadTo(cx, cy, cx, cy + starR)
            sparklePath.quadTo(cx, cy, cx - starR, cy)
            sparklePath.quadTo(cx, cy, cx, cy - starR)
            sparklePath.close()
            emblemSolidPaint.alpha = 255
            canvas.drawPath(sparklePath, emblemSolidPaint)

            val miniCx = cx + starR * 0.74f
            val miniCy = cy - starR * 0.72f
            val miniR = starR * 0.27f
            miniSparklePath.reset()
            miniSparklePath.moveTo(miniCx, miniCy - miniR)
            miniSparklePath.quadTo(miniCx, miniCy, miniCx + miniR, miniCy)
            miniSparklePath.quadTo(miniCx, miniCy, miniCx, miniCy + miniR)
            miniSparklePath.quadTo(miniCx, miniCy, miniCx - miniR, miniCy)
            miniSparklePath.quadTo(miniCx, miniCy, miniCx, miniCy - miniR)
            miniSparklePath.close()
            emblemSolidPaint.alpha = 235
            canvas.drawPath(miniSparklePath, emblemSolidPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).roundToInt()
                    val dy = (event.rawY - initialTouchY).roundToInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        params.x = (initialX + dx).coerceIn(0, (metrics.widthPixels - width).coerceAtLeast(0))
                        params.y = (initialY + dy).coerceIn(0, (metrics.heightPixels - height).coerceAtLeast(0))
                        runCatching { windowManager.updateViewLayout(this, params) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        performClick()
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean {
            super.performClick()
            onOrbTapped()
            return true
        }
    }

    private companion object {
        const val TAG = "FloatingMyraOrb"
        const val TWO_PI = (2.0 * PI).toFloat()

        fun withAlpha(color: Int, alphaFraction: Float): Int {
            val a = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt()
            return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        }

        fun lerpColor(start: Int, end: Int, fraction: Float): Int {
            val f = fraction.coerceIn(0f, 1f)
            val a = (Color.alpha(start) + (Color.alpha(end) - Color.alpha(start)) * f).roundToInt()
            val r = (Color.red(start) + (Color.red(end) - Color.red(start)) * f).roundToInt()
            val g = (Color.green(start) + (Color.green(end) - Color.green(start)) * f).roundToInt()
            val b = (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * f).roundToInt()
            return Color.argb(a, r, g, b)
        }
    }
}
