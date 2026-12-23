package app.veila

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * On every common phone width, the side-by-side buttons (time, lock, approve) stay on one
 * line without cut text, and no button wraps to more than two lines.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ButtonFitTest(private val widthDp: Int, private val screenName: String) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{1} @ {0}dp")
        fun data(): List<Array<Any>> = listOf(320, 360, 393, 411, 480).flatMap { w ->
            listOf("parent_mode", "parent_home", "child_page", "child_lock", "editor").map { arrayOf<Any>(w, it) }
        }
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h800dp-xxhdpi")
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear().commit()
    }

    @After fun tearDown() { Account.offlineForTests = false }

    private fun buttons(v: View): List<Button> = when (v) {
        is Button -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun parentPhone(screen: (MainActivity) -> Unit): Activity {
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_SESSION,
            Account.Session("a", "r", System.currentTimeMillis() + 3_600_000, "p@example.com").toJson()).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        val kid = JSONObject().put("id", "c1").put("name", "נועה").put("kind", "child").put("color", "#c6f432").put("version", 1)
            .put("lock_until", 0).put("pass_until", 0).put("free_until", 0).put("settings", JSONObject()).put("devices", JSONArray())
        val req = JSONObject().put("id", "r1").put("child_id", "c1").put("child_name", "נועה").put("kind", "time").put("target", "YouTube")
            .put("status", "pending").put("created_at", System.currentTimeMillis())
        val me = JSONObject().put("user", JSONObject().put("email", "p@example.com"))
            .put("profile", JSONObject().put("name", "דנה").put("account_type", "parent").put("family_id", "f1"))
            .put("family", JSONObject().put("id", "f1").put("name", "המשפחה של דנה").put("has_pin", true).put("members", JSONArray()))
            .put("children", JSONArray().put(kid)).put("activity", JSONArray()).put("requests", JSONArray().put(req))
        MainActivity::class.java.getDeclaredField("me").apply { isAccessible = true }.set(a, me)
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { screen(a as MainActivity) })
        Screens.idle()
        return a
    }

    private fun call(a: MainActivity, name: String, vararg args: Any) =
        MainActivity::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(a, *args)

    private fun open(): Activity = when (screenName) {
        "parent_home" -> parentPhone { call(it, "parentHome") }
        "child_page" -> parentPhone { call(it, "childScreen", "c1") }
        "editor" -> parentPhone { call(it, "editorScreen", "c1", "נועה", false) }
        "child_lock" -> { Screens.childDevice(ctx); Robolectric.buildActivity(MainActivity::class.java).setup().get().also { Screens.idle() } }
        else -> {
            Screens.childDevice(ctx); Screens.setPin(ctx, "4826")
            val a = Robolectric.buildActivity(MainActivity::class.java, android.content.Intent(ctx, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_ASK_PARENT, true).putExtra(MainActivity.EXTRA_REQUEST_KIND, "time")).setup().get()
            Screens.idle()
            Screens.firstEdit(a.window.decorView)!!.setText("4826")
            Screens.find(a.window.decorView, "כניסה")!!.performClick()
            Thread.sleep(150); Screens.idle()
            a
        }
    }

    @Test fun buttonsFit() {
        val a = open()
        val root = a.window.decorView
        val px = (widthDp * a.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, px, root.measuredHeight)
        val list = buttons(root).filter { it.visibility == View.VISIBLE && it.width > 0 && it.layout != null }
        assertTrue("no buttons on $screenName", list.isNotEmpty())
        for (b in list) {
            val l = b.layout
            assertTrue("\"${b.text}\" has ${l.lineCount} lines at ${widthDp}dp", l.lineCount <= 2)
            if (b.maxLines == 1) assertTrue("\"${b.text}\" is cut at ${widthDp}dp", l.getEllipsisCount(0) == 0)
        }
    }
}

/**
 * Settings save themselves on the phone too: no save button, a status line that says so,
 * and touching a choice starts saving at once. On 4 phone widths.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutoSaveScreenTest(private val widthDp: Int) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}dp")
        fun data(): List<Array<Any>> = listOf(320, 360, 393, 480).map { arrayOf<Any>(it) }
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h800dp-xxhdpi")
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear().commit()
    }

    @After fun tearDown() { Account.offlineForTests = false }

    @Test fun savesByItself() {
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_SESSION,
            Account.Session("a", "r", System.currentTimeMillis() + 3_600_000, "p@example.com").toJson()).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        val kid = JSONObject().put("id", "c1").put("name", "נועה").put("kind", "child").put("color", "#c6f432").put("version", 1)
            .put("lock_until", 0).put("pass_until", 0).put("free_until", 0).put("settings", JSONObject()).put("devices", JSONArray())
        val me = JSONObject().put("user", JSONObject().put("email", "p@example.com"))
            .put("profile", JSONObject().put("name", "דנה").put("account_type", "parent").put("family_id", "f1"))
            .put("family", JSONObject().put("id", "f1").put("name", "המשפחה").put("has_pin", true).put("members", JSONArray()))
            .put("children", JSONArray().put(kid)).put("activity", JSONArray()).put("requests", JSONArray())
        MainActivity::class.java.getDeclaredField("me").apply { isAccessible = true }.set(a, me)
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.declaredMethods.first { it.name == "editorScreen" && it.parameterCount == 3 }.apply { isAccessible = true }.invoke(a, "c1", "נועה", false) })
        Screens.idle()
        val all = Screens.all(a)
        assertTrue("says changes save themselves", "כל שינוי נשמר אוטומטית" in all)
        assertTrue("no save button", Screens.texts(a.window.decorView).none { it.trim() == "שמור" })
        assertTrue("no 'unsaved changes' bar", "יש שינויים שלא נשמרו" !in all)
        Screens.find(a.window.decorView, "מותר")!!.performClick()
        Screens.idle()
        assertTrue("a touch starts saving", "שומר" in Screens.all(a))
        Screens.shot(a.window.decorView, "editor_${widthDp}")
    }
}

/** Deleting the parent account from the phone: explained, and only after typing "מחק". On 4 widths. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeleteAccountScreenTest(private val widthDp: Int) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}dp")
        fun data(): List<Array<Any>> = listOf(320, 360, 393, 480).map { arrayOf<Any>(it) }
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h800dp-xxhdpi")
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear().commit()
    }

    @After fun tearDown() { Account.offlineForTests = false }

    @Test fun asksBeforeDeleting() {
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_SESSION,
            Account.Session("a", "r", System.currentTimeMillis() + 3_600_000, "p@example.com").toJson()).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        val kid = JSONObject().put("id", "c1").put("name", "נועה").put("kind", "child").put("version", 1).put("settings", JSONObject()).put("devices", JSONArray())
        val me = JSONObject().put("user", JSONObject().put("email", "p@example.com"))
            .put("profile", JSONObject().put("name", "דנה").put("account_type", "parent").put("family_id", "f1").put("trial_ends_at", "2027-01-20T00:00:00Z"))
            .put("family", JSONObject().put("id", "f1").put("name", "המשפחה").put("has_pin", true)
                .put("members", JSONArray().put(JSONObject().put("user_id", "u1").put("name", "דנה").put("role", "owner").put("me", true))))
            .put("children", JSONArray().put(kid)).put("activity", JSONArray()).put("requests", JSONArray())
        MainActivity::class.java.getDeclaredField("me").apply { isAccessible = true }.set(a, me)
        MainActivity::class.java.getDeclaredField("tab").apply { isAccessible = true }.set(a, "profile")
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.declaredMethods.first { it.name == "parentHome" && it.parameterCount == 0 }.apply { isAccessible = true }.invoke(a) })
        Screens.idle()
        val btn = Screens.find(a.window.decorView, "מחק את החשבון שלי")
        assertTrue("delete-account button on the profile tab", btn != null)
        btn!!.performClick(); Screens.idle()
        val dlg = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog() as android.app.AlertDialog
        assertTrue(dlg.isShowing)
        val ok = dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
        assertTrue("disabled before typing", !ok.isEnabled)
        val text = Screens.texts(dlg.window!!.decorView).joinToString(" ")
        assertTrue("explains what goes: $text", "אי אפשר לבטל" in text)
        val edit = Screens.firstEdit(dlg.window!!.decorView)!!
        edit.setText("מחקק"); Screens.idle()
        assertTrue("wrong word keeps it disabled", !ok.isEnabled)
        edit.setText("מחק"); Screens.idle()
        assertTrue("typing מחק enables it", ok.isEnabled)
    }
}
