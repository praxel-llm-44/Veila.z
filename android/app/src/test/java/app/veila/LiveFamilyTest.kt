package app.veila

import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real app code (pairing, sync, rules) against the real server, for a whole family:
 * two parents, two children, three phones (two for the first child). Each phone keeps its own
 * stored state, swapped in and out as if they were separate devices. Runs only when VEILA_LIVE
 * points at a running server (the local test server with its stand-in database).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
class LiveFamilyTest(private val family: Int) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "family {0}")
        fun data(): List<Array<Any>> = (1..60).map { arrayOf<Any>(it) }
        const val SB = "http://127.0.0.1:54321"
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val live = System.getProperty("veila.live").orEmpty()
    private var checks = 0

    @Before fun setUp() {
        assumeTrue("no live server", live.isNotEmpty())
        Account.BASE = live; RemoteSync.BASE = live
        PolicyStore.prefs(ctx).edit().clear().commit()
    }

    private fun check(msg: String, c: Boolean) { checks++; if (!c) fail("family $family: $msg") }
    private fun call(method: String, path: String, token: String?, body: JSONObject? = null, extra: Map<String, String> = emptyMap()): JSONObject =
        Account.call(method, "$live$path", body, (if (token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()) + extra)
    private fun signup(): String = Account.call("POST", "$SB/auth/v1/signup",
        JSONObject().put("email", "live$family.${System.nanoTime()}@t.com").put("password", "password123"), emptyMap()).getString("access_token")

    /** One phone's stored state. */
    private inner class Phone(val name: String) {
        var state: Map<String, *> = emptyMap<String, Any>()
        fun <T> use(block: () -> T): T {
            val p = PolicyStore.prefs(ctx)
            p.edit().clear().commit()
            val e = p.edit()
            for ((k, v) in state) when (v) {
                is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
                is Boolean -> e.putBoolean(k, v); is Float -> e.putFloat(k, v)
                is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
            }
            e.commit()
            try { return block() } finally { state = HashMap(p.all) }
        }
    }

    private fun settings(child: JSONObject) = child.getJSONObject("settings")
    private fun put(token: String, childId: String, body: JSONObject) = call("PUT", "/api/children/$childId", token, body)

    @Test fun firstEvening() {
        val pin = (1000 + family * 37 % 8999).toString()
        val dad = signup(); val mom = signup()
        call("POST", "/api/me", dad, JSONObject().put("name", "אבא").put("account_type", "parent").put("pin", pin))
        call("POST", "/api/me", mom, JSONObject().put("name", "אמא").put("account_type", "parent"))
        val invite = call("POST", "/api/family/invite", dad).getString("code")
        call("POST", "/api/family/join", mom, JSONObject().put("code", invite))
        val noa = call("POST", "/api/children", dad, JSONObject().put("name", "נועה").put("preset", "kids")).getJSONObject("child")
        val itay = call("POST", "/api/children", mom, JSONObject().put("name", "איתי").put("preset", "teens")).getJSONObject("child")
        // Noa: weapons and TikTok blocked. Itay: weapons allowed, nothing extra.
        val sn = settings(noa); sn.getJSONObject("policy").getJSONObject("categories").put("weapons", "block").put("gambling", "allow")
        sn.getJSONObject("policy").put("blocked_apps", JSONArray().put("TikTok"))
        put(dad, noa.getString("id"), JSONObject().put("settings", sn))
        val si = settings(itay); si.getJSONObject("policy").getJSONObject("categories").put("weapons", "allow").put("gambling", "allow")
        si.getJSONObject("policy").put("blocked_apps", JSONArray())
        put(mom, itay.getString("id"), JSONObject().put("settings", si))

        val phones = listOf(Phone("נועה-סמסונג"), Phone("נועה-טאבלט"), Phone("איתי-פיקסל"))
        val owner = listOf(noa, noa, itay)
        phones.forEachIndexed { i, ph ->
            val code = call("POST", "/api/children/${owner[i].getString("id")}/code", if (i % 2 == 0) dad else mom).getString("code")
            ph.use { RemoteSync.pair(ctx, code, ph.name) }
        }
        val tiktok = "com.zhiliad.android.ugc.trill"
        phones.forEachIndexed { i, ph -> ph.use {
            check("${ph.name} is managed", PolicyStore.isManaged(ctx) && PolicyStore.isChildDevice(ctx))
            check("${ph.name} knows its child", PolicyStore.prefs(ctx).getString(PolicyStore.KEY_CHILD_ID, "") == owner[i].getString("id"))
            check("${ph.name} has the parent code for offline use", PolicyStore.hasPin(ctx))
            val p = PolicyStore.load(ctx)
            val isNoa = i < 2
            check("${ph.name}: search 'נשק' blocked only for Noa", (Keywords.searchMatch("נשק", p) != null) == isNoa)
            check("${ph.name}: TikTok blocked only for Noa", Rules.anyAppMatches(p.blockedApps, "TikTok", tiktok) == isNoa)
            check("${ph.name}: everyday search never blocked", Keywords.searchMatch("מתכון לעוגה", p) == null)
        } }

        // Mom blocks gambling for Itay; only Itay's phone changes, Noa's phones keep their version.
        val cur = call("GET", "/api/me", mom).getJSONArray("children")
        val itayNow = (0 until cur.length()).map { cur.getJSONObject(it) }.first { it.getString("id") == itay.getString("id") }
        val s2 = settings(itayNow); s2.getJSONObject("policy").getJSONObject("categories").put("gambling", "block")
        put(mom, itay.getString("id"), JSONObject().put("settings", s2))
        val before = phones.map { ph -> ph.use { PolicyStore.prefs(ctx).getInt(PolicyStore.KEY_REMOTE_VERSION, 0) } }
        phones.forEach { ph -> ph.use { RemoteSync.sync(ctx) } }
        phones.forEachIndexed { i, ph -> ph.use {
            val v = PolicyStore.prefs(ctx).getInt(PolicyStore.KEY_REMOTE_VERSION, 0)
            if (i < 2) check("${ph.name} unchanged", v == before[i]) else check("${ph.name} got the new version", v == before[i] + 1)
            check("${ph.name}: 'קזינו' search blocked only for Itay", (Keywords.searchMatch("קזינו", PolicyStore.load(ctx)) != null) == (i == 2))
        } }

        // Dad locks Noa: both of her devices lock, Itay's doesn't.
        put(dad, noa.getString("id"), JSONObject().put("lock_minutes", 15))
        phones.forEachIndexed { i, ph -> ph.use {
            RemoteSync.sync(ctx)
            val locked = PolicyStore.prefs(ctx).getLong(PolicyStore.KEY_LOCK_UNTIL, 0) > System.currentTimeMillis()
            check("${ph.name}: lock only on Noa's devices", locked == (i < 2))
        } }
        put(mom, noa.getString("id"), JSONObject().put("lock_minutes", 0))

        // Itay asks for more time from his phone; mom approves; his phone gets it.
        val req = phones[2].use { RemoteSync.sendRequest(ctx, "time", "") }
        check("request sent", req.optString("id").isNotEmpty())
        val both = listOf(dad, mom).map { t -> call("GET", "/api/me", t).getJSONArray("requests") }
        check("both parents see the request", both.all { a -> (0 until a.length()).any { a.getJSONObject(it).optString("id") == req.optString("id") } })
        call("POST", "/api/requests/${req.getString("id")}", mom, JSONObject().put("approve", true).put("minutes", 20))
        phones[2].use {
            RemoteSync.sync(ctx)
            val pass = PolicyStore.prefs(ctx).getLong(PolicyStore.KEY_PASS_UNTIL, 0) - System.currentTimeMillis()
            check("Itay got 20 minutes ($pass ms)", pass in 18 * 60_000L..21 * 60_000L)
        }
        phones[0].use { RemoteSync.sync(ctx); check("Noa didn't get Itay's time", PolicyStore.prefs(ctx).getLong(PolicyStore.KEY_PASS_UNTIL, 0) == 0L) }

        // The parent code works offline on every phone, and mom's new code reaches them all.
        phones.forEach { ph -> ph.use { check("${ph.name}: parent code offline", PolicyStore.checkPinLocal(ctx, pin) == PolicyStore.PinResult.Ok) } }
        val pin2 = ((pin.toInt() + 1111) % 9000 + 1000).toString()
        call("POST", "/api/me", mom, JSONObject().put("pin", pin2))
        phones.forEach { ph -> ph.use {
            RemoteSync.sync(ctx)
            check("${ph.name}: new code works", PolicyStore.checkPinLocal(ctx, pin2) == PolicyStore.PinResult.Ok)
            check("${ph.name}: old code no longer works", PolicyStore.checkPinLocal(ctx, pin) != PolicyStore.PinResult.Ok)
        } }

        // Dad removes Noa's tablet: it leaves parent control, her phone stays.
        val devs = call("GET", "/api/me", dad).getJSONArray("children")
        val tabletId = (0 until devs.length()).flatMap { c -> devs.getJSONObject(c).getJSONArray("devices").let { d -> (0 until d.length()).map { d.getJSONObject(it) } } }
            .first { it.getString("name") == "נועה-טאבלט" }.getString("id")
        call("DELETE", "/api/devices/$tabletId", dad)
        phones[1].use {
            val r = runCatching { RemoteSync.sync(ctx) }
            check("tablet told it was removed", r.exceptionOrNull()?.message == "unpaired")
            check("tablet left parent control", !PolicyStore.isManaged(ctx))
        }
        phones[0].use { RemoteSync.sync(ctx); check("Noa's phone still managed", PolicyStore.isManaged(ctx)) }

        // Dad deletes his account: mom keeps the family, the phones keep working.
        call("DELETE", "/api/me?confirm=" + java.net.URLEncoder.encode("מחק", "UTF-8"), dad)
        val momView = call("GET", "/api/me", mom)
        check("mom still has both children", momView.getJSONArray("children").length() == 2)
        listOf(phones[0], phones[2]).forEach { ph -> ph.use { RemoteSync.sync(ctx); check("${ph.name} still managed after dad left", PolicyStore.isManaged(ctx)) } }
        assertTrue(checks >= 30)
    }
}
