package app.veila

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.os.SystemClock
import android.widget.ScrollView
import android.widget.TextView
import app.veila.Ui.body
import app.veila.Ui.button
import app.veila.Ui.card
import app.veila.Ui.column
import app.veila.Ui.input
import app.veila.Ui.title
import kotlin.concurrent.thread

/**
 * System check. Veila scans this screen (unlike the settings screen), so the
 * test line below should be veiled within a fraction of a second.
 */
class TestActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        val root = column()
        root.addView(title("בדיקת מערכת"))

        val svc = card()
        svc.addView(title("1. שירות הסינון", 18f))
        svc.addView(
            body(
                if (VeilaAccessibilityService.running) "✔ פעיל" else "✘ כבוי: הפעל את Veila בהגדרות הנגישות",
                if (VeilaAccessibilityService.running) Ui.LIME else Ui.RED,
            ),
        )
        root.addView(svc)

        val text = card()
        text.addView(title("2. זיהוי טקסט וטשטוש", 18f))
        text.addView(body("השורה הבאה אמורה להיות מכוסה בשכבת Veila תוך שבריר שנייה:"))
        text.addView(body("שורת בדיקה: ${Keywords.TEST_TRIGGER}", Ui.TEXT, 18f).apply {
            setPadding(0, 40, 0, 40)
        })
        val word = PolicyStore.load(this).blockedKeywords.firstOrNull()
        text.addView(body(
            if (word != null) "השורה הבאה מכילה את המילה הראשונה ברשימה שלך, וגם היא אמורה להיות מכוסה:" else "הוסף מילה ב\"מילים חסומות\" כדי לבדוק גם אותה כאן.",
        ))
        if (word != null) text.addView(body("בדיקת מילה: $word", Ui.TEXT, 18f).apply { setPadding(0, 40, 0, 40) })
        text.addView(body("ובשורה הזאת שום דבר לא אמור להיות מכוסה, כי מילים מובנות נחסמות רק בפרסומות (אלא אם הדלקת \"חסום מילים גם מחוץ לפרסומות\"):"))
        text.addView(body("חיפוש: קזינו", Ui.TEXT, 18f).apply { setPadding(0, 40, 0, 40) })
        root.addView(text)

        val typing = card()
        typing.addView(title("3. מחיקת מילה חסומה בזמן הקלדה", 18f))
        typing.addView(body(
            "הקלידו כאן ${if (word != null) "את המילה \"$word\" או " else ""}\"${Keywords.TEST_TRIGGER}\". " +
                "ברגע שהמילה נכתבת היא אמורה להימחק, כאילו לא נכתבה.",
        ))
        typing.addView(input("הקלידו כאן…"))
        root.addView(typing)

        val model = card()
        model.addView(title("4. מודל התמונות בתוך הטלפון", 18f))
        val result: TextView = body("לחץ כדי למדוד את מהירות הזיהוי במכשיר שלך.")
        model.addView(button("הרץ בדיקת מהירות") {
            result.text = "בודק…"
            thread {
                val msg = runCatching {
                    val c = NsfwClassifier(this)
                    val bmp = sample()
                    c.classify(bmp) // warm-up
                    val runs = 10
                    val t0 = SystemClock.elapsedRealtime()
                    var s: NsfwClassifier.Scores? = null
                    repeat(runs) { s = c.classify(bmp) }
                    val ms = (SystemClock.elapsedRealtime() - t0) / runs
                    c.close()
                    "✔ המודל נטען. זמן זיהוי לתמונה: $ms מ״ש\n" +
                        "תמונת הבדיקה סווגה כ\"רגילה\" בוודאות ${((s?.neutral ?: 0f) * 100).toInt()}%"
                }.getOrElse { "✘ שגיאה: ${it.message}" }
                runOnUiThread { result.text = msg }
            }
        })
        model.addView(result)
        root.addView(model)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            clipToPadding = false
            addView(root)
            // Keep clear of the status bar and the phone's buttons (Android 15 draws edge to edge).
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                v.setPadding(0, b.top, 0, b.bottom)
                insets
            }
        })
        with(Ui) { lightSystemBars() }
    }

    /** A neutral synthetic picture (sky gradient) for timing the model. */
    private fun sample(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 400f, 0xFF60A5FA.toInt(), 0xFF1E3A8A.toInt(), Shader.TileMode.CLAMP)
        }
        Canvas(bmp).drawRect(0f, 0f, 400f, 400f, p)
        return bmp
    }
}
