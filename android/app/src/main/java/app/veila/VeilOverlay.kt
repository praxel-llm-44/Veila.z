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
 *  - image ("blur"): a smooth blur of what is underneath with a small shield badge;
 *  - text: a neat rounded chip in the page's own colour, like a redacted line;
 *  - full screen ("block"): a solid screen (black, gray or white) with what was blocked,
 *    a way home and, on a child's device, a way to ask the parent.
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

    /**
     * Text veil in the "blur" style: the words themselves, drawn in the page's colours and
     * blurred by the strength the parent chose (at 100% nothing of them shows).
     */
    fun showBlurredText(key: String, rect: Rect, category: String, bg: Int?, text: String) {
        if (key in veils) return
        val root = FrameLayout(service)
        val img = ImageView(service).apply { scaleType = ImageView.ScaleType.FIT_XY }
        root.addView(img, FrameLayout.LayoutParams(-1, -1))
        root.contentDescription = "תוכן מטושטש"
        val strength = PolicyStore.blurStrength(service).coerceIn(0, 100)
        fun paint(c: Int) { blurredWords(rect, c, text, strength)?.let(img::setImageBitmap) ?: img.setBackgroundColor(c) }
        paint(bg ?: fallbackSurface())
        val veil = Veil(Rect(rect), category, root) { c -> paint(c); root.invalidate() }.apply { colored = bg != null }
        add(key, rect, veil)
    }

    private fun blurredWords(rect: Rect, bg: Int, text: String, strength: Int): Bitmap? {
        val w = rect.width().coerceIn(1, 4000)
        val h = rect.height().coerceIn(1, 1000)
        if (w < 2 || h < 2) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(bg or (0xFF shl 24))
        if (strength < 100) {
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLight(bg)) Color.rgb(40, 44, 48) else Color.rgb(225, 228, 230)
                textSize = h * 0.62f
                textAlign = android.graphics.Paint.Align.CENTER
            }
            // Long text: shrink to fit, the blur hides it anyway.
            val tw = paint.measureText(text)
            if (tw > w * 0.96f) paint.textSize = paint.textSize * (w * 0.96f / tw)
            canvas.drawText(text, w / 2f, h / 2f - (paint.descent() + paint.ascent()) / 2, paint)
        }
        // Blur on a small copy (fast and smooth), drawn back up with filtering.
        val (factor, radius) = Blur.params(strength)
        val sw = maxOf(4, w / factor)
        val sh = maxOf(4, h / factor)
        val small = Bitmap.createScaledBitmap(bmp, sw, sh, true)
        if (small !== bmp) bmp.recycle()
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        Blur.box(px, sw, sh, radius, 3)
        val out = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true).also { small.recycle() }
        out.setPixels(px, 0, sw, 0, 0, sw, sh)
        return out
    }

    /**
     * Image veil for content set to "block" that was not sure enough to close the whole screen:
     * solid, in the block screen's colour, nothing of the picture shows through.
     */
    fun showSolid(key: String, rect: Rect, category: String, message: String) {
        if (key in veils) return
        val (bg, fg) = blockColors()
        val root = FrameLayout(service)
        root.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(bg) }
        root.contentDescription = message
        val big = rect.width() >= dp(140) && rect.height() >= dp(90)
        root.addView(TextView(service).apply {
            text = if (big) "🛡 חסום" else "🛡"
            textSize = if (big) 12f else 10f
            setTextColor(fg)
            includeFontPadding = false
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        add(key, rect, Veil(Rect(rect), category, root))
    }

    private fun blockColors(): Pair<Int, Int> = when (PolicyStore.blockColor(service)) {
        "white" -> Color.rgb(246, 247, 245) to Color.rgb(20, 24, 27)
        "gray" -> Color.rgb(58, 61, 64) to Color.rgb(242, 245, 243)
        else -> Color.rgb(5, 6, 7) to Color.rgb(242, 245, 243)
    }

    /** Whole-screen block: blocked content, app or site, time limit, bedtime, parent lock. */
    fun showFull(key: String, rect: Rect, category: String, message: String, request: Pair<String, String>?, onHome: () -> Unit) {
        if (key in veils) return
        add(key, rect, Veil(Rect(rect), category, fullView(message, category, request, onHome)))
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

    /** "Blur" veil: a smooth blur of what is underneath, a light tint and a small shield badge. */
    private fun imageView(rect: Rect, message: String, backdrop: Bitmap?): View {
        val root = FrameLayout(service)
        val strength = PolicyStore.blurStrength(service).coerceIn(0, 100)
        val opaque = strength >= 100 || backdrop == null
        if (!opaque) {
            Blur.region(backdrop!!, rect, strength)?.let { bmp ->
                root.addView(ImageView(service).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.FIT_XY
                }, FrameLayout.LayoutParams(-1, -1))
            }
        }
        root.addView(View(service).apply {
            setBackgroundColor(if (opaque) BG else Color.argb(tintAlpha(strength), 12, 14, 16))
        }, FrameLayout.LayoutParams(-1, -1))
        root.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(BG) }
        root.clipToOutline = true
        root.contentDescription = message
        // A small badge, so it is clear the blur is deliberate.
        val big = rect.width() >= dp(140) && rect.height() >= dp(90)
        root.addView(TextView(service).apply {
            text = if (big) "🛡 מוסתר" else "🛡"
            textSize = if (big) 12f else 10f
            setTextColor(Color.rgb(236, 240, 237))
            includeFontPadding = false
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply { cornerRadius = dp(999).toFloat(); setColor(Color.argb(150, 10, 12, 14)) }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        return root
    }

    /**
     * The block screen: a solid screen in the colour the parent chose, what was blocked, a button
     * back to the home screen and, on a child's device, a way to ask the parent.
     * [request] is (kind, target) for the parent request, or null.
     */
    private fun fullView(message: String, category: String, request: Pair<String, String>?, onHome: () -> Unit): View {
        val color = PolicyStore.blockColor(service)
        val bg = when (color) { "white" -> Color.rgb(246, 247, 245); "gray" -> Color.rgb(58, 61, 64); else -> Color.rgb(5, 6, 7) }
        val light = color == "white"
        val textMain = if (light) Color.rgb(20, 24, 27) else Color.rgb(242, 245, 243)
        val textSub = if (light) Color.argb(170, 20, 24, 27) else Color.argb(185, 242, 245, 243)
        val root = FrameLayout(service).apply { setBackgroundColor(bg) }
        val col = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(30), 0, dp(30), 0)
        }
        col.addView(logo(64))
        col.addView(TextView(service).apply {
            text = message
            setTextColor(textMain)
            textSize = 22f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(20), 0, 0)
        })
        val sub = when (category) {
            "bedtime", "daily", "applimit", "lock" -> "שיחות טלפון ומסך הבית זמינים תמיד."
            "guard" -> "רק הורה יכול לשנות את ההגדרות של Veila במכשיר הזה."
            "app", "domain" -> if (PolicyStore.isChildDevice(service)) "ההורים חסמו את זה במכשיר הזה." else ""
            else -> Policy.CATEGORY_LABELS[category]?.let { "סוג התוכן: $it" } ?: ""
        }
        if (sub.isNotEmpty()) col.addView(TextView(service).apply {
            text = sub
            setTextColor(textSub)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        col.addView(pill("חזרה למסך הבית", big = true) { onHome() }.apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(30) }
        })
        if (PolicyStore.isChildDevice(service)) {
            col.addView(TextView(service).apply {
                text = if (request != null) "🙋 להסרת המגבלה: קבלת רשות מההורה" else "🔑 הורה? הקלידו קוד הורה"
                setTextColor(textMain)
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(dp(22), dp(12), dp(22), dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), if (light) Color.argb(70, 0, 0, 0) else Color.argb(80, 255, 255, 255))
                }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) }
                setOnClickListener {
                    service.startActivity(
                        android.content.Intent(service, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_ASK_PARENT, true)
                            .putExtra(MainActivity.EXTRA_REQUEST_KIND, request?.first.orEmpty())
                            .putExtra(MainActivity.EXTRA_REQUEST_TARGET, request?.second.orEmpty())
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

    companion object {
        /** Tint over the blur: barely there at low strength, darker near the top. */
        fun tintAlpha(strength: Int) = 20 + strength * 120 / 100

        val LIME = Color.rgb(181, 242, 61)
        val BG = Color.rgb(7, 9, 10)
    }
}
