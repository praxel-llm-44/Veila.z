package app.veila

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A parent tries a child's settings on their own phone, and sees whether the child is protected at all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TryOnMyPhoneTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear()
            .putString(PolicyStore.KEY_SESSION, Account.Session("a", "r", now + 3_600_000, "p@example.com").toJson()).commit()
    }

    @After fun tearDown() { Account.offlineForTests = false }

    private fun childSettings(): JSONObject {
        val cats = JSONObject(); Policy.CATEGORY_LABELS.keys.forEach { cats.put(it, "allow") }
        cats.put("weapons", "block"); cats.put("nudity", "block"); cats.put("gambling", "blur")
        return JSONObject().put("speed", 3).put("blur", 90).put("block_color", "white")
            .put("policy", JSONObject().put("mode", "parent").put("sensitivity", "strict").put("categories", cats)
                .put("blocked_apps", JSONArray(listOf("טיקטוק", "Roblox"))).put("blocked_domains", JSONArray(listOf("poki.com")))
                .put("blocked_keywords", JSONArray(listOf("נשק"))).put("daily_limit_min", 1))
    }

    private fun child(devices: JSONArray = JSONArray()) = JSONObject().put("id", "c1").put("name", "זוהר ילד").put("color", "#c6f432")
        .put("settings", childSettings()).put("devices", devices)

    // ---------------------------------------------------------------- the rules applied

    @Test fun nothingBeforeTheTrial() = assertFalse(PolicyStore.previewActive(ctx))

    @Test fun trialAppliesTheChildsCategories() {
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15)
        val p = PolicyStore.load(ctx)
        assertTrue(p.hides("weapons")); assertEquals(Action.BLOCK, p.action("weapons"))
        assertEquals(Action.BLUR, p.action("gambling"))
        assertFalse(p.hides("violence"))
        assertEquals("strict", p.sensitivity)
    }

    @Test fun trialAppliesBlockedAppsSitesAndWords() {
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15)
        val p = PolicyStore.load(ctx)
        assertTrue(Rules.anyAppMatches(p.blockedApps, "TikTok", "com.zhiliaoapp.musically"))
        assertTrue(Rules.anyAppMatches(p.blockedApps, "Roblox", "com.roblox.client"))
        assertNotNull(Rules.blockedSite("https://www.poki.com/he", p.blockedDomains, p.allowedDomains))
        assertEquals("keyword", Keywords.match("תמונות נשק", p))
        assertEquals("שלום", Keywords.stripTyped("שלום נשק", p.blockedKeywords)!!.first)
    }

    @Test fun trialAppliesSpeedColourAndBlur() {
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15)
        assertEquals(3, PolicyStore.speed(ctx))
        assertEquals("white", PolicyStore.blockColor(ctx))
        assertEquals(90, PolicyStore.blurStrength(ctx))
    }

    @Test fun trialEnds() {
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15, now - 16 * 60_000)
        assertFalse(PolicyStore.previewActive(ctx))
        assertFalse(PolicyStore.load(ctx).hides("weapons"))
        assertEquals("black", PolicyStore.blockColor(ctx))
    }

    @Test fun stopEndsTheTrial() {
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15)
        PolicyStore.stopPreview(ctx)
        assertFalse(PolicyStore.previewActive(ctx))
        assertFalse(PolicyStore.load(ctx).hides("weapons"))
    }

    @Test fun neverOnAChildsPhone() {
        Screens.childDevice(ctx)
        PolicyStore.startPreview(ctx, "x", childSettings(), 15)
        assertFalse(PolicyStore.previewActive(ctx))
    }

    @Test fun ownSettingsComeBack() {
        val own = Policy.DEFAULT
        PolicyStore.save(ctx, own)
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15)
        PolicyStore.stopPreview(ctx)
        assertEquals(own.action("weapons"), PolicyStore.load(ctx).action("weapons"))
    }

    @Test fun emptySettingsAreSafe() {
        PolicyStore.startPreview(ctx, "x", JSONObject(), 5)
        assertTrue(PolicyStore.previewActive(ctx))
        PolicyStore.load(ctx) // no crash, defaults
        assertEquals(2, PolicyStore.speed(ctx))
    }

    // ---------------------------------------------------------------- screens

    private fun openChild(c: JSONObject): MainActivity {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        val me = JSONObject().put("user", JSONObject().put("email", "p@example.com"))
            .put("profile", JSONObject().put("name", "זוהר").put("account_type", "parent").put("family_id", "f1"))
            .put("family", JSONObject().put("id", "f1").put("name", "המשפחה").put("has_pin", true).put("members", JSONArray()))
            .put("children", JSONArray().put(c)).put("activity", JSONArray()).put("requests", JSONArray())
        MainActivity::class.java.getDeclaredField("me").apply { isAccessible = true }.set(a, me)
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.getDeclaredMethod("childScreen", String::class.java).apply { isAccessible = true }.invoke(a, "c1") })
        Screens.idle()
        return a
    }

    @Test fun notConnectedIsExplained() {
        val t = Screens.all(openChild(child()))
        assertTrue(t.contains("⚠ הטלפון של זוהר ילד עוד לא מחובר"))
        assertTrue(t.contains("לא חוסמות כלום"))
        assertTrue(t.contains("📱 חבר את הטלפון של זוהר ילד"))
    }

    @Test fun notConnectedScreenshot() = Screens.shot(openChild(child()).window.decorView, "child_not_connected")

    @Test fun serviceOffIsFlagged() {
        val dev = JSONObject().put("id", "d1").put("name", "Galaxy").put("platform", "android").put("last_seen", now)
            .put("report", JSONObject().put("service_on", false))
        assertTrue(Screens.all(openChild(child(JSONArray().put(dev)))).contains("⚠ Veila כבויה ב"))
    }

    @Test fun connectedAndOnHasNoWarning() {
        val dev = JSONObject().put("id", "d1").put("name", "Galaxy").put("platform", "android").put("last_seen", now)
            .put("report", JSONObject().put("service_on", true))
        val t = Screens.all(openChild(child(JSONArray().put(dev))))
        assertFalse(t.contains("עוד לא מחובר"))
        assertFalse(t.contains("כבויה"))
    }

    @Test fun tryCardOffersMinutes() {
        val t = Screens.all(openChild(child()))
        assertTrue(t.contains("🧪 לנסות בטלפון שלי"))
        for (m in listOf(5, 15, 30)) assertTrue(t.contains("$m דק׳"))
    }

    @Test fun tappingTryStartsIt() {
        val a = openChild(child())
        Screens.find(a.window.decorView, "15 דק׳")!!.performClick()
        Screens.idle()
        assertTrue(PolicyStore.previewActive(ctx))
        assertEquals("זוהר ילד", PolicyStore.previewName(ctx))
        assertTrue(PolicyStore.load(ctx).hides("weapons"))
    }

    @Test fun serviceOffSendsToSetup() {
        val a = openChild(child())
        Screens.find(a.window.decorView, "5 דק׳")!!.performClick()
        Screens.idle()
        assertTrue(Screens.all(a).contains("שלב אחרון: הפעלת Veila"))
    }

    @Test fun activeTrialShowsStop() {
        PolicyStore.startPreview(ctx, "זוהר ילד", childSettings(), 15)
        val a = openChild(child())
        assertTrue(Screens.all(a).contains("⏹ עצור את הניסיון"))
        Screens.find(a.window.decorView, "⏹ עצור את הניסיון")!!.performClick()
        Screens.idle()
        assertFalse(PolicyStore.previewActive(ctx))
    }
}
