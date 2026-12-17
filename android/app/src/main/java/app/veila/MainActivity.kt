package app.veila

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import app.veila.Ui.body
import app.veila.Ui.button
import app.veila.Ui.card
import app.veila.Ui.column
import app.veila.Ui.dp
import app.veila.Ui.input
import app.veila.Ui.title

/**
 * Veila's home and settings screen. Everything is configured with switches and
 * sliders and stays on the phone: no account, no AI, no internet needed.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var statusHelp: TextView
    private lateinit var enableButton: View
    private lateinit var counter: TextView
    private var unlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        build()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        // A managed phone fetches the parent's latest settings whenever the screen opens.
        if (PolicyStore.isManaged(this)) {
            val before = PolicyStore.prefs(this).getInt(PolicyStore.KEY_REMOTE_VERSION, 0)
            Thread {
                val ok = runCatching { RemoteSync.sync(this) }.isSuccess
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    val after = PolicyStore.prefs(this).getInt(PolicyStore.KEY_REMOTE_VERSION, 0)
                    if (!PolicyStore.isManaged(this) || (ok && after != before)) build()
                }
            }.start()
        }
    }

    override fun onPause() {
        super.onPause()
        unlocked = false
    }

    private fun build() {
        val p = PolicyStore.load(this)
        val root = column()
        root.addView(header())

        root.addView(statusCard())
        root.addView(parentCard())
        root.addView(presetCard(p))
        root.addView(categoriesCard(p))
        root.addView(timeCard(p))
        root.addView(wordsCard())
        root.addView(sitesCard())
        root.addView(appsCard())
        root.addView(sensitivityCard(p))
        root.addView(blurCard())
        root.addView(speedCard())
        root.addView(modeCard(p))
        root.addView(toolsCard())

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(root)
        })
        refreshStatus()
    }

    private fun header() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(8))
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.veila_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(12) })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(title("Veila", 28f))
            addView(body("מה שלא רצית לראות, פשוט לא מופיע.", size = 13f).apply { setPadding(0, 0, 0, 0) })
        })
    }

    // ---------------------------------------------------------------- status

    private fun statusCard() = card().apply {
        status = title("", 18f)
        statusHelp = body("")
        addView(status)
        addView(statusHelp)
        enableButton = button("הפעל את Veila") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        addView(enableButton)
        addView(button("המתג אפור? פתח את פרטי האפליקציה", primary = false) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        counter = body("")
        addView(counter)
    }

    private fun refreshStatus() {
        if (!::status.isInitialized) return
        val on = VeilaAccessibilityService.running
        status.text = if (on) "● Veila פעילה" else "○ Veila כבויה"
        status.setTextColor(if (on) Ui.LIME else Ui.RED)
        statusHelp.text = if (on) {
            "המסך נבדק בזמן אמת. הכל קורה בתוך הטלפון, ושום דבר לא נשלח החוצה."
        } else {
            "כדי ש-Veila תוכל לראות את המסך ולטשטש תוכן, צריך להפעיל אותה בהגדרות הנגישות:\n" +
                "1. לחץ על הכפתור למטה ← אפליקציות מותקנות ← Veila ← הפעל.\n" +
                "2. אם המתג אפור (\"הגדרה מוגבלת\"): פתח את פרטי האפליקציה ← ⋮ למעלה ← \"אפשר הגדרות מוגבלות\", וחזור לשלב 1."
        }
        enableButton.visibility = if (on) View.GONE else View.VISIBLE
        counter.text = "תכנים שהוסתרו עד עכשיו: ${PolicyStore.prefs(this).getInt(PolicyStore.KEY_BLOCKED_COUNT, 0)}" +
            "\nזמן מסך היום: ${minutesText(UsageTracker.total(this, setOf(packageName, "com.android.systemui")) / 60)}"
    }

    // ---------------------------------------------------------------- parent connection

    private fun parentCard() = card().apply {
        val prefs = PolicyStore.prefs(this@MainActivity)
        addView(title("👨‍👩‍👧 שליטת הורים מרחוק", 18f))
        if (!PolicyStore.isManaged(this@MainActivity)) {
            addView(body("ההורה פותח באתר של Veila (בטלפון או במחשב) את \"לוח ההורים\", לוחץ \"הוסף מכשיר\" ומקבל קוד. מקלידים את הקוד כאן, ומאותו רגע ההורה קובע מרחוק את כל ההגדרות, השעות והמגבלות, ורואה את זמן המסך."))
            addView(button("חבר את המכשיר הזה להורה") { askPairCode() })
            addView(body("נשלחים רק הגדרות וזמני שימוש. תמונות ותוכן המסך נבדקים בטלפון ולא נשלחים לשום מקום.", size = 12f))
        } else {
            val last = prefs.getLong(PolicyStore.KEY_LAST_SYNC, 0)
            val ago = if (last == 0L) "עוד לא" else "לפני ${minutesText(((System.currentTimeMillis() - last) / 60_000).toInt())}"
            addView(body("● המכשיר \"${prefs.getString(PolicyStore.KEY_DEVICE_NAME, "")}\" מנוהל על ידי ההורה. ההגדרות כאן לקריאה בלבד.", Ui.LIME))
            addView(body("סנכרון אחרון: $ago. הגדרות חדשות מגיעות תוך כמה דקות.", size = 13f))
            addView(button("סנכרן עכשיו", primary = false) {
                Thread {
                    val r = runCatching { RemoteSync.sync(this@MainActivity) }
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, if (r.isSuccess) "עודכן" else "אין חיבור: ${r.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                        build()
                    }
                }.start()
            })
            addView(button("נתק מההורה", primary = false) {
                pinCheck {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("לנתק את המכשיר?")
                        .setMessage("ההגדרות הנוכחיות יישארו, אבל ההורה לא יוכל לשנות אותן מרחוק.")
                        .setPositiveButton("נתק") { _, _ -> RemoteSync.unpairLocally(this@MainActivity); build() }
                        .setNegativeButton("ביטול", null)
                        .show()
                }
            })
        }
    }

    private fun askPairCode() {
        val code = input("הקוד מלוח ההורים, למשל K7M2Q9TX").apply { isAllCaps = true }
        val name = input("שם המכשיר, למשל: הטלפון של נועה").apply { setText(android.os.Build.MODEL) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(code)
            addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(8)))
            addView(name)
        }
        AlertDialog.Builder(this)
            .setTitle("חיבור להורה")
            .setView(box)
            .setPositiveButton("חבר") { _, _ ->
                val c = code.text.toString().replace("-", "").replace(" ", "")
                val n = name.text.toString().trim().ifEmpty { android.os.Build.MODEL }
                Toast.makeText(this, "מתחבר…", Toast.LENGTH_SHORT).show()
                Thread {
                    val r = runCatching { RemoteSync.pair(this, c, n) }
                    runOnUiThread {
                        Toast.makeText(this, if (r.isSuccess) "מחובר! ההורה מנהל עכשיו את המכשיר" else "לא הצליח: ${r.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                        build()
                    }
                }.start()
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    // ---------------------------------------------------------------- screen time

    private fun timeCard(p: Policy) = card().apply {
        addView(title("⏰ זמן מסך ושעות", 18f))
        addView(body("שיחות טלפון, מסך הבית ואפליקציות ש\"תמיד מותרות\" עובדים תמיד."))

        // Bedtime
        val bt = p.bedtime
        addView(android.widget.Switch(this@MainActivity).apply {
            text = "🌙 זמן מנוחה (המכשיר נעול בשעות האלה)"
            setTextColor(Ui.TEXT)
            textSize = 15f
            isChecked = bt.enabled
            setPadding(0, dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, on ->
                guarded { PolicyStore.update(this@MainActivity) { it.copy(bedtime = it.bedtime.copy(enabled = on)) } }
            }
        })
        val times = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
        fun timeButton(label: String, minutes: Int, set: (Bedtime, Int) -> Bedtime) =
            button("$label ${Bedtime.fmt(minutes)}", primary = false) {
                guarded {
                    android.app.TimePickerDialog(this@MainActivity, { _, h, m ->
                        PolicyStore.update(this@MainActivity) { it.copy(bedtime = set(it.bedtime, h * 60 + m)) }
                        build()
                    }, minutes / 60, minutes % 60, true).show()
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } }
        times.addView(timeButton("מ-", bt.start) { b, v -> b.copy(start = v) })
        times.addView(timeButton("עד", bt.end) { b, v -> b.copy(end = v) })
        addView(times)
        val dayNames = listOf("א", "ב", "ג", "ד", "ה", "ו", "ש")
        val days = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
        dayNames.forEachIndexed { i, n ->
            val day = i + 1
            val on = day in bt.days
            days.addView(TextView(this@MainActivity).apply {
                text = n
                gravity = Gravity.CENTER
                textSize = 14f
                setTextColor(if (on) Color.rgb(11, 15, 5) else Ui.MUTED)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (on) Ui.LIME else Color.rgb(24, 28, 31))
                }
                setOnClickListener {
                    guarded {
                        PolicyStore.update(this@MainActivity) {
                            val d = if (day in it.bedtime.days) it.bedtime.days - day else it.bedtime.days + day
                            it.copy(bedtime = it.bedtime.copy(days = d))
                        }
                        build()
                    }
                }
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) })
        }
        addView(days)
        addView(body("הימים שבהם זמן המנוחה מתחיל (למשל ש׳ 22:00 עד 07:00 כולל גם את בוקר יום א׳).", size = 12f))

        // Daily limit
        addView(body("מגבלה יומית לכל המכשיר", Ui.TEXT).apply { setPadding(0, dp(14), 0, dp(2)) })
        val limits = listOf(0, 30, 60, 90, 120, 180, 240)
        addView(segmented(limits.map { it to if (it == 0) "ללא" else shortMinutes(it) },
            p.dailyLimitMin.takeIf { it in limits } ?: 0, stretch = true) { chosen ->
            guarded { PolicyStore.update(this@MainActivity) { it.copy(dailyLimitMin = chosen) } }
        })

        // Per-app limits
        addView(body("מגבלה לאפליקציה", Ui.TEXT).apply { setPadding(0, dp(14), 0, dp(2)) })
        val appLimitsBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        fun refreshLimits() {
            appLimitsBox.removeAllViews()
            val cur = PolicyStore.load(this@MainActivity).appLimits
            if (cur.isEmpty()) appLimitsBox.addView(body("אין מגבלות לאפליקציות.", size = 13f))
            cur.forEach { (app, min) ->
                appLimitsBox.addView(itemRow("$app · ${minutesText(min)} ביום") {
                    guarded {
                        PolicyStore.update(this@MainActivity) { it.copy(appLimits = it.appLimits - app) }
                        refreshLimits()
                    }
                })
            }
        }
        refreshLimits()
        addView(button("➕ הוסף מגבלה לאפליקציה", primary = false) {
            guarded {
                pickOneApp { app ->
                    val options = listOf(15, 30, 45, 60, 90, 120, 180)
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("כמה זמן ביום ל-$app?")
                        .setItems(options.map(::minutesText).toTypedArray()) { _, i ->
                            PolicyStore.update(this@MainActivity) { it.copy(appLimits = it.appLimits + (app to options[i])) }
                            refreshLimits()
                        }
                        .show()
                }
            }
        })
        addView(appLimitsBox)

        // Always allowed
        addView(body("תמיד מותרות (גם בזמן מנוחה ואחרי שנגמר הזמן)", Ui.TEXT).apply { setPadding(0, dp(14), 0, dp(2)) })
        val allowed = itemsView(
            emptyText = "רק שיחות ומסך הבית.",
            get = { it.alwaysAllowedApps },
            set = { pol, list -> pol.copy(alwaysAllowedApps = list) },
        )
        addView(button("➕ הוסף אפליקציה מותרת", primary = false) {
            guarded {
                pickOneApp { app ->
                    PolicyStore.update(this@MainActivity) {
                        if (it.alwaysAllowedApps.any { a -> a.equals(app, true) }) it
                        else it.copy(alwaysAllowedApps = it.alwaysAllowedApps + app)
                    }
                    allowed.second()
                }
            }
        })
        addView(allowed.first)

        // Today's usage
        val usage = UsageTracker.snapshot(this@MainActivity)
            .filterKeys { it != packageName && it != "com.android.systemui" }
            .entries.sortedByDescending { it.value }.take(5)
        if (usage.isNotEmpty()) {
            addView(body("השימוש היום", Ui.TEXT).apply { setPadding(0, dp(14), 0, dp(2)) })
            usage.forEach { (pkg, secs) -> addView(body("${appName(pkg)}: ${minutesText(secs / 60)}", size = 13f)) }
        }
    }

    private fun appName(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun launcherApps(): List<String> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() }
            .distinct()
            .sortedBy { it.lowercase() }
    }

    private fun pickOneApp(done: (String) -> Unit) {
        val apps = launcherApps()
        AlertDialog.Builder(this)
            .setTitle("בחר אפליקציה")
            .setItems(apps.toTypedArray()) { _, i -> done(apps[i]) }
            .setNegativeButton("ביטול", null)
            .show()
    }

    // ---------------------------------------------------------------- quick setup

    private var presetCard: LinearLayout? = null

    /** Redraws the quick-setup card so it shows which preset (if any) the rules now match. */
    private fun refreshPreset() {
        val c = presetCard ?: return
        c.removeAllViews()
        fillPreset(c, PolicyStore.load(this))
    }

    private fun presetCard(p: Policy) = card().also { presetCard = it; fillPreset(it, p) }

    private fun fillPreset(c: LinearLayout, p: Policy) = c.apply {
        addView(title("הגדרה מהירה", 18f))
        addView(body("בחר נקודת התחלה. אחר כך אפשר לשנות כל דבר למטה. הרשימות שלך (מילים, אתרים, אפליקציות) לא נמחקות."))
        val current = PRESETS.firstOrNull { (_, _, make) -> make(p).sameRules(p) }?.first ?: "custom"
        addView(segmented(PRESETS.map { it.first to it.second }, current, stretch = true) { chosen ->
            guarded {
                val make = PRESETS.first { it.first == chosen }.third
                PolicyStore.update(this@MainActivity, make)
                Toast.makeText(this@MainActivity, "ההגדרות עודכנו", Toast.LENGTH_SHORT).show()
                build()
            }
        })
        addView(body(
            when (current) {
                "kids" -> "ילדים: הכל חסום, רגישות מחמירה, ומילים נחסמות בכל מקום."
                "recommended" -> "מומלץ: עירום, הימורים ופגיעה עצמית נחסמים. תוכן חושפני, פרסומות לא צנועות ודם מטושטשים."
                "minimal" -> "מינימלי: רק עירום ותוכן חושפני ברור. שאר הדברים מותרים."
                else -> "מותאם אישית: שינית הגדרות בעצמך."
            },
            size = 12f,
        ))
    }

    // ---------------------------------------------------------------- categories

    private fun categoriesCard(p: Policy) = card().apply {
        addView(title("מה לחסום", 18f))
        addView(body("לכל סוג תוכן: חסימה, טשטוש או מותר. תמונות נבדקות בבינה מלאכותית בתוך הטלפון, ושאר הסוגים לפי מילים."))
        val options = listOf(Action.BLOCK to "חסום", Action.BLUR to "טשטש", Action.ALLOW to "מותר")
        for ((key, label) in Policy.CATEGORY_LABELS) {
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            row.addView(TextView(this@MainActivity).apply {
                text = label + if (key in IMAGE_CATEGORIES) "  🖼" else ""
                setTextColor(Ui.TEXT)
                textSize = 15f
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(segmented(options, p.action(key)) { chosen ->
                guarded {
                    PolicyStore.update(this@MainActivity) { it.copy(categories = it.categories + (key to chosen)) }
                    refreshPreset()
                }
            })
            addView(row)
        }
        addView(body("🖼 = מזוהה גם בתמונות ובסרטונים (עירום, תוכן חושפני, נשק, אלכוהול, מכונות מזל). כל השאר מזוהה לפי מילים, ורק בתוך פרסומות (ליד \"ממומן\" / \"Sponsored\").", size = 12f))
        addView(android.widget.Switch(this@MainActivity).apply {
            text = "חסום מילים גם מחוץ לפרסומות (מחמיר, לילדים)"
            setTextColor(Ui.TEXT)
            isChecked = p.textEverywhere
            setPadding(0, dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, on ->
                guarded {
                    PolicyStore.update(this@MainActivity) { it.copy(textEverywhere = on) }
                    refreshPreset()
                }
            }
        })
        addView(body("כבוי: מיילים, חיפושים והודעות לא יוסתרו בגלל מילה. מילים שהוספת בעצמך נחסמות בכל מקום.", size = 12f))
    }

    // ---------------------------------------------------------------- sensitivity

    private fun sensitivityCard(p: Policy) = card().apply {
        addView(title("רגישות הזיהוי", 18f))
        addView(body("כמה בטוח צריך להיות המודל לפני שהוא מסתיר תמונה."))
        val options = listOf("strict" to "מחמירה", "balanced" to "מאוזנת", "relaxed" to "מקלה")
        val hint = body("")
        fun explain(k: String) {
            hint.text = when (k) {
                "strict" -> "מסתיר גם מקרים גבוליים. מתאים לילדים. לפעמים יסתיר גם תמונות תקינות."
                "relaxed" -> "מסתיר רק תוכן ברור. כמעט בלי טעויות, אבל יפספס מקרים גבוליים."
                else -> "איזון בין הגנה לבין מעט טעויות. מומלץ לרוב המשתמשים."
            }
        }
        explain(p.sensitivity)
        addView(segmented(options, p.sensitivity, stretch = true) { chosen ->
            guarded {
                PolicyStore.update(this@MainActivity) { it.copy(sensitivity = chosen) }
                explain(chosen)
                refreshPreset()
            }
        })
        addView(hint)
    }

    // ---------------------------------------------------------------- blur strength

    private fun blurCard() = card().apply {
        addView(title("עוצמת הטשטוש", 18f))
        val label = body("")
        val preview = ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.FIT_XY }
        val tint = View(this@MainActivity)
        val frame = FrameLayout(this@MainActivity).apply {
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat() }
            clipToOutline = true
            addView(preview, FrameLayout.LayoutParams(-1, -1))
            addView(tint, FrameLayout.LayoutParams(-1, -1))
            addView(TextView(this@MainActivity).apply {
                text = "🛡 VEILA"
                setTextColor(Ui.LIME)
                paint.isFakeBoldText = true
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val sample = sampleBitmap()
        fun render(v: Int) {
            label.text = when {
                v >= 100 -> "מקסימום: התוכן מוסתר לגמרי"
                v >= 70 -> "חזק ($v%)"
                v >= 35 -> "בינוני ($v%)"
                else -> "עדין ($v%): רואים צבעים וצורות כלליות"
            }
            if (v >= 100) {
                preview.setImageDrawable(null)
                tint.setBackgroundColor(Ui.BG)
            } else {
                val f = 12 + v * 78 / 100
                preview.setImageBitmap(
                    Bitmap.createScaledBitmap(sample, maxOf(2, sample.width / f), maxOf(2, sample.height / f), true),
                )
                tint.setBackgroundColor(Color.argb(VeilOverlay.tintAlpha(v), 7, 9, 10))
            }
        }
        val current = PolicyStore.blurStrength(this@MainActivity)
        render(current)
        addView(frame, LinearLayout.LayoutParams(-1, dp(120)).apply { setMargins(0, dp(8), 0, dp(4)) })
        addView(label)
        addView(SeekBar(this@MainActivity).apply {
            max = 100
            progress = current
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) = render(v)
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    guarded(onDenied = { s.progress = PolicyStore.blurStrength(this@MainActivity) }) {
                        PolicyStore.prefs(this@MainActivity).edit().putInt(PolicyStore.KEY_BLUR, s.progress).apply()
                    }
                }
            })
        })
        addView(rangeLabels("עדין", "מקסימום"))
    }

    // ---------------------------------------------------------------- speed

    private fun speedCard() = card().apply {
        addView(title("מהירות תגובה", 18f))
        val label = body("")
        val names = listOf(
            "חיסכון בסוללה: בדיקה כל 4 שניות, עד 4 תמונות בכל פעם",
            "רגיל: בדיקה כל 1.8 שניות, עד 7 תמונות. מומלץ",
            "מהיר: בדיקה כל 0.9 שניות, עד 10 תמונות",
            "מקסימלי: בדיקה כל חצי שנייה, עד 14 תמונות. צורך יותר סוללה",
        )
        val current = PolicyStore.speed(this@MainActivity)
        label.text = names[current]
        addView(label)
        addView(SeekBar(this@MainActivity).apply {
            max = 3
            progress = current
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { label.text = names[v] }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    guarded(onDenied = { s.progress = PolicyStore.speed(this@MainActivity) }) {
                        PolicyStore.prefs(this@MainActivity).edit().putInt(PolicyStore.KEY_SPEED, s.progress).apply()
                    }
                }
            })
        })
        addView(rangeLabels("חיסכון", "מקסימום"))
        addView(body("בכל רמה, שינוי במסך (גלילה, מעבר דף) נבדק מיד. המהירות קובעת כמה מהר נבדקים סרטונים ותוכן שמתחלף לבד.", size = 12f))
    }

    // ---------------------------------------------------------------- words, sites, apps

    private fun wordsCard() = card().apply {
        addView(title("מילים חסומות", 18f))
        addView(body("מילה שתוסיף כאן תוסתר בכל מקום שהיא מופיעה, גם בצורות ארוכות יותר (\"הימור\" תופס גם \"הימורים\"). מה שאתה מקליד בעצמך לא מוסתר."))
        addView(listEditor(
            hintText = "הקלד מילה או ביטוי",
            emptyText = "עוד לא הוספת מילים.",
            get = { it.blockedKeywords },
            set = { p, items -> p.copy(blockedKeywords = items) },
            normalize = { it.trim() },
        ))
    }

    private fun sitesCard() = card().apply {
        addView(title("אתרים חסומים", 18f))
        addView(body("כשהאתר נפתח בדפדפן, כל המסך מוסתר. אתר חוסם גם את כל תתי-האתרים שלו."))
        addView(listEditor(
            hintText = "למשל: tiktok.com",
            emptyText = "אין אתרים חסומים.",
            get = { it.blockedDomains },
            set = { p, items -> p.copy(blockedDomains = items) },
            normalize = ::cleanDomain,
            type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        ))
    }

    private fun appsCard() = card().apply {
        addView(title("אפליקציות חסומות", 18f))
        addView(body("כשהאפליקציה נפתחת, כל המסך מוסתר ואפשר רק לחזור למסך הבית."))
        lateinit var refresh: () -> Unit
        addView(button("➕ בחר אפליקציות", primary = false) { guarded { pickApps { refresh() } } })
        val items = itemsView(
            emptyText = "אין אפליקציות חסומות.",
            get = { it.blockedApps },
            set = { p, list -> p.copy(blockedApps = list) },
        )
        refresh = items.second
        addView(items.first)
    }

    /** An input with an "add" button and the current items, each with a ✕ to delete it. */
    private fun listEditor(
        hintText: String,
        emptyText: String,
        get: (Policy) -> List<String>,
        set: (Policy, List<String>) -> Policy,
        normalize: (String) -> String,
        type: Int = InputType.TYPE_CLASS_TEXT,
    ) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val (itemsBox, refresh) = itemsView(emptyText, get, set)
        val field = input(hintText, type).apply { imeOptions = EditorInfo.IME_ACTION_DONE }
        fun add() {
            val words = field.text.split(',', '\n').map(normalize).filter { it.isNotBlank() }
            if (words.isEmpty()) return
            guarded {
                val current = get(PolicyStore.load(this@MainActivity))
                val fresh = words.filter { w -> current.none { it.equals(w, ignoreCase = true) } }.distinct()
                if (fresh.isEmpty()) {
                    Toast.makeText(this@MainActivity, "כבר ברשימה", Toast.LENGTH_SHORT).show()
                } else {
                    PolicyStore.update(this@MainActivity) { set(it, current + fresh) }
                    refresh()
                }
                field.setText("")
            }
        }
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { add(); true } else false
        }
        val row = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
            addView(field, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("הוסף") { add() }.apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
                setPadding(dp(18), 0, dp(18), 0)
            })
        }
        addView(row)
        addView(itemsBox)
    }

    /** The current items of a list, one row each with a ✕ button. Returns the view and a refresh function. */
    private fun itemsView(
        emptyText: String,
        get: (Policy) -> List<String>,
        set: (Policy, List<String>) -> Policy,
    ): Pair<LinearLayout, () -> Unit> {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var refresh: () -> Unit
        refresh = {
            box.removeAllViews()
            val items = get(PolicyStore.load(this))
            if (items.isEmpty()) box.addView(body(emptyText, size = 13f))
            items.forEach { item ->
                box.addView(itemRow(item) {
                    guarded {
                        PolicyStore.update(this) { p -> set(p, get(p).filterNot { it == item }) }
                        refresh()
                    }
                })
            }
        }
        refresh()
        return box to refresh
    }

    /** One list row: the text and a red ✕ that calls [onDelete]. */
    private fun itemRow(text: String, onDelete: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(4), dp(4), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.rgb(24, 28, 31))
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(3), 0, dp(3)) }
        addView(TextView(this@MainActivity).apply {
            this.text = text
            textSize = 15f
            setTextColor(Ui.TEXT)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(this@MainActivity).apply {
            this.text = "✕"
            textSize = 18f
            setTextColor(Ui.RED)
            gravity = Gravity.CENTER
            contentDescription = "מחק"
            setOnClickListener { onDelete() }
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
    }

    private fun minutesText(min: Int) = when {
        min < 60 -> "$min דק׳"
        min % 60 == 0 -> if (min == 60) "שעה" else if (min == 120) "שעתיים" else "${min / 60} שעות"
        else -> "${min / 60}:${"%02d".format(min % 60)} שע׳"
    }

    private fun shortMinutes(min: Int) = if (min < 60) "${min}ד׳" else if (min % 60 == 0) "${min / 60}ש׳" else "${min / 60}.5ש׳"

    private fun pickApps(done: () -> Unit) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() }
            .distinct()
            .sortedBy { it.lowercase() }
        val blocked = PolicyStore.load(this).blockedApps.map { it.lowercase() }.toSet()
        val checked = BooleanArray(apps.size) { apps[it].lowercase() in blocked }
        AlertDialog.Builder(this)
            .setTitle("סמן אפליקציות לחסימה")
            .setMultiChoiceItems(apps.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("שמור") { _, _ ->
                val chosen = apps.filterIndexed { i, _ -> checked[i] }
                // Keep names that are not installed right now (e.g. added earlier).
                val kept = PolicyStore.load(this).blockedApps.filter { b -> apps.none { it.equals(b, true) } }
                PolicyStore.update(this@MainActivity) { it.copy(blockedApps = kept + chosen) }
                done()
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun cleanDomain(s: String) = s.lowercase().trim()
        .removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('/')

    // ---------------------------------------------------------------- mode & message

    private fun modeCard(p: Policy) = card().apply {
        addView(title("מצב והודעת חסימה", 18f))
        addView(segmented(listOf("self" to "שמירה עצמית", "parent" to "הורים"), p.mode, stretch = true) { chosen ->
            guarded {
                PolicyStore.update(this@MainActivity) {
                    val msg = when {
                        chosen == "parent" && it.blockMessageHe == Policy.DEFAULT.blockMessageHe -> PARENT_MESSAGE
                        chosen == "self" && it.blockMessageHe == PARENT_MESSAGE -> Policy.DEFAULT.blockMessageHe
                        else -> it.blockMessageHe
                    }
                    it.copy(mode = chosen, blockMessageHe = msg)
                }
                build()
            }
        })
        val msg = body("ההודעה על הטשטוש: \"${p.blockMessageHe}\"", Ui.TEXT)
        addView(msg)
        addView(button("שנה את ההודעה", primary = false) {
            guarded {
                val field = EditText(this@MainActivity).apply { setText(PolicyStore.load(this@MainActivity).blockMessageHe) }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("הודעת החסימה")
                    .setView(FrameLayout(this@MainActivity).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) })
                    .setPositiveButton("שמור") { _, _ ->
                        val text = field.text.toString().trim().ifEmpty { Policy.DEFAULT.blockMessageHe }
                        PolicyStore.update(this@MainActivity) { it.copy(blockMessageHe = text) }
                        msg.text = "ההודעה על הטשטוש: \"$text\""
                    }
                    .setNegativeButton("ביטול", null)
                    .show()
            }
        })
    }

    // ---------------------------------------------------------------- tools

    private fun toolsCard() = card().apply {
        addView(title("כלים", 18f))
        addView(button("בדיקת מערכת", primary = false) {
            startActivity(Intent(this@MainActivity, TestActivity::class.java))
        })
        addView(button("נעילת הגדרות בקוד", primary = false) { guarded { setPin() } })
        addView(button("איפוס להגדרות ברירת מחדל", primary = false) {
            guarded {
                PolicyStore.save(this@MainActivity, Policy.DEFAULT)
                PolicyStore.prefs(this@MainActivity).edit().remove(PolicyStore.KEY_BLUR).remove(PolicyStore.KEY_SPEED).apply()
                build()
            }
        })
    }

    // ---------------------------------------------------------------- widgets

    /** A row of pill buttons; exactly one is selected. */
    private fun <T> segmented(
        options: List<Pair<T, String>>,
        selected: T,
        stretch: Boolean = false,
        onSelect: (T) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        var current = selected
        val views = mutableListOf<TextView>()
        fun paint() = views.forEachIndexed { i, v ->
            val on = options[i].first == current
            v.setTextColor(if (on) Color.rgb(11, 15, 5) else Ui.MUTED)
            v.background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(if (on) Ui.LIME else Color.rgb(24, 28, 31))
                setStroke(dp(1), if (on) Ui.LIME else Ui.LINE)
            }
        }
        options.forEach { (value, text) ->
            val v = TextView(this).apply {
                this.text = text
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(7), dp(12), dp(7))
                setOnClickListener {
                    if (value == current) return@setOnClickListener
                    // If a PIN is refused, guarded() rebuilds the screen from the stored values.
                    current = value
                    paint()
                    onSelect(value)
                }
            }
            views += v
            row.addView(v, LinearLayout.LayoutParams(if (stretch) 0 else -2, -2, if (stretch) 1f else 0f).apply {
                setMargins(dp(3), dp(4), dp(3), dp(4))
            })
        }
        paint()
        return row
    }

    private fun rangeLabels(start: String, end: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(body(start, size = 12f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(body(end, size = 12f).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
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

    // ---------------------------------------------------------------- parent PIN

    private fun hasPin() = !PolicyStore.prefs(this).getString(PolicyStore.KEY_PIN, null).isNullOrEmpty()

    /** Runs [action] if no PIN is set or the right PIN is entered (once per visit). */
    private fun guarded(onDenied: () -> Unit = { build() }, action: () -> Unit) {
        if (PolicyStore.isManaged(this)) {
            Toast.makeText(this, "ההגדרות מנוהלות מהטלפון או המחשב של ההורה", Toast.LENGTH_LONG).show()
            onDenied()
            return
        }
        pinCheck(onDenied, action)
    }

    /** Asks for the parent PIN if one is set (once per visit). */
    private fun pinCheck(onDenied: () -> Unit = { build() }, action: () -> Unit) {
        if (!hasPin() || unlocked) { action(); return }
        val pin = PolicyStore.prefs(this).getString(PolicyStore.KEY_PIN, null)
        val field = pinField()
        AlertDialog.Builder(this)
            .setTitle("הקלד קוד הורים")
            .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) })
            .setPositiveButton("אישור") { _, _ ->
                if (field.text.toString() == pin) { unlocked = true; action() }
                else { Toast.makeText(this, "קוד שגוי", Toast.LENGTH_SHORT).show(); onDenied() }
            }
            .setNegativeButton("ביטול") { _, _ -> onDenied() }
            .setCancelable(false)
            .show()
    }

    private fun setPin() {
        val field = pinField()
        AlertDialog.Builder(this)
            .setTitle("קוד חדש (השאר ריק כדי לבטל נעילה)")
            .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) })
            .setPositiveButton("שמור") { _, _ ->
                PolicyStore.prefs(this).edit().putString(PolicyStore.KEY_PIN, field.text.toString()).apply()
                unlocked = true
                Toast.makeText(this, if (field.text.isEmpty()) "הנעילה בוטלה" else "הקוד נשמר", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun pinField() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    companion object {
        private val IMAGE_CATEGORIES = VeilaAccessibilityService.IMAGE_CATEGORIES
        private const val PARENT_MESSAGE = "התוכן הוסתר כי הוריך הגבילו תוכן זה"

        /** Quick-setup presets: key, label, how they change the rules (lists stay as they are). */
        val PRESETS: List<Triple<String, String, (Policy) -> Policy>> = listOf(
            Triple("kids", "ילדים") { p: Policy ->
                p.copy(
                    sensitivity = "strict",
                    textEverywhere = true,
                    categories = Policy.CATEGORY_LABELS.keys.associateWith { Action.BLOCK },
                )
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
