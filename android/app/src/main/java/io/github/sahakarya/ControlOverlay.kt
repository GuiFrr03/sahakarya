package io.github.sahakarya

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What you see while an AI is using the device:
 *  - a glow running round the screen edges in that AI's colours (Claude coral, Gemini's four
 *    Google colours, …), one lap per [LOOP_MS], flashing on every action, and
 *  - a small pill under the status bar saying who is doing what, with a Stop button.
 *
 * Both are accessibility overlays: no extra permission, above every app. The glow never
 * catches touches; the pill does (for Stop) except while Claude's own gestures run.
 * Every public method is safe to call from any thread.
 */
class ControlOverlay(
    private val service: AccessibilityService,
    private val onStop: () -> Unit,
) {

    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(WindowManager::class.java)
    private val dp = service.resources.displayMetrics.density

    @Volatile private var glow: GlowView? = null
    @Volatile private var pill: Pill? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private val hideRunnable = Runnable { fadeOut() }
    @Volatile private var theme: AiTheme = AiTheme.generic()
    private val idleRunnable = Runnable { pill?.setStatus("Waiting for ${theme.name}…", busy = false) }

    /** An AI started an action: show everything in its colours, flash, and say what is happening. */
    fun kick(status: String, ai: AiTheme = theme) = main.post {
        if (glow == null) attach()
        if (ai != theme) {
            theme = ai
            glow?.setTheme(ai)
            pill?.setTheme(ai)
        }
        glow?.flash()
        pill?.setStatus(if (ai.name == "AI") status else "${ai.name} · $status", busy = true)
        listOfNotNull<View>(glow, pill?.root).forEach {
            it.animate().cancel()
            it.animate().alpha(1f).setDuration(FADE_IN_MS).start()
        }
        main.removeCallbacks(hideRunnable)
        main.removeCallbacks(idleRunnable)
    }

    /** The action finished: keep showing for a while in case Claude carries on. */
    fun settle() = main.post {
        main.removeCallbacks(hideRunnable)
        main.removeCallbacks(idleRunnable)
        main.postDelayed(idleRunnable, IDLE_LABEL_MS)
        main.postDelayed(hideRunnable, LINGER_MS)
    }

    /** Hide straight away (remote control off, Stop pressed, service stopping). */
    fun stop() = main.post {
        main.removeCallbacks(hideRunnable)
        main.removeCallbacks(idleRunnable)
        detach()
    }

    /** Run [block] with the overlay invisible, so it never appears in Claude's screenshots. */
    fun <T> hiddenFor(block: () -> T): T {
        val shown = glow != null
        if (shown) onMain { setAlpha(0f) }
        if (shown) Thread.sleep(48) // ~3 frames, so the hidden state is what gets captured
        try {
            return block()
        } finally {
            if (shown) onMain { setAlpha(1f) }
        }
    }

    /** Run [block] (a gesture) with the pill letting touches through, so Claude's taps land underneath. */
    fun <T> passThrough(block: () -> T): T {
        val shown = pill != null
        if (shown) onMain { setPillTouchable(false) }
        try {
            return block()
        } finally {
            if (shown) onMain { setPillTouchable(true) }
        }
    }

    // ---------- internals (main thread) ----------

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) return action()
        val done = CountDownLatch(1)
        main.post { try { action() } finally { done.countDown() } }
        done.await(300, TimeUnit.MILLISECONDS)
    }

    private fun setAlpha(a: Float) {
        listOfNotNull<View>(glow, pill?.root).forEach { it.animate().cancel(); it.alpha = a }
    }

    private fun setPillTouchable(on: Boolean) {
        val p = pill ?: return
        val lp = pillParams ?: return
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try { wm.updateViewLayout(p.root, lp) } catch (_: Exception) {}
    }

    private fun fadeOut() {
        val views = listOfNotNull<View>(glow, pill?.root)
        if (views.isEmpty()) return
        views.forEach { it.animate().cancel() }
        views.first().animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction { detach() }.start()
        views.drop(1).forEach { it.animate().alpha(0f).setDuration(FADE_OUT_MS).start() }
    }

    private fun attach() {
        try {
            val g = GlowView(service, cornerRadius()).apply { alpha = 0f; setTheme(theme) }
            wm.addView(g, WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                title = "SahakaryaEdgeGlow"
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            })
            glow = g
            g.start()
        } catch (_: Exception) {
            glow = null // never let the overlay break remote control
        }

        try {
            val p = Pill(service) { onStop() }.apply { root.alpha = 0f; setTheme(theme) }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                title = "SahakaryaStatusPill"
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = statusBarHeight() + (6 * dp).toInt()
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            }
            wm.addView(p.root, lp)
            pill = p
            pillParams = lp
        } catch (_: Exception) {
            pill = null
        }
    }

    private fun detach() {
        glow?.let { it.stop(); try { wm.removeView(it) } catch (_: Exception) {} }
        pill?.let { it.stop(); try { wm.removeView(it.root) } catch (_: Exception) {} }
        glow = null
        pill = null
        pillParams = null
    }

    private fun statusBarHeight(): Int = try {
        wm.currentWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
    } catch (_: Exception) {
        (24 * dp).toInt()
    }

    /** The screen's own corner curve where Android reports it (12+), else a gentle default. */
    private fun cornerRadius(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val r = try {
                service.getSystemService(DisplayManager::class.java)
                    .getDisplay(Display.DEFAULT_DISPLAY)
                    ?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
            } catch (_: Exception) {
                0
            }
            if (r > 0) return r.toFloat()
        }
        return 12f * dp
    }

    // ---------- the status pill ----------

    private class Pill(ctx: Context, onStop: () -> Unit) {
        private val dp = ctx.resources.displayMetrics.density
        private val dot = View(ctx)
        private val label = TextView(ctx)
        private val dotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(CORAL) }
        private val rootBg = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(Color.parseColor("#F2201D1B"))
            setStroke((1 * dp).toInt(), Color.parseColor("#80D97757"))
        }
        private lateinit var stopText: TextView
        private val pulse = ValueAnimator.ofFloat(0.35f, 1f).apply {
            duration = 520
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { dot.alpha = it.animatedValue as Float }
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (40 * dp).toInt()
            setPadding((14 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            background = rootBg
            elevation = 8 * dp
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        init {
            dot.background = dotBg
            root.addView(dot, LinearLayout.LayoutParams((8 * dp).toInt(), (8 * dp).toInt()).apply {
                marginEnd = (10 * dp).toInt()
            })

            label.apply {
                setTextColor(Color.parseColor("#F5F1EC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = (230 * dp).toInt()
            }
            root.addView(label)

            root.addView(View(ctx).apply { setBackgroundColor(Color.parseColor("#33FFFFFF")) },
                LinearLayout.LayoutParams((1 * dp).toInt(), (18 * dp).toInt()).apply {
                    marginStart = (12 * dp).toInt()
                })

            stopText = TextView(ctx).apply {
                text = "Stop"
                setTextColor(PEACH)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                minWidth = (56 * dp).toInt()
                minHeight = (40 * dp).toInt()
                setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
                isClickable = true
                setOnClickListener { onStop() }
            }
            root.addView(stopText)
            pulse.start()
        }

        fun setTheme(t: AiTheme) {
            dotBg.setColor(t.accent)
            rootBg.setStroke((1 * dp).toInt(), Color.argb(128, Color.red(t.accent), Color.green(t.accent), Color.blue(t.accent)))
            stopText.setTextColor(t.light)
        }

        fun setStatus(text: String, busy: Boolean) {
            label.text = text
            if (busy) {
                if (!pulse.isRunning) pulse.start()
            } else {
                pulse.cancel()
                dot.alpha = 0.45f
            }
        }

        fun stop() = pulse.cancel()
    }

    // ---------- the edge glow ----------

    private class GlowView(ctx: Context, private val radius: Float) : View(ctx) {

        private val dp = ctx.resources.displayMetrics.density
        private val rect = RectF()
        private val matrix = Matrix()
        private var angle = 0f
        private var flashAt = 0L
        private var shader: SweepGradient? = null
        private var colors: IntArray = AiTheme.CLAUDE.colors

        // Soft outer haze → bright core line. Strokes are centred on the screen edge,
        // so only their inner half is visible, which reads as light spilling inwards.
        private val layers = listOf(44f to 0.10f, 26f to 0.20f, 14f to 0.38f, 6f to 0.75f, 2.5f to 1f)
            .map { (w, a) ->
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = w * dp
                } to a
            }

        private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = LOOP_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { angle = it.animatedValue as Float; invalidate() }
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        fun setTheme(t: AiTheme) {
            colors = t.colors
            if (width > 0) buildShader(width, height)
            invalidate()
        }

        fun start() = spin.start()
        fun stop() = spin.cancel()
        fun flash() {
            flashAt = SystemClock.uptimeMillis()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            rect.set(0f, 0f, w.toFloat(), h.toFloat())
            buildShader(w, h)
        }

        /** Two bright "comets" in the AI's colours chasing each other round the edge. */
        private fun buildShader(w: Int, h: Int) {
            val first = colors.first()
            val dim = Color.argb(70, Color.red(first), Color.green(first), Color.blue(first))
            val half = listOf(dim) + colors.toList()
            val all = (half + half + listOf(dim)).toIntArray()
            val stops = FloatArray(all.size) { it / (all.size - 1f) }
            shader = SweepGradient(w / 2f, h / 2f, all, stops)
            layers.forEach { it.first.shader = shader }
        }

        override fun onDraw(canvas: Canvas) {
            val s = shader ?: return
            matrix.setRotate(angle, width / 2f, height / 2f)
            s.setLocalMatrix(matrix)

            // Brief flash on each action: +60% brightness, fading over FLASH_MS.
            val since = SystemClock.uptimeMillis() - flashAt
            val boost = if (since < FLASH_MS) 1f + 0.6f * (1f - since.toFloat() / FLASH_MS) else 1f

            for ((paint, base) in layers) {
                paint.alpha = (base * boost * 255).coerceAtMost(255f).toInt()
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
        }
    }

    companion object {
        private const val LOOP_MS = 1600L       // one lap round the screen; Cowork-style but quicker
        private const val FLASH_MS = 280L
        private const val FADE_IN_MS = 160L
        private const val FADE_OUT_MS = 450L
        private const val IDLE_LABEL_MS = 900L  // then the pill says "Waiting for <AI>…"
        private const val LINGER_MS = 6000L     // stays on between the AI's steps

        private val CORAL = Color.parseColor("#D97757")
        private val PEACH = Color.parseColor("#FFC2A3")

    }
}
