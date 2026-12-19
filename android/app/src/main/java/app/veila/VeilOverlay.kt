package app.veila

import android.accessibilityservice.AccessibilityService
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Draws "veils" over regions of the screen, in three styles:
 *  - image: a heavily blurred copy of what is underneath, a dark tint and a small Veila card;
 *  - text: a neat rounded chip in the page's own colour, like a redacted line;
 *  - full screen: an opaque Veila screen with a message and a way home.
 *
 * Uses TYPE_ACCESSIBILITY_OVERLAY windows, which need no extra permission and appear
 * above every app. Each veil is its own touchable window so hidden content cannot be tapped.
 */
class VeilOverlay(private val service: AccessibilityService) {

    private class Veil(val rect: Rect, val category: String, val view: View, val recolor: ((Int) -> Unit)? = null) {
        var colored = false
    }

    private val wm = service.getSystemService(WindowManager::class.java)
    private val veils = mutableMapOf<String, Veil>()

    val activeRects: List<Rect> get() = veils.values.map { it.rect }

    fun has(key: String) = key in veils

    /** Image veil: blurred copy of the region with a compact card. */
    fun show(key: String, rect: Rect, category: String, message: String, backdrop: Bitmap?) {
        if (key in veils) return
        add(key, rect, Veil(Rect(rect), category, imageView(rect, message, backdrop)))
    }

    /** Text veil: a rounded chip in [bg] (the page colour), or the system surface colour. */
    fun showText(key: String, rect: Rect, category: String, bg: Int?) {
        if (key in veils) return
        val (view, recolor) = textView(rect, bg ?: fallbackSurface())
        val veil = Veil(Rect(rect), category, view, recolor).apply { colored = bg != null }
        add(key, rect, veil)
    }

    /** Whole-screen veil: blocked app or site, time limit, bedtime, parent lock. */
    fun showFull(key: String, rect: Rect, category: String, message: String) {
        if (key in veils) return
        add(key, rect, Veil(Rect(rect), category, fullView(message, category)))
    }

    /** Gives text veils drawn with the fallback colour the page's real colour. */
    fun recolorText(sample: (Rect) -> Int?) {
        veils.values.filter { it.recolor != null && !it.colored }.forEach { v ->
            sample(v.rect)?.let { c -> v.recolor!!(c); v.colored = true }
        }
    }

    fun remove(key: String) {
        veils.remove(key)?.let { runCatching { wm.removeView(it.view) } }
    }

    fun removeWhere(predicate: (String, Rect) -> Boolean) {
        veils.filter { (k, v) -> predicate(k, v.rect) }.keys.toList().forEach(::remove)
    }

    fun clear() = veils.keys.toList().forEach(::remove)

    // ---------------------------------------------------------------- windows

    private fun add(key: String, rect: Rect, veil: Veil) {
        val lp = WindowManager.LayoutParams(
            rect.width(),
            rect.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect.left
            y = rect.top
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        // Swallow touches on the veiled area.
        veil.view.isClickable = true
        runCatching { wm.addView(veil.view, lp) }.onSuccess {
            veils[key] = veil
            PolicyStore.incrementBlocked(service)
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), service.resources.displayMetrics,
    ).toInt()

    private fun fallbackSurface(): Int {
        val night = (service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) Color.rgb(32, 33, 36) else Color.rgb(241, 243, 244)
    }

    private fun isLight(c: Int) =
        (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 > 140

    // ---------------------------------------------------------------- styles

    private fun textView(rect: Rect, bg: Int): Pair<View, (Int) -> Unit> {
        val root = FrameLayout(service)
        val chip = GradientDrawable().apply { cornerRadius = dp(8).toFloat() }
        val label = TextView(service).apply {
            text = if (rect.height() >= dp(18) && rect.width() >= dp(90)) "🛡  תוכן מוסתר" else "🛡"
            textSize = if (rect.height() >= dp(28)) 13f else 11f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        fun paint(c: Int) {
            val light = isLight(c)
            // A shade slightly different from the page so the chip reads as a deliberate element.
            val shade = if (light) blend(c, Color.BLACK, 0.07f) else blend(c, Color.WHITE, 0.10f)
            chip.setColor(shade)
            chip.setStroke(dp(1), if (light) Color.argb(28, 0, 0, 0) else Color.argb(40, 255, 255, 255))
            label.setTextColor(if (light) Color.argb(150, 0, 0, 0) else Color.argb(170, 255, 255, 255))
        }
        paint(bg)
        root.background = chip
        root.addView(label, FrameLayout.LayoutParams(-1, -1))
        return root to { c: Int -> paint(c); root.invalidate() }
    }

    private fun blend(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
        (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
        (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt(),
    )

    private fun imageView(rect: Rect, message: String, backdrop: Bitmap?): View {
        val root = FrameLayout(service)
        val strength = PolicyStore.blurStrength(service).coerceIn(0, 100)
        val opaque = strength >= 100 || backdrop == null
        if (!opaque) {
            heavyBlur(backdrop!!, rect, strength)?.let { bmp ->
                root.addView(ImageView(service).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.FIT_XY
                }, FrameLayout.LayoutParams(-1, -1))
            }
        }
        root.addView(View(service).apply {
            setBackgroundColor(if (opaque) BG else Color.argb(tintAlpha(strength), 7, 9, 10))
        }, FrameLayout.LayoutParams(-1, -1))
        root.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(BG) }
        root.clipToOutline = true

        val roomy = rect.width() >= dp(170) && rect.height() >= dp(110)
        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(225, 12, 14, 15))
                setStroke(dp(1), Color.argb(90, 181, 242, 61))
            }
        }
        card.addView(logo(if (roomy) 30 else 22))
        if (roomy) {
            card.addView(TextView(service).apply {
                text = message
                setTextColor(Color.rgb(235, 240, 236))
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(10))
            })
            card.addView(pill("חזור") { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) })
        }
        root.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply {
            setMargins(dp(8), dp(8), dp(8), dp(8))
        })
        return root
    }

    private fun fullView(message: String, category: String): View {
        val root = FrameLayout(service).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(16, 20, 14), BG, BG),
            )
        }
        val col = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), 0, dp(32), 0)
        }
        col.addView(logo(84))
        col.addView(TextView(service).apply {
            text = "Veila"
            setTextColor(LIME)
            textSize = 15f
            paint.isFakeBoldText = true
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(18))
        })
        col.addView(TextView(service).apply {
            text = message
            setTextColor(Color.rgb(242, 245, 243))
            textSize = 20f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
        })
        val sub = when (category) {
            "bedtime", "daily", "applimit", "lock" -> "שיחות טלפון ומסך הבית זמינים תמיד."
            "guard" -> "רק הורה יכול לשנות את ההגדרות של Veila במכשיר הזה."
            else -> PolicyStore.load(service).blockMessageHe
        }
        col.addView(TextView(service).apply {
            text = sub
            setTextColor(Color.rgb(152, 162, 157))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(28))
        })
        col.addView(pill("למסך הבית", big = true) { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) })
        // On a child's device the parent can sign in right here to give more time or change settings.
        if (PolicyStore.isChildDevice(service)) {
            col.addView(TextView(service).apply {
                text = "הורה? התחבר כדי לתת עוד זמן"
                setTextColor(Color.rgb(242, 245, 243))
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(10), dp(20), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), Color.argb(60, 255, 255, 255))
                }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) }
                setOnClickListener {
                    service.startActivity(
                        android.content.Intent(service, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_PARENT_LOGIN, true)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    )
                }
            })
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        return root
    }

    private fun logo(sizeDp: Int) = ImageView(service).apply {
        setImageResource(R.drawable.veila_logo)
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun pill(label: String, big: Boolean = false, onClick: () -> Unit) = TextView(service).apply {
        text = label
        textSize = if (big) 16f else 13f
        paint.isFakeBoldText = true
        gravity = Gravity.CENTER
        setPadding(dp(if (big) 28 else 18), dp(if (big) 12 else 6), dp(if (big) 28 else 18), dp(if (big) 12 else 6))
        setTextColor(Color.rgb(11, 15, 5))
        background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(LIME)
        }
        setOnClickListener { onClick() }
    }

    /**
     * Cheap, strong blur: shrink the region to a few pixels and let bilinear scaling smear it.
     * [strength] 0..99 maps to a shrink factor of 12x..90x.
     */
    private fun heavyBlur(screen: Bitmap, rect: Rect, strength: Int): Bitmap? {
        val r = Rect(rect)
        if (!r.intersect(0, 0, screen.width, screen.height) || r.width() < 2 || r.height() < 2) return null
        val crop = Bitmap.createBitmap(screen, r.left, r.top, r.width(), r.height())
        val factor = 12 + strength * 78 / 100
        val tiny = Bitmap.createScaledBitmap(crop, maxOf(2, r.width() / factor), maxOf(2, r.height() / factor), true)
        crop.recycle()
        return tiny
    }

    companion object {
        /** Dark tint over the blur: light at low strength, almost black near the top. */
        fun tintAlpha(strength: Int) = 40 + strength * 200 / 100

        val LIME = Color.rgb(181, 242, 61)
        val BG = Color.rgb(7, 9, 10)
    }
}
