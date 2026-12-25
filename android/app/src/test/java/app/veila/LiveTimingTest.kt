package app.veila

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real app code against the local server: a parent's tap reaches the phone through the
 * one-second check, the time given is the time the phone gets (to the second), custom times,
 * and the usage history from the phone to the parent. Only with VEILA_LIVE.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTimingTest(private val family: Int) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "family {0}")
        fun data(): List<Array<Any>> = (1..40).map { arrayOf<Any>(it) }
        const val SB = "http://127.0.0.1:54321"
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val live = System.getProperty("veila.live").orEmpty()
    private val prefs get() = PolicyStore.prefs(ctx)

    @Before fun setUp() {
        assumeTrue("no live server", live.isNotEmpty())
        Account.BASE = live; RemoteSync.BASE = live
        prefs.edit().clear().commit()
    }

    private fun check(msg: String, c: Boolean) { if (!c) fail("family $family: $msg") }
    private fun call(method: String, path: String, token: String?, body: JSONObject? = null): JSONObject =
        Account.call(method, "$live$path", body, if (token != null) mapOf("Authorization" to "Bearer $token") else emptyMap())
    private fun signup(): String = Account.call("POST", "$SB/auth/v1/signup",
        JSONObject().put("email", "time$family.${System.nanoTime()}@t.com").put("password", "password123"), emptyMap()).getString("access_token")

    @Test fun exactTimes() {
        val dad = signup()
        call("POST", "/api/me", dad, JSONObject().put("name", "אבא").put("account_type", "parent").put("pin", "1357"))
        val kid = call("POST", "/api/children", dad, JSONObject().put("name", "רוני").put("preset", "kids")).getJSONObject("child")
        val id = kid.getString("id")
        val code = call("POST", "/api/children/$id/code", dad).getString("code")
        RemoteSync.pair(ctx, code, "Galaxy")
        RemoteSync.sync(ctx)
        // Same machine: the clock offset is tiny.
        check("clock offset small (${prefs.getLong(PolicyStore.KEY_CLOCK_OFFSET, 0)})", kotlin.math.abs(prefs.getLong(PolicyStore.KEY_CLOCK_OFFSET, 0)) < 500)
        check("nothing changed yet", !RemoteSync.pingChanged(ctx))

        val gifts = listOf(1.0, 4.5, 0.25, 9.0, 2 + 7 / 60.0, 1 / 60.0)
        for (m in gifts) {
            call("PUT", "/api/children/$id", dad, JSONObject().put("pass_minutes", 0))
            RemoteSync.sync(ctx)
            val given = System.currentTimeMillis()
            call("PUT", "/api/children/$id", dad, JSONObject().put("pass_minutes", m))
            // The phone hears of it on the next check, a moment later.
            Thread.sleep((family * 37L) % 700)
            check("ping sees the gift of $m", RemoteSync.pingChanged(ctx))
            val heard = System.currentTimeMillis()
            RemoteSync.sync(ctx)
            check("then nothing new", !RemoteSync.pingChanged(ctx))
            val end = prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0)
            val full = Math.round(m * 60) * 1000L
            // A full gift from the moment it arrived (within the time one sync takes).
            val left = end - heard
            check("gift $m: ${left}ms left after arriving, want ${full}", left in (full - 400)..(full + 300))
            check("gift $m: never less than given from the parent's tap", end - given >= full - 50)
            // Syncing again does not move the end.
            RemoteSync.sync(ctx)
            check("gift $m: end stays", prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0) == end)
        }
        // Lock for 2.5 minutes from the parent's phone.
        val lockedAt = System.currentTimeMillis()
        call("PUT", "/api/children/$id", dad, JSONObject().put("lock_minutes", 2.5))
        check("ping sees the lock", RemoteSync.pingChanged(ctx))
        RemoteSync.sync(ctx)
        val lockEnd = prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, 0)
        check("lock 2.5 min (${lockEnd - lockedAt})", lockEnd - lockedAt in 149_000..151_500)
        check("lock ends the extra time", prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0) == 0L)
        call("PUT", "/api/children/$id", dad, JSONObject().put("lock_minutes", 0))
        check("ping sees the unlock", RemoteSync.pingChanged(ctx))
        RemoteSync.sync(ctx)
        check("unlocked", prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, 0) == 0L)

        // A parent on the phone with no internet: custom time saved here, to the second.
        Account.offlineForTests = true
        try {
            val t = PolicyStore.now(ctx)
            check("offline gift queued", !RemoteSync.manageOrQueue(ctx, "1357", mapOf("pass_minutes" to 4.5), t))
            check("offline 4:30", prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0) - t == 270_000L)
        } finally { Account.offlineForTests = false }
        RemoteSync.sync(ctx)
        check("the queued gift reached the server", !RemoteSync.hasQueued(ctx))

        // Usage history: off → nothing sent; on → the phone's stretches reach the parent.
        val now = PolicyStore.now(ctx)
        UsageTracker.recordSession(ctx, "YouTube", now - 120_000, now - 60_000)
        RemoteSync.sync(ctx)
        var h = call("GET", "/api/children/$id/history?from=${now - 86_400_000}&to=${now + 60_000}", dad).getJSONArray("sessions")
        check("history off: nothing at the parent", h.length() == 0)
        val s = call("GET", "/api/me", dad).getJSONArray("children").getJSONObject(0).getJSONObject("settings")
        call("PUT", "/api/children/$id", dad, JSONObject().put("settings", s.put("history", true).put("word_style", "blur")))
        check("ping sees the new settings", RemoteSync.pingChanged(ctx))
        RemoteSync.sync(ctx)
        check("phone knows history is on", prefs.getBoolean(PolicyStore.KEY_HISTORY, false))
        check("phone knows words are blurred", PolicyStore.wordStyle(ctx) == "blur")
        val apps = listOf("WhatsApp", "מצלמה", "Roblox", "YouTube")
        apps.forEachIndexed { i, a -> UsageTracker.recordSession(ctx, a, now + i * 20_000L, now + i * 20_000L + 15_000) }
        UsageTracker.recordSession(ctx, "Glance", now + 100_000, now + 101_000) // too short to keep
        RemoteSync.sync(ctx)
        check("sent stretches are cleared on the phone", UsageTracker.pendingSessions(ctx).length() == 0)
        h = call("GET", "/api/children/$id/history?from=${now - 86_400_000}&to=${now + 3_600_000}", dad).getJSONArray("sessions")
        val got = (0 until h.length()).map { h.getJSONObject(it).getString("app") }.toSet()
        check("parent sees the stretches ($got)", got.containsAll(apps) && "Glance" !in got)
    }
}
