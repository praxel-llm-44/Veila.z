package app.veila

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.veila.Ui.body
import app.veila.Ui.button
import app.veila.Ui.card
import app.veila.Ui.compact
import app.veila.Ui.dp
import app.veila.Ui.input
import app.veila.Ui.label
import app.veila.Ui.title
import org.json.JSONObject

/** A child's (or the self user's) settings while they are being edited, in the server's shape. */
class Draft(
    var policy: Policy, var blur: Int, var speed: Int, var pin: String, var blockColor: String = "black",
    var history: Boolean = false, var wordStyle: String = "hide",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("policy", policy.toJson())
        .put("blur", blur.coerceIn(0, 100))
        .put("speed", speed.coerceIn(0, 3))
        .put("pin", pin.filter(Char::isDigit).take(12))
        .put("block_color", blockColor.takeIf { it in BLOCK_COLORS } ?: "black")
        .put("history", history)
        .put("word_style", if (wordStyle == "blur") "blur" else "hide")

    fun copy() = Draft(policy, blur, speed, pin, blockColor, history, wordStyle)
    fun same(o: Draft) = toJson().toString() == o.toJson().toString()

    companion object {
        fun fromJson(o: JSONObject) = Draft(
            Policy.fromJson(o.optJSONObject("policy") ?: JSONObject()),
            o.optInt("blur", 70),
            o.optInt("speed", 2),
            o.optString("pin", ""),
            o.optString("block_color", "black").takeIf { it in BLOCK_COLORS } ?: "black",
            o.optBoolean("history", false),
            if (o.optString("word_style") == "blur") "blur" else "hide",
        )

        val BLOCK_COLORS = setOf("black", "gray", "white")
    }
}

/**
 * All the settings cards (categories, time, words, sites, apps, display). They edit [draft]
 * and call [onChange]; saving is up to the screen that shows them.
 * [apps] are app names to choose from: the child's devices' apps, or this phone's.
 */
class SettingsEditor(
    private val a: Activity,
    private val draft: Draft,
    private val apps: List<String>,
    private val browserOnly: Boolean,
    private val onChange: () -> Unit,
) {
    private lateinit var root: LinearLayout

    fun build(): LinearLayout {
        root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fill()
        return root
    }

    private fun fill() {
        root.removeAllViews()
        val p = draft.policy
        root.addView(presetCard(p))
        root.addView(categoriesCard(p))
        root.addView(timeCard(p))
        root.addView(wordsCard())
        root.addView(sitesCard())
        if (!browserOnly) root.addView(appsCard())
        root.addView(speedCard())
        root.addView(blockScreenCard(p))
        root.addView(displayCard(p))
        root.addView(historyCard())
    }

    private fun historyCard() = a.card().apply {
        addView(a.title("📊 היסטוריית שימוש", 18f))
        addView(a.body("כשזה פועל, נשמר באילו אפליקציות השתמשו, מתי התחילו ומתי סיימו. נשמר 30 יום ומופיע במסך של הילד באפליקציה ובאתר."))
        addView(switch("שמור היסטוריית שימוש", draft.history) { on -> draft.history = on; onChange() })
    }

    private fun change(f: (Policy) -> Policy, redraw: Boolean = false) {
        draft.policy = f(draft.policy)
        onChange()
        if (redraw) fill()
    }

    // ---------------------------------------------------------------- quick setup

    private var presetBox: LinearLayout? = null

    private fun presetCard(p: Policy) = a.card().also { presetBox = it; fillPreset(it, p) }

    private fun refreshPreset() = presetBox?.let { it.removeAllViews(); fillPreset(it, draft.policy) }

    private fun fillPreset(c: LinearLayout, p: Policy) = c.apply {
        addView(a.title("הגדרה מהירה", 18f))
        addView(a.body("נקודת התחלה. אפשר לשנות כל פרט למטה, והרשימות לא נמחקות."))
        val current = PRESETS.firstOrNull { (_, _, make) -> make(p).sameRules(p) }?.first ?: "custom"
        addView(segmented(PRESETS.map { it.first to it.second }, current, stretch = true) { chosen ->
            change({ PRESETS.first { it.first == chosen }.third(it) }, redraw = true)
        })
        addView(a.body(
            when (current) {
                "kids" -> "ילדים: הכל חסום, רגישות מחמירה, ומילים נחסמות בכל מקום."
                "recommended" -> "מומלץ: עירום, הימורים ופגיעה עצמית נחסמים. תוכן חושפני, פרסומות לא צנועות ודם מטושטשים."
                "minimal" -> "מינימלי: רק עירום ותוכן חושפני ברור."
                else -> "מותאם אישית."
            },
            size = 12f,
        ))
    }

    // ---------------------------------------------------------------- categories

    /** Colours carry the meaning everywhere: dark = block, yellow = blur, green = allow. */
    private fun verdictTone(x: Action) = when (x) {
        Action.BLOCK -> Ui.DARK to Color.WHITE
        Action.BLUR -> Ui.BLUR_SOFT to Ui.BLUR
        Action.ALLOW -> Ui.GREEN_SOFT to Ui.GREEN
    }

    private fun categoriesCard(p: Policy) = a.card().apply {
        addView(a.title("מה לחסום", 18f))
        addView(a.body("חסום = מסך חסימה מלא עם כפתור חזרה למסך הבית. טשטש = רק התוכן עצמו מטושטש. 🖼 = מזוהה גם בתמונות ובסרטונים."))
        val options = listOf(Action.BLOCK to "חסום", Action.BLUR to "טשטש", Action.ALLOW to "מותר")
        for ((key, labelText) in Policy.CATEGORY_LABELS) {
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, a.dp(5), 0, a.dp(5))
            }
            row.addView(TextView(a).apply {
                text = labelText + if (key in VeilaAccessibilityService.IMAGE_CATEGORIES) "  🖼" else ""
                setTextColor(Ui.TEXT)
                textSize = 15f
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(segmented(options, p.action(key), tone = ::verdictTone) { chosen ->
                change({ it.copy(categories = it.categories + (key to chosen)) })
                refreshPreset()
            })
            addView(row)
        }
        addView(switch("חסום מילים גם מחוץ לפרסומות (מחמיר, לילדים)", p.textEverywhere) { on ->
            change({ it.copy(textEverywhere = on) }); refreshPreset()
        })
        addView(a.body("כבוי: מיילים, חיפושים והודעות לא מוסתרים בגלל מילה כללית. מילים שהוספתם ברשימה נחסמות תמיד.", size = 12f))
        addView(a.label("רגישות זיהוי התמונות"))
        addView(segmented(listOf("strict" to "מחמירה", "balanced" to "מאוזנת", "relaxed" to "מקלה"), p.sensitivity, stretch = true) { chosen ->
            change({ it.copy(sensitivity = chosen) }); refreshPreset()
        })
    }

    // ---------------------------------------------------------------- screen time

    private fun timeCard(p: Policy) = a.card().apply {
        addView(a.title("⏰ זמן מסך ושעות", 18f))
        addView(a.body("שיחות טלפון, מסך הבית ואפליקציות ש\"תמיד מותרות\" עובדים תמיד."))
        val bt = p.bedtime
        addView(switch("🌙 זמן מנוחה: המכשיר נעול בשעות האלה", bt.enabled) { on ->
            change({ it.copy(bedtime = it.bedtime.copy(enabled = on)) }, redraw = true)
        })
        if (bt.enabled) {
            val times = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            fun timeButton(prefix: String, minutes: Int, set: (Bedtime, Int) -> Bedtime) =
                a.button("$prefix ${Bedtime.fmt(minutes)}", primary = false) {
                    android.app.TimePickerDialog(a, { _, h, m ->
                        change({ it.copy(bedtime = set(it.bedtime, h * 60 + m)) }, redraw = true)
                    }, minutes / 60, minutes % 60, true).show()
                }.compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(a.dp(3), a.dp(4), a.dp(3), a.dp(4)) } }
            times.addView(timeButton("מ-", bt.start) { b, v -> b.copy(start = v) })
            times.addView(timeButton("עד", bt.end) { b, v -> b.copy(end = v) })
            addView(times)
            val days = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("א", "ב", "ג", "ד", "ה", "ו", "ש").forEachIndexed { i, n ->
                val day = i + 1
                val on = day in bt.days
                days.addView(TextView(a).apply {
                    text = n
                    gravity = Gravity.CENTER
                    textSize = 14f
                    setTextColor(if (on) Ui.INK else Ui.MUTED)
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) Ui.LIME else Ui.CHIP) }
                    setOnClickListener {
                        change({
                            val d = if (day in it.bedtime.days) it.bedtime.days - day else it.bedtime.days + day
                            it.copy(bedtime = it.bedtime.copy(days = d))
                        }, redraw = true)
                    }
                }, LinearLayout.LayoutParams(0, a.dp(38), 1f).apply { setMargins(a.dp(3), a.dp(4), a.dp(3), a.dp(4)) })
            }
            addView(days)
        }

        addView(a.label("מגבלה יומית לכל המכשיר"))
        val limits = listOf(0, 30, 60, 90, 120, 180, 240)
        addView(segmented(limits.map { it to if (it == 0) "ללא" else shortMinutes(it) }, p.dailyLimitMin.takeIf { it in limits } ?: 0, stretch = true) { chosen ->
            change({ it.copy(dailyLimitMin = chosen) })
        })

        addView(a.label("מגבלה לאפליקציה"))
        if (p.appLimits.isEmpty()) addView(a.body("אין מגבלות לאפליקציות.", size = 13f))
        p.appLimits.forEach { (app, min) ->
            addView(itemRow("$app · ${minutesText(min)} ביום") { change({ it.copy(appLimits = it.appLimits - app) }, redraw = true) })
        }
        addView(a.button("＋ מגבלה לאפליקציה", primary = false) {
            pickOneApp { app ->
                val options = listOf(15, 30, 45, 60, 90, 120, 180)
                AlertDialog.Builder(a)
                    .setTitle("כמה זמן ביום ל-$app?")
                    .setItems(options.map(::minutesText).toTypedArray()) { _, i ->
                        change({ it.copy(appLimits = it.appLimits + (app to options[i])) }, redraw = true)
                    }
                    .show()
            }
        })

        addView(a.label("תמיד מותרות (גם בזמן מנוחה ואחרי שנגמר הזמן)"))
        if (p.alwaysAllowedApps.isEmpty()) addView(a.body("רק שיחות ומסך הבית.", size = 13f))
        p.alwaysAllowedApps.forEach { app ->
            addView(itemRow(app) { change({ it.copy(alwaysAllowedApps = it.alwaysAllowedApps - app) }, redraw = true) })
        }
        addView(a.button("＋ אפליקציה מותרת", primary = false) {
            pickOneApp { app ->
                if (draft.policy.alwaysAllowedApps.none { it.equals(app, true) }) {
                    change({ it.copy(alwaysAllowedApps = it.alwaysAllowedApps + app) }, redraw = true)
                }
            }
        })
    }

    // ---------------------------------------------------------------- lists

    private fun wordsCard() = a.card().apply {
        addView(a.title("מילים חסומות", 18f))
        addView(a.body("המילה מוסתרת בכל מקום שהיא מופיעה על המסך, גם בצורה ארוכה יותר (\"הימור\" תופס גם \"הימורים\"). אם מקלידים אותה, היא נמחקת מיד, גם באמצע משפט."))
        addView(listEditor("הקלד מילה או ביטוי", "עוד אין מילים.", { it.blockedKeywords }, { p, l -> p.copy(blockedKeywords = l) }, { it.trim() }))
        addView(a.label("איך להסתיר את המילים"))
        addView(segmented(listOf("hide" to "⬛ הסתרה מלאה", "blur" to "🌫 טשטוש"), draft.wordStyle, stretch = true) { v -> draft.wordStyle = v; onChange() })
    }

    private fun sitesCard() = a.card().apply {
        addView(a.title("אתרים חסומים", 18f))
        addView(a.body("האתר וכל תתי-האתרים שלו נחסמים במסך מלא."))
        addView(listEditor("למשל: tiktok.com", "אין אתרים חסומים.", { it.blockedDomains }, { p, l -> p.copy(blockedDomains = l) }, ::cleanDomain,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI))
    }

    private fun appsCard() = a.card().apply {
        addView(a.title("אפליקציות חסומות", 18f))
        addView(a.body("כשהאפליקציה נפתחת, כל המסך מוסתר."))
        addView(a.button("＋ בחר אפליקציות", primary = false) { pickApps() })
        if (draft.policy.blockedApps.isEmpty()) addView(a.body("אין אפליקציות חסומות.", size = 13f))
        draft.policy.blockedApps.forEach { app ->
            addView(itemRow(app) { change({ it.copy(blockedApps = it.blockedApps - app) }, redraw = true) })
        }
    }

    private fun listEditor(
        hintText: String,
        emptyText: String,
        get: (Policy) -> List<String>,
        set: (Policy, List<String>) -> Policy,
        normalize: (String) -> String,
        type: Int = InputType.TYPE_CLASS_TEXT,
    ) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        val field = a.input(hintText, type).apply { imeOptions = EditorInfo.IME_ACTION_DONE }
        val items = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            items.removeAllViews()
            val list = get(draft.policy)
            if (list.isEmpty()) items.addView(a.body(emptyText, size = 13f))
            list.forEach { item -> items.addView(itemRow(item) { change({ p -> set(p, get(p) - item) }); refresh() }) }
        }
        fun add() {
            val words = field.text.split(',', '\n').map(normalize).filter { it.isNotBlank() }
            if (words.isEmpty()) return
            val current = get(draft.policy)
            val fresh = words.filter { w -> current.none { it.equals(w, true) } }.distinct()
            if (fresh.isEmpty()) Toast.makeText(a, "כבר ברשימה", Toast.LENGTH_SHORT).show()
            else { change({ set(it, current + fresh) }); refresh() }
            field.setText("")
        }
        field.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { add(); true } else false }
        addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(field, LinearLayout.LayoutParams(0, -2, 1f))
            addView(a.button("הוסף") { add() }.apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = a.dp(8) }
                minHeight = a.dp(48)
            })
        })
        addView(items)
        refresh()
    }

    // ---------------------------------------------------------------- display

    private fun speedCard() = a.card().apply {
        addView(a.title("⚡ מהירות החסימה", 18f))
        addView(a.body("כמה מהר Veila מזהה ומסתירה תוכן חדש על המסך. מהיר יותר צורך קצת יותר סוללה.", size = 13f))
        val names = listOf("חיסכון" to "כשנייה", "רגיל" to "חצי שנייה", "מהיר" to "מומלץ", "מיידי" to "הכי מהיר")
        fun note(i: Int) = "נבחר: ${names[i].first} (${names[i].second})"
        val chosenLabel = a.body(note(draft.speed.coerceIn(0, 3)), size = 12f)
        addView(segmented(names.mapIndexed { i, (n, _) -> i to n }, draft.speed.coerceIn(0, 3), stretch = true) { chosen ->
            draft.speed = chosen; onChange(); chosenLabel.text = note(chosen)
        })
        addView(chosenLabel)
    }

    private fun blockScreenCard(p: Policy) = a.card().apply {
        addView(a.title("מסך החסימה", 18f))
        addView(a.body("מה שמופיע כשתוכן מוגדר \"חסום\": מסך בצבע אחיד, ההודעה, כפתור חזרה למסך הבית ובקשת רשות מההורה.", size = 13f))
        addView(segmented(listOf("black" to "⬛ שחור", "gray" to "◼ אפור", "white" to "⬜ לבן"), draft.blockColor, stretch = true) { chosen ->
            draft.blockColor = chosen; onChange(); fill()
        })
        val (bg, fg) = when (draft.blockColor) {
            "white" -> Color.rgb(246, 247, 245) to Color.rgb(20, 24, 27)
            "gray" -> Color.rgb(58, 61, 64) to Color.WHITE
            else -> Color.rgb(5, 6, 7) to Color.rgb(242, 245, 243)
        }
        addView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(14), a.dp(18), a.dp(14), a.dp(18))
            background = GradientDrawable().apply { cornerRadius = a.dp(16).toFloat(); setColor(bg); setStroke(a.dp(1), Ui.LINE) }
            addView(TextView(a).apply { text = p.blockMessageHe; setTextColor(fg); textSize = 16f; typeface = Ui.BOLD; gravity = Gravity.CENTER })
            addView(TextView(a).apply {
                text = "חזרה למסך הבית"; setTextColor(Ui.INK); typeface = Ui.BOLD; textSize = 13f
                setPadding(a.dp(16), a.dp(7), a.dp(16), a.dp(7))
                background = GradientDrawable().apply { cornerRadius = a.dp(999).toFloat(); setColor(Ui.LIME) }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = a.dp(12) })
            addView(TextView(a).apply { text = "🙋 להסרת המגבלה: קבלת רשות מההורה"; setTextColor(fg); textSize = 12f; alpha = 0.8f; setPadding(0, a.dp(8), 0, 0) })
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, a.dp(8), 0, a.dp(4)) })
    }

    private fun displayCard(p: Policy) = a.card().apply {
        addView(a.title("טשטוש והודעה", 18f))
        addView(a.label("עוצמת הטשטוש (לתוכן שמוגדר \"טשטש\")"))
        val blurLabel = a.body("")
        val preview = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_XY }
        val tint = View(a)
        val frame = FrameLayout(a).apply {
            background = GradientDrawable().apply { cornerRadius = a.dp(14).toFloat() }
            clipToOutline = true
            addView(preview, FrameLayout.LayoutParams(-1, -1))
            addView(tint, FrameLayout.LayoutParams(-1, -1))
            addView(TextView(a).apply { text = "🛡 Veila"; setTextColor(Ui.LIME); typeface = Ui.BOLD }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val sample = sampleBitmap()
        fun render(v: Int) {
            blurLabel.text = when {
                v >= 100 -> "מקסימום: התוכן מוסתר לגמרי"
                v >= 70 -> "חזק ($v%)"
                v >= 35 -> "בינוני ($v%)"
                else -> "עדין ($v%)"
            }
            if (v >= 100) { preview.setImageDrawable(null); tint.setBackgroundColor(Ui.BG) } else {
                preview.setImageBitmap(Blur.region(sample, android.graphics.Rect(0, 0, sample.width, sample.height), v))
                tint.setBackgroundColor(Color.argb(VeilOverlay.tintAlpha(v), 12, 14, 16))
            }
        }
        render(draft.blur)
        addView(frame, LinearLayout.LayoutParams(-1, a.dp(110)).apply { setMargins(0, a.dp(6), 0, a.dp(4)) })
        addView(blurLabel)
        addView(seek(100, draft.blur, { render(it) }) { draft.blur = it; onChange() })

        addView(a.label("ההודעה במסך החסימה"))
        val msg = a.input("הודעה שמופיעה על תוכן מוסתר").apply { setText(p.blockMessageHe) }
        msg.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val t = s.toString().take(300)
                if (t.isNotBlank() && t != draft.policy.blockMessageHe) change({ it.copy(blockMessageHe = t) })
            }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
        addView(msg)
    }

    // ---------------------------------------------------------------- widgets

    private fun seek(max: Int, value: Int, onMove: (Int) -> Unit, onDone: (Int) -> Unit) = SeekBar(a).apply {
        this.max = max
        progress = value
        progressTintList = android.content.res.ColorStateList.valueOf(Ui.LIME)
        thumbTintList = android.content.res.ColorStateList.valueOf(Ui.LIME)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) = onMove(v)
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) = onDone(s.progress)
        })
    }

    private fun switch(text: String, on: Boolean, onToggle: (Boolean) -> Unit) = Switch(a).apply {
        this.text = text
        setTextColor(Ui.TEXT)
        textSize = 15f
        isChecked = on
        thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Color.WHITE, Color.WHITE))
        trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Ui.ACCENT, Color.rgb(207, 203, 227)))
        setPadding(0, a.dp(10), 0, a.dp(6))
        setOnCheckedChangeListener { _, v -> onToggle(v) }
    }

    /**
     * The grey track with the chosen option on a white pill. [tone] gives an option its own
     * fill and text colour when chosen (block = dark, blur = yellow, allow = green).
     */
    private fun <T> segmented(
        options: List<Pair<T, String>>, selected: T, stretch: Boolean = false,
        tone: ((T) -> Pair<Int, Int>)? = null, onSelect: (T) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(a.dp(3), a.dp(3), a.dp(3), a.dp(3))
            background = Ui.rounded(a, Ui.CHIP, 12)
        }
        var current = selected
        val views = mutableListOf<TextView>()
        fun paint() = views.forEachIndexed { i, v ->
            val on = options[i].first == current
            val (fill, ink) = tone?.invoke(options[i].first) ?: (Color.WHITE to Ui.TEXT)
            v.setTextColor(if (on) ink else Ui.MUTED)
            v.typeface = if (on) Ui.BOLD else Ui.MEDIUM
            v.background = if (on) Ui.rounded(a, fill, 10) else null
            v.elevation = if (on && tone == null) a.dp(1).toFloat() else 0f
            v.isSelected = on
        }
        options.forEach { (value, text) ->
            val v = TextView(a).apply {
                this.text = text
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(a.dp(11), a.dp(7), a.dp(11), a.dp(7))
                setOnClickListener {
                    if (value == current) return@setOnClickListener
                    current = value
                    paint()
                    onSelect(value)
                }
            }
            views += v
            row.addView(v, LinearLayout.LayoutParams(if (stretch) 0 else -2, -2, if (stretch) 1f else 0f))
        }
        paint()
        return row
    }

    private fun itemRow(text: String, onDelete: () -> Unit) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.dp(14), a.dp(2), a.dp(4), a.dp(2))
        background = Ui.rounded(a, Ui.CHIP, 14)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, a.dp(3), 0, a.dp(3)) }
        addView(TextView(a).apply { this.text = text; textSize = 15f; setTextColor(Ui.TEXT) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(a).apply {
            this.text = "✕"
            textSize = 16f
            setTextColor(Ui.RED)
            gravity = Gravity.CENTER
            contentDescription = "מחק"
            setOnClickListener { onDelete() }
        }, LinearLayout.LayoutParams(a.dp(44), a.dp(42)))
    }

    private fun pickOneApp(done: (String) -> Unit) {
        if (apps.isEmpty()) return typeApp(done)
        AlertDialog.Builder(a)
            .setTitle("בחר אפליקציה")
            .setItems((apps + "✎ הקלד שם אחר").toTypedArray()) { _, i -> if (i < apps.size) done(apps[i]) else typeApp(done) }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun typeApp(done: (String) -> Unit) {
        val field = EditText(a).apply { hint = "שם האפליקציה, למשל YouTube" }
        AlertDialog.Builder(a)
            .setTitle("שם האפליקציה")
            .setView(FrameLayout(a).apply { setPadding(a.dp(20), a.dp(8), a.dp(20), 0); addView(field) })
            .setPositiveButton("הוסף") { _, _ -> field.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun pickApps() {
        if (apps.isEmpty()) return typeApp { app -> change({ it.copy(blockedApps = it.blockedApps + app) }, redraw = true) }
        val blocked = draft.policy.blockedApps.map { it.lowercase() }.toSet()
        val checked = BooleanArray(apps.size) { apps[it].lowercase() in blocked }
        AlertDialog.Builder(a)
            .setTitle("סמן אפליקציות לחסימה")
            .setMultiChoiceItems(apps.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("שמור") { _, _ ->
                val chosen = apps.filterIndexed { i, _ -> checked[i] }
                val kept = draft.policy.blockedApps.filter { b -> apps.none { it.equals(b, true) } }
                change({ it.copy(blockedApps = kept + chosen) }, redraw = true)
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun sampleBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(480, 160, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, 480f, 160f, Paint().apply {
            shader = LinearGradient(0f, 0f, 480f, 160f, 0xFFFB7185.toInt(), 0xFFF59E0B.toInt(), Shader.TileMode.CLAMP)
        })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF1E3A8A.toInt(); c.drawCircle(110f, 80f, 55f, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawRect(220f, 40f, 420f, 70f, p)
        p.color = 0xFF14532D.toInt(); c.drawRect(220f, 95f, 360f, 120f, p)
        return bmp
    }

    companion object {
        fun minutesText(min: Int) = when {
            min < 60 -> "$min דק׳"
            min % 60 == 0 -> if (min == 60) "שעה" else if (min == 120) "שעתיים" else "${min / 60} שעות"
            else -> "${min / 60}:${"%02d".format(min % 60)} שע׳"
        }

        fun shortMinutes(min: Int) = if (min < 60) "${min}ד׳" else if (min % 60 == 0) "${min / 60}ש׳" else "${min / 60}.5ש׳"

        fun cleanDomain(s: String) = s.lowercase().trim()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('/')

        /** Quick-setup presets: key, label, how they change the rules (lists stay as they are). */
        val PRESETS: List<Triple<String, String, (Policy) -> Policy>> = listOf(
            Triple("kids", "ילדים") { p: Policy ->
                p.copy(sensitivity = "strict", textEverywhere = true, categories = Policy.CATEGORY_LABELS.keys.associateWith { Action.BLOCK })
            },
            Triple("recommended", "מומלץ") { p: Policy ->
                p.copy(sensitivity = "balanced", textEverywhere = false, categories = Policy.DEFAULT.categories)
            },
            Triple("minimal", "מינימלי") { p: Policy ->
                p.copy(
                    sensitivity = "relaxed",
                    textEverywhere = false,
                    categories = Policy.CATEGORY_LABELS.keys.associateWith { k ->
                        when (k) {
                            "nudity" -> Action.BLOCK
                            "sexual_suggestive", "immodest_ads" -> Action.BLUR
                            else -> Action.ALLOW
                        }
                    },
                )
            },
        )
    }
}
