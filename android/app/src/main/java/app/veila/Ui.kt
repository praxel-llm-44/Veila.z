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

/**
 * Veila's look, version 2: a calm light background, white rounded cards, one indigo accent.
 * Plain Views, no XML.
 *
 * Drop-in replacement for the old dark Ui.kt: every name the screens already use
 * (BG, PANEL, LINE, TEXT, MUTED, LIME, INK, RED, AMBER, FIELD, CHIP, AVATARS, BOLD, MEDIUM,
 * dp, rounded, column, row, card, title, body, label, input, pressable, Kind, button,
 * compact, pill, avatar, parseColor, space, AuroraView, RingView) keeps the same signature.
 * LIME is kept as a name so nothing breaks, but it now holds the indigo accent.
 */
object Ui {
    // ---- Colour tokens ----
    val BG = Color.rgb(245, 244, 250)          // #F5F4FA page background
    val PANEL = Color.WHITE                     // cards
    val LINE = Color.rgb(230, 228, 239)         // #E6E4EF hairlines and borders
    val TEXT = Color.rgb(27, 26, 46)            // #1B1A2E main text
    val MUTED = Color.rgb(94, 92, 115)          // #5E5C73 secondary text (passes 4.5:1 on white and BG)
    val ACCENT = Color.rgb(91, 75, 219)         // #5B4BDB brand indigo
    val ACCENT_SOFT = Color.rgb(236, 233, 255)  // #ECE9FF light indigo fill
    val ACCENT_INK = Color.rgb(46, 37, 128)     // #2E2580 text on ACCENT_SOFT
    val LIME = ACCENT                           // old name, same role: the accent colour
    val INK = Color.WHITE                       // text on the accent colour
    val RED = Color.rgb(180, 35, 24)            // #B42318 delete / danger text
    val RED_SOFT = Color.rgb(253, 231, 222)     // #FDE7DE
    val AMBER = Color.rgb(138, 90, 0)           // #8A5A00 warning text (readable on light)
    val AMBER_SOFT = Color.rgb(255, 240, 199)   // #FFF0C7
    val GREEN = Color.rgb(31, 107, 85)          // #1F6B55 "allowed" / "protected" text
    val GREEN_SOFT = Color.rgb(221, 243, 234)   // #DDF3EA
    val BLUR = Color.rgb(107, 70, 0)            // #6B4600 text on BLUR_SOFT
    val BLUR_SOFT = Color.rgb(255, 231, 168)    // #FFE7A8 "blur" state
    val DARK = Color.rgb(27, 26, 46)            // #1B1A2E "block" state, strong buttons
    val FIELD = Color.rgb(249, 248, 252)        // #F9F8FC input fill
    val CHIP = Color.rgb(241, 240, 246)         // #F1F0F6 chip / segmented track
    val AVATARS = intArrayOf(
        0xFFFFE2D3.toInt(), 0xFFDCEBFF.toInt(), 0xFFECE9FF.toInt(),
        0xFFDDF3EA.toInt(), 0xFFFFF0C7.toInt(), 0xFFFFE0DC.toInt(),
    )
    /** Letter colour for each avatar background above, same order. */
    val AVATAR_TEXT = intArrayOf(
        0xFFA6401A.toInt(), 0xFF1D4F91.toInt(), 0xFF4B3BC9.toInt(),
        0xFF1F6B55.toInt(), 0xFF8A5A00.toInt(), 0xFFB42318.toInt(),
    )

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

    /** A soft white card: rounded 22dp corners, no border, a very light shadow. */
    fun Context.card(padding: Int = 18): LinearLayout = column(padding).apply {
        background = rounded(this@card, PANEL, 22)
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(6)) }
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
        setHintTextColor(Color.rgb(134, 131, 153))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(this@input, FIELD, 14, 1, LINE)
        setOnFocusChangeListener { _, f -> background = rounded(this@input, if (f) PANEL else FIELD, 14, if (f) 2 else 1, if (f) ACCENT else LINE) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(6)) }
        // Password managers stay out of fields unless a screen says what the field is (autofill below).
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

    /** Buttons shrink a little under the finger. */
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
        setTextColor(when (kind) {
            Kind.PRIMARY -> INK
            Kind.SECONDARY -> ACCENT_INK
            Kind.GHOST -> TEXT
            Kind.DANGER -> RED
        })
        background = when (kind) {
            Kind.PRIMARY -> rounded(this@button, ACCENT, 16)
            Kind.SECONDARY -> rounded(this@button, ACCENT_SOFT, 16)
            Kind.GHOST -> rounded(this@button, PANEL, 16, 1, LINE)
            Kind.DANGER -> rounded(this@button, Color.TRANSPARENT, 16)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
        setOnClickListener { onClick() }
        pressable()
    }

    /** For buttons side by side in a row: one line, tighter padding, text shrinks to fit. */
    fun Button.compact(): Button = apply {
        maxLines = 1
        minHeight = context.dp(48)
        textSize = 15f
        setPadding(context.dp(6), context.dp(8), context.dp(6), context.dp(8))
        background = (background as? GradientDrawable)?.apply { cornerRadius = context.dp(12).toFloat() } ?: background
        setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }

    /** A small rounded label, e.g. "נעול עד 20:00". Text in [color], fill a light tint of it. */
    fun Context.pill(text: String, color: Int = ACCENT) = TextView(this).apply {
        this.text = text
        textSize = 13f
        typeface = MEDIUM
        setTextColor(color)
        setPadding(dp(12), dp(5), dp(12), dp(5))
        background = rounded(this@pill, Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)), 999)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
    }

    /** A round avatar with the first letter of the name. The letter colour follows the background. */
    /** Children's colours saved with the old look (and still offered by the website), mapped to the soft ones. */
    private val OLD_AVATARS = mapOf(
        0xFFC6F432.toInt() to 3, 0xFF7CC8FF.toInt() to 1, 0xFFFF9F7C.toInt() to 0,
        0xFFC79BFF.toInt() to 2, 0xFFFFD36B.toInt() to 4, 0xFF6BE3C0.toInt() to 3,
    )

    fun Context.avatar(name: String, colorIn: Int, sizeDp: Int = 46) = TextView(this).apply {
        val color = OLD_AVATARS[colorIn]?.let { AVATARS[it] } ?: colorIn
        text = name.trim().take(1).ifEmpty { "?" }
        gravity = Gravity.CENTER
        textSize = sizeDp * 0.42f
        typeface = BOLD
        val i = AVATARS.indexOf(color)
        setTextColor(if (i >= 0) AVATAR_TEXT[i] else TEXT)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun parseColor(s: String, fallback: Int = ACCENT) = runCatching { Color.parseColor(s) }.getOrDefault(fallback)

    fun Activity.space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    /**
     * Dark status-bar and navigation-bar icons, so they show on the light background.
     * Call once in onCreate after setContentView. Old dark-theme code that forced light icons must be removed.
     */
    fun Activity.lightSystemBars() {
        // The bars stay transparent (as MainActivity sets them); only the icons turn dark.
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(light, light)
    }
}

/**
 * The background behind every screen: the light page colour with two very soft colour glows
 * that drift slowly. Same name as before, so existing screens keep using it.
 */
class AuroraView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val blobs = listOf(
        Triple(0xFF5B4BDB.toInt(), 0.85f to 0.02f, 0.55f),
        Triple(0xFFFFB38A.toInt(), 0.10f to 0.90f, 0.60f),
    )
    private val anim = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 60_000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastFrame >= 100) { lastFrame = now; t = it.animatedValue as Float; invalidate() }
        }
    }
    private var lastFrame = 0L
    private var shaders: List<Pair<RadialGradient, Float>> = emptyList()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shaders = blobs.map { (color, _, size) ->
            val r = maxOf(w, h) * size * 0.6f
            RadialGradient(0f, 0f, r.coerceAtLeast(1f), intArrayOf(Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP) to r
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Respect "remove animations" in the phone's accessibility settings.
        val scale = android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale > 0f) anim.start()
    }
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
            val cx = w * pos.first + w * 0.08f * cos(phase)
            val cy = h * pos.second + h * 0.05f * sin(phase * 0.8f)
            paint.shader = shader
            c.save(); c.translate(cx, cy)
            c.drawCircle(0f, 0f, r, paint)
            c.restore()
        }
    }
}

/** The screen-time ring: [progress] 0..1 of the daily limit. */
class RingView(ctx: Context, private val progress: Float, private val color: Int = Ui.ACCENT) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = Color.rgb(228, 226, 238) }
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
