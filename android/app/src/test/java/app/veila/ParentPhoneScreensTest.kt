package app.veila

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The parent's own phone: home, child page, profile, requests and changing the parent code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ParentPhoneScreensTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear()
            .putString(PolicyStore.KEY_SESSION, Account.Session("test-access", "test-refresh", System.currentTimeMillis() + 3_600_000, "parent@example.com").toJson())
            .commit()
    }

    @After fun tearDown() { Account.offlineForTests = false }

    private fun child(id: String, name: String, extra: JSONObject.() -> Unit = {}) = JSONObject()
        .put("id", id).put("name", name).put("kind", "child").put("color", "#c6f432").put("version", 1)
        .put("lock_until", 0).put("pass_until", 0).put("free_until", 0).put("pending", JSONObject.NULL).put("pending_at", 0)
        .put("settings", JSONObject().put("speed", 2).put("block_color", "black"))
        .put("devices", JSONArray().put(JSONObject().put("id", "d-$id").put("name", "Galaxy").put("platform", "android")
            .put("last_seen", System.currentTimeMillis()).put("report", JSONObject().put("usage_min", JSONObject().put("YouTube", 42)).put("service_on", true))))
        .apply(extra)

    private fun me(hasPin: Boolean = true, kids: List<JSONObject> = listOf(child("c1", "נועה"), child("c2", "איתי")), requests: JSONArray = JSONArray()) = JSONObject()
        .put("user", JSONObject().put("id", "u1").put("email", "parent@example.com"))
        .put("profile", JSONObject().put("name", "דנה").put("account_type", "parent").put("family_id", "f1").put("plan", "trial"))
        .put("family", JSONObject().put("id", "f1").put("name", "המשפחה של דנה").put("has_pin", hasPin)
            .put("members", JSONArray().put(JSONObject().put("user_id", "u1").put("name", "דנה").put("email", "parent@example.com").put("role", "owner"))))
        .put("children", JSONArray(kids))
        .put("activity", JSONArray())
        .put("requests", requests)

    private fun open(m: JSONObject, tab: String = "kids", screen: (MainActivity) -> Unit = { call(it, "parentHome") }): MainActivity {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        MainActivity::class.java.getDeclaredField("me").apply { isAccessible = true }.set(a, m)
        MainActivity::class.java.getDeclaredField("tab").apply { isAccessible = true }.set(a, tab)
        val replace = MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
        replace.invoke(a, { screen(a) })
        Screens.idle()
        return a
    }

    private fun call(a: MainActivity, name: String, vararg args: Any) {
        val m = MainActivity::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        m.isAccessible = true
        m.invoke(a, *args)
    }

    private fun all(a: Activity) = Screens.all(a)

    // ---------------------------------------------------------------- home

    @Test fun homeGreetsTheParent() = assertTrue(all(open(me())).contains("שלום, דנה 👋"))
    @Test fun homeShowsFamilyName() = assertTrue(all(open(me())).contains("המשפחה של דנה"))
    @Test fun homeListsEveryChild() { val t = all(open(me())); assertTrue(t.contains("נועה")); assertTrue(t.contains("איתי")) }
    @Test fun homeOffersAddingAChild() = assertTrue(all(open(me())).contains("הוספת ילד") || all(open(me())).contains("הוסף ילד"))
    @Test fun homeHasNoSignInButton() { val t = Screens.texts(open(me()).window.decorView); assertFalse(t.any { it == "כניסה" || it == "התחברות" || it == "יש לי כבר חשבון" }) }
    @Test fun homeHasTabs() { val t = all(open(me())); assertTrue(t.contains("ילדים")); assertTrue(t.contains("פעילות")); assertTrue(t.contains("פרופיל")) }
    @Test fun missingCodeIsFlagged() = assertTrue(all(open(me(hasPin = false))).contains("🔑 עוד לא הגדרתם קוד הורה"))
    @Test fun setCodeIsNotFlagged() = assertFalse(all(open(me(hasPin = true))).contains("עוד לא הגדרתם קוד הורה"))
    @Test fun emptyFamilyExplainsTheSteps() = assertTrue(all(open(me(kids = emptyList()))).contains("איך מתחילים?"))
    @Test fun homeScreenshot() = Screens.shot(open(me(requests = JSONArray().put(req("r1", "time", "YouTube")))).window.decorView, "parent_home")

    private fun req(id: String, kind: String, target: String, status: String = "pending") = JSONObject()
        .put("id", id).put("child_id", "c1").put("child_name", "נועה").put("kind", kind).put("target", target)
        .put("status", status).put("answer", "").put("created_at", System.currentTimeMillis() - 60_000).put("decided_at", 0)

    // ---------------------------------------------------------------- requests

    @Test fun pendingRequestsAreShown() = assertTrue(all(open(me(requests = JSONArray().put(req("r1", "time", ""))))).contains("🙋 בקשות ממתינות (1)"))
    @Test fun answeredRequestsAreHidden() = assertFalse(all(open(me(requests = JSONArray().put(req("r1", "time", "", "approved"))))).contains("בקשות ממתינות"))
    @Test fun timeRequestOffersMinutes() { val t = all(open(me(requests = JSONArray().put(req("r1", "time", ""))))); for (m in listOf(15, 30, 60)) assertTrue(t.contains("✔ $m דק׳")) }
    @Test fun contentRequestOffersMinutes() = assertTrue(all(open(me(requests = JSONArray().put(req("r1", "content", "נשק"))))).contains("✔ 15 דק׳"))
    @Test fun siteRequestOffersApprove() { val t = all(open(me(requests = JSONArray().put(req("r1", "site", "example.com"))))); assertTrue(t.contains("✔ אשר")); assertTrue(t.contains("example.com")) }
    @Test fun appRequestOffersApprove() = assertTrue(all(open(me(requests = JSONArray().put(req("r1", "app", "TikTok"))))).contains("✔ אשר"))
    @Test fun requestNamesTheChild() = assertTrue(all(open(me(requests = JSONArray().put(req("r1", "app", "TikTok"))))).contains("נועה"))
    @Test fun manyRequestsCounted() {
        val arr = JSONArray(); (1..4).forEach { arr.put(req("r$it", "site", "s$it.com")) }
        assertTrue(all(open(me(requests = arr))).contains("(4)"))
    }

    // ---------------------------------------------------------------- profile + parent code

    @Test fun profileShowsParentCodeCard() = assertTrue(all(open(me(), "profile")).contains("🔑 קוד הורה"))
    @Test fun profileScreenshot() = Screens.shot(open(me(), "profile").window.decorView, "parent_profile")

    private fun pinDialog(a: MainActivity, has: Boolean): AlertDialog {
        call(a, "changePin", has)
        Screens.idle()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private fun edits(d: AlertDialog): List<EditText> {
        fun walk(v: android.view.View): List<EditText> = when (v) {
            is EditText -> listOf(v)
            is android.view.ViewGroup -> (0 until v.childCount).flatMap { walk(v.getChildAt(it)) }
            else -> emptyList()
        }
        return walk(d.window!!.decorView)
    }

    private fun errorText(d: AlertDialog): String = Screens.texts(d.window!!.decorView).joinToString("\n")

    @Test fun codeDialogHasTwoFields() = assertEquals(2, edits(pinDialog(open(me()), true)).size)

    @Test fun shortCodeKeepsDialogOpenWithError() {
        val d = pinDialog(open(me()), true)
        edits(d)[0].setText("12"); edits(d)[1].setText("12")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Screens.idle()
        assertTrue(d.isShowing)
        assertTrue(errorText(d).contains("לפחות 4 ספרות"))
    }

    @Test fun mismatchKeepsDialogOpenWithError() {
        val d = pinDialog(open(me()), true)
        edits(d)[0].setText("1234"); edits(d)[1].setText("1243")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Screens.idle()
        assertTrue(d.isShowing)
        assertTrue(errorText(d).contains("הקודים לא זהים"))
    }

    @Test fun emptyConfirmAsksAgain() {
        val d = pinDialog(open(me()), true)
        edits(d)[0].setText("1234")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Screens.idle()
        assertTrue(errorText(d).contains("פעם נוספת"))
    }

    @Test fun offlineSaveShowsTheErrorInTheDialog() {
        val d = pinDialog(open(me()), true)
        edits(d)[0].setText("2468"); edits(d)[1].setText("2468")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        Thread.sleep(200); Screens.idle()
        assertTrue(d.isShowing)
        assertTrue(errorText(d), errorText(d).contains("אין חיבור לאינטרנט"))
        assertTrue(d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled)
    }

    @Test fun codeFieldsAreNumericPasswords() {
        val d = pinDialog(open(me()), false)
        edits(d).forEach { e ->
            assertEquals(android.text.InputType.TYPE_CLASS_NUMBER, e.inputType and android.text.InputType.TYPE_MASK_CLASS)
            assertEquals(android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD, e.inputType and android.text.InputType.TYPE_MASK_VARIATION)
        }
    }

    @Test fun codeFieldsCapAtEightDigits() {
        val d = pinDialog(open(me()), false)
        val e = edits(d)[0]
        e.setText("123456789012")
        assertEquals(8, e.text.length)
    }

    @Test fun dialogExplainsTheCode() = assertTrue(errorText(pinDialog(open(me(hasPin = false)), false)).contains("4–8 ספרות"))

    // ---------------------------------------------------------------- child page

    @Test fun childPageShowsName() = assertTrue(all(open(me()) { call(it, "childScreen", "c1") }).contains("נועה"))
    @Test fun childPageOffersMoreTime() = assertTrue(all(open(me()) { call(it, "childScreen", "c1") }).contains("+30 דק׳") || all(open(me()) { call(it, "childScreen", "c1") }).contains("30 דק׳"))
    @Test fun childPageOffersLock() = assertTrue(all(open(me()) { call(it, "childScreen", "c1") }).contains("נעילה") || all(open(me()) { call(it, "childScreen", "c1") }).contains("נעל"))
    @Test fun childPageShowsPausedFilter() {
        val kid = child("c1", "נועה") { put("free_until", System.currentTimeMillis() + 10 * 60_000) }
        assertTrue(all(open(me(kids = listOf(kid))) { call(it, "childScreen", "c1") }).contains("מושהה"))
    }
    @Test fun childPageScreenshot() = Screens.shot(open(me()) { call(it, "childScreen", "c1") }.window.decorView, "parent_child_page")
    @Test fun unknownChildFallsBackHome() = assertTrue(all(open(me()) { call(it, "childScreen", "nope") }).contains("שלום, דנה"))

    // ---------------------------------------------------------------- connect a device

    @Test fun connectOfflineSaysNoInternet() {
        val a = open(me()) { call(it, "connectDevice", "c1", "נועה") }
        Thread.sleep(200); Screens.idle()
        assertTrue(all(a).contains("חיבור מכשיר של נועה"))
        assertNull(Screens.find(a.window.decorView, "📋 העתק קוד")) // no code without internet
    }

    @Test fun pinRules() {
        assertNull(MainActivity.pinProblem("1234", "1234"))
        assertNull(MainActivity.pinProblem("12345678", "12345678"))
        assertNotNull(MainActivity.pinProblem("", ""))
        assertNotNull(MainActivity.pinProblem("123", "123"))
        assertNotNull(MainActivity.pinProblem("123456789", "123456789"))
        assertNotNull(MainActivity.pinProblem("12a4", "12a4"))
        assertNotNull(MainActivity.pinProblem("١٢٣٤", "١٢٣٤"))
        assertNotNull(MainActivity.pinProblem("1234", "1235"))
        assertNotNull(MainActivity.pinProblem("1234", ""))
    }
}
