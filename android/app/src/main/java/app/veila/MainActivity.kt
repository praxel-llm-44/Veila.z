package app.veila

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.veila.SettingsEditor.Companion.minutesText
import app.veila.Ui.Kind
import app.veila.Ui.autofill
import app.veila.Ui.avatar
import app.veila.Ui.body
import app.veila.Ui.button
import app.veila.Ui.card
import app.veila.Ui.compact
import app.veila.Ui.column
import app.veila.Ui.dp
import app.veila.Ui.input
import app.veila.Ui.lightSystemBars
import app.veila.Ui.label
import app.veila.Ui.pill
import app.veila.Ui.pressable
import app.veila.Ui.row
import app.veila.Ui.space
import app.veila.Ui.title
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * The whole app is one activity that swaps screens:
 *  - not signed in: welcome, sign-up / sign-in, or "set up a child's device" with a code;
 *  - a parent: children, their devices, quick actions (lock, more time), settings, profile;
 *  - self mode: your own protection, where loosening it takes an hour;
 *  - a child's device: locked. Only a parent signing in here can change anything.
 */
class MainActivity : Activity() {

    private lateinit var frame: FrameLayout
    private val stack = ArrayDeque<() -> Unit>()
    private var me: JSONObject? = null
    private var pendingCode: String? = null
    private var pendingInvite: String? = null
    private var email = ""
    private var password = ""
    /** A parent signed in on this child's device; kept in memory only. */
    private var parentOnDevice: Account.Session? = null
    /** Or: the parent typed the parent code on this child's device (memory only). */
    private var parentPin: String? = null
    /** What the block screen asked the parent for: ("time" | "site" | "app" | "content", target). */
    private var askKind = ""
    private var askTarget = ""
    private var sentRequestId = ""
    private var parentName = ""
    private var visible = false
    private var nextContent: View? = null
    private var tab = "kids"
    private var authMode = "signup"
    private var setupType = ""
    private var presetChoice = "kids"
    private var askedNotifications = false
    /** Runs when leaving a screen (the settings screen saves what is left). */
    private var leaveHook: (() -> Unit)? = null
    /** Border of the yellow "warning" cards. */
    private val WARN_LINE = Color.rgb(240, 214, 150)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        frame = FrameLayout(this).apply { addView(AuroraView(this@MainActivity), FrameLayout.LayoutParams(-1, -1)) }
        setContentView(frame)
        lightSystemBars()
        readIntent(intent)
        route()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        route()
    }

    private fun readIntent(i: Intent?) {
        val data = i?.data ?: return
        if (data.scheme != "veila") return
        data.getQueryParameter("code")?.let { pendingCode = it }
        data.getQueryParameter("invite")?.let { pendingInvite = it }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (PolicyStore.isManaged(this)) {
            bg({ RemoteSync.sync(this) }, {
                if (PolicyStore.isChildDevice(this) && (parentOnDevice != null || parentPin != null) && !PolicyStore.parentUnlocked(this)) endParentMode()
                else if (PolicyStore.isChildDevice(this) && parentOnDevice == null && parentPin == null && !typing()) refreshCurrent()
                // Back from Android's "activate device admin" screen: show the new state.
                else if (PolicyStore.isChildDevice(this) && adminShown != VeilaAdmin.isActive(this) && !typing()) refreshCurrent()
                else if (!PolicyStore.isManaged(this)) route()
            }) {}
        } else if (stack.isNotEmpty() && !typing()) refreshCurrent()
    }

    /**
     * Something is being typed on this screen: don't redraw it on return. Samsung Pass pauses the
     * app for the fingerprint and then fills the fields; redrawing would throw that away.
     */
    private fun typing(): Boolean {
        val root = findViewById<ViewGroup>(android.R.id.content) ?: return false
        fun walk(v: View): Boolean = when (v) {
            is EditText -> v.isShown && (v.hasFocus() || !v.text.isNullOrEmpty())
            is ViewGroup -> (0 until v.childCount).any { walk(v.getChildAt(it)) }
            else -> false
        }
        return walk(root)
    }

    override fun onPause() {
        super.onPause()
        leaveHook?.invoke()
        visible = false
    }

    @Deprecated("Back navigation between screens")
    override fun onBackPressed() {
        leaveHook?.invoke(); leaveHook = null
        if (stack.size > 1) {
            stack.removeLast()
            present(back = true, render = stack.last())
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ================================================================ navigation

    /** Decides where the app starts. */
    private fun route() {
        stack.clear()
        when {
            PolicyStore.isChildDevice(this) -> {
                val parentHere = (parentOnDevice != null || parentPin != null) && PolicyStore.parentUnlocked(this)
                if (!parentHere) { parentOnDevice = null; parentPin = null }
                if (parentHere) go(::parentOnThisDevice) else go(::childLock)
                val i = intent
                if (i != null && (i.getBooleanExtra(EXTRA_ASK_PARENT, false) || i.getBooleanExtra(EXTRA_PARENT_LOGIN, false))) {
                    askKind = i.getStringExtra(EXTRA_REQUEST_KIND).orEmpty()
                    askTarget = i.getStringExtra(EXTRA_REQUEST_TARGET).orEmpty()
                    sentRequestId = ""
                    i.removeExtra(EXTRA_ASK_PARENT); i.removeExtra(EXTRA_PARENT_LOGIN)
                    if (!parentHere) go(::askParent)
                }
            }
            Account.signedIn(this) -> loadMe()
            pendingCode != null -> { go(::welcome); go(::childCode) }
            pendingInvite != null -> { authMode = "signup"; go(::welcome); go(::auth) }
            else -> go(::welcome)
        }
    }

    private fun go(render: () -> Unit) {
        stack.addLast(render)
        present(back = false, render = render)
    }

    private fun replace(render: () -> Unit) {
        stack.clear()
        go(render)
    }

    private fun refreshCurrent() = stack.lastOrNull()?.let { present(back = null, render = it) }

    /** Shows a screen with a soft slide-and-fade. [back] null = redraw in place. */
    private fun present(back: Boolean?, render: () -> Unit) {
        leaveHook?.invoke()
        leaveHook = null
        render()
        val content = nextContent ?: return
        nextContent = null
        while (frame.childCount > 1) frame.removeViewAt(1)
        frame.addView(content, FrameLayout.LayoutParams(-1, -1))
        if (back != null) {
            content.alpha = 0f
            content.translationX = dp(if (back) -28 else 28).toFloat()
            content.animate().alpha(1f).translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    /**
     * A scrolling screen. [bottom] is pinned under it (tab bar, save bar). Pads for the
     * status and navigation bars, since Android 15 draws apps edge to edge.
     */
    private fun screen(bottom: View? = null, build: LinearLayout.() -> Unit) {
        val col = column(20).apply { build() }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(col)
        }
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            if (bottom != null) addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                setMargins(dp(14), 0, dp(14), 0)
            })
        }
        // Android 15 draws apps under the status bar and the phone's own buttons: keep the
        // content and the tab bar clear of them, also on screens added after the app opened.
        fun fit(insets: WindowInsets) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            val nav = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            scroll.setPadding(0, bars.top, 0, bars.bottom + if (bottom != null) dp(92) else dp(12))
            (bottom?.layoutParams as? FrameLayout.LayoutParams)?.let { it.bottomMargin = nav.bottom + dp(10); bottom.layoutParams = it }
        }
        root.setOnApplyWindowInsetsListener { _, insets -> fit(insets); insets }
        window.decorView.rootWindowInsets?.let { fit(it) }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.rootWindowInsets?.let { fit(it) }; v.requestApplyInsets() }
            override fun onViewDetachedFromWindow(v: View) {}
        })
        nextContent = root
    }

    private fun loading(text: String = "") = screen {
        gravity = Gravity.CENTER
        minimumHeight = resources.displayMetrics.heightPixels - dp(80)
        addView(logo(84).also { pulse(it) })
        if (text.isNotEmpty()) addView(body(text).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) })
    }

    // ================================================================ async

    private fun <T> bg(work: () -> T, done: (T) -> Unit) = bg(work, done) { e -> toast(e.message ?: "משהו השתבש") }

    private fun <T> bg(work: () -> T, done: (T) -> Unit, failed: (Throwable) -> Unit) {
        Thread {
            val r = runCatching(work)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                // The screens share the process with the protection: a screen bug must not take it down.
                r.onSuccess { v -> try { done(v) } catch (t: Throwable) { android.util.Log.w("Veila", "screen update failed", t); toast("משהו השתבש. נסו שוב.") } }.onFailure { e ->
                    if (e is Account.ApiError && e.status == 401 && !Account.signedIn(this) && !PolicyStore.isChildDevice(this) && parentOnDevice == null && parentPin == null) {
                        toast("צריך להתחבר מחדש"); me = null; replace(::welcome)
                    } else try { failed(e) } catch (t: Throwable) { android.util.Log.w("Veila", "error screen failed", t) }
                }
            }
        }.start()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    /** Runs [work] while [button] shows a busy state. */
    private fun <T> busy(button: TextView, work: () -> T, done: (T) -> Unit) {
        val text = button.text
        button.isEnabled = false
        button.text = "רגע…"
        bg(work, { button.isEnabled = true; button.text = text; done(it) }) { e ->
            button.isEnabled = true; button.text = text; toast(e.message ?: "משהו השתבש")
        }
    }

    // ================================================================ welcome & auth

    private fun welcome() = screen {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(space(36))
        val l = logo(96)
        addView(l)
        l.scaleX = 0.6f; l.scaleY = 0.6f; l.alpha = 0f
        l.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).setInterpolator(android.view.animation.OvershootInterpolator(1.4f)).start()
        addView(title("Veila", 40f).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) })
        addView(body("מסך נקי. משפחה רגועה.", Ui.TEXT, 18f).apply { gravity = Gravity.CENTER })
        addView(space(24))
        listOf(
            "🧠" to "AI שמסתיר תוכן לא ראוי בתמונות ובסרטונים, בתוך המכשיר",
            "⏰" to "זמן מסך, שעות מנוחה ונעילה מרחוק",
            "👨‍👩‍👧" to "כל המשפחה בחשבון אחד, גם הורה שני",
        ).forEachIndexed { i, (icon, text) ->
            val r = row().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = Ui.rounded(this@MainActivity, Ui.PANEL, 18, 1, Ui.LINE)
                addView(TextView(this@MainActivity).apply { this.text = icon; textSize = 22f }, LinearLayout.LayoutParams(dp(42), -2))
                addView(body(text, Ui.TEXT, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
            }
            addView(r)
            rise(r, 200L + i * 90)
        }
        addView(space(20))
        addView(button("התחילו ניסיון חינם", Kind.PRIMARY) { authMode = "signup"; go(::auth) })
        addView(button("יש לי חשבון", Kind.SECONDARY) { authMode = "login"; go(::auth) })
        addView(body("30 ימים חינם · בלי כרטיס אשראי", size = 12f).apply { gravity = Gravity.CENTER })
        addView(divider("או"))
        addView(button("📱 הגדרת מכשיר ילד", Kind.GHOST) { go(::childCode) })
        addView(body("יש לך קוד מההורה? כאן מחברים את המכשיר הזה.", size = 12f).apply { gravity = Gravity.CENTER })
    }

    private fun auth() = screen {
        addView(backRow())
        addView(title(if (authMode == "signup") "יוצרים חשבון" else "ברוכים השבים", 30f))
        addView(body(if (authMode == "signup") "30 ימי ניסיון חינם. אחר כך תחליטו." else "התחברו עם האימייל והסיסמה שלכם."))
        addView(space(10))
        val name = input("השם שלך").autofill(View.AUTOFILL_HINT_NAME)
        if (authMode == "signup") { addView(label("שם")); addView(name) }
        addView(label("אימייל"))
        val mail = input("name@example.com", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).apply {
            setText(email); textDirection = View.TEXT_DIRECTION_LTR
        }.autofill(View.AUTOFILL_HINT_EMAIL_ADDRESS, View.AUTOFILL_HINT_USERNAME)
        addView(mail)
        addView(label("סיסמה"))
        val pw = input(if (authMode == "signup") "לפחות 8 תווים" else "הסיסמה שלך", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
            textDirection = View.TEXT_DIRECTION_LTR
        }.autofill(if (authMode == "signup") "newPassword" else View.AUTOFILL_HINT_PASSWORD)
        addView(pw)
        addView(space(8))
        lateinit var submit: TextView
        submit = button(if (authMode == "signup") "צור חשבון" else "התחבר", Kind.PRIMARY) {
            email = mail.text.toString().trim(); password = pw.text.toString()
            if (!email.contains("@")) return@button toast("האימייל לא תקין")
            if (authMode == "signup" && password.length < 8) return@button toast("סיסמה של 8 תווים לפחות")
            if (authMode == "signup") {
                busy(submit, { Account.signUp(this@MainActivity, email, password, name.text.toString().trim()) }) { signedIn ->
                    autofillDone(); if (signedIn) loadMe() else go(::checkEmail)
                }
            } else {
                busy(submit, { Account.signIn(this@MainActivity, email, password) }) { autofillDone(); loadMe() }
            }
        }
        addView(submit)
        addView(linkText(if (authMode == "signup") "כבר יש לי חשבון" else "אין לי חשבון, להרשמה") {
            authMode = if (authMode == "signup") "login" else "signup"; email = mail.text.toString(); refreshCurrent()
        })
        if (authMode == "login") addView(linkText("שכחתי סיסמה") {
            val m = mail.text.toString().trim()
            if (!m.contains("@")) return@linkText toast("הקלידו קודם את האימייל")
            bg({ Account.sendReset(m) }) { toast("שלחנו קישור לאיפוס הסיסמה ל-$m") }
        })
    }

    /** Sign-in worked: let the password manager save or update the password now. */
    private fun autofillDone() {
        runCatching { getSystemService(android.view.autofill.AutofillManager::class.java)?.commit() }
    }

    private fun checkEmail() = screen {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(backRow())
        addView(space(24))
        addView(TextView(this@MainActivity).apply { text = "✉️"; textSize = 64f; gravity = Gravity.CENTER })
        addView(title("בדקו את המייל", 28f).apply { gravity = Gravity.CENTER })
        addView(body("שלחנו קישור אישור ל-\n$email\nלוחצים עליו וחוזרים לכאן. לא הגיע? בדקו בספאם.").apply { gravity = Gravity.CENTER })
        addView(space(16))
        lateinit var next: TextView
        next = button("אישרתי, המשך", Kind.PRIMARY) {
            busy(next, { Account.signIn(this@MainActivity, email, password) }) { loadMe() }
        }
        addView(next)
        addView(button("שלחו לי שוב", Kind.GHOST) { bg({ Account.resend(email) }) { toast("נשלח שוב ✔") } })
    }

    /** After sign-in: fetch the account and open the right home. */
    private fun loadMe() {
        // Opens at once from the account as last seen, then refreshes quietly.
        val cached = Account.cachedMe(this)
        if (cached != null && cached.optJSONObject("family") != null && pendingInvite == null &&
            cached.optJSONObject("profile")?.optString("account_type") == "parent") {
            me = cached
            replace(::parentHome)
            bg({ Account.api(this, "GET", "/api/me") }, { m ->
                me = m
                if (m.optJSONObject("family") == null) replace(::setup) else if (stack.size == 1) refreshCurrent()
            }) { e -> if (e is Account.ApiError && e.status == 401) { Account.signOut(this); me = null; replace(::welcome) } }
            return
        }
        replace { loading("טוען את החשבון…") }
        bg({ Account.api(this, "GET", "/api/me") }, { m ->
            me = m
            val profile = m.optJSONObject("profile")
            when {
                m.optJSONObject("family") == null -> pendingInvite?.let(::joinFamily) ?: replace(::setup)
                pendingInvite != null && profile?.optString("account_type") == "parent" -> joinFamily(pendingInvite!!)
                profile?.optString("account_type") == "self" -> ensureSelfDevice()
                else -> replace(::parentHome)
            }
        }) { e ->
            if (e is Account.ApiError && e.status == 401) { Account.signOut(this); replace(::welcome) }
            else replace { offline(e.message ?: "") }
        }
    }

    private fun offline(msg: String) = screen {
        gravity = Gravity.CENTER
        minimumHeight = resources.displayMetrics.heightPixels - dp(80)
        addView(TextView(this@MainActivity).apply { text = "📡"; textSize = 54f; gravity = Gravity.CENTER })
        addView(title("משהו לא עבד", 24f).apply { gravity = Gravity.CENTER })
        addView(body(msg.ifEmpty { "בדקו את האינטרנט ונסו שוב." }).apply { gravity = Gravity.CENTER })
        addView(button("נסה שוב", Kind.PRIMARY) { loadMe() })
        addView(button("התנתק", Kind.GHOST) { bg({ Account.signOut(this@MainActivity) }) { replace(::welcome) } })
    }

    private fun setup() = screen {
        addView(space(20))
        addView(title("בואו נכיר 👋", 30f))
        addView(body("עוד שני פרטים וסיימנו."))
        addView(label("איך לקרוא לך?"))
        val name = input("השם שלך")
        addView(name)
        addView(label("למי Veila?"))
        val cards = mutableListOf<LinearLayout>()
        fun choice(type: String, icon: String, head: String, text: String) = card(16).apply {
            addView(row().apply {
                addView(TextView(this@MainActivity).apply { this.text = icon; textSize = 30f }, LinearLayout.LayoutParams(dp(52), -2))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(title(head, 17f))
                    addView(body(text, size = 13f))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            tag = type
            pressable()
            setOnClickListener { setupType = type; cards.forEach { c -> select(c, c.tag == type) } }
        }
        listOf(
            choice("parent", "👨‍👩‍👧", "להגנה על הילדים", "מנהלים מהטלפון הזה את הטלפונים והמחשבים של הילדים."),
            choice("self", "🧘", "לעצמי", "מסך נקי בטלפון הזה. הקלות בהגנה נכנסות לתוקף רק אחרי שעה."),
        ).forEach { cards += it; addView(it) }
        cards.firstOrNull { it.tag == setupType }?.let { select(it, true) }
        val pinBox = column(0).apply {
            visibility = if (setupType == "parent") View.VISIBLE else View.GONE
            addView(label("🔑 קוד הורה"))
            addView(body("4–8 ספרות. כשהטלפון של הילד נחסם, מקלידים את הקוד בטלפון שלו כדי לתת עוד זמן או לשנות הגדרות. לא לגלות לילדים!", size = 13f))
        }
        val pin1 = pinInput("קוד הורה")
        val pin2 = pinInput("שוב, לאימות")
        pinBox.addView(pin1); pinBox.addView(pin2)
        addView(pinBox)
        cards.forEach { c -> c.setOnClickListener { setupType = c.tag as String; cards.forEach { x -> select(x, x.tag == setupType) }; pinBox.visibility = if (setupType == "parent") View.VISIBLE else View.GONE } }
        addView(space(10))
        lateinit var next: TextView
        next = button("המשך", Kind.PRIMARY) {
            if (setupType.isEmpty()) return@button toast("בחרו למי Veila")
            val pin = pin1.text.toString()
            if (setupType == "parent") pinProblem(pin, pin2.text.toString())?.let { return@button toast(it) }
            val body = JSONObject().put("name", name.text.toString().trim()).put("account_type", setupType)
            if (setupType == "parent") body.put("pin", pin)
            busy(next, { Account.api(this@MainActivity, "POST", "/api/me", body) }) { m ->
                me = m
                if (setupType == "self") ensureSelfDevice() else replace(::parentHome)
            }
        }
        addView(next)
        addView(linkText("התנתק") { bg({ Account.signOut(this@MainActivity) }) { replace(::welcome) } })
    }

    private fun select(c: View, on: Boolean) {
        c.background = Ui.rounded(this, if (on) Ui.ACCENT_SOFT else Ui.PANEL, 22, if (on) 2 else 1, if (on) Ui.LIME else Ui.LINE)
    }

    // ================================================================ child device: connect

    private fun childCode() = screen {
        addView(backRow())
        addView(title("הגדרת מכשיר ילד", 28f))
        addView(body("ההורה מוסיף אתכם בחשבון שלו ומקבל קוד של 8 תווים. מקלידים אותו כאן."))
        addView(space(10))
        val code = input("K7M2-Q9TX", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS).apply {
            textSize = 28f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            textDirection = View.TEXT_DIRECTION_LTR
            pendingCode?.let { setText(it.uppercase()) }
        }
        addView(code)
        addView(label("שם המכשיר"))
        val name = input("למשל: הטלפון של נועה").apply { setText(android.os.Build.MODEL) }
        addView(name)
        addView(space(8))
        lateinit var next: TextView
        next = button("חבר את המכשיר", Kind.PRIMARY) {
            val c = code.text.toString().uppercase().filter { it.isLetterOrDigit() }
            if (c.length < 6) return@button toast("הקוד קצר מדי")
            busy(next, { RemoteSync.pair(this@MainActivity, c, name.text.toString().trim().ifEmpty { android.os.Build.MODEL }) }) {
                pendingCode = null
                if (PolicyStore.isChildDevice(this@MainActivity)) Account.signOut(this@MainActivity)
                replace(::enableService)
            }
        }
        addView(next)
        addView(card(16).apply {
            addView(title("🔒 מה קורה אחרי החיבור?", 15f))
            addView(body("ההורה קובע את ההגדרות ואת זמני המסך מהטלפון שלו. האפליקציה במכשיר הזה ננעלת, ורק הורה שמתחבר עם החשבון שלו יכול לשנות משהו. תמונות ותוכן המסך לא נשלחים לשום מקום.", size = 13f))
        })
    }

    /** The one step a device needs: switching Veila on in Accessibility. */
    /**
     * Before sending anyone to switch on the accessibility service: what Veila reads, what stays
     * on the phone and what goes to the parent. Asked once; "לא עכשיו" sends nobody anywhere.
     */
    private fun disclosureThen(go: () -> Unit) {
        val prefs = PolicyStore.prefs(this)
        if (prefs.getBoolean(KEY_A11Y_CONSENT, false)) return go()
        val text = column(0).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(body(DISCLOSURE, Ui.TEXT, 14f))
        }
        AlertDialog.Builder(this).setTitle("לפני ההפעלה: מה Veila עושה").setView(android.widget.ScrollView(this).apply { addView(text) })
            .setPositiveButton("מסכים, המשך") { _, _ -> prefs.edit().putBoolean(KEY_A11Y_CONSENT, true).apply(); go() }
            .setNegativeButton("לא עכשיו", null).show()
    }

    private fun enableService() = screen {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(space(24))
        val on = VeilaAccessibilityService.running
        addView(TextView(this@MainActivity).apply { text = if (on) "✅" else "🛡"; textSize = 60f; gravity = Gravity.CENTER })
        addView(title(if (on) "הכל מוכן!" else "שלב אחרון: הפעלת Veila", 26f).apply { gravity = Gravity.CENTER })
        if (!on) {
            addView(body("כדי ש-Veila תוכל להסתיר תוכן ולנהל זמן מסך, מפעילים אותה פעם אחת בהגדרות הנגישות.").apply { gravity = Gravity.CENTER })
            addView(card(16).apply {
                addView(body("1. לוחצים \"פתח הגדרות נגישות\".\n2. \"אפליקציות מותקנות\" ← Veila ← מפעילים.\n3. אם המתג אפור: חוזרים, לוחצים \"המתג אפור?\" ← ⋮ למעלה ← \"אפשר הגדרות מוגבלות\", ומנסים שוב.", Ui.TEXT, 14f))
            })
            addView(button("פתח הגדרות נגישות", Kind.PRIMARY) { disclosureThen { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } })
            addView(button("המתג אפור?", Kind.GHOST) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            })
        } else {
            addView(body(if (PolicyStore.isChildDevice(this@MainActivity)) "המכשיר מחובר להורה ומוגן." else "Veila פעילה במכשיר הזה.").apply { gravity = Gravity.CENTER })
        }
        if (on && PolicyStore.isChildDevice(this@MainActivity)) addView(adminCard())
        if (PolicyStore.isChildDevice(this@MainActivity)) {
            addView(card(16).apply {
                addView(title("👨‍👩‍👧 ההורה עדיין מחזיק את הטלפון?", 15f))
                addView(body("אפשר להגדיר עכשיו מהטלפון הזה עם קוד ההורה, או לסיים ולהמשיך לנהל הכול מהטלפון שלכם.", size = 13f))
                addView(button("⚙ להגדיר מהטלפון הזה (קוד הורה)", Kind.SECONDARY) { askKind = ""; askTarget = ""; sentRequestId = ""; replace(::childLock); go(::askParent) })
            })
        }
        addView(button(if (PolicyStore.isChildDevice(this@MainActivity)) "✔ סיום · מסירה לילד" else if (on) "המשך" else "אעשה את זה אחר כך", if (on) Kind.PRIMARY else Kind.SECONDARY) {
            when {
                PolicyStore.isChildDevice(this@MainActivity) -> replace(::childLock)
                stack.size > 1 -> onBackPressed()
                else -> loadMe()
            }
        })
    }

    /** Uninstall protection: on a child's phone Veila cannot be uninstalled or switched off while it is on. */
    /** What the protection card last showed, to redraw after Android's own screen. */
    private var adminShown: Boolean? = null

    private fun adminCard(): View = card(16).apply {
        tag = "admin-card"
        adminShown = VeilaAdmin.isActive(this@MainActivity)
        if (VeilaAdmin.isActive(this@MainActivity)) {
            addView(title("🔒 הגנה מפני הסרה פועלת", 15f, Ui.GREEN))
            addView(body("הילד לא יכול להסיר את Veila, לכבות אותה או לעצור אותה.", size = 13f))
        } else {
            addView(title("🔒 הגנה מפני הסרה", 15f))
            addView(body("כדי שהילד לא יוכל להסיר את Veila: לוחצים למטה ואז \"הפעל\" (באנגלית: Activate). זה לא נותן ל-Veila שום שליטה אחרת בטלפון.", size = 13f))
            addView(button("הפעלת הגנה מפני הסרה", Kind.PRIMARY) {
                runCatching { startActivity(VeilaAdmin.activateIntent(this@MainActivity)) }.onFailure { toast("לא הצלחנו לפתוח את המסך. נסו שוב.") }
            }.apply { tag = "admin-on" })
        }
    }

    // ================================================================ child device: locked app

    private fun childLock() = screen {
        gravity = Gravity.CENTER_HORIZONTAL
        val prefs = PolicyStore.prefs(this@MainActivity)
        val p = PolicyStore.load(this@MainActivity)
        val name = prefs.getString(PolicyStore.KEY_CHILD_NAME, "").orEmpty()
        addView(space(24))
        addView(logo(78))
        addView(title(if (name.isNotEmpty()) "היי $name 👋" else "המכשיר מוגן", 28f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        addView(body("המכשיר הזה מוגן על ידי Veila ומנוהל על ידי ההורים.").apply { gravity = Gravity.CENTER })
        addView(space(10))

        if (!VeilaAccessibilityService.running) {
            addView(card(16).apply {
                addView(title("⚠ Veila כבויה", 17f, Ui.AMBER))
                addView(body("צריך להפעיל אותה בהגדרות הנגישות כדי שהמכשיר יעבוד כרגיל.", size = 13f))
                addView(button("הפעל עכשיו", Kind.PRIMARY) { go(::enableService) })
            })
        }

        val used = UsageTracker.total(this@MainActivity, setOf(packageName, "com.android.systemui")) / 60
        val limit = p.dailyLimitMin
        addView(card(18).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ring(if (limit > 0) used.toFloat() / limit else 0f, minutesText(used), if (limit > 0) "מתוך ${minutesText(limit)}" else "זמן מסך היום"))
            val now = PolicyStore.now(this@MainActivity)
            val lock = prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, 0)
            val pass = prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0)
            when {
                lock > now -> addView(pill("🔒 נעול עד ${clock(lock)}", Ui.AMBER))
                pass > now -> addView(pill("⏱ זמן נוסף עד ${clock(pass)}"))
                limit > 0 && used < limit -> addView(pill("נשארו ${minutesText(limit - used)} להיום"))
                limit > 0 -> addView(pill("הזמן להיום נגמר", Ui.AMBER))
            }
            if (p.bedtime.enabled) addView(body("🌙 זמן מנוחה ${Bedtime.fmt(p.bedtime.start)}–${Bedtime.fmt(p.bedtime.end)}", size = 13f).apply { gravity = Gravity.CENTER })
        })
        addView(space(8))
        addView(button("🙋 בקשה מההורה / כניסת הורה", Kind.SECONDARY) { askKind = "time"; askTarget = ""; sentRequestId = ""; go(::askParent) })
        addView(body("רק הורה יכול לשנות הגדרות או לתת עוד זמן.", size = 12f).apply { gravity = Gravity.CENTER })
        recentAnswers()?.let { addView(it) }
    }

    /** The parent's latest answers to this device's requests. */
    private fun recentAnswers(): View? {
        val arr = runCatching { JSONArray(PolicyStore.prefs(this).getString(PolicyStore.KEY_REQUESTS, "[]")) }.getOrNull() ?: return null
        val items = (0 until arr.length()).map { arr.getJSONObject(it) }.take(3)
        if (items.isEmpty()) return null
        return card(14).apply {
            addView(title("הבקשות שלי", 15f))
            items.forEach { r ->
                val st = r.optString("status")
                addView(body(
                    "${REQUEST_TEXT[r.optString("kind")] ?: "בקשה"}${r.optString("target").let { if (it.isNotEmpty()) " · $it" else "" }}: " +
                        when (st) { "approved" -> "✔ ${r.optString("answer")}"; "denied" -> "✕ ההורה לא אישר"; else -> "⏳ ממתינה" },
                    if (st == "approved") Ui.LIME else if (st == "denied") Ui.AMBER else Ui.MUTED, 13f,
                ))
            }
        }
    }

    /**
     * "Get the parent's permission": from a block screen or the locked app. The child can send
     * the parent a request, or the parent, standing here, types the parent code.
     */
    private fun askParent() = screen {
        addView(backRow())
        addView(title("קבלת רשות מההורה", 28f))
        val what = when (askKind) {
            "time" -> if (askTarget.isNotEmpty()) "עוד זמן ב-$askTarget" else "עוד זמן מסך"
            "site" -> "גישה לאתר $askTarget"
            "app" -> "גישה ל-$askTarget"
            "content" -> "גישה לתוכן שנחסם" + if (askTarget.isNotEmpty()) " ($askTarget)" else ""
            else -> ""
        }
        if (what.isNotEmpty()) addView(body("מבקשים: $what"))
        if (askKind.isNotEmpty()) addView(card().apply {
            addView(title("📨 שליחת בקשה להורה", 18f))
            addView(body("ההורה מקבל התראה מיד, ויכול לאשר מרחוק." + if (askKind == "time") " אפשר לבקש עוד זמן פעם בשעה." else "", size = 13f))
            val status = body("", size = 14f)
            addView(status)
            lateinit var send: TextView
            send = button("שלח בקשה", Kind.PRIMARY) {
                send.isEnabled = false
                status.text = "שולח…"; status.setTextColor(Ui.TEXT)
                bg({ RemoteSync.sendRequest(this@MainActivity, askKind, askTarget) }, { r ->
                    sentRequestId = r.optString("id")
                    send.visibility = View.GONE
                    status.text = "⏳ הבקשה נשלחה להורה. מחכים לתשובה…"
                    status.setTextColor(Ui.TEXT)
                    watchRequest(status)
                }) { e ->
                    // e.g. "you can ask for more time once an hour": said right here, not in a passing toast.
                    send.isEnabled = !(e.message ?: "").contains("פעם בשעה")
                    status.text = "⚠ " + (e.message ?: "לא נשלח. בדקו את החיבור לאינטרנט.")
                    status.setTextColor(Ui.AMBER)
                }
            }
            addView(send)
            if (sentRequestId.isNotEmpty()) { send.visibility = View.GONE; status.text = "⏳ הבקשה נשלחה. מחכים לתשובה מההורה…"; watchRequest(status) }
        })
        addView(card().apply {
            addView(title("🔑 ההורה כאן?", 18f))
            addView(body("מקלידים קוד הורה כדי לתת עוד זמן, לשחרר חסימה או לשנות הגדרות ישר מהמכשיר הזה.", size = 13f))
            val pin = pinInput("קוד הורה")
            addView(pin)
            lateinit var open: TextView
            open = button("כניסה", Kind.PRIMARY) {
                val code = pin.text.toString()
                if (code.length < 4) return@button toast("הקוד הוא 4 עד 8 ספרות")
                busy(open, { verifyPin(code) }) { result ->
                    when (result) {
                        null -> {
                            parentPin = code
                            parentOnDevice = null
                            parentName = ""
                            PolicyStore.prefs(this@MainActivity).edit()
                                .putLong(PolicyStore.KEY_PARENT_UNLOCK_UNTIL, System.currentTimeMillis() + PARENT_UNLOCK_MS).apply()
                            replace(::parentOnThisDevice)
                        }
                        else -> { pin.setText(""); toast(result) }
                    }
                }
            }
            addView(open)
            addView(linkText("כניסה עם האימייל והסיסמה של ההורה") { askParentLogin() })
        })
    }

    /** Checks the parent code with the server, or on the device when offline. Null = correct. */
    private fun verifyPin(code: String): String? = try {
        RemoteSync.parentCheckPin(this, code)
        PolicyStore.prefs(this).edit().putInt(PolicyStore.KEY_PIN_FAILS, 0).apply()
        null
    } catch (e: Account.ApiError) {
        if (e.status != 0) e.message ?: "קוד שגוי"
        else when (val r = PolicyStore.checkPinLocal(this, code)) {
            PolicyStore.PinResult.Ok -> null
            PolicyStore.PinResult.NoPin -> "אין אינטרנט, וההורה עוד לא הגדיר קוד הורה"
            is PolicyStore.PinResult.Wrong -> "קוד שגוי (נשארו ${r.left} ניסיונות)"
            is PolicyStore.PinResult.Blocked -> "יותר מדי ניסיונות. נסו שוב בעוד ${r.minutes} דק׳"
        }
    }

    /** Polls for the parent's answer while the request screen is open. */
    private fun watchRequest(status: TextView) {
        val id = sentRequestId
        status.postDelayed({
            if (!visible || id.isEmpty() || id != sentRequestId || !status.isAttachedToWindow) return@postDelayed
            bg({ runCatching { RemoteSync.sync(this) }; PolicyStore.prefs(this).getString(PolicyStore.KEY_REQUESTS, "[]") }, { raw ->
                val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
                val r = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("id") == id }
                when (r?.optString("status")) {
                    "approved" -> { status.text = "✔ ההורה אישר! ${r.optString("answer")}"; status.setTextColor(Ui.LIME); sentRequestId = "" }
                    "denied" -> { status.text = "✕ ההורה לא אישר הפעם."; status.setTextColor(Ui.AMBER); sentRequestId = "" }
                    else -> watchRequest(status)
                }
            }) { watchRequest(status) }
        }, 4_000)
    }

    private fun pinInput(hint: String) = input(hint, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD).apply {
        textDirection = View.TEXT_DIRECTION_LTR
        gravity = Gravity.CENTER
        letterSpacing = 0.3f
        filters = arrayOf(android.text.InputFilter.LengthFilter(8))
    }

    private fun askParentLogin() {
        val box = column(20).apply {
            setPadding(dp(22), dp(10), dp(22), 0)
            addView(body("התחברו עם חשבון ההורה שמנהל את המכשיר.", size = 13f))
        }
        val mail = input("אימייל", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).apply { textDirection = View.TEXT_DIRECTION_LTR }
            .autofill(View.AUTOFILL_HINT_EMAIL_ADDRESS, View.AUTOFILL_HINT_USERNAME)
        val pw = input("סיסמה", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).apply { textDirection = View.TEXT_DIRECTION_LTR }
            .autofill(View.AUTOFILL_HINT_PASSWORD)
        box.addView(mail); box.addView(pw)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("כניסת הורה")
            .setView(box)
            .setPositiveButton("התחבר") { _, _ ->
                replace { loading("בודק…") }
                bg({
                    val s = Account.signInTransient(mail.text.toString(), pw.text.toString())
                    s to RemoteSync.parentCheck(this, s)
                }, { (s, check) ->
                    parentOnDevice = s
                    parentPin = null
                    parentName = check.optString("parent_name")
                    PolicyStore.prefs(this).edit()
                        .putLong(PolicyStore.KEY_PARENT_UNLOCK_UNTIL, System.currentTimeMillis() + PARENT_UNLOCK_MS)
                        .putString(PolicyStore.KEY_CHILD_ID, check.optString("child_id"))
                        .apply()
                    replace(::parentOnThisDevice)
                }) { e -> toast(e.message ?: "לא הצליח"); replace(::childLock); go(::askParent) }
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    /** A parent on this child's device (signed in or with the parent code): the same API calls either way. */
    private fun parentCall(body: JSONObject): JSONObject {
        val s = parentOnDevice
        val pin = parentPin
        val childId = PolicyStore.prefs(this).getString(PolicyStore.KEY_CHILD_ID, "").orEmpty()
        return when {
            s != null -> Account.apiAs(s, "PUT", "/api/children/$childId", body)
            pin != null -> RemoteSync.manage(this, pin, body)
            else -> throw Account.ApiError("מצב ההורה הסתיים", 401)
        }
    }

    /**
     * A parent on the child's device: more time, lock, pause the filter, settings. There is
     * deliberately no "disconnect" here: only the parent's own app or the website can remove
     * a device, so a child who learns the code still cannot cut the parent off.
     */
    private fun parentOnThisDevice() {
        if (parentOnDevice == null && parentPin == null) return childLock()
        val prefs = PolicyStore.prefs(this)
        val childId = prefs.getString(PolicyStore.KEY_CHILD_ID, "").orEmpty()
        val childName = prefs.getString(PolicyStore.KEY_CHILD_NAME, "").orEmpty().ifEmpty { "הילד" }
        fun act(body: JSONObject, done: String) {
            val pin = parentPin
            val minutes = body.keys().asSequence().associateWith { body.getDouble(it) }
            bg({
                if (pin != null) RemoteSync.manageOrQueue(this, pin, minutes).also { online -> if (online) runCatching { RemoteSync.sync(this) } }
                else { parentCall(body); runCatching { RemoteSync.sync(this) }; true }
            }) { online ->
                toast(if (online) done else "$done · נשמר במכשיר, יישלח כשיחזור האינטרנט")
                refreshCurrent()
            }
        }

        screen {
            addView(row().apply {
                addView(pill("🔓 מצב הורה · נסגר לבד אחרי 10 דקות"), LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(title("שלום${if (parentName.isNotEmpty()) " $parentName" else ""}", 28f))
            addView(body("אתם במכשיר של $childName. כל שינוי כאן חל מיד על המכשיר הזה."))
            addView(button("🚪 יציאה ממצב הורה · החזרת המכשיר ל$childName", Kind.SECONDARY) { endParentMode() })
            if (RemoteSync.hasQueued(this@MainActivity)) addView(body("📴 יש שינויים שנשמרו בלי אינטרנט. הם יישלחו לשרת כשהחיבור יחזור.", Ui.AMBER, 13f))
            val now = PolicyStore.now(this@MainActivity)
            val lock = prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, 0)
            val pass = prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0)
            val free = prefs.getLong(PolicyStore.KEY_FREE_UNTIL, 0)
            addView(card().apply {
                addView(title("עוד זמן", 18f))
                addView(body(if (pass > now) "יש זמן נוסף עד ${clock(pass)}. הגבלות הזמן מושהות עד אז." else "משהה את זמן המנוחה והמגבלות היומיות לזמן שתבחרו.", size = 13f))
                addView(row().apply {
                    listOf(15, 30, 60).forEach { m ->
                        addView(button("+$m דק׳", Kind.PRIMARY) { act(JSONObject().put("pass_minutes", m), "ניתנו עוד $m דקות") }
                            .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                    }
                })
                addView(button("⏱ זמן אחר…", Kind.SECONDARY) {
                    customTime("כמה זמן לתת?") { m -> act(JSONObject().put("pass_minutes", m), "ניתנו עוד ${Durations.text(m)}") }
                })
                if (pass > now) addView(button("סיים את הזמן הנוסף", Kind.GHOST) { act(JSONObject().put("pass_minutes", 0), "הזמן הנוסף בוטל") })
            })
            addView(card().apply {
                addView(title("שחרור חסימת תוכן", 18f))
                addView(body(if (free > now) "הסינון מושהה עד ${clock(free)}." else "משהה את הסתרת התוכן (תמונות ומילים) לזמן קצר. אתרים ואפליקציות חסומים נשארים חסומים.", size = 13f))
                if (free > now) addView(button("החזר את הסינון עכשיו", Kind.SECONDARY) { act(JSONObject().put("free_minutes", 0), "הסינון חזר") })
                else addView(row().apply {
                    listOf(10, 30, 60).forEach { m ->
                        addView(button("$m דק׳", Kind.SECONDARY) { act(JSONObject().put("free_minutes", m), "הסינון הושהה ל-$m דקות") }
                            .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                    }
                    addView(button("אחר…", Kind.GHOST) {
                        customTime("לכמה זמן להשהות?") { m -> act(JSONObject().put("free_minutes", m), "הסינון הושהה ל-${Durations.text(m)}") }
                    }.compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                })
            })
            addView(card().apply {
                addView(title("נעילה", 18f))
                if (lock > now) {
                    addView(body("נעול עד ${clock(lock)}", Ui.AMBER))
                    addView(button("🔓 שחרר נעילה", Kind.SECONDARY) { act(JSONObject().put("lock_minutes", 0), "הנעילה שוחררה") })
                } else addView(row().apply {
                    listOf(30 to "חצי שעה", 60 to "שעה", 720 to "עד הבוקר").forEach { (m, t) ->
                        addView(button(t, Kind.SECONDARY) { act(JSONObject().put("lock_minutes", m), "המכשיר ננעל") }
                            .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                    }
                    addView(button("אחר…", Kind.GHOST) {
                        customTime("לכמה זמן לנעול?", 7 * 24 * 60.0) { m -> act(JSONObject().put("lock_minutes", m), "המכשיר ננעל ל-${Durations.text(m)}") }
                    }.compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                })
            })
            addView(button("⚙ עריכת ההגדרות של $childName", Kind.SECONDARY) { go { editorScreen(childId, childName, onDevice = true) } })
            addView(button("בדיקת מערכת", Kind.GHOST) { startActivity(Intent(this@MainActivity, TestActivity::class.java)) })
            addView(button("הגדרות נגישות", Kind.GHOST) { disclosureThen { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } })
            addView(adminCard())
            if (VeilaAdmin.isActive(this@MainActivity)) addView(button("לאפשר הסרה של Veila", Kind.GHOST) {
                AlertDialog.Builder(this@MainActivity).setTitle("לכבות את ההגנה מפני הסרה?")
                    .setMessage("אחרי זה אפשר יהיה להסיר את Veila מהטלפון הזה. כדי להחזיר: \"הפעלת הגנה מפני הסרה\".")
                    .setPositiveButton("לכבות") { _, _ -> VeilaAdmin.remove(this@MainActivity); toast("ההגנה כובתה. עכשיו אפשר להסיר את Veila."); window.decorView.postDelayed({ refreshCurrent() }, 400) }
                    .setNegativeButton("ביטול", null).show()
            }.apply { tag = "admin-off" })
            addView(button("🚪 יציאה ממצב הורה", Kind.PRIMARY) { endParentMode() })
            addView(body("כדי לנתק את המכשיר לגמרי: מהאפליקציה בטלפון של ההורה או מהאתר.", size = 12f).apply { gravity = Gravity.CENTER })
        }
    }

    private fun endParentMode() {
        parentOnDevice = null
        parentPin = null
        PolicyStore.prefs(this).edit().remove(PolicyStore.KEY_PARENT_UNLOCK_UNTIL).apply()
        replace(::childLock)
    }

    // ================================================================ parent home

    private fun parentHome() {
        val m = me ?: return loading()
        val bar = tabBar(listOf("kids" to "🧒  ילדים", "activity" to "🕘  פעילות", "profile" to "👤  פרופיל"))
        screen(bottom = bar) {
            val name = m.optJSONObject("profile")?.optString("name").orEmpty()
            addView(space(6))
            when (tab) {
                "kids" -> {
                    addView(pill(m.optJSONObject("family")?.optString("name")?.ifEmpty { null } ?: "המשפחה שלי"))
                    addView(title("שלום${if (name.isNotEmpty()) ", $name" else ""} 👋", 28f))
                    addView(space(6))
                    if (PolicyStore.previewActive(this@MainActivity)) addView(card(16).apply {
                        background = Ui.rounded(this@MainActivity, Ui.ACCENT_SOFT, 22, 2, Ui.LIME)
                        addView(title("🧪 ניסיון פעיל בטלפון שלך", 16f))
                        addView(body("מסונן כמו ${PolicyStore.previewName(this@MainActivity)} עד ${clock(PolicyStore.previewUntil(this@MainActivity))}" +
                            if (!VeilaAccessibilityService.running) ". ⚠ Veila כבויה בטלפון הזה, לכן לא חוסם." else ".", Ui.TEXT, 13f))
                        addView(row().apply {
                            if (!VeilaAccessibilityService.running) addView(button("הפעל", Kind.PRIMARY) { go(::enableService) }
                                .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                            addView(button("⏹ עצור", Kind.SECONDARY) { PolicyStore.stopPreview(this@MainActivity); refreshCurrent() }
                                .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                        })
                    })
                    requestsCard(m)?.let { addView(it) }
                    // Requests reach a parent at once only through notifications: remind until they are on.
                    if (m.has("push_on") && !m.optBoolean("push_on") && (m.optJSONArray("children")?.length() ?: 0) > 0) addView(card(14).apply {
                        tag = "push-banner"
                        background = Ui.rounded(this@MainActivity, Ui.AMBER_SOFT, 22, 1, WARN_LINE)
                        addView(title("🔔 בקשות יגיעו אליך מיד?", 16f))
                        addView(body("כדי שבקשה של ילד (למשל \"עוד זמן\") תקפוץ אצלך באותה שנייה, מפעילים פעם אחת התראות בדפדפן של הטלפון הזה.", Ui.TEXT, 13f))
                        addView(button("הפעל התראות מיידיות", Kind.PRIMARY) {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Account.BASE + "/app?tab=profile"))) }
                                .onFailure { toast("לא נמצא דפדפן בטלפון") }
                        })
                    })
                    if (m.optJSONObject("family")?.optBoolean("has_pin") == false) addView(card(16).apply {
                        background = Ui.rounded(this@MainActivity, Ui.AMBER_SOFT, 22, 1, WARN_LINE)
                        addView(title("🔑 עוד לא הגדרתם קוד הורה", 16f, Ui.AMBER))
                        addView(body("בעזרתו פותחים את הטלפון של הילד כשהוא נחסם.", Ui.TEXT, 13f))
                        addView(button("הגדרת קוד הורה", Kind.SECONDARY) { changePin(false) })
                    })
                    val kids = m.optJSONArray("children") ?: JSONArray()
                    for (i in 0 until kids.length()) addView(childCard(kids.getJSONObject(i)).also { rise(it, i * 70L) })
                    addView(addChildCard())
                    if (kids.length() == 0) addView(card().apply {
                        addView(title("איך מתחילים?", 17f))
                        addView(body("1. מוסיפים ילד ובוחרים רמת הגנה.\n2. מקבלים קוד, או שולחים לילד קישור.\n3. בטלפון של הילד מתקינים את Veila, לוחצים \"הגדרת מכשיר ילד\" ומקלידים את הקוד.", size = 14f))
                    })
                }
                "activity" -> activityTab(m)
                else -> profileTab(m)
            }
        }
        RequestWatcher.notifyNew(this, m)
        if (!askedNotifications && android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            askedNotifications = true
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        runCatching { RequestWatcher.schedule(this) }
        // Keep it fresh while it is open: a child's request shows up within seconds. Redraw only when
        // something changed, so the screen doesn't jump while reading.
        pollHome(m)
    }

    private fun pollHome(m: JSONObject) {
        frame.postDelayed({
            if (!(visible && stack.size == 1 && me === m)) return@postDelayed
            bg({ Account.api(this, "GET", "/api/me") }, { fresh ->
                if (!(stack.size == 1 && me === m)) return@bg
                val changed = fresh.toString() != m.toString()
                me = fresh
                if (changed && !typing()) refreshCurrent() else pollHome(fresh)
            }) { pollHome(m) }
        }, 6_000)
    }

    /** Asks for an exact time: minutes (a fraction is fine, 4.5) and seconds. */
    private fun customTime(title: String, max: Double = Durations.MAX_MIN, onPick: (Double) -> Unit) {
        val box = column(10).apply { setPadding(dp(22), dp(10), dp(22), 0) }
        box.addView(body("אפשר גם חלקי דקה, למשל 4.5 = ארבע וחצי דקות.", size = 13f))
        val mins = input("דקות", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply { tag = "custom-min" }
        val secs = input("שניות", InputType.TYPE_CLASS_NUMBER).apply { tag = "custom-sec" }
        val msg = body("", size = 13f).apply { setTextColor(Ui.RED); visibility = View.GONE }
        box.addView(row().apply {
            addView(mins, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, dp(6), 0) })
            addView(secs, LinearLayout.LayoutParams(0, -2, 1f))
        })
        box.addView(msg)
        val dlg = AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("אישור", null).setNegativeButton("ביטול", null).create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val v = Durations.parse(mins.text.toString(), secs.text.toString(), max)
                if (v == null) {
                    msg.text = "כתבו כמה דקות ו/או שניות (עד ${Durations.text(max)})"
                    msg.visibility = View.VISIBLE
                } else { dlg.dismiss(); onPick(v) }
            }
        }
        dlg.show()
        mins.requestFocus()
    }

    /** Requests from the children, waiting for an answer. */
    private fun requestsCard(m: JSONObject): View? {
        val all = m.optJSONArray("requests") ?: return null
        val pending = (0 until all.length()).map { all.getJSONObject(it) }.filter { it.optString("status") == "pending" }
        if (pending.isEmpty()) return null
        return card(16).apply {
            background = Ui.rounded(this@MainActivity, Ui.ACCENT_SOFT, 22, 2, Ui.LIME)
            addView(title("🙋 בקשות ממתינות (${pending.size})", 18f))
            pending.forEach { r ->
                val kind = r.optString("kind")
                addView(body("${r.optString("child_name").ifEmpty { "הילד" }} ${REQUEST_VERB[kind] ?: "מבקש"}${r.optString("target").let { if (it.isNotEmpty()) ": $it" else "" }} · ${ago(r.optLong("created_at"))}", Ui.TEXT, 14f).apply { setPadding(0, dp(10), 0, dp(4)) })
                fun answer(approve: Boolean, minutes: Double = 30.0) = bg({
                    Account.api(this@MainActivity, "POST", "/api/requests/${r.optString("id")}", JSONObject().put("approve", approve).put("minutes", minutes))
                    Account.api(this@MainActivity, "GET", "/api/me")
                }) { me = it; toast(if (approve) "✔ אושר" else "הבקשה נדחתה"); refreshCurrent() }
                addView(row().apply {
                    val opts = if (kind == "site" || kind == "app") listOf(0) else listOf(15, 30, 60)
                    opts.forEach { min ->
                        addView(button(if (min == 0) "✔ אשר" else "✔ $min דק׳", Kind.PRIMARY) { answer(true, if (min == 0) 30.0 else min.toDouble()) }
                            .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) } })
                    }
                    if (kind == "time" || kind == "content") addView(button("אחר…", Kind.SECONDARY) {
                        customTime(if (kind == "time") "כמה זמן לתת?" else "לכמה זמן להשהות?") { answer(true, it) }
                    }.compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) } })
                    addView(button("✕", Kind.GHOST) { answer(false) }.compact().apply { layoutParams = LinearLayout.LayoutParams(dp(56), -2).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) } })
                })
            }
        }
    }

    /** Sets or changes the family's parent code. */
    private fun changePin(has: Boolean) {
        val box = column(12).apply { setPadding(dp(22), dp(10), dp(22), 0) }
        box.addView(body("4–8 ספרות. מקלידים אותו בטלפון של הילד כשהוא נחסם.", size = 13f))
        val p1 = pinInput("קוד חדש"); val p2 = pinInput("שוב, לאימות")
        val msg = body("", size = 13f).apply { setTextColor(Ui.RED); visibility = View.GONE }
        box.addView(p1); box.addView(p2); box.addView(msg)
        val dlg = AlertDialog.Builder(this).setTitle(if (has) "החלפת קוד הורה" else "קוד הורה")
            .setView(box)
            .setPositiveButton("שמור", null)
            .setNegativeButton("ביטול", null).show()
        val save = dlg.getButton(AlertDialog.BUTTON_POSITIVE)
        fun fail(t: String) { msg.text = t; msg.visibility = View.VISIBLE }
        save.setOnClickListener {
            val pin = p1.text.toString()
            when (val err = pinProblem(pin, p2.text.toString())) {
                null -> {
                    save.isEnabled = false; msg.visibility = View.GONE
                    bg({ Account.api(this, "POST", "/api/me", JSONObject().put("pin", pin)) }, { m ->
                        if (m.optJSONObject("family")?.optBoolean("has_pin") != true) {
                            save.isEnabled = true; fail("הקוד לא נשמר בשרת. נסו שוב בעוד רגע.")
                        } else {
                            me = m; dlg.dismiss(); toast("✔ קוד ההורה נשמר"); refreshCurrent()
                        }
                    }) { e -> save.isEnabled = true; fail(e.message ?: "השמירה נכשלה") }
                }
                else -> fail(err)
            }
        }
    }

    private fun tabBar(tabs: List<Pair<String, String>>) = row(Gravity.CENTER).apply {
        background = Ui.rounded(this@MainActivity, Ui.PANEL, 26, 1, Ui.LINE)
        elevation = dp(10).toFloat()
        tabs.forEach { (id, text) ->
            val on = tab == id
            addView(TextView(this@MainActivity).apply {
                this.text = text
                gravity = Gravity.CENTER
                textSize = 14f
                maxLines = 1
                typeface = if (on) Ui.BOLD else Ui.MEDIUM
                setTextColor(if (on) Ui.INK else Ui.MUTED)
                background = if (on) Ui.rounded(this@MainActivity, Ui.LIME, 22) else null
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { if (!on) { tab = id; refreshCurrent() } }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
    }

    private fun childCard(c: JSONObject) = card(18).apply {
        val devices = c.optJSONArray("devices") ?: JSONArray()
        val now = System.currentTimeMillis()
        val online = (0 until devices.length()).count { now - devices.getJSONObject(it).optLong("last_seen") < 8 * 60_000 }
        addView(row().apply {
            addView(avatar(c.optString("name"), Ui.parseColor(c.optString("color"))))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                addView(title(c.optString("name"), 19f))
                val off = (0 until devices.length()).any { devices.getJSONObject(it).optJSONObject("report")?.let { r -> r.has("service_on") && !r.optBoolean("service_on") } == true }
                addView(body(
                    when {
                        devices.length() == 0 -> "⚠ לא מחובר: עוד לא חוסם כלום"
                        off -> "⚠ Veila כבויה בטלפון"
                        online > 0 -> "● $online מחוברים ומוגנים"
                        else -> "🛡 ${devices.length()} מכשירים מוגנים"
                    },
                    if (devices.length() == 0 || off) Ui.AMBER else if (online > 0) Ui.LIME else Ui.MUTED, 13f,
                ))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@MainActivity).apply { text = "‹"; textSize = 26f; setTextColor(Ui.MUTED) })
        })
        addView(row().apply {
            setPadding(0, dp(10), 0, 0)
            addView(stat(minutesText(usageOf(c)), "היום"), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            addView(stat(blockedOf(c).toString(), "הוסתרו"), LinearLayout.LayoutParams(0, -2, 1f))
        })
        val lock = c.optLong("lock_until"); val pass = c.optLong("pass_until")
        if (lock > now) addView(pill("🔒 נעול עד ${clock(lock)}", Ui.AMBER))
        else if (pass > now) addView(pill("⏱ זמן נוסף עד ${clock(pass)}"))
        pressable()
        setOnClickListener { val id = c.optString("id"); go { childScreen(id) } }
    }

    private fun addChildCard() = card(18).apply {
        gravity = Gravity.CENTER
        background = Ui.rounded(this@MainActivity, Ui.PANEL, 22, 2, Color.rgb(207, 203, 227))
        addView(TextView(this@MainActivity).apply {
            text = "＋"; textSize = 26f; gravity = Gravity.CENTER; setTextColor(Ui.LIME)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.ACCENT_SOFT) }
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        addView(title("הוסף ילד", 17f).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        addView(body("ומקבלים קוד לחיבור המכשיר שלו", size = 13f).apply { gravity = Gravity.CENTER })
        pressable()
        setOnClickListener { go(::addChild) }
    }

    private fun stat(value: String, labelText: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(10), dp(8), dp(10))
        background = Ui.rounded(this@MainActivity, Ui.BG, 16)
        addView(title(value, 18f).apply { gravity = Gravity.CENTER; maxLines = 1 })
        addView(body(labelText, size = 12f).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) })
    }

    private fun usageOf(c: JSONObject): Int {
        val d = c.optJSONArray("devices") ?: return 0
        return (0 until d.length()).sumOf { i ->
            val u = d.getJSONObject(i).optJSONObject("report")?.optJSONObject("usage_min") ?: return@sumOf 0
            u.keys().asSequence().sumOf { u.optInt(it) }
        }
    }

    private fun blockedOf(c: JSONObject): Int {
        val d = c.optJSONArray("devices") ?: return 0
        return (0 until d.length()).sumOf { d.getJSONObject(it).optJSONObject("report")?.optInt("blocked_count") ?: 0 }
    }

    private fun childJson(id: String): JSONObject? {
        val kids = me?.optJSONArray("children") ?: return null
        return (0 until kids.length()).map { kids.getJSONObject(it) }.firstOrNull { it.optString("id") == id }
    }

    private fun replaceChild(c: JSONObject) {
        val kids = me?.optJSONArray("children") ?: return
        for (i in 0 until kids.length()) if (kids.getJSONObject(i).optString("id") == c.optString("id")) kids.put(i, c)
    }

    private fun addChild() = screen {
        addView(backRow())
        addView(title("ילד חדש", 28f))
        addView(label("שם"))
        val name = input("למשל: נועה")
        addView(name)
        addView(label("רמת הגנה התחלתית"))
        val cards = mutableListOf<LinearLayout>()
        listOf(
            Triple("kids", "🧒 ילדים", "הכל חסום · מנוחה 20:30–07:00 · שעתיים ביום"),
            Triple("teens", "🧑 נוער", "תוכן מיני וסמים חסומים · אלימות מטושטשת · מנוחה מ-23:00"),
            Triple("basic", "🙂 בסיסי", "רק עירום, הימורים ופגיעה עצמית"),
        ).forEach { (id, head, text) ->
            val c = card(14).apply {
                tag = id
                addView(title(head, 16f)); addView(body(text, size = 13f))
                pressable()
                setOnClickListener { presetChoice = id; cards.forEach { x -> select(x, x.tag == id) } }
            }
            cards += c; addView(c)
        }
        cards.forEach { select(it, it.tag == presetChoice) }
        addView(body("אפשר לשנות כל פרט אחר כך.", size = 12f))
        lateinit var next: TextView
        next = button("המשך לחיבור מכשיר", Kind.PRIMARY) {
            val n = name.text.toString().trim()
            if (n.isEmpty()) return@button toast("מה השם?")
            busy(next, { Account.api(this@MainActivity, "POST", "/api/children", JSONObject().put("name", n).put("preset", presetChoice)) }) { r ->
                val c = r.getJSONObject("child")
                me?.optJSONArray("children")?.put(c)
                stack.removeLast()
                val id = c.optString("id")
                stack.addLast { childScreen(id) }
                go { connectDevice(id, n) }
            }
        }
        addView(next)
    }

    private fun connectDevice(childId: String, name: String): Unit = screen {
        addView(backRow())
        addView(title("חיבור מכשיר של $name", 26f))
        addView(body("במכשיר של $name: מתקינים את Veila, לוחצים \"הגדרת מכשיר ילד\" ומקלידים את הקוד."))
        val holder = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        holder.addView(ProgressBar(this@MainActivity).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Ui.LIME) })
        addView(holder)
        bg({ Account.api(this@MainActivity, "POST", "/api/children/$childId/code") }) { r ->
            holder.removeAllViews()
            val code = r.optString("code")
            val link = r.optString("link")
            holder.addView(TextView(this@MainActivity).apply {
                text = "${code.take(4)}-${code.drop(4)}"
                textSize = 38f
                typeface = Typeface.MONOSPACE
                letterSpacing = 0.1f
                setTextColor(Ui.LIME)
                gravity = Gravity.CENTER
                textDirection = View.TEXT_DIRECTION_LTR
                setPadding(0, dp(18), 0, dp(18))
                background = Ui.rounded(this@MainActivity, Ui.ACCENT_SOFT, 20, 1, Color.rgb(207, 203, 227))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(14), 0, dp(4)) }
                setOnClickListener { copy(code); toast("הקוד הועתק") }
            })
            holder.addView(body("בתוקף עד ${java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale("he")).format(java.util.Date(r.optLong("expires_at")))} · לשימוש אחד", size = 12f).apply { gravity = Gravity.CENTER })
            holder.addView(button("📋 העתק קוד", Kind.PRIMARY) { copy("${code.take(4)}-${code.drop(4)}"); toast("✔ הקוד הועתק") })
            holder.addView(button("📤 שליחה בוואטסאפ / מייל", Kind.SECONDARY) {
                val text = "היי $name! כדי לחבר את המכשיר ל-Veila: פותחים את הקישור $link ומתקינים את האפליקציה. אחר כך לוחצים \"הגדרת מכשיר ילד\" ומקלידים את הקוד $code"
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "התקנת Veila").putExtra(Intent.EXTRA_TEXT, text), "שליחה במייל או בהודעה"))
            })
            holder.addView(button("🔗 העתק קישור התקנה", Kind.GHOST) { copy(link); toast("✔ הקישור הועתק") })
            holder.addView(linkText("🔄 צור קוד חדש (הקוד הקודם יבוטל)") { refreshCurrent() })
            holder.addView(card(16).apply {
                addView(title("💻 מחשב?", 15f))
                addView(body("מתקינים את התוסף של Veila ל-Chrome/Edge מהאתר, לוחצים על הסמל ומקלידים את אותו קוד.", size = 13f))
            })
        }
        addView(button("סיום", Kind.GHOST) {
            bg({ Account.api(this@MainActivity, "GET", "/api/me") }, { me = it; onBackPressed() }) { onBackPressed() }
        })
    }

    private fun copy(text: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Veila", text))

    /** Is this child actually protected? Nothing is blocked until their phone is connected and Veila is on. */
    private fun protectionStatus(c: JSONObject): View? {
        val name = c.optString("name")
        val id = c.optString("id")
        val devices = c.optJSONArray("devices") ?: JSONArray()
        val reports = (0 until devices.length()).map { devices.getJSONObject(it) }
        val off = reports.filter { it.optJSONObject("report")?.has("service_on") == true && it.optJSONObject("report")?.optBoolean("service_on") == false }
        val warn = Ui.AMBER_SOFT to WARN_LINE
        return when {
            reports.isEmpty() -> card(16).apply {
                background = Ui.rounded(this@MainActivity, warn.first, 22, 1, warn.second)
                addView(title("⚠ הטלפון של $name עוד לא מחובר", 17f, Ui.AMBER))
                addView(body("ההגדרות שקבעתם לא חוסמות כלום עד שמחברים את הטלפון של $name: מתקינים שם את Veila ומקלידים את הקוד.", Ui.TEXT, 13f))
                addView(button("📱 חבר את הטלפון של $name", Kind.PRIMARY) { go { connectDevice(id, name) } })
                addView(body("רוצים לראות איך זה עובד כבר עכשיו? נסו את ההגדרות בטלפון שלכם (למטה).", size = 12f))
            }
            off.isNotEmpty() -> card(16).apply {
                background = Ui.rounded(this@MainActivity, warn.first, 22, 1, warn.second)
                addView(title("⚠ Veila כבויה ב${off.first().optString("name").ifEmpty { "טלפון" }} של $name", 17f, Ui.AMBER))
                addView(body("בלי ההפעלה בהגדרות הנגישות אין חסימה. בטלפון של $name: הגדרות ← נגישות ← אפליקציות מותקנות ← Veila ← הפעלה.", Ui.TEXT, 13f))
            }
            else -> null
        }
    }

    /** Lets a parent see the blocking work right away: this child's settings on the parent's own phone for a while. */
    private fun tryOnMyPhoneCard(c: JSONObject): View = card(16).apply {
        val name = c.optString("name")
        val now = System.currentTimeMillis()
        val active = PolicyStore.previewActive(this@MainActivity, now)
        addView(title("🧪 לנסות בטלפון שלי", 17f))
        if (active) {
            addView(body("הטלפון שלך מסונן עכשיו כמו של ${PolicyStore.previewName(this@MainActivity)} עד ${clock(PolicyStore.previewUntil(this@MainActivity))}. פתחו אפליקציה, אתר או תמונה שחסמתם ותראו.", Ui.TEXT, 13f))
            addView(button("⏹ עצור את הניסיון", Kind.SECONDARY) { PolicyStore.stopPreview(this@MainActivity); toast("הניסיון הסתיים"); refreshCurrent() })
            return@apply
        }
        addView(body("החסימות של $name (תוכן, אתרים, אפליקציות ומילים) יפעלו בטלפון הזה לזמן קצר, כדי לראות שהכול עובד. מגבלות זמן ונעילה לא יופעלו אצלך.", size = 13f))
        addView(row().apply {
            listOf(5, 15, 30).forEach { m ->
                addView(button("$m דק׳", Kind.SECONDARY) { startTrial(c, m) }
                    .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
            }
        })
    }

    private fun startTrial(c: JSONObject, minutes: Int) {
        if (PolicyStore.isManaged(this)) return toast("אפשר לנסות רק בטלפון של ההורה")
        PolicyStore.startPreview(this, c.optString("name"), c.optJSONObject("settings") ?: JSONObject(), minutes)
        if (!VeilaAccessibilityService.running) {
            toast("כדי שהחסימה תפעל בטלפון הזה, מפעילים את Veila פעם אחת בהגדרות הנגישות")
            go(::enableService)
        } else {
            toast("🧪 הניסיון התחיל ל-$minutes דקות")
            refreshCurrent()
        }
    }

    private fun childScreen(id: String) {
        val c = childJson(id) ?: return parentHome()
        val now = System.currentTimeMillis()
        val name = c.optString("name")
        val settings = Draft.fromJson(c.optJSONObject("settings") ?: JSONObject())
        val limit = settings.policy.dailyLimitMin
        val used = usageOf(c)
        fun act(body: JSONObject, done: String) = bg({ Account.api(this, "PUT", "/api/children/$id", body) }) { r ->
            replaceChild(r.getJSONObject("child")); toast(done); refreshCurrent()
        }
        screen {
            addView(backRow())
            addView(card(18).apply {
                addView(row().apply {
                    addView(avatar(name, Ui.parseColor(c.optString("color")), 58))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), 0, dp(10), 0)
                        addView(title(name, 24f))
                        addView(body("${blockedOf(c)} תכנים הוסתרו", size = 13f))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(ring(if (limit > 0) used.toFloat() / limit else 0f, minutesText(used), if (limit > 0) "מתוך ${minutesText(limit)}" else "היום", 96))
                })
            })
            protectionStatus(c)?.let { addView(it) }
            addView(tryOnMyPhoneCard(c))
            val lock = c.optLong("lock_until"); val pass = c.optLong("pass_until")
            addView(card().apply {
                addView(title(when {
                    lock > now -> "🔒 נעול עד ${clock(lock)}"
                    pass > now -> "⏱ זמן נוסף עד ${clock(pass)}"
                    else -> "פעולות מהירות"
                }, 18f))
                addView(body("מגיע למכשירים של $name תוך שנייה כשהמסך שלהם דולק. שיחות זמינות תמיד.", size = 12f))
                addView(row().apply {
                    listOf(5, 15, 30).forEach { m ->
                        addView(button("+$m דק׳", Kind.PRIMARY) { act(JSONObject().put("pass_minutes", m), "ניתנו עוד $m דקות ל$name") }
                            .compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                    }
                    addView(button("אחר…", Kind.SECONDARY) {
                        customTime("כמה זמן לתת ל$name?") { m -> act(JSONObject().put("pass_minutes", m), "ניתנו עוד ${Durations.text(m)} ל$name") }
                    }.compact().apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                })
                if (lock > now) addView(button("🔓 שחרר נעילה", Kind.SECONDARY) { act(JSONObject().put("lock_minutes", 0), "הנעילה שוחררה") })
                else addView(button("🔒 נעל עכשיו…", Kind.SECONDARY) {
                    val opts = listOf(15 to "ל-15 דקות", 30 to "לחצי שעה", 60 to "לשעה", 120 to "לשעתיים", 720 to "עד הבוקר", -1 to "זמן אחר…")
                    AlertDialog.Builder(this@MainActivity).setTitle("לנעול את המכשירים של $name")
                        .setItems(opts.map { it.second }.toTypedArray()) { _, i ->
                            if (opts[i].first < 0) customTime("לכמה זמן לנעול?", 7 * 24 * 60.0) { m -> act(JSONObject().put("lock_minutes", m), "ננעל ל-${Durations.text(m)}") }
                            else act(JSONObject().put("lock_minutes", opts[i].first), "ננעל")
                        }
                        .show()
                })
                if (pass > now) addView(button("בטל זמן נוסף", Kind.GHOST) { act(JSONObject().put("pass_minutes", 0), "הזמן הנוסף בוטל") })
                val free = c.optLong("free_until")
                if (free > now) {
                    addView(pill("⏸ הסינון מושהה עד ${clock(free)}", Ui.AMBER))
                    addView(button("החזר את הסינון עכשיו", Kind.GHOST) { act(JSONObject().put("free_minutes", 0), "הסינון חזר") })
                } else addView(button("⏸ השהה סינון תוכן…", Kind.GHOST) {
                    val opts = listOf(10 to "ל-10 דקות", 30 to "לחצי שעה", 60 to "לשעה", -1 to "זמן אחר…")
                    AlertDialog.Builder(this@MainActivity).setTitle("להשהות את הסתרת התוכן אצל $name?")
                        .setItems(opts.map { it.second }.toTypedArray()) { _, i ->
                            if (opts[i].first < 0) customTime("לכמה זמן להשהות?") { m -> act(JSONObject().put("free_minutes", m), "הסינון הושהה ל-${Durations.text(m)}") }
                            else act(JSONObject().put("free_minutes", opts[i].first), "הסינון הושהה")
                        }
                        .show()
                })
            })
            addView(card().apply {
                addView(row().apply {
                    addView(title("מכשירים", 18f), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(this@MainActivity).apply {
                        text = "＋ חבר מכשיר"; setTextColor(Ui.INK); typeface = Ui.BOLD; textSize = 13f
                        setPadding(dp(14), dp(8), dp(14), dp(8))
                        background = Ui.rounded(this@MainActivity, Ui.LIME, 999)
                        setOnClickListener { go { connectDevice(id, name) } }
                    })
                })
                val devices = c.optJSONArray("devices") ?: JSONArray()
                if (devices.length() == 0) addView(body("עוד לא חובר מכשיר. לחצו \"חבר מכשיר\" לקבלת קוד.", size = 13f))
                for (i in 0 until devices.length()) addView(deviceRow(devices.getJSONObject(i)))
            })
            val usage = mutableMapOf<String, Int>()
            val devs = c.optJSONArray("devices") ?: JSONArray()
            for (i in 0 until devs.length()) devs.getJSONObject(i).optJSONObject("report")?.optJSONObject("usage_min")?.let { u ->
                u.keys().forEach { k -> usage[k] = (usage[k] ?: 0) + u.optInt(k) }
            }
            if (usage.isNotEmpty()) addView(card().apply {
                addView(title("זמן מסך היום", 18f))
                val top = usage.entries.sortedByDescending { it.value }.take(6)
                val max = top.first().value.coerceAtLeast(1)
                top.forEach { (app, min) -> addView(usageRow(app, min, max)) }
            })
            val history = (c.optJSONObject("pending") ?: c.optJSONObject("settings"))?.optBoolean("history") == true
            if (history) addView(button("📊 היסטוריית שימוש של $name", Kind.SECONDARY) { go { historyScreen(id, name, 0) } })
            addView(button("⚙ ההגדרות של $name", Kind.PRIMARY) { go { editorScreen(id, name) } })
            addView(button("מחק את הפרופיל", Kind.DANGER) {
                AlertDialog.Builder(this@MainActivity).setTitle("למחוק את $name?")
                    .setMessage("כל המכשירים של $name ינותקו מההגנה.")
                    .setPositiveButton("מחק") { _, _ ->
                        bg({ Account.api(this@MainActivity, "DELETE", "/api/children/$id"); Account.api(this@MainActivity, "GET", "/api/me") }) {
                            me = it; onBackPressed()
                        }
                    }
                    .setNegativeButton("ביטול", null).show()
            })
        }
    }

    /** Which apps the child used on [daysAgo] (0 = today), from when to when. */
    private fun historyScreen(id: String, name: String, daysAgo: Int) {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, -daysAgo)
        }.timeInMillis
        val end = Calendar.getInstance().apply { timeInMillis = start; add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        loading()
        bg({ Account.api(this, "GET", "/api/children/$id/history?from=$start&to=$end").optJSONArray("sessions") ?: JSONArray() }) { list ->
            val hm = SimpleDateFormat("HH:mm", Locale.US)
            screen {
                addView(backRow())
                addView(title("📊 היסטוריית שימוש", 24f))
                addView(body(name, size = 14f))
                addView(HorizontalScrollView(this@MainActivity).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row().apply {
                        for (i in 0..6) {
                            val label = when (i) { 0 -> "היום"; 1 -> "אתמול"; else -> SimpleDateFormat("EEE d", Locale("he")).format(Date(start - (i - daysAgo) * 86_400_000L)) }
                            addView(button(label, if (i == daysAgo) Kind.PRIMARY else Kind.GHOST) { replace { historyScreen(id, name, i) } }
                                .compact().apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) } })
                        }
                    })
                })
                val items = (0 until list.length()).map { list.getJSONObject(it) }
                if (items.isEmpty()) addView(card().apply {
                    addView(body("אין שימוש שנשמר ביום הזה. ההיסטוריה נשמרת מהרגע שהפעלתם אותה.", size = 14f))
                }) else {
                    val first = items.minOf { it.optLong("start") }
                    val last = items.maxOf { it.optLong("end") }
                    val total = items.sumOf { it.optLong("end") - it.optLong("start") }
                    addView(card().apply {
                        addView(body("התחיל ב-${hm.format(Date(first))} · סיים ב-${hm.format(Date(last))} · סה״כ ${minutesText((total / 60_000).toInt())}", Ui.TEXT, 14f))
                    })
                    addView(card().apply {
                        items.take(300).forEach { x ->
                            val secs = ((x.optLong("end") - x.optLong("start")) / 1000).coerceAtLeast(1)
                            addView(row().apply {
                                setPadding(0, dp(8), 0, dp(8))
                                addView(body("${hm.format(Date(x.optLong("start")))}–${hm.format(Date(x.optLong("end")))}", Ui.MUTED, 13f).apply {
                                    textDirection = View.TEXT_DIRECTION_LTR
                                }, LinearLayout.LayoutParams(dp(96), -2))
                                addView(body(x.optString("app"), Ui.TEXT, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                                addView(body(Durations.text(secs / 60.0), Ui.MUTED, 12f))
                            })
                        }
                    })
                }
            }
        }
    }

    private fun deviceRow(d: JSONObject) = row().apply {
        setPadding(0, dp(10), 0, dp(6))
        val seen = d.optLong("last_seen")
        val online = System.currentTimeMillis() - seen < 8 * 60_000
        val report = d.optJSONObject("report") ?: JSONObject()
        addView(TextView(this@MainActivity).apply {
            text = if (d.optString("platform") == "browser") "💻" else "📱"; textSize = 20f; gravity = Gravity.CENTER
            background = Ui.rounded(this@MainActivity, Ui.CHIP, 14)
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            addView(title(d.optString("name"), 15f))
            addView(body(if (online) "● מחובר" else "נראה ${ago(seen)}", if (online) Ui.LIME else Ui.MUTED, 12f))
            if (report.has("service_on") && !report.optBoolean("service_on") && d.optString("platform") == "android")
                addView(body("⚠ הסינון כבוי במכשיר", Ui.AMBER, 12f))
            else if (report.has("admin_on") && !report.optBoolean("admin_on") && d.optString("platform") == "android")
                addView(body("⚠ ההגנה מפני הסרה כבויה. להפעלה: בטלפון של הילד ← כניסת הורה", Ui.AMBER, 12f).apply { tag = "admin-off-warn" })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(this@MainActivity).apply {
            text = "✕"; setTextColor(Ui.MUTED); textSize = 15f; gravity = Gravity.CENTER
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("לנתק את ${d.optString("name")}?")
                    .setMessage("המכשיר יפסיק לקבל הגדרות ויצא ממצב ילד.")
                    .setPositiveButton("נתק") { _, _ ->
                        bg({ Account.api(this@MainActivity, "DELETE", "/api/devices/${d.optString("id")}"); Account.api(this@MainActivity, "GET", "/api/me") }) { me = it; refreshCurrent() }
                    }
                    .setNegativeButton("ביטול", null).show()
            }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
    }

    private fun usageRow(app: String, min: Int, max: Int) = row().apply {
        setPadding(0, dp(5), 0, dp(5))
        addView(body(app, Ui.TEXT, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1.2f))
        val track = LinearLayout(this@MainActivity).apply {
            background = Ui.rounded(this@MainActivity, Color.rgb(236, 235, 243), 99)
            addView(View(this@MainActivity).apply { background = Ui.rounded(this@MainActivity, Ui.LIME, 99) },
                LinearLayout.LayoutParams(0, -1, min.toFloat()))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, -1, (max - min).toFloat().coerceAtLeast(0.001f)))
        }
        addView(track, LinearLayout.LayoutParams(0, dp(7), 2f).apply { setMargins(dp(10), 0, dp(10), 0) })
        addView(body(minutesText(min), size = 13f))
    }

    // ================================================================ settings editor (remote)

    /**
     * Edits a child's settings (or the self user's) on a copy, with a save bar.
     * [parent] is a parent session on the child's own device.
     */
    private fun editorScreen(childId: String, name: String, onDevice: Boolean = false) {
        val c = if (!onDevice) childJson(childId) else null
        val self = c?.optString("kind") == "self"
        val source = when {
            c != null -> c.optJSONObject("pending") ?: c.optJSONObject("settings") ?: JSONObject()
            else -> JSONObject().put("policy", PolicyStore.load(this).toJson())
                .put("blur", PolicyStore.blurStrength(this)).put("speed", PolicyStore.speed(this))
                .put("pin", PolicyStore.prefs(this).getString(PolicyStore.KEY_PIN, "").orEmpty())
                .put("block_color", PolicyStore.blockColor(this))
                .put("history", PolicyStore.prefs(this).getBoolean(PolicyStore.KEY_HISTORY, false))
                .put("word_style", PolicyStore.wordStyle(this))
        }
        val original = Draft.fromJson(source)
        val draft = original.copy()
        val apps = if (c == null || self) launcherApps() else {
            val set = sortedSetOf(String.CASE_INSENSITIVE_ORDER)
            val devs = c.optJSONArray("devices") ?: JSONArray()
            for (i in 0 until devs.length()) devs.getJSONObject(i).optJSONObject("report")?.let { r ->
                r.optJSONArray("apps")?.let { a -> for (j in 0 until a.length()) set += a.optString(j) }
                r.optJSONObject("usage_min")?.keys()?.forEach { set += it }
            }
            set.toList()
        }
        val browserOnly = c?.optJSONArray("devices")?.let { d -> d.length() > 0 && (0 until d.length()).all { d.getJSONObject(it).optString("platform") == "browser" } } ?: false

        // Saved automatically: every change goes out half a second after the last touch.
        val status = body("✔ כל שינוי נשמר אוטומטית", Ui.MUTED, 13f).apply { setPadding(0, dp(4), 0, dp(4)) }
        var announcedPending = false
        val saver = AutoSaver(
            delayMs = 600, retryMs = 4000,
            schedule = { ms, task -> frame.postDelayed({ if (!isDestroyed) task() }, ms) },
            save = { done ->
                val body = JSONObject().put("settings", draft.toJson())
                bg({
                    val r = if (onDevice) parentCall(body)
                    else Account.api(this@MainActivity, "PUT", "/api/children/$childId", body)
                    if (PolicyStore.isManaged(this@MainActivity)) runCatching { RemoteSync.sync(this@MainActivity) }
                    r
                }, { r ->
                    r.optJSONObject("child")?.let(::replaceChild)
                    done(true, r.optString("note"))
                }) { e -> status.tag = e.message; done(false, null) }
            },
            onState = { st ->
                status.setTextColor(when (st) { AutoSaver.State.FAILED -> Ui.AMBER; AutoSaver.State.SAVED -> Ui.LIME; else -> Ui.MUTED })
                status.text = when (st) {
                    AutoSaver.State.IDLE -> "✔ כל שינוי נשמר אוטומטית"
                    AutoSaver.State.WAITING, AutoSaver.State.SAVING -> "⟳ שומר…"
                    AutoSaver.State.SAVED -> "✔ נשמר"
                    AutoSaver.State.PENDING -> "⏳ נשמר. שינוי שמקל על ההגנה ייכנס לתוקף בעוד שעה"
                    AutoSaver.State.FAILED -> "⚠ לא נשמר (${(status.tag as? String) ?: "אין חיבור"}). מנסה שוב…"
                }
                if (st == AutoSaver.State.PENDING && !announcedPending) {
                    announcedPending = true
                    toast("⏳ השינוי ייכנס לתוקף בעוד שעה")
                }
            },
        )
        leaveHook = { saver.flush() }
        val editor = SettingsEditor(this, draft, apps, browserOnly) { saver.changed() }
        screen {
            addView(backRow())
            addView(title(if (self) "ההגדרות שלי" else "ההגדרות של $name", 26f))
            addView(body(
                if (self) "שינוי שמחמיר נכנס מיד. שינוי שמקל על ההגנה ייכנס לתוקף רק אחרי שעה."
                else "השינויים מגיעים לכל המכשירים של $name תוך כשנייה (כשהמסך שלהם דולק).",
                size = 13f,
            ))
            if (c?.optJSONObject("pending") != null) addView(pill("⏳ מוצגים השינויים שממתינים לכניסה לתוקף", Ui.AMBER))
            addView(status)
            addView(editor.build())
        }
    }

    private fun launcherApps(): List<String> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() }
            .distinct().sortedBy { it.lowercase() }
    }

    // ================================================================ activity & profile

    private fun LinearLayout.activityTab(m: JSONObject) {
        addView(title("פעילות", 28f))
        val items = m.optJSONArray("activity") ?: JSONArray()
        if (items.length() == 0) { addView(body("עוד אין פעילות.")); return }
        val icons = mapOf("lock" to "🔒", "pass" to "⏱", "settings" to "⚙", "device" to "📱", "child" to "🧒", "member" to "👥", "account" to "✨", "request" to "🙋", "guard" to "🛡")
        addView(card(8).apply {
            for (i in 0 until items.length()) {
                val a = items.getJSONObject(i)
                addView(row().apply {
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    addView(TextView(this@MainActivity).apply { text = icons[a.optString("kind")] ?: "•"; textSize = 18f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(36), -2))
                    addView(body(a.optString("detail"), Ui.TEXT, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(body(ago(parseIso(a.optString("created_at"))), size = 12f))
                })
            }
        })
    }

    /** Deletes this parent's account to start over: explains what goes, asks to type "מחק". */
    private fun deleteAccount(m: JSONObject) {
        val alone = (m.optJSONObject("family")?.optJSONArray("members")?.length() ?: 1) <= 1
        val kids = m.optJSONArray("children")?.length() ?: 0
        val what = if (!alone) "רק את/ה תצא/י מהמשפחה והחשבון שלך יימחק. ההורים האחרים והילדים נשארים כמו שהם."
        else "זה ימחק את החשבון" + (if (kids > 0) ", את הפרופילים של הילדים ($kids), את כל ההגדרות וההיסטוריה" else " ואת כל ההגדרות") +
            ". הטלפונים של הילדים ישתחררו מהשליטה בבדיקה הבאה שלהם. אי אפשר לבטל את זה."
        val f = input("הקלידו: מחק")
        val box = column(0).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(body(what, Ui.TEXT, 14f))
            addView(label("כדי לאשר, הקלידו: מחק"))
            addView(f)
        }
        val dlg = AlertDialog.Builder(this).setTitle("למחוק את החשבון?").setView(box)
            .setPositiveButton("מחק לצמיתות", null).setNegativeButton("ביטול", null).create()
        dlg.setOnShowListener {
            val ok = dlg.getButton(AlertDialog.BUTTON_POSITIVE)
            ok.isEnabled = false
            f.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { ok.isEnabled = s.toString().trim() == "מחק" }
            })
            ok.setOnClickListener {
                ok.isEnabled = false
                bg({
                    Account.api(this, "DELETE", "/api/me?confirm=" + java.net.URLEncoder.encode("מחק", "UTF-8"))
                    Account.signOut(this)
                    runCatching { RequestWatcher.cancel(this) }
                    if (PolicyStore.isManaged(this) && !PolicyStore.isChildDevice(this)) RemoteSync.unpairLocally(this)
                }, {
                    dlg.dismiss(); me = null; tab = "kids"
                    toast("✔ החשבון נמחק. אפשר לפתוח חשבון חדש.")
                    authMode = "signup"; replace(::welcome)
                }) { e -> ok.isEnabled = true; toast(e.message ?: "המחיקה נכשלה") }
            }
        }
        dlg.show()
    }

    private fun LinearLayout.profileTab(m: JSONObject) {
        val profile = m.optJSONObject("profile") ?: JSONObject()
        val user = m.optJSONObject("user") ?: JSONObject()
        addView(title("פרופיל", 28f))
        addView(card().apply {
            addView(row().apply {
                addView(avatar(profile.optString("name").ifEmpty { user.optString("email") }.uppercase(), Ui.AVATARS[1], 56))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), 0, 0, 0)
                    addView(title(profile.optString("name").ifEmpty { "בלי שם" }, 20f))
                    addView(body(user.optString("email"), size = 13f).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(button("שינוי שם", Kind.GHOST) {
                val f = input("השם שלך").apply { setText(profile.optString("name")) }
                AlertDialog.Builder(this@MainActivity).setTitle("השם שלך")
                    .setView(FrameLayout(this@MainActivity).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(f) })
                    .setPositiveButton("שמור") { _, _ -> bg({ Account.api(this@MainActivity, "POST", "/api/me", JSONObject().put("name", f.text.toString().trim())) }) { me = it; refreshCurrent() } }
                    .setNegativeButton("ביטול", null).show()
            })
        })
        val days = ((parseIso(profile.optString("trial_ends_at")) - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)
        addView(card().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.ACCENT_SOFT, Color.rgb(255, 236, 226))).apply {
                cornerRadius = dp(22).toFloat(); setStroke(dp(1), Color.rgb(221, 216, 250))
            }
            addView(title("✨ ניסיון חינם", 18f))
            addView(body("נשארו $days ימים. כל התכונות פתוחות.", Ui.TEXT, 14f))
        })
        if (profile.optString("account_type") == "parent") {
            val has = m.optJSONObject("family")?.optBoolean("has_pin") == true
            addView(card().apply {
                addView(title("🔑 קוד הורה", 18f))
                addView(body(if (has) "✔ מוגדר. בעזרתו פותחים את הטלפון של הילד כשהוא נחסם: עוד זמן, שחרור חסימה, שינוי הגדרות." else "⚠ עוד לא הוגדר.", if (has) Ui.TEXT else Ui.AMBER, 13f))
                addView(button(if (has) "החלפת קוד הורה" else "הגדרת קוד הורה", if (has) Kind.GHOST else Kind.PRIMARY) { changePin(has) })
            })
            addView(card().apply {
                addView(title("הורים במשפחה", 18f))
                val members = m.optJSONObject("family")?.optJSONArray("members") ?: JSONArray()
                for (i in 0 until members.length()) {
                    val p = members.getJSONObject(i)
                    addView(row().apply {
                        setPadding(0, dp(8), 0, dp(8))
                        addView(avatar(p.optString("name").ifEmpty { p.optString("email") }.uppercase(), Ui.AVATARS[(i + 1) % Ui.AVATARS.size], 38))
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(12), 0, 0, 0)
                            addView(title(p.optString("name").ifEmpty { "הורה" } + if (p.optBoolean("me")) " (אני)" else "", 15f))
                            addView(body(p.optString("email"), size = 12f).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(body(if (p.optString("role") == "owner") "בעלים" else "הורה", size = 12f))
                    })
                }
                addView(button("＋ הזמן הורה נוסף", Kind.PRIMARY) {
                    bg({ Account.api(this@MainActivity, "POST", "/api/family/invite") }) { r ->
                        val text = "הצטרפו אליי לניהול המשפחה ב-Veila: ${r.optString("link")}\n(או באפליקציה: פרופיל ← \"יש לי קוד הזמנה\" ← ${r.optString("code")})"
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "שליחת הזמנה"))
                    }
                })
                addView(button("יש לי קוד הזמנה", Kind.GHOST) {
                    val f = input("קוד הזמנה").apply { textDirection = View.TEXT_DIRECTION_LTR }
                    AlertDialog.Builder(this@MainActivity).setTitle("הצטרפות למשפחה")
                        .setView(FrameLayout(this@MainActivity).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(f) })
                        .setPositiveButton("הצטרף") { _, _ -> joinFamily(f.text.toString()) }
                        .setNegativeButton("ביטול", null).show()
                })
            })
        }
        addView(card().apply {
            addView(title("המכשיר הזה", 18f))
            val on = VeilaAccessibilityService.running
            addView(body(if (on) "● Veila פעילה כאן" else "○ הסינון לא פעיל בטלפון הזה", if (on) Ui.LIME else Ui.MUTED, 14f))
            addView(button("בדיקת מערכת", Kind.GHOST) { startActivity(Intent(this@MainActivity, TestActivity::class.java)) })
        })
        if (profile.optString("account_type") == "parent") addView(card().apply {
            addView(title("🔔 התראות מיידיות", 18f))
            val pushOn = me?.optBoolean("push_on") == true
            addView(body(if (pushOn) "✔ פועל: בקשות של הילדים מגיעות אליך מיד." else "האפליקציה בודקת בקשות חדשות כל כמה דקות כשהיא סגורה. כדי לקבל התראה ברגע שהילד מבקש, מפעילים התראות באתר, בדפדפן של הטלפון הזה (פעם אחת).", if (pushOn) Ui.LIME else Ui.MUTED, 13f))
            addView(button("הפעלת התראות מיידיות", Kind.SECONDARY) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Account.BASE + "/app?tab=profile"))) }
                    .onFailure { toast("לא נמצא דפדפן בטלפון") }
            })
        })
        if (profile.optString("account_type") == "parent") addView(card().apply {
            addView(title("מחיקת החשבון", 18f))
            addView(body("מוחק את החשבון שלך לגמרי, כדי שאפשר יהיה לפתוח חשבון חדש (גם עם אותו אימייל).", size = 13f))
            addView(button("מחק את החשבון שלי", Kind.DANGER) { deleteAccount(m) })
        })
        addView(button("התנתק", Kind.DANGER) {
            AlertDialog.Builder(this@MainActivity).setTitle("להתנתק?")
                .setPositiveButton("התנתק") { _, _ ->
                    bg({
                        Account.signOut(this@MainActivity)
                        runCatching { RequestWatcher.cancel(this@MainActivity) }
                        if (PolicyStore.isManaged(this@MainActivity) && !PolicyStore.isChildDevice(this@MainActivity)) RemoteSync.unpairLocally(this@MainActivity)
                    }) { me = null; tab = "kids"; replace(::welcome) }
                }
                .setNegativeButton("ביטול", null).show()
        })
    }

    private fun joinFamily(code: String) {
        pendingInvite = null
        bg({ Account.api(this, "POST", "/api/family/join", JSONObject().put("code", code.trim())) }, { m ->
            me = m; tab = "kids"; toast("הצטרפת למשפחה ✔"); replace(::parentHome)
        }) { e -> toast(e.message ?: "לא הצליח"); if (me?.optJSONObject("family") == null) replace(::setup) }
    }

    // ================================================================ self mode

    /** Self mode: this phone is the user's own protected device, connected to their profile. */
    private fun ensureSelfDevice() {
        if (PolicyStore.isManaged(this)) {
            bg({ runCatching { RemoteSync.sync(this) } }) { replace(::selfHome) }
            return
        }
        replace { loading("מכין את ההגנה שלך…") }
        bg({
            val kids = me?.optJSONArray("children") ?: JSONArray()
            val selfChild = (0 until kids.length()).map { kids.getJSONObject(it) }.firstOrNull { it.optString("kind") == "self" }
                ?: throw Account.ApiError("לא נמצא פרופיל")
            val code = Account.api(this, "POST", "/api/children/${selfChild.optString("id")}/code").optString("code")
            RemoteSync.pair(this, code, android.os.Build.MODEL)
        }, {
            replace(::selfHome)
            if (!VeilaAccessibilityService.running) go(::enableService)
        }) { e -> replace { offline(e.message ?: "") } }
    }

    private fun selfHome() {
        val m = me ?: return loading()
        val kids = m.optJSONArray("children") ?: JSONArray()
        val c = (0 until kids.length()).map { kids.getJSONObject(it) }.firstOrNull { it.optString("kind") == "self" }
        if (tab != "profile") tab = "kids"
        val bar = tabBar(listOf("kids" to "🛡  ההגנה שלי", "profile" to "👤  פרופיל"))
        screen(bottom = bar) {
            addView(space(6))
            if (tab == "profile") { profileTab(m); return@screen }
            val on = VeilaAccessibilityService.running
            addView(title("ההגנה שלי", 28f))
            addView(card().apply {
                addView(row().apply {
                    addView(TextView(this@MainActivity).apply { text = if (on) "🛡" else "⚠"; textSize = 30f }, LinearLayout.LayoutParams(dp(50), -2))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(title(if (on) "Veila פעילה" else "Veila כבויה", 19f, if (on) Ui.LIME else Ui.AMBER))
                        addView(body(if (on) "המסך נבדק בזמן אמת, בתוך הטלפון." else "צריך להפעיל אותה בהגדרות הנגישות.", size = 13f))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                })
                if (!on) addView(button("הפעל עכשיו", Kind.PRIMARY) { go(::enableService) })
            })
            val p = PolicyStore.load(this@MainActivity)
            val used = UsageTracker.total(this@MainActivity, setOf(packageName, "com.android.systemui")) / 60
            addView(row().apply {
                addView(stat(PolicyStore.prefs(this@MainActivity).getInt(PolicyStore.KEY_BLOCKED_COUNT, 0).toString(), "תכנים הוסתרו"), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                addView(stat(minutesText(used), if (p.dailyLimitMin > 0) "מתוך ${minutesText(p.dailyLimitMin)}" else "זמן מסך היום"), LinearLayout.LayoutParams(0, -2, 1f))
            })
            if (c != null && c.optJSONObject("pending") != null && c.optLong("pending_at") > System.currentTimeMillis()) {
                addView(card().apply {
                    background = Ui.rounded(this@MainActivity, Ui.AMBER_SOFT, 22, 1, WARN_LINE)
                    addView(title("⏳ שינוי ממתין", 17f, Ui.AMBER))
                    addView(body("הקלה בהגנה תיכנס לתוקף ב-${clock(c.optLong("pending_at"))}. רוצה לוותר עליה?", Ui.TEXT, 14f))
                    addView(button("בטל את השינוי", Kind.SECONDARY) {
                        bg({ Account.api(this@MainActivity, "PUT", "/api/children/${c.optString("id")}", JSONObject().put("cancel_pending", true)) }) { r ->
                            replaceChild(r.getJSONObject("child")); toast("כל הכבוד 💪"); refreshCurrent()
                        }
                    })
                })
            }
            addView(card().apply {
                addView(title("מה מוסתר", 17f))
                val hidden = Policy.CATEGORY_LABELS.filterKeys { p.hides(it) }.values
                addView(body(if (hidden.isEmpty()) "כלום" else hidden.joinToString(" · "), Ui.TEXT, 14f))
                addView(body("${p.blockedKeywords.size} מילים · ${p.blockedDomains.size} אתרים · ${p.blockedApps.size} אפליקציות", size = 13f))
            })
            if (c != null) addView(button("⚙ עריכת ההגדרות", Kind.PRIMARY) { go { editorScreen(c.optString("id"), c.optString("name")) } })
            addView(button("בדיקת מערכת", Kind.GHOST) { startActivity(Intent(this@MainActivity, TestActivity::class.java)) })
        }
    }

    // ================================================================ small widgets

    private fun logo(size: Int) = ImageView(this).apply {
        setImageResource(R.drawable.veila_logo)
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, v.width * 0.24f)
        }
        clipToOutline = true
        elevation = dp(12).toFloat()
    }

    private fun pulse(v: View) {
        v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(700).withEndAction {
            if (v.isAttachedToWindow) v.animate().scaleX(1f).scaleY(1f).setDuration(700).withEndAction { if (v.isAttachedToWindow) pulse(v) }.start()
        }.start()
    }

    private fun rise(v: View, delay: Long) {
        v.alpha = 0f; v.translationY = dp(14).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(420).setInterpolator(DecelerateInterpolator(1.5f)).start()
    }

    private fun ring(progress: Float, big: String, small: String, sizeDp: Int = 132) = FrameLayout(this).apply {
        addView(RingView(this@MainActivity, progress, if (progress >= 1f) Ui.AMBER else Ui.LIME), FrameLayout.LayoutParams(-1, -1))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(title(big, if (sizeDp < 110) 14f else 20f).apply { gravity = Gravity.CENTER; maxLines = 1 })
            addView(body(small, size = if (sizeDp < 110) 10f else 12f).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) })
        }, FrameLayout.LayoutParams(-1, -1))
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply { gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, dp(6), 0, dp(10)) }
    }

    private fun backRow() = row().apply {
        setPadding(0, dp(4), 0, dp(8))
        addView(TextView(this@MainActivity).apply {
            text = "→  חזרה"
            textSize = 15f
            setTextColor(Ui.MUTED)
            setPadding(dp(4), dp(8), dp(12), dp(8))
            @Suppress("DEPRECATION")
            setOnClickListener { onBackPressed() }
        })
    }

    private fun linkText(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Ui.MUTED)
        gravity = Gravity.CENTER
        paint.isUnderlineText = true
        setPadding(0, dp(12), 0, dp(6))
        setOnClickListener { onClick() }
    }

    private fun divider(text: String) = row(Gravity.CENTER).apply {
        setPadding(0, dp(14), 0, dp(6))
        fun line() = View(this@MainActivity).apply { setBackgroundColor(Ui.LINE) }
        addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
        addView(body(text, size = 12f).apply { setPadding(dp(12), 0, dp(12), 0) })
        addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
    }

    /** A time of day; within the next hour, or not on a whole minute, with seconds. */
    private fun clock(t: Long) = java.text.SimpleDateFormat(
        if (t - System.currentTimeMillis() < 3_600_000 && (t / 1000) % 60 != 0L) "HH:mm:ss" else "HH:mm", java.util.Locale.US,
    ).format(java.util.Date(t))

    private fun ago(t: Long): String {
        if (t <= 0) return "מזמן"
        val m = ((System.currentTimeMillis() - t) / 60_000).toInt()
        return when {
            m < 1 -> "עכשיו"
            m < 60 -> "לפני $m דק׳"
            m < 60 * 24 -> "לפני ${m / 60} שע׳"
            else -> "לפני ${m / 1440} ימים"
        }
    }

    private fun parseIso(s: String): Long = runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0L)

    companion object {
        const val EXTRA_PARENT_LOGIN = "parent_login"
        /** From a block screen: open "get the parent's permission" with what was blocked. */
        const val EXTRA_ASK_PARENT = "ask_parent"
        const val EXTRA_REQUEST_KIND = "request_kind"
        const val EXTRA_REQUEST_TARGET = "request_target"
        private const val PARENT_UNLOCK_MS = 10 * 60_000L
        private val PIN_RE = Regex("^\\d{4,8}$")
        /** Why a new parent code can't be saved, or null when it can. */
        fun pinProblem(pin: String, again: String): String? = when {
            pin.isEmpty() -> "הקלידו קוד הורה"
            !pin.all { it in '0'..'9' } -> "קוד הורה: ספרות בלבד"
            pin.length < 4 -> "קוד הורה: לפחות 4 ספרות"
            pin.length > 8 -> "קוד הורה: עד 8 ספרות"
            again.isEmpty() -> "הקלידו את הקוד פעם נוספת לאימות"
            pin != again -> "הקודים לא זהים"
            else -> null
        }
        private val REQUEST_TEXT = mapOf("time" to "עוד זמן", "site" to "אתר", "app" to "אפליקציה", "content" to "תוכן")
        private val REQUEST_VERB = mapOf("time" to "מבקש עוד זמן", "site" to "מבקש לפתוח אתר", "app" to "מבקש לפתוח אפליקציה", "content" to "מבקש לראות תוכן שנחסם")
    }
}

internal const val KEY_A11Y_CONSENT = "a11y_consent"

/** Shown before the accessibility service is switched on (Google Play's prominent disclosure). */
internal const val DISCLOSURE = "Veila משתמשת בשירות הנגישות של אנדרואיד כדי לראות מה מוצג במסך, וכך להסתיר תוכן לא מתאים, לחסום אתרים, חיפושים ואפליקציות שנבחרו, ולמדוד זמן מסך.\n\n" +
    "• התמונות והטקסט שעל המסך נבדקים בטלפון עצמו ולא נשלחים לשום מקום.\n" +
    "• להורה (אם המכשיר מחובר) נשלחים רק: כמה דברים הוסתרו, כמה זמן השתמשו בכל אפליקציה, רשימת האפליקציות המותקנות, דגם הטלפון, ובקשות שהילד שולח בעצמו. אם ההורה הפעיל היסטוריית שימוש: גם באיזו אפליקציה השתמשו ומתי (נמחק אחרי 30 יום).\n" +
    "• מילה שההורה חסם נמחקת אם מקלידים אותה. שום דבר אחר ממה שמקלידים לא נקרא ולא נשלח.\n" +
    "• Veila לא קוראת סיסמאות, לא מקליטה ולא שומרת צילומי מסך.\n\n" +
    "אפשר לכבות את השירות בכל רגע בהגדרות הנגישות (בטלפון של ילד: עם קוד ההורה).\n\nמדיניות הפרטיות המלאה: web-eosin-eta-59.vercel.app/privacy"

