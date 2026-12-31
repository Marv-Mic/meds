package mt.marvin.meds

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).toInt()

/** Small helpers so the screens can be built in code. The look is the Fitness app's: white rounded cards, big bold numbers, blue. */
object Ui {
    fun toast(c: Context, s: String) =
        Handler(Looper.getMainLooper()).post { Toast.makeText(c.applicationContext, s, Toast.LENGTH_LONG).show() }

    fun shape(c: Context, fill: Int, radius: Number, stroke: Int = 0) = GradientDrawable().apply {
        setColor(if (fill == 0) 0 else c.getColor(fill))
        cornerRadius = c.dp(radius).toFloat()
        if (stroke != 0) setStroke(c.dp(1.5f), c.getColor(stroke))
    }

    private fun ripple(c: Context, base: Drawable?, radius: Number) =
        RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.muted) and 0x44FFFFFF), base, shape(c, R.color.fg, radius))

    fun face(c: Context, weight: Int): Typeface = Typeface.create(c.resources.getFont(R.font.jakarta), weight, false)

    fun text(c: Context, s: String, size: Float = 16f, color: Int = R.color.fg, weight: Int = 400) = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(c.getColor(color))
        typeface = face(c, weight)
        if (weight == 800) letterSpacing = -.03f
    }

    fun small(c: Context, s: String, color: Int = R.color.muted) = text(c, s, 14f, color)
    fun title(c: Context, s: String, size: Float = 32f) = text(c, s, size, weight = 800).apply { isAccessibilityHeading = true }
    fun head(c: Context, s: String) = text(c, s, 16f, weight = 600).apply { isAccessibilityHeading = true }
    fun label(c: Context, s: String) = small(c, s).apply { setPadding(c.dp(2), c.dp(18), 0, c.dp(6)) }

    /** Reads as a button to TalkBack. */
    fun <T : View> asButton(v: T) = v.apply {
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(v: View, i: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(v, i); i.className = "android.widget.Button"
            }
        }
    }

    fun button(c: Context, s: String, filled: Boolean = false, click: () -> Unit) = asButton(TextView(c)).apply {
        text = s
        textSize = 16f
        gravity = Gravity.CENTER
        minHeight = c.dp(52)
        setPadding(c.dp(18), c.dp(8), c.dp(18), c.dp(8))
        style(this, filled)
        setOnClickListener { click() }
    }

    fun style(t: TextView, filled: Boolean) {
        val c = t.context
        t.setTextColor(c.getColor(if (filled) R.color.on_accent else R.color.fg))
        t.typeface = face(c, 600)
        t.background = ripple(c, if (filled) shape(c, R.color.accent, 26) else shape(c, R.color.card, 26, R.color.line), 26)
    }

    /** A choice that can be on or off. */
    fun chip(c: Context, s: String, click: () -> Unit) = button(c, s, false, click).apply {
        textSize = 15f
        minHeight = c.dp(46)
        setPadding(c.dp(4), 0, c.dp(4), 0)
    }

    fun paintChip(t: TextView, on: Boolean) {
        val c = t.context
        t.isSelected = on
        t.setTextColor(c.getColor(if (on) R.color.on_accent else R.color.fg))
        t.background = ripple(c, shape(c, if (on) R.color.accent else R.color.soft, 23), 23)
    }

    fun icon(c: Context, id: Int, color: Int = R.color.fg, size: Int = 24) = ImageView(c).apply {
        setImageResource(id)
        imageTintList = ColorStateList.valueOf(c.getColor(color))
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = lp(c.dp(size), c.dp(size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconButton(c: Context, id: Int, what: String, click: () -> Unit) = asButton(icon(c, id)).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = c.dp(12)
        setPadding(p, p, p, p)
        layoutParams = lp(c.dp(48), c.dp(48))
        background = ripple(c, null, 24)
        contentDescription = what
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        setOnClickListener { click() }
    }

    /** The small coloured square with an icon in it. */
    fun tile(c: Context, icon: Int, fill: Int, color: Int) = LinearLayout(c).apply {
        gravity = Gravity.CENTER
        background = shape(c, fill, 14)
        addView(icon(c, icon, color, 22))
        layoutParams = lp(c.dp(42), c.dp(42), end = c.dp(12))
    }

    fun row(c: Context) = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    fun col(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun card(c: Context) = col(c).apply {
        background = shape(c, R.color.card, 26)
        clipToOutline = true
        setPadding(c.dp(18), c.dp(18), c.dp(18), c.dp(18))
    }

    fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, top: Int = 0, end: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { topMargin = top; marginEnd = end }

    /** Name with a smaller grey line below. */
    fun twoLines(c: Context, a: String, b: String, color: Int = R.color.muted) = col(c).apply {
        addView(text(c, a, weight = 600))
        if (b.isNotEmpty()) addView(small(c, b, color), lp(top = c.dp(1)))
    }

    /** A line in a card. A thin line separates it from the one above. */
    fun line(c: Context, first: Boolean, click: (() -> Unit)? = null) = row(c).apply {
        minimumHeight = c.dp(60)
        setPadding(0, c.dp(9), 0, c.dp(9))
        val top = if (first) null else object : Drawable() {
            private val p = Paint().apply { color = c.getColor(R.color.line) }
            override fun draw(g: Canvas) = g.drawRect(bounds.left.toFloat(), 0f, bounds.right.toFloat(), c.dp(1).toFloat(), p)
            override fun setAlpha(a: Int) {}
            override fun setColorFilter(f: ColorFilter?) {}
            @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
        }
        background = if (click == null) top else ripple(c, top, 12)
        if (click != null) setOnClickListener { click() }
    }
}

/** The blue card's fine diagonal stripes. */
class Stripes(private val c: Context) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    override fun onBoundsChange(b: android.graphics.Rect) {
        clip.reset()
        clip.addRoundRect(RectF(b), c.dp(26).toFloat(), c.dp(26).toFloat(), Path.Direction.CW)
    }
    override fun draw(g: Canvas) {
        p.style = Paint.Style.FILL
        p.color = c.getColor(R.color.hero)
        g.drawPath(clip, p)
        g.save()
        g.clipPath(clip)
        p.style = Paint.Style.STROKE
        p.strokeWidth = c.dp(2).toFloat()
        p.color = 0x12FFFFFF
        val h = bounds.height().toFloat()
        var x = -h
        while (x < bounds.width()) { g.drawLine(x, h, x + h, 0f, p); x += c.dp(15.5f) }
        g.restore()
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Progress ring with the percentage in the middle, white on blue. */
class RingView(c: Context, private val part: Float) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Ui.face(c, 800)
    override fun onDraw(g: Canvas) {
        val w = context.dp(9).toFloat()
        val r = RectF(w / 2, w / 2, width - w / 2, height - w / 2)
        p.style = Paint.Style.STROKE
        p.strokeWidth = w
        p.strokeCap = Paint.Cap.ROUND
        p.color = 0x3DFFFFFF
        g.drawOval(r, p)
        p.color = -1
        if (part > 0) g.drawArc(r, -90f, 360 * part, false, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = face
        p.textSize = 20 * resources.displayMetrics.scaledDensity.coerceAtMost(resources.displayMetrics.density * 1.2f)
        g.drawText("${(part * 100).toInt()}%", width / 2f, height / 2f - (p.ascent() + p.descent()) / 2, p)
    }
}

/** One day in the calendar: full circle, part ring, dashed red ring (missed) or just the number. A dot marks something planned. */
class DayView(c: Context, private val day: Int, private val done: Int, private val total: Int, private val state: State, private val planned: Boolean, private val picked: Boolean) : View(c) {
    enum class State { NORMAL, TODAY, FUTURE }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Ui.face(c, 600)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(50))

    override fun onDraw(g: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = context.dp(18).toFloat()
        val accent = context.getColor(R.color.accent)
        var ink = context.getColor(if (state == State.FUTURE) R.color.muted else R.color.fg)
        if (picked) {
            fill(context.getColor(R.color.soft))
            val half = minOf(x, y) - context.dp(1)
            g.drawRoundRect(x - half, y - half, x + half, y + half, context.dp(15).toFloat(), context.dp(15).toFloat(), p)
        }
        if (state != State.FUTURE && total > 0) when {
            done == total -> { fill(accent); g.drawCircle(x, y, r, p); ink = context.getColor(R.color.on_accent) }
            done > 0 -> {
                val a = r - context.dp(1.5f)
                stroke(context.getColor(R.color.line), 3f); g.drawCircle(x, y, a, p)
                stroke(accent, 3f); g.drawArc(x - a, y - a, x + a, y + a, -90f, 360f * done / total, false, p)
            }
            state == State.NORMAL -> {
                stroke(context.getColor(R.color.bad), 2f)
                val step = (2 * Math.PI * (r - 2) / 24).toFloat()
                p.pathEffect = DashPathEffect(floatArrayOf(step * 1.2f, step * .8f), 0f)
                g.drawCircle(x, y, r - context.dp(1), p)
            }
        }
        if (planned) { fill(accent); g.drawCircle(x, y + context.dp(15), context.dp(2.5f).toFloat(), p) }
        fill(ink)
        p.textAlign = Paint.Align.CENTER
        p.typeface = face
        p.textSize = context.dp(15).toFloat()
        g.drawText("$day", x, y - (p.ascent() + p.descent()) / 2, p)
    }

    private fun fill(color: Int) { p.reset(); p.isAntiAlias = true; p.color = color }
    private fun stroke(color: Int, w: Float) { fill(color); p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(w).toFloat() }
}

/** The square tick box: green with a white tick when on. */
class TickView(c: Context, private val on: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(g: Canvas) {
        val w = width.toFloat()
        val s = context.dp(1.5f).toFloat()
        val r = context.dp(12).toFloat()
        p.style = if (on) Paint.Style.FILL else Paint.Style.STROKE
        p.strokeWidth = s
        p.color = context.getColor(if (on) R.color.good else R.color.muted)
        g.drawRoundRect(s / 2, s / 2, w - s / 2, w - s / 2, r, r, p)
        if (!on) return
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 2
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = context.getColor(R.color.card)
        g.drawPath(Path().apply { moveTo(w * .3f, w * .52f); lineTo(w * .44f, w * .66f); lineTo(w * .71f, w * .37f) }, p)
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
