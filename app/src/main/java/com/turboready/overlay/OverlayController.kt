package com.turboready.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import com.turboready.core.ConnStatus
import com.turboready.core.CooldownState
import com.turboready.core.LiveState
import com.turboready.core.TempLevel
import com.turboready.data.AppSettings
import com.turboready.data.ColorStyle
import com.turboready.data.DiagLog
import com.turboready.data.Prefs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Plávajúca bublina nad všetkými aplikáciami. Okno je len veľkosti bubliny a je
 * FLAG_NOT_FOCUSABLE, takže navigácia aj hudba sa dajú ovládať ďalej.
 */
class OverlayController(
    private val ctx: Context,
    private val onHiddenChanged: (hiddenUntilWallMs: Long) -> Unit,
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).roundToInt()

    private val bubble = BubbleView(ctx)
    private val panel = PanelView(ctx)
    private var bubbleAdded = false
    private var panelAdded = false
    private var panelDone = false
    private var hidden = false
    private var settings: AppSettings = Prefs.current
    private var last = LiveState()
    private var snapAnim: ValueAnimator? = null

    private val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun newParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private val bp = newParams()
    private val pp = newParams()

    private val hidePanelR = Runnable { hidePanel() }
    private val unhideR = Runnable { unhide() }

    init {
        bubble.configure(settings.bubbleSizeDp, settings.shape, settings.colorStyle, settings.opacity)
        @SuppressLint("ClickableViewAccessibility")
        bubble.setOnTouchListener { _, e -> onTouch(e) }
        panel.setOnClickListener { hidePanel() }
    }

    fun canDraw() = Settings.canDrawOverlays(ctx)

    // ------------------------------------------------------------ nastavenia / render

    fun applySettings(s: AppSettings) {
        val old = settings
        settings = s
        bubble.configure(s.bubbleSizeDp, s.shape, s.colorStyle, s.opacity)
        if (!s.overlayEnabled) {
            hidePanel(); removeBubble(); return
        }
        if (bubbleAdded && (s.posX < 0 || s.posY < 0) && (old.posX >= 0 || old.posY >= 0)) {
            placeDefault(); safeUpdate()
        }
        if (bubbleAdded && (old.bubbleSizeDp != s.bubbleSizeDp || old.shape != s.shape)) {
            main.post { clampPos(); safeUpdate() }
        }
        ensureShown()
        render(last)
    }

    fun render(st: LiveState) {
        last = st
        bubble.setContent(visuals(st))
        if (panelAdded) panel.bind(st, panelDone)
        if (!bubbleAdded) ensureShown()
    }

    private fun visuals(st: LiveState): BubbleView.Content {
        val cd = st.cooldown
        val temp = st.displayTemp
        val sig = settings.colorStyle == ColorStyle.SIGNATURE
        return when {
            cd is CooldownState.Running -> BubbleView.Content(
                if (sig) Palette.ICE else 0xFF1E88E5.toInt(), "${cd.remainingSec}", " s", "TURBO", "COOLING",
                ring = cd.remainingSec / cd.totalSec.toFloat().coerceAtLeast(1f),
            )
            temp == null -> BubbleView.Content(
                if (sig) Palette.SILVER else Palette.GRAY, "--", "", statusShort(st), statusShort(st), ring = null,
            )
            else -> {
                val src = st.source?.short ?: ""
                val ready = if (st.source == com.turboready.core.TempSource.COOLANT) settings.coolReadyFrom else settings.oilReadyFrom
                val warm = ((temp - 20.0) / (ready - 20.0).coerceAtLeast(1.0)).toFloat().coerceIn(0.04f, 1f)
                val accent = if (sig) {
                    when (st.level) {
                        TempLevel.COLD -> Palette.RED
                        TempLevel.WARM -> 0xFFFF8A80.toInt()
                        else -> Palette.WHITE
                    }
                } else {
                    when (st.level) {
                        TempLevel.COLD -> Palette.RED
                        TempLevel.WARM -> Palette.AMBER
                        TempLevel.READY -> Palette.GREEN
                        TempLevel.UNKNOWN -> Palette.GRAY
                    }
                }
                val ring = if (sig) warm else null
                if (cd is CooldownState.Done) BubbleView.Content(accent, "${temp.roundToInt()}", "°", "OFF OK", "OFF OK", ring = if (sig) 1f else null)
                else BubbleView.Content(accent, "${temp.roundToInt()}", "°", src, st.level.label, ring = ring,
                    gradient = st.level == TempLevel.WARM)
            }
        }
    }

    private fun statusShort(st: LiveState) = when (st.status) {
        ConnStatus.WAITING_FOR_CAR -> "OFF"
        ConnStatus.CONNECTING, ConnStatus.INIT -> "LINK"
        ConnStatus.ERROR -> "ERROR"
        ConnStatus.NO_DEVICE -> "SETUP"
        ConnStatus.NO_PERMISSION -> "ALLOW"
        ConnStatus.BT_OFF -> "BT OFF"
        else -> "OBD"
    }

    // ------------------------------------------------------------ windows

    private fun ensureShown() {
        if (!settings.overlayEnabled || hidden || bubbleAdded || !canDraw()) return
        if (settings.posX < 0 || settings.posY < 0) placeDefault() else { bp.x = settings.posX; bp.y = settings.posY }
        clampPos()
        try {
            wm.addView(bubble, bp)
            bubbleAdded = true
        } catch (e: Exception) {
            DiagLog.i("OVERLAY", "Cannot show bubble: ${e.message}")
        }
    }

    private fun removeBubble() {
        snapAnim?.cancel()
        if (bubbleAdded) runCatching { wm.removeViewImmediate(bubble) }
        bubbleAdded = false
    }

    private fun safeUpdate() {
        if (bubbleAdded) runCatching { wm.updateViewLayout(bubble, bp) }
    }

    private fun screenSize(): Point =
        if (Build.VERSION.SDK_INT >= 30) {
            wm.currentWindowMetrics.bounds.let { Point(it.width(), it.height()) }
        } else {
            Point().also {
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealSize(it)
            }
        }

    private fun bw() = if (bubble.width > 0) bubble.width else bubble.desiredW()
    private fun bh() = if (bubble.height > 0) bubble.height else bubble.desiredH()

    private fun placeDefault() {
        val s = screenSize()
        bp.x = s.x - bubble.desiredW() - dp(6f)
        bp.y = (s.y * 0.3f).toInt()
    }

    private fun clampPos() {
        val s = screenSize()
        bp.x = bp.x.coerceIn(0, max(0, s.x - bw()))
        bp.y = bp.y.coerceIn(0, max(0, s.y - bh()))
    }

    fun onScreenChanged() {
        main.post {
            clampPos(); safeUpdate()
            if (settings.snapToEdge) snapToEdge(save = false)
            hidePanel()
        }
    }

    private fun savePos() {
        val x = bp.x; val y = bp.y
        Prefs.update { it.copy(posX = x, posY = y) }
    }

    // ------------------------------------------------------------ touch

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var armed = false
    private var longFired = false
    private val slop = max(10, ViewConfiguration.get(ctx).scaledTouchSlop)

    private val armR = Runnable {
        armed = true
        bubble.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }
    private val longR = Runnable {
        longFired = true
        bubble.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        hideFor(HIDE_MS)
        Toast.makeText(ctx, "TurboReady hidden for 10 min", Toast.LENGTH_SHORT).show()
    }

    private fun onTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snapAnim?.cancel()
                downX = e.rawX; downY = e.rawY
                startX = bp.x; startY = bp.y
                dragging = false; armed = false; longFired = false
                main.postDelayed(armR, ARM_MS)
                main.postDelayed(longR, LONG_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (longFired) return true
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                val dist = hypot(dx, dy)
                // accidental-touch guard: drag only after moving > slop, or after a short hold
                if (!dragging && (dist > slop || (armed && dist > dp(3f)))) {
                    dragging = true
                    main.removeCallbacks(longR); main.removeCallbacks(armR)
                    hidePanel()
                }
                if (dragging) {
                    bp.x = startX + dx.toInt()
                    bp.y = startY + dy.toInt()
                    clampPos(); safeUpdate()
                }
            }
            MotionEvent.ACTION_UP -> {
                main.removeCallbacks(armR); main.removeCallbacks(longR)
                when {
                    dragging -> if (settings.snapToEdge) snapToEdge(save = true) else savePos()
                    !longFired -> togglePanel()
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(armR); main.removeCallbacks(longR)
                if (dragging) savePos()
                dragging = false
            }
        }
        return true
    }

    private fun snapToEdge(save: Boolean) {
        if (!bubbleAdded) return
        val s = screenSize()
        val margin = dp(4f)
        val target = if (bp.x + bw() / 2 < s.x / 2) margin else s.x - bw() - margin
        snapAnim?.cancel()
        snapAnim = ValueAnimator.ofInt(bp.x, target).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener { bp.x = it.animatedValue as Int; safeUpdate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (save) savePos()
                }
            })
            start()
        }
    }

    // ------------------------------------------------------------ panel

    private fun togglePanel() {
        if (panelAdded) hidePanel() else showPanel(PANEL_MS, done = false)
    }

    private fun showPanel(durationMs: Long, done: Boolean) {
        if (!bubbleAdded) return
        panelDone = done
        panel.bind(last, done)
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val pw = panel.measuredWidth
        val ph = panel.measuredHeight
        val s = screenSize()
        val gap = dp(6f)
        pp.x = if (bp.x + bw() / 2 > s.x / 2) bp.x - pw - gap else bp.x + bw() + gap
        pp.x = pp.x.coerceIn(0, max(0, s.x - pw))
        pp.y = (bp.y + bh() / 2 - ph / 2).coerceIn(0, max(0, s.y - ph))
        try {
            if (panelAdded) wm.updateViewLayout(panel, pp) else { wm.addView(panel, pp); panelAdded = true }
        } catch (e: Exception) {
            DiagLog.i("OVERLAY", "Panel: ${e.message}")
        }
        main.removeCallbacks(hidePanelR)
        main.postDelayed(hidePanelR, durationMs)
    }

    private fun hidePanel() {
        main.removeCallbacks(hidePanelR)
        if (panelAdded) runCatching { wm.removeViewImmediate(panel) }
        panelAdded = false
        panelDone = false
    }

    fun onCooldownFinished() {
        if (bubbleAdded) showPanel(DONE_MS, done = true)
    }

    // ------------------------------------------------------------ hide

    fun hideFor(ms: Long) {
        hidden = true
        hidePanel(); removeBubble()
        main.removeCallbacks(unhideR)
        main.postDelayed(unhideR, ms)
        onHiddenChanged(System.currentTimeMillis() + ms)
    }

    fun unhide() {
        hidden = false
        main.removeCallbacks(unhideR)
        ensureShown()
        render(last)
        onHiddenChanged(0)
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        hidePanel(); removeBubble()
    }

    companion object {
        const val HIDE_MS = 10 * 60 * 1000L
        const val PANEL_MS = 5000L
        const val DONE_MS = 10_000L
        const val ARM_MS = 250L
        const val LONG_MS = 1200L
    }
}
