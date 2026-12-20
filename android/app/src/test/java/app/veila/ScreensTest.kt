package app.veila

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Helpers shared by the screen tests. */
object Screens {
    fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    fun find(v: View, text: String): TextView? = when {
        v is TextView && v.text.toString() == text -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), text) }
        else -> null
    }

    fun firstEdit(v: View): EditText? = when (v) {
        is EditText -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { firstEdit(v.getChildAt(it)) }
        else -> null
    }

    fun all(a: Activity) = texts(a.window.decorView).joinToString("\n")

    /** Renders [v] at phone size to a PNG (for looking at the screens without a device). */
    fun shot(v: View, name: String, w: Int = 1080, h: Int = 2340) {
        val dir = File(System.getProperty("veila.shots") ?: return).apply { mkdirs() }
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun childDevice(ctx: Context, name: String = "נועה") {
        PolicyStore.prefs(ctx).edit()
            .putString(PolicyStore.KEY_DEVICE_TOKEN, "00000000-0000-0000-0000-000000000000.secret")
            .putString(PolicyStore.KEY_DEVICE_KIND, "child")
            .putString(PolicyStore.KEY_CHILD_NAME, name)
            .putString(PolicyStore.KEY_CHILD_ID, "child-1")
            .commit()
    }

    fun setPin(ctx: Context, pin: String, salt: String = "s4lt") {
        PolicyStore.prefs(ctx).edit()
            .putString(PolicyStore.KEY_PIN_HASH, PolicyStore.pinHash(salt, pin))
            .putString(PolicyStore.KEY_PIN_SALT, salt)
            .commit()
    }

    fun idle() {
        repeat(5) { Thread.sleep(40); ShadowLooper.idleMainLooper() }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChildDeviceScreensTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear().commit()
        Screens.childDevice(ctx)
    }

    @After fun tearDown() { Account.offlineForTests = false }

    private fun open(intent: Intent? = null): Activity {
        val c = if (intent == null) Robolectric.buildActivity(MainActivity::class.java) else Robolectric.buildActivity(MainActivity::class.java, intent)
        val a = c.setup().get()
        Screens.idle()
        return a
    }

    private fun askIntent(kind: String, target: String) = Intent(ctx, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_ASK_PARENT, true)
        .putExtra(MainActivity.EXTRA_REQUEST_KIND, kind)
        .putExtra(MainActivity.EXTRA_REQUEST_TARGET, target)

    @Test fun lockedAppGreetsTheChild() {
        val a = open()
        assertTrue(Screens.all(a).contains("היי נועה"))
        Screens.shot(a.window.decorView, "child_lock")
    }

    @Test fun lockedAppHasNoDisconnect() {
        val all = Screens.all(open())
        assertFalse(all.contains("נתק"))
        assertFalse(all.contains("ניתוק"))
    }

    @Test fun lockedAppOffersParentPermission() = assertNotNull(Screens.find(open().window.decorView, "🙋 בקשה מההורה / כניסת הורה"))

    @Test fun blockScreenOpensPermissionScreen() {
        val a = open(askIntent("content", "נשק"))
        val all = Screens.all(a)
        assertTrue(all.contains("קבלת רשות מההורה"))
        assertTrue(all.contains("גישה לתוכן שנחסם (נשק)"))
        assertTrue(all.contains("שלח בקשה"))
        assertTrue(all.contains("🔑 ההורה כאן?"))
        Screens.shot(a.window.decorView, "ask_parent_content")
    }

    @Test fun timeRequestDescribesTime() = assertTrue(Screens.all(open(askIntent("time", ""))).contains("מבקשים: עוד זמן מסך"))

    @Test fun appLimitRequestNamesTheApp() = assertTrue(Screens.all(open(askIntent("time", "YouTube"))).contains("עוד זמן ב-YouTube"))

    @Test fun siteRequestNamesTheSite() = assertTrue(Screens.all(open(askIntent("site", "example.com"))).contains("גישה לאתר example.com"))

    @Test fun appRequestNamesTheApp() = assertTrue(Screens.all(open(askIntent("app", "TikTok"))).contains("גישה ל-TikTok"))

    @Test fun guardScreenHasOnlyTheParentCode() {
        val all = Screens.all(open(askIntent("", "")))
        assertFalse(all.contains("שלח בקשה"))
        assertTrue(all.contains("🔑 ההורה כאן?"))
    }

    private fun typePin(a: Activity, pin: String) {
        val root = a.window.decorView
        val field = generateSequence<View>(root) { null }.toList().let { Screens.firstEdit(root)!! }
        field.setText(pin)
        Screens.find(root, "כניסה")!!.performClick()
        Thread.sleep(150); Screens.idle()
    }

    @Test fun rightParentCodeOpensParentMode() {
        Screens.setPin(ctx, "4826")
        val a = open(askIntent("time", ""))
        typePin(a, "4826")
        val all = Screens.all(a)
        assertTrue(all, all.contains("🔓 מצב הורה · נסגר לבד אחרי 10 דקות"))
        assertTrue(all.contains("עוד זמן"))
        assertTrue(all.contains("שחרור חסימת תוכן"))
        assertTrue(all.contains("🚪 יציאה ממצב הורה"))
        assertTrue(PolicyStore.parentUnlocked(ctx))
        Screens.shot(a.window.decorView, "parent_mode_on_child")
    }

    @Test fun parentModeHasNoDisconnectButton() {
        Screens.setPin(ctx, "4826")
        val a = open(askIntent("time", ""))
        typePin(a, "4826")
        val root = a.window.decorView
        // No button that disconnects; only a note that the parent's own phone can do it.
        assertTrue(Screens.texts(root).none { it.startsWith("נתק") || it.startsWith("ניתוק") })
        assertTrue(Screens.all(a).contains("מהאפליקציה בטלפון של ההורה"))
    }

    @Test fun wrongParentCodeStaysLocked() {
        Screens.setPin(ctx, "4826")
        val a = open(askIntent("time", ""))
        typePin(a, "1111")
        val all = Screens.all(a)
        assertFalse(all.contains("מצב הורה ·"))
        assertFalse(PolicyStore.parentUnlocked(ctx))
        assertEquals(1, PolicyStore.prefs(ctx).getInt(PolicyStore.KEY_PIN_FAILS, 0))
    }

    @Test fun endingParentModeLocksAgain() {
        Screens.setPin(ctx, "4826")
        val a = open(askIntent("time", ""))
        typePin(a, "4826")
        Screens.find(a.window.decorView, "🚪 יציאה ממצב הורה")!!.performClick()
        Screens.idle()
        assertFalse(PolicyStore.parentUnlocked(ctx))
        assertTrue(Screens.all(a).contains("היי נועה"))
    }

    @Test fun answersFromTheParentAreShown() {
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_REQUESTS,
            """[{"id":"1","kind":"time","target":"","status":"approved","answer":"קיבלת עוד 30 דקות"},{"id":"2","kind":"site","target":"x.com","status":"denied","answer":""}]""").commit()
        val all = Screens.all(open())
        assertTrue(all.contains("✔ קיבלת עוד 30 דקות"))
        assertTrue(all.contains("✕ ההורה לא אישר"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ParentCodeOnDeviceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() { PolicyStore.prefs(ctx).edit().clear().commit() }

    @Test fun noCodeYet() = assertEquals(PolicyStore.PinResult.NoPin, PolicyStore.checkPinLocal(ctx, "1234"))

    @Test fun rightCode() {
        Screens.setPin(ctx, "1234")
        assertEquals(PolicyStore.PinResult.Ok, PolicyStore.checkPinLocal(ctx, "1234"))
    }

    @Test fun wrongCodeCountsDown() {
        Screens.setPin(ctx, "1234")
        for (left in 4 downTo 1) assertEquals(PolicyStore.PinResult.Wrong(left), PolicyStore.checkPinLocal(ctx, "0000"))
    }

    @Test fun fifthWrongCodeBlocks() {
        Screens.setPin(ctx, "1234")
        repeat(4) { PolicyStore.checkPinLocal(ctx, "0000") }
        assertEquals(PolicyStore.PinResult.Blocked(5), PolicyStore.checkPinLocal(ctx, "0000"))
    }

    @Test fun whileBlockedEvenTheRightCodeWaits() {
        Screens.setPin(ctx, "1234")
        repeat(5) { PolicyStore.checkPinLocal(ctx, "0000") }
        assertTrue(PolicyStore.checkPinLocal(ctx, "1234") is PolicyStore.PinResult.Blocked)
    }

    @Test fun rightCodeResetsTheCount() {
        Screens.setPin(ctx, "1234")
        repeat(3) { PolicyStore.checkPinLocal(ctx, "0000") }
        PolicyStore.checkPinLocal(ctx, "1234")
        assertEquals(PolicyStore.PinResult.Wrong(4), PolicyStore.checkPinLocal(ctx, "0000"))
    }

    @Test fun pausedFilterIsSeen() {
        PolicyStore.prefs(ctx).edit().putLong(PolicyStore.KEY_FREE_UNTIL, System.currentTimeMillis() + 60_000).commit()
        assertTrue(PolicyStore.filterPaused(ctx))
        PolicyStore.prefs(ctx).edit().putLong(PolicyStore.KEY_FREE_UNTIL, System.currentTimeMillis() - 1).commit()
        assertFalse(PolicyStore.filterPaused(ctx))
    }

    @Test fun blockColourDefaultsToBlack() = assertEquals("black", PolicyStore.blockColor(ctx))
}

/** The block screen drawn over other apps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BlockScreenTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var service: VeilaAccessibilityService

    @Before fun setUp() {
        PolicyStore.prefs(ctx).edit().clear().commit()
        service = Robolectric.setupService(VeilaAccessibilityService::class.java)
    }

    private fun view(message: String, category: String, request: Pair<String, String>?, onHome: () -> Unit = {}): View {
        val o = VeilOverlay(service)
        val m = VeilOverlay::class.java.getDeclaredMethod("fullView", String::class.java, String::class.java, Pair::class.java, Function0::class.java)
        m.isAccessible = true
        return m.invoke(o, message, category, request, onHome) as View
    }

    private fun bg(v: View) = (v.background as ColorDrawable).color

    @Test fun showsTheMessage() = assertTrue(Screens.texts(view("ההורים הגדירו שתוכן זה אסור", "weapons", "content" to "נשק")).contains("ההורים הגדירו שתוכן זה אסור"))

    @Test fun namesTheKindOfContent() = assertTrue(Screens.texts(view("x", "weapons", "content" to "נשק")).contains("סוג התוכן: נשק"))

    @Test fun homeButtonGoesHome() {
        var home = 0
        val v = view("x", "weapons", "content" to "נשק") { home++ }
        Screens.find(v, "חזרה למסך הבית")!!.performClick()
        assertEquals(1, home)
    }

    @Test fun childDeviceCanAskTheParent() {
        Screens.childDevice(ctx)
        val v = view("x", "weapons", "content" to "נשק")
        val ask = Screens.find(v, "🙋 להסרת המגבלה: קבלת רשות מההורה")
        assertNotNull(ask)
        ask!!.performClick()
        val started = shadowOf(service).nextStartedActivity
        assertEquals(MainActivity::class.java.name, started.component?.className)
        assertTrue(started.getBooleanExtra(MainActivity.EXTRA_ASK_PARENT, false))
        assertEquals("content", started.getStringExtra(MainActivity.EXTRA_REQUEST_KIND))
        assertEquals("נשק", started.getStringExtra(MainActivity.EXTRA_REQUEST_TARGET))
    }

    @Test fun guardOffersOnlyTheParentCode() {
        Screens.childDevice(ctx)
        val t = Screens.texts(view("🛡 ההגדרות של Veila מוגנות", "guard", null))
        assertTrue(t.contains("🔑 הורה? הקלידו קוד הורה"))
        assertFalse(t.any { it.contains("קבלת רשות") })
    }

    @Test fun ownPhoneHasNoParentButton() {
        val t = Screens.texts(view("x", "weapons", "content" to "נשק"))
        assertFalse(t.any { it.contains("קבלת רשות") || it.contains("קוד הורה") })
    }

    @Test fun blackByDefault() = assertEquals(android.graphics.Color.rgb(5, 6, 7), bg(view("x", "nudity", null)))

    @Test fun grayWhenChosen() {
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_BLOCK_COLOR, "gray").commit()
        assertEquals(android.graphics.Color.rgb(58, 61, 64), bg(view("x", "nudity", null)))
    }

    @Test fun whiteWhenChosenWithDarkText() {
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_BLOCK_COLOR, "white").commit()
        val v = view("ההורים הגדירו שתוכן זה אסור", "nudity", null)
        assertEquals(android.graphics.Color.rgb(246, 247, 245), bg(v))
        assertEquals(android.graphics.Color.rgb(20, 24, 27), Screens.find(v, "ההורים הגדירו שתוכן זה אסור")!!.currentTextColor)
    }

    @Test fun timeScreensMentionCalls() {
        for (k in listOf("bedtime", "daily", "applimit", "lock")) {
            assertTrue(k, Screens.texts(view("x", k, "time" to "")).contains("שיחות טלפון ומסך הבית זמינים תמיד."))
        }
    }

    @Test fun screenshots() {
        Screens.childDevice(ctx)
        for (c in listOf("black", "gray", "white")) {
            PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_BLOCK_COLOR, c).commit()
            Screens.shot(view("ההורים הגדירו שתוכן זה אסור", "weapons", "content" to "נשק"), "block_$c")
        }
        Screens.shot(view("האתר example.com חסום במכשיר הזה", "domain", "site" to "example.com"), "block_site")
        Screens.shot(view("⏰ זמן המסך להיום נגמר. נתראה מחר!", "daily", "time" to ""), "block_time")
    }
}
