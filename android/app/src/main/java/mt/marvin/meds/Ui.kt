package mt.marvin.meds

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).toInt()

/** Small helpers so the screens can be built in code. Colours follow the system light/dark theme. */
object Ui {
    fun toast(c: Context, s: String) =
        Handler(Looper.getMainLooper()).post { Toast.makeText(c.applicationContext, s, Toast.LENGTH_LONG).show() }

    fun shape(c: Context, fill: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(if (fill == 0) 0 else c.getColor(fill))
        cornerRadius = c.dp(radius).toFloat()
        if (stroke != 0) setStroke(c.dp(1), c.getColor(stroke))
    }

    fun text(c: Context, s: String, size: Float = 16f, color: Int = R.color.fg) = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(c.getColor(color))
    }

    fun title(c: Context, s: String, size: Float) = text(c, s, size).apply {
        typeface = c.resources.getFont(R.font.doto)
        isAccessibilityHeading = true
    }

    fun label(c: Context, s: String) = text(c, s, 14f, R.color.muted).apply { setPadding(0, c.dp(16), 0, c.dp(4)) }

    fun button(c: Context, s: String, filled: Boolean = false, click: () -> Unit) = TextView(c).apply {
        text = s
        textSize = 16f
        gravity = Gravity.CENTER
        minHeight = c.dp(46)
        setPadding(c.dp(17), c.dp(6), c.dp(17), c.dp(6))
        style(this, filled)
        setOnClickListener { click() }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(v: View, i: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(v, i); i.className = "android.widget.Button"
            }
        }
    }

    fun style(t: TextView, filled: Boolean) {
        val c = t.context
        t.setTextColor(c.getColor(if (filled) R.color.card else R.color.fg))
        t.typeface = if (filled) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
        t.background = RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.muted) and 0x55FFFFFF),
            if (filled) shape(c, R.color.fg, 23) else shape(c, 0, 23, R.color.line), shape(c, R.color.fg, 23))
    }

    fun row(c: Context) = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    fun col(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun card(c: Context) = col(c).apply {
        background = shape(c, R.color.card, 26)
        setPadding(c.dp(16), c.dp(16), c.dp(16), c.dp(16))
    }

    fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, top: Int = 0, end: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { topMargin = top; marginEnd = end }

    /** Name with a smaller grey line below. */
    fun twoLines(c: Context, a: String, b: String) = col(c).apply {
        addView(text(c, a))
        if (b.isNotEmpty()) addView(text(c, b, 14f, R.color.muted))
    }
}

/** One day in the calendar: full circle, part ring, dashed red ring (missed) or just the number. */
class DayView(c: Context, val day: Int, val taken: Int, val total: Int, val state: State, val picked: Boolean) : View(c) {
    enum class State { NORMAL, TODAY, FUTURE }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(48))

    override fun onDraw(g: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = context.dp(18).toFloat()
        val fg = context.getColor(R.color.fg)
        var ink = if (state == State.FUTURE) context.getColor(R.color.muted) else fg
        if (picked) {
            stroke(context.getColor(R.color.red), 2f)
            val i = context.dp(1.5f).toFloat()
            val half = minOf(width / 2f, y) - i
            g.drawRoundRect(x - half, i, x + half, height - i, context.dp(14).toFloat(), context.dp(14).toFloat(), p)
        }
        if (state != State.FUTURE && total > 0) when {
            taken == total -> { p.reset(); p.isAntiAlias = true; p.color = fg; g.drawCircle(x, y, r, p); ink = context.getColor(R.color.card) }
            taken > 0 -> {
                val a = r - context.dp(1.5f)
                stroke(context.getColor(R.color.line), 3f); g.drawCircle(x, y, a, p)
                stroke(fg, 3f); g.drawArc(x - a, y - a, x + a, y + a, -90f, 360f * taken / total, false, p)
            }
            state == State.NORMAL -> {
                stroke(context.getColor(R.color.red), 2f)
                val step = (2 * Math.PI * (r - 2) / 24).toFloat()
                p.pathEffect = DashPathEffect(floatArrayOf(step * 1.2f, step * .8f), 0f)
                g.drawCircle(x, y, r - context.dp(1), p)
            }
        }
        p.reset(); p.isAntiAlias = true
        p.color = ink
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        p.textSize = context.dp(14).toFloat()
        g.drawText("$day", x, y - (p.ascent() + p.descent()) / 2, p)
    }

    private fun stroke(color: Int, w: Float) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = context.dp(w).toFloat()
    }
}

/** Round tick, filled when on. */
class TickView(c: Context, private val on: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(g: Canvas) {
        val w = width.toFloat()
        val s = context.dp(2).toFloat()
        p.style = if (on) Paint.Style.FILL else Paint.Style.STROKE
        p.strokeWidth = s
        p.color = context.getColor(if (on) R.color.fg else R.color.muted)
        g.drawCircle(w / 2, w / 2, if (on) w / 2 else w / 2 - s / 2, p)
        if (!on) return
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 1.4f
        p.color = context.getColor(R.color.card)
        g.drawLines(floatArrayOf(w * .29f, w * .52f, w * .44f, w * .67f, w * .44f, w * .67f, w * .72f, w * .36f), p)
    }
}

/** Makes a row read as a tick box to TalkBack. */
fun View.asCheckBox(on: Boolean) {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(v: View, i: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(v, i)
            i.className = CheckBox::class.java.name
            i.isCheckable = true
            @Suppress("DEPRECATION")
            i.isChecked = on
        }
    }
}
