package app.veila

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.veila.Ui.body
import app.veila.Ui.button
import app.veila.Ui.card
import app.veila.Ui.column
import app.veila.Ui.dp
import app.veila.Ui.title
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var statusHelp: TextView
    private lateinit var enableButton: View
    private lateinit var summary: TextView
    private lateinit var counter: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        val root = column()
        root.addView(title("Veila"))
        root.addView(body("מה שלא רצית לראות, פשוט לא מופיע."))

        // --- Status / activation
        val statusCard = card()
        status = title("", 18f)
        statusHelp = body("")
        statusCard.addView(status)
        statusCard.addView(statusHelp)
        enableButton = button("הפעל את Veila") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        statusCard.addView(enableButton)
        statusCard.addView(button("האפשרות אפורה? פתח את פרטי האפליקציה", primary = false) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            )
        })
        counter = body("")
        statusCard.addView(counter)
        root.addView(statusCard)

        // --- Rules
        val rulesCard = card()
        rulesCard.addView(title("הכללים שלך", 18f))
        rulesCard.addView(body("כתוב במילים שלך מה לחסום. ה-AI יהפוך את זה להגדרות."))
        val input = EditText(this).apply {
            hint = "לדוגמה: תחסום פרסומות לא צנועות והימורים, טיקטוק חסום"
            setHintTextColor(Ui.MUTED)
            setTextColor(Ui.TEXT)
            minLines = 3
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        rulesCard.addView(input)
        rulesCard.addView(button("צור הגדרות עם AI") {
            withPin { compile(input.text.toString()) }
        })
        summary = body("")
        rulesCard.addView(summary)
        root.addView(rulesCard)

        // --- Sensitivity
        val sensCard = card()
        sensCard.addView(title("רמת רגישות", 18f))
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val options = listOf("strict" to "מחמירה (חוסם גם מקרים גבוליים)", "balanced" to "מאוזנת", "relaxed" to "מקלה (רק תוכן ברור)")
        val current = PolicyStore.load(this).sensitivity
        options.forEachIndexed { i, (key, label) ->
            group.addView(RadioButton(this).apply {
                id = 1000 + i
                text = label
                setTextColor(Ui.TEXT)
                isChecked = key == current
            })
        }
        group.setOnCheckedChangeListener { g, checkedId ->
            val key = options[checkedId - 1000].first
            if (key == PolicyStore.load(this).sensitivity) return@setOnCheckedChangeListener
            withPin(onCancel = { recreate() }) {
                PolicyStore.prefs(this).edit().putString(PolicyStore.KEY_SENSITIVITY_OVERRIDE, key).apply()
                refresh()
            }
        }
        sensCard.addView(group)
        root.addView(sensCard)

        // --- Tools
        val tools = card()
        tools.addView(title("כלים", 18f))
        tools.addView(button("בדיקת מערכת", primary = false) {
            startActivity(Intent(this, TestActivity::class.java))
        })
        tools.addView(button("נעילת הגדרות בקוד (להורים)", primary = false) { setPin() })
        root.addView(tools)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val on = VeilaAccessibilityService.running
        status.text = if (on) "● Veila פעילה" else "○ Veila כבויה"
        status.setTextColor(if (on) Ui.LIME else Ui.RED)
        statusHelp.text = if (on) {
            "המסך נבדק בזמן אמת. תמונות נבדקות בתוך הטלפון ולא נשלחות החוצה."
        } else {
            "כדי ש-Veila תוכל לראות את המסך ולטשטש תוכן, צריך להפעיל אותה בהגדרות הנגישות:\n" +
                "1. לחץ על הכפתור למטה ← אפליקציות מותקנות ← Veila ← הפעל.\n" +
                "2. אם המתג אפור (\"הגדרה מוגבלת\"): פתח את פרטי האפליקציה ← ⋮ למעלה ← \"אפשר הגדרות מוגבלות\", וחזור לשלב 1."
        }
        enableButton.visibility = if (on) View.GONE else View.VISIBLE
        val p = PolicyStore.load(this)
        summary.text = p.summaryHe.ifBlank { Policy.DEFAULT.summaryHe }
        counter.text = "תכנים שהוסתרו עד עכשיו: ${PolicyStore.prefs(this).getInt(PolicyStore.KEY_BLOCKED_COUNT, 0)}"
    }

    private fun compile(rules: String) {
        if (rules.isBlank()) {
            Toast.makeText(this, "כתוב קודם כלל אחד לפחות", Toast.LENGTH_SHORT).show()
            return
        }
        summary.text = "ה-AI מבין את הכללים…"
        thread {
            val result = runCatching {
                val conn = URL("${BuildConfig.VEILA_API}/api/policy/compile").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000
                conn.readTimeout = 60000
                conn.doOutput = true
                conn.setRequestProperty("content-type", "application/json")
                conn.outputStream.use { it.write(JSONObject().put("rules", rules).toString().toByteArray()) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    .bufferedReader().use { it.readText() }
                val json = JSONObject(text)
                if (code !in 200..299) error(json.optString("error", "שגיאה $code"))
                Policy.fromJson(json.getJSONObject("policy"))
            }
            runOnUiThread {
                result.onSuccess {
                    PolicyStore.save(this, it)
                    refresh()
                    Toast.makeText(this, "ההגדרות נשמרו והופעלו", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    summary.text = "לא הצלחתי ליצור הגדרות: ${it.message}"
                }
            }
        }
    }

    // ---------------------------------------------------------------- parent PIN

    private fun withPin(onCancel: () -> Unit = {}, action: () -> Unit) {
        val pin = PolicyStore.prefs(this).getString(PolicyStore.KEY_PIN, null)
        if (pin.isNullOrEmpty()) { action(); return }
        val field = pinField()
        AlertDialog.Builder(this)
            .setTitle("הקלד קוד הורים")
            .setView(field)
            .setPositiveButton("אישור") { _, _ ->
                if (field.text.toString() == pin) action()
                else { Toast.makeText(this, "קוד שגוי", Toast.LENGTH_SHORT).show(); onCancel() }
            }
            .setNegativeButton("ביטול") { _, _ -> onCancel() }
            .show()
    }

    private fun setPin() = withPin {
        val field = pinField()
        AlertDialog.Builder(this)
            .setTitle("קוד חדש (השאר ריק כדי לבטל נעילה)")
            .setView(field)
            .setPositiveButton("שמור") { _, _ ->
                PolicyStore.prefs(this).edit().putString(PolicyStore.KEY_PIN, field.text.toString()).apply()
                Toast.makeText(this, "נשמר", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun pinField() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        setPadding(dp(20), dp(12), dp(20), dp(12))
    }
}
