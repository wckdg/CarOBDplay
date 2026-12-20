package com.turboready.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.View
import com.turboready.data.BubbleShape
import com.turboready.data.ColorStyle
import kotlin.math.max
import kotlin.math.min

/**
 * The floating badge. SIGNATURE: black body, thin progress ring (red → white), white numerals.
 * TRAFFIC: solid status fill. Circle or pill.
 */
class BubbleView(ctx: Context) : View(ctx) {

    data class Content(
        val accent: Int,
        val main: String,
        val unit: String,
        val sub: String,
        val side: String,
        /** 0..1 ring length (warm-up progress or remaining countdown); null = no ring. */
        val ring: Float? = null,
        /** ring drawn as red → white sweep (warming up). */
        val gradient: Boolean = false,
    )

    private val d = resources.displayMetrics.density
    private var shape = BubbleShape.CIRCLE
    private var style = ColorStyle.SIGNATURE
    private var sizePx = (52 * d).toInt()
    private var opacity = 0.85f
    private var content = Content(Palette.GRAY, "--", "", "OBD", "OBD")

    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF000000.toInt() }
    private val hair = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Palette.HAIRLINE }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Palette.TRACK; strokeCap = Paint.Cap.ROUND }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val numP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val labP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.14f
    }
    private val rect = RectF()
    private val arcRect = RectF()

    fun configure(sizeDp: Int, shape: BubbleShape, style: ColorStyle, opacityPct: Int) {
        val ns = (sizeDp * d).toInt()
        if (ns != sizePx || shape != this.shape) {
            sizePx = ns; this.shape = shape; requestLayout()
        }
        this.style = style
        opacity = opacityPct.coerceIn(20, 100) / 100f
        invalidate()
    }

    fun setContent(c: Content) {
        if (c != content) { content = c; invalidate() }
    }

    fun desiredW() = if (shape == BubbleShape.PILL) (sizePx * 3.0f).toInt() else sizePx
    fun desiredH() = if (shape == BubbleShape.PILL) (sizePx * 0.8f).toInt() else sizePx

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(desiredW(), desiredH())

    override fun onDraw(c: Canvas) {
        val a = (opacity * 255).toInt()
        val textA = min(255, a + 80)
        val w = width.toFloat()
        val h = height.toFloat()
        val ob = 1.6f * d
        rect.set(ob / 2, ob / 2, w - ob / 2, h - ob / 2)
        val r = rect.height() / 2

        // body
        if (style == ColorStyle.SIGNATURE) {
            body.shader = LinearGradient(0f, 0f, 0f, h, Palette.BODY_TOP, Palette.BODY_BOTTOM, Shader.TileMode.CLAMP)
            body.alpha = a
        } else {
            body.shader = null
            body.color = content.accent
            body.alpha = a
        }
        c.drawRoundRect(rect, r, r, body)
        outline.strokeWidth = ob; outline.alpha = min(255, a + 60)
        c.drawRoundRect(rect, r, r, outline)
        hair.strokeWidth = 0.8f * d; hair.alpha = min(255, a + 40)
        val hi = ob + 0.4f * d
        c.drawRoundRect(RectF(hi, hi, w - hi, h - hi), r - hi, r - hi, hair)

        val accentText = if (style == ColorStyle.SIGNATURE) content.accent else Palette.WHITE
        numP.alpha = textA
        labP.color = accentText
        labP.alpha = textA

        if (shape == BubbleShape.CIRCLE) drawCircle(c, w, h, textA) else drawPill(c, w, h, r, textA)
    }

    private fun drawCircle(c: Canvas, w: Float, h: Float, textA: Int) {
        val sw = max(2.2f * d, h * 0.055f)
        val inset = 1.6f * d + sw / 2 + 2.2f * d
        arcRect.set(inset, inset, w - inset, h - inset)
        val ringVal = content.ring
        if (style == ColorStyle.SIGNATURE || ringVal != null) {
            track.strokeWidth = sw
            track.color = if (style == ColorStyle.SIGNATURE) Palette.TRACK else 0x40000000
            track.alpha = if (style == ColorStyle.SIGNATURE) min(255, textA) else 90
            c.drawArc(arcRect, 0f, 360f, false, track)
        }
        if (ringVal != null && ringVal > 0f) {
            ring.strokeWidth = sw
            ring.alpha = 255
            if (content.gradient && style == ColorStyle.SIGNATURE) {
                val g = SweepGradient(w / 2, h / 2, intArrayOf(Palette.RED, Palette.RED, Palette.WHITE, Palette.RED), floatArrayOf(0f, 0.25f, 0.85f, 1f))
                g.setLocalMatrix(Matrix().apply { setRotate(-90f, w / 2, h / 2) })
                ring.shader = g
            } else {
                ring.shader = null
                ring.color = if (style == ColorStyle.SIGNATURE) content.accent else Palette.WHITE
            }
            ring.alpha = textA
            c.drawArc(arcRect, -90f, 360f * ringVal.coerceIn(0f, 1f), false, ring)
        }
        val cy = h / 2
        numP.textAlign = Paint.Align.CENTER
        numP.textSize = h * 0.38f
        while (numP.measureText(content.main) > w * 0.62f && numP.textSize > 6f) numP.textSize *= 0.92f
        c.drawText(content.main, w / 2, cy + numP.textSize * 0.30f - h * 0.035f, numP)
        labP.textAlign = Paint.Align.CENTER
        labP.textSize = h * 0.135f
        while (labP.measureText(content.sub) > w * 0.56f && labP.textSize > 5f) labP.textSize *= 0.92f
        c.drawText(content.sub, w / 2, cy + h * 0.27f, labP)
    }

    private fun drawPill(c: Canvas, w: Float, h: Float, r: Float, textA: Int) {
        val ringVal = content.ring
        val y = h - 1.6f * d - 3.2f * d
        val x0 = r * 0.9f
        val x1 = w - r * 0.9f
        val sw = 2.2f * d
        if (style == ColorStyle.SIGNATURE) {
            track.strokeWidth = sw; track.color = Palette.TRACK; track.alpha = textA
            c.drawLine(x0, y, x1, y, track)
        }
        if (ringVal != null && ringVal > 0f) {
            ring.strokeWidth = sw
            if (content.gradient && style == ColorStyle.SIGNATURE) {
                ring.shader = LinearGradient(x0, 0f, x1, 0f, Palette.RED, Palette.WHITE, Shader.TileMode.CLAMP)
            } else {
                ring.shader = null
                ring.color = if (style == ColorStyle.SIGNATURE) content.accent else Palette.WHITE
            }
            ring.alpha = textA
            c.drawLine(x0, y, x0 + (x1 - x0) * ringVal.coerceIn(0f, 1f), y, ring)
        }
        // accent dot
        if (style == ColorStyle.SIGNATURE) {
            body.shader = null; body.color = content.accent; body.alpha = textA
            c.drawCircle(h * 0.36f, h * 0.46f, h * 0.075f, body)
        }
        val cy = h * 0.46f
        numP.textAlign = Paint.Align.LEFT
        numP.textSize = h * 0.50f
        val mainText = content.main + content.unit
        while (numP.measureText(mainText) > w * 0.42f && numP.textSize > 6f) numP.textSize *= 0.92f
        c.drawText(mainText, h * 0.56f, cy + numP.textSize * 0.36f, numP)
        val right = w - h * 0.42f
        labP.textAlign = Paint.Align.RIGHT
        labP.textSize = h * 0.24f
        while (labP.measureText(content.side) > w * 0.40f && labP.textSize > 5f) labP.textSize *= 0.92f
        c.drawText(content.side, right, cy - h * 0.01f, labP)
        labP.color = if (style == ColorStyle.SIGNATURE) Palette.SILVER else Palette.WHITE
        labP.alpha = textA
        labP.textSize = h * 0.17f
        c.drawText(content.sub, right, cy + h * 0.24f, labP)
    }
}
