package app.veila

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Draws "veils" over regions of the screen: a heavily blurred copy of what is
 * underneath, a dark tint and the Veila card with the explanation.
 *
 * Uses TYPE_ACCESSIBILITY_OVERLAY windows, which need no extra permission and
 * appear above every app. Each veil is its own touchable window so the hidden
 * content cannot be tapped.
 */
class VeilOverlay(private val service: AccessibilityService) {

    data class Veil(val rect: Rect, val category: String, val detail: String, val view: View)

    private val wm = service.getSystemService(WindowManager::class.java)
    private val veils = mutableMapOf<String, Veil>()

    val activeRects: List<Rect> get() = veils.values.map { it.rect }

    fun has(key: String) = key in veils

    fun show(
        key: String,
        rect: Rect,
        category: String,
        detail: String,
        message: String,
        background: Bitmap?,
        fullScreen: Boolean = false,
    ) {
        if (key in veils) return
        val view = buildView(rect, category, detail, message, background, fullScreen)
        val lp = WindowManager.LayoutParams(
            rect.width(),
            rect.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = rect.left
            y = rect.top
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        runCatching { wm.addView(view, lp) }.onSuccess {
            veils[key] = Veil(Rect(rect), category, detail, view)
            PolicyStore.incrementBlocked(service)
        }
    }

    fun remove(key: String) {
        veils.remove(key)?.let { runCatching { wm.removeView(it.view) } }
    }

    fun removeWhere(predicate: (String, Veil) -> Boolean) {
        veils.filter { (k, v) -> predicate(k, v) }.keys.toList().forEach(::remove)
    }

    fun clear() = veils.keys.toList().forEach(::remove)

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), service.resources.displayMetrics,
    ).toInt()

    private fun buildView(
        rect: Rect,
        category: String,
        detail: String,
        message: String,
        backdrop: Bitmap?,
        fullScreen: Boolean,
    ): View {
        val root = FrameLayout(service)
        val strength = PolicyStore.blurStrength(service).coerceIn(0, 100)
        val opaque = fullScreen || strength >= 100

        if (backdrop != null && !opaque) {
            root.addView(ImageView(service).apply {
                setImageBitmap(heavyBlur(backdrop, rect, strength))
                scaleType = ImageView.ScaleType.FIT_XY
            }, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(View(service).apply {
            setBackgroundColor(if (opaque) Color.rgb(7, 9, 10) else Color.argb(tintAlpha(strength), 7, 9, 10))
        }, FrameLayout.LayoutParams(-1, -1))

        val roomy = rect.width() >= dp(170) && rect.height() >= dp(110)
        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(230, 12, 14, 15))
                setStroke(dp(1), Color.argb(110, 181, 242, 61))
            }
        }
        card.addView(TextView(service).apply {
            text = "🛡 VEILA"
            setTextColor(LIME)
            textSize = 12f
            paint.isFakeBoldText = true
        })
        if (roomy || fullScreen) {
            card.addView(TextView(service).apply {
                text = message
                setTextColor(Color.rgb(235, 240, 236))
                textSize = if (fullScreen) 16f else 13f
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(8))
            })
            val buttons = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(pill("חזור", primary = true) {
                service.performGlobalAction(
                    if (fullScreen) AccessibilityService.GLOBAL_ACTION_HOME
                    else AccessibilityService.GLOBAL_ACTION_BACK,
                )
            })
            buttons.addView(pill("למה נחסם?", primary = false) {
                val label = Policy.CATEGORY_LABELS[category] ?: when (category) {
                    "keyword" -> "מילה שהגדרת לחסום"
                    "test" -> "בדיקת מערכת"
                    "app" -> "אפליקציה חסומה"
                    "domain" -> "אתר חסום"
                    else -> category
                }
                Toast.makeText(service, "נחסם: $label$detail", Toast.LENGTH_LONG).show()
            })
            card.addView(buttons)
        }
        root.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply {
            setMargins(dp(8), dp(8), dp(8), dp(8))
        })
        // Swallow touches on the veiled area.
        root.isClickable = true
        return root
    }

    private fun pill(label: String, primary: Boolean, onClick: () -> Unit) = Button(service).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(12), dp(4), dp(12), dp(4))
        setTextColor(if (primary) Color.rgb(11, 15, 5) else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(if (primary) LIME else Color.TRANSPARENT)
            setStroke(dp(1), if (primary) LIME else Color.rgb(70, 76, 80))
        }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), 0, dp(4), 0) }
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
        val w = maxOf(2, r.width() / factor)
        val h = maxOf(2, r.height() / factor)
        val tiny = Bitmap.createScaledBitmap(crop, w, h, true)
        crop.recycle()
        return tiny
    }

    companion object {
        /** Dark tint over the blur: light at low strength, almost black near the top. */
        fun tintAlpha(strength: Int) = 40 + strength * 200 / 100

        val LIME = Color.rgb(181, 242, 61)
    }
}
