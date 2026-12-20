package com.turboready.overlay

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.turboready.core.ConnStatus
import com.turboready.core.CooldownState
import com.turboready.core.LiveState
import com.turboready.core.TempLevel
import java.util.Locale

/** Expanded details card: oil, coolant, rpm, load, speed, turbo load. */
class PanelView(ctx: Context) : LinearLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val title = text(15f, medium = true).apply { letterSpacing = 0.12f; isSingleLine = true }
    private val accentBar = View(ctx)
    private val values = mutableMapOf<String, TextView>()
    private val status = text(10.5f).apply { setTextColor(Palette.SILVER); letterSpacing = 0.04f }

    init {
        orientation = VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xF516161A.toInt(), 0xF5060608.toInt()),
        ).apply {
            cornerRadius = 14 * d
            setStroke((1 * d).toInt(), Palette.HAIRLINE)
        }
        val ph = (14 * d).toInt(); val pv = (10 * d).toInt()
        setPadding(ph, pv, ph, pv)
        addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(accentBar, LayoutParams((22 * d).toInt(), (2 * d).toInt()).apply { topMargin = (4 * d).toInt(); bottomMargin = (8 * d).toInt() })
        accentBar.setBackgroundColor(Palette.RED)
        for (k in listOf("OIL", "COOLANT", "RPM", "LOAD", "SPEED", "TURBO")) addRow(k)
        addView(status, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * d).toInt() })
    }

    private fun text(sp: Float, medium: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(Palette.WHITE)
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    private fun addRow(key: String) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val label = text(10f).apply {
            text = key; setTextColor(Palette.SILVER); letterSpacing = 0.16f
            minWidth = (78 * d).toInt()
        }
        val value = text(14f, medium = true).apply { gravity = Gravity.END; minWidth = (72 * d).toInt() }
        row.addView(label)
        row.addView(value)
        values[key] = value
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = (2 * d).toInt() })
    }

    fun bind(st: LiveState, done: Boolean) {
        val s = st.snapshot
        fun t(v: Double?) = v?.let { String.format(Locale.US, "%.0f °C", it) } ?: "–"
        fun i(v: Int?, u: String) = v?.let { "$it$u" } ?: "–"
        val cd = st.cooldown
        when {
            done -> {
                title.text = "SAFE TO SWITCH OFF"
                title.setTextColor(Palette.WHITE)
                accentBar.setBackgroundColor(Palette.WHITE)
            }
            cd is CooldownState.Running -> {
                title.text = "TURBO COOLING  ${cd.remainingSec} s"
                title.setTextColor(Palette.ICE)
                accentBar.setBackgroundColor(Palette.ICE)
            }
            else -> {
                title.text = if (st.level == TempLevel.UNKNOWN) "NO DATA" else st.level.label
                val col = when (st.level) {
                    TempLevel.COLD -> Palette.RED
                    TempLevel.WARM -> 0xFFFF8A80.toInt()
                    TempLevel.READY -> Palette.WHITE
                    TempLevel.UNKNOWN -> Palette.SILVER
                }
                title.setTextColor(col)
                accentBar.setBackgroundColor(if (st.level == TempLevel.READY) Palette.WHITE else Palette.RED)
            }
        }
        values["OIL"]?.text = t(s.oilTemp)
        values["COOLANT"]?.text = t(s.coolantTemp)
        values["RPM"]?.text = i(s.rpm, "")
        values["LOAD"]?.text = i(s.load, " %")
        values["SPEED"]?.text = i(s.speed, " km/h")
        values["TURBO"]?.text = "${(st.loadScore * 100).toInt()} %"
        status.text = when (st.status) {
            ConnStatus.CONNECTED -> st.oilInfo.ifBlank { "OBD connected" }
            ConnStatus.DEMO -> "DEMO · simulated data"
            else -> st.statusText
        }
    }
}
