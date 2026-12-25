package app.veila

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.sin

/** Veila's look: deep background with moving light, glass cards, lime accents. Plain Views, no XML. */
object Ui {
    val BG = Color.rgb(5, 7, 10)
    val PANEL = Color.argb(20, 255, 255, 255)
    val LINE = Color.argb(26, 255, 255, 255)
    val TEXT = Color.rgb(242, 245, 243)
    val MUTED = Color.rgb(152, 162, 157)
    val LIME = Color.rgb(198, 244, 50)
    val INK = Color.rgb(11, 15, 5)
    val RED = Color.rgb(255, 107, 107)
    val AMBER = Color.rgb(255, 194, 122)
    val FIELD = Color.argb(90, 0, 0, 0)
    val CHIP = Color.argb(16, 255, 255, 255)
    val AVATARS = intArrayOf(0xFFC6F432.toInt(), 0xFF7CC8FF.toInt(), 0xFFFF9F7C.toInt(), 0xFFC79BFF.toInt(), 0xFFFFD36B.toInt(), 0xFF6BE3C0.toInt())

    val BOLD: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun Context.dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    fun rounded(ctx: Context, color: Int, radiusDp: Int, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        cornerRadius = ctx.dp(radiusDp).toFloat()
        setColor(color)
        if (stroke > 0) setStroke(ctx.dp(stroke), strokeColor)
    }

    fun Context.column(padding: Int = 20) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    fun Context.row(gravity: Int = Gravity.CENTER_VERTICAL) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    /** A glass card: translucent fill, hairline border, soft corners. */
    fun Context.card(padding: Int = 18): LinearLayout = column(padding).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(22, 255, 255, 255), Color.argb(9, 255, 255, 255)),
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), LINE)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(7), 0, dp(7)) }
    }

    fun Context.title(text: String, size: Float = 26f, color: Int = TEXT) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = BOLD
        letterSpacing = -0.01f
    }

    fun Context.body(text: String, color: Int = MUTED, size: Float = 15f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        setPadding(0, dp(3), 0, dp(3))
        setLineSpacing(0f, 1.12f)
        gravity = Gravity.START
    }

    fun Context.label(text: String) = body(text, TEXT, 14f).apply {
        typeface = MEDIUM
        setPadding(0, dp(12), 0, dp(4))
    }

    fun Context.input(hintText: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
        hint = hintText
        inputType = type
        isSingleLine = true
        textSize = 16f
        setTextColor(TEXT)
        setHintTextColor(Color.rgb(110, 118, 114))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(this@input, FIELD, 14, 1, LINE)
        setOnFocusChangeListener { _, f -> background = rounded(this@input, FIELD, 14, 1, if (f) LIME else LINE) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(6)) }
        // Only the sign-in fields ask for autofill (they opt in with autofill(...)).
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    /**
     * Tells password managers (Samsung Pass, Google) what a field is, so a saved password fills
     * in with one tap, and other fields (codes, names of children) are left alone.
     */
    fun EditText.autofill(vararg hints: String): EditText = apply {
        if (hints.isEmpty()) {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        } else {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            setAutofillHints(*hints)
        }
    }

    /** Buttons shrink a little under the finger, like the web. */
    fun View.pressable(): View {
        setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
        return this
    }

    enum class Kind { PRIMARY, SECONDARY, GHOST, DANGER }

    fun Context.button(text: String, primary: Boolean = true, onClick: () -> Unit) =
        button(text, if (primary) Kind.PRIMARY else Kind.SECONDARY, onClick)

    fun Context.button(text: String, kind: Kind, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 16f
        typeface = BOLD
        stateListAnimator = null
        minHeight = dp(52)
        setPadding(dp(20), dp(12), dp(20), dp(12))
        setTextColor(when (kind) { Kind.PRIMARY -> INK; Kind.DANGER -> RED; else -> TEXT })
        background = when (kind) {
            Kind.PRIMARY -> rounded(this@button, LIME, 999)
            Kind.SECONDARY -> rounded(this@button, Color.argb(22, 255, 255, 255), 999, 1, LINE)
            Kind.GHOST -> rounded(this@button, Color.TRANSPARENT, 999, 1, LINE)
            Kind.DANGER -> rounded(this@button, Color.TRANSPARENT, 999, 1, Color.argb(100, 255, 107, 107))
        }
        if (kind == Kind.PRIMARY) elevation = dp(6).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { onClick() }
        pressable()
    }

    /** For buttons side by side in a row: one line, tighter padding, text shrinks to fit. */
    fun Button.compact(): Button = apply {
        maxLines = 1
        minHeight = context.dp(48)
        textSize = 15f
        setPadding(context.dp(6), context.dp(8), context.dp(6), context.dp(8))
        setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }

    /** A small rounded label, e.g. "🔒 נעול עד 20:00". */
    fun Context.pill(text: String, color: Int = LIME) = TextView(this).apply {
        this.text = text
        textSize = 13f
        typeface = MEDIUM
        setTextColor(color)
        setPadding(dp(12), dp(5), dp(12), dp(5))
        background = rounded(this@pill, Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)), 999)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
    }

    /** A round avatar with the first letter of the name. */
    fun Context.avatar(name: String, color: Int, sizeDp: Int = 46) = TextView(this).apply {
        text = name.trim().take(1).ifEmpty { "?" }
        gravity = Gravity.CENTER
        textSize = sizeDp * 0.42f
        typeface = BOLD
        setTextColor(INK)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun parseColor(s: String, fallback: Int = LIME) = runCatching { Color.parseColor(s) }.getOrDefault(fallback)

    fun Activity.space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
}

/** Slowly drifting coloured light behind every screen. Pauses when not visible. */
class AuroraView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val blobs = listOf(
        Triple(0xFF7FBF12.toInt(), 0.85f to 0.05f, 0.55f),
        Triple(0xFF0E7C7B.toInt(), 0.10f to 0.85f, 0.6f),
        Triple(0xFF4B3BB0.toInt(), 0.55f to 0.50f, 0.45f),
    )
    private val anim = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 40_000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        // The motion is slow: 15 frames a second is plenty and saves battery.
        addUpdateListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastFrame >= 66) { lastFrame = now; t = it.animatedValue as Float; invalidate() }
        }
    }
    private var lastFrame = 0L
    private var shaders: List<Pair<RadialGradient, Float>> = emptyList()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Made once per size, then only moved: no new objects while animating.
        shaders = blobs.map { (color, _, size) ->
            val r = maxOf(w, h) * size * 0.6f
            RadialGradient(0f, 0f, r.coerceAtLeast(1f), intArrayOf(Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP) to r
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) anim.resume() else anim.pause()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Ui.BG)
        val w = width.toFloat(); val h = height.toFloat()
        blobs.forEachIndexed { i, (_, pos, _) ->
            val (shader, r) = shaders.getOrNull(i) ?: return
            val phase = t + i * 2.1f
            val cx = w * pos.first + w * 0.12f * cos(phase)
            val cy = h * pos.second + h * 0.08f * sin(phase * 0.8f)
            paint.shader = shader
            c.save(); c.translate(cx, cy)
            c.drawCircle(0f, 0f, r, paint)
            c.restore()
        }
    }
}

/** The screen-time ring: [progress] 0..1 of the daily limit. */
class RingView(ctx: Context, private val progress: Float, private val color: Int = Ui.LIME) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = Color.argb(24, 255, 255, 255) }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; this.color = color }
    private var shown = 0f

    init {
        ValueAnimator.ofFloat(0f, progress.coerceIn(0f, 1f)).apply {
            duration = 900
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val s = width.coerceAtMost(height).toFloat()
        val sw = s * 0.09f
        track.strokeWidth = sw; arc.strokeWidth = sw
        val pad = sw / 2 + 2
        val r = android.graphics.RectF(pad, pad, s - pad, s - pad)
        c.drawArc(r, 0f, 360f, false, track)
        if (shown > 0) c.drawArc(r, -90f, 360f * shown, false, arc)
    }
}
