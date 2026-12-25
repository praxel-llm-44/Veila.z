package app.veila

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Seconds of screen time per app for today, kept on the phone. Resets at midnight. */
object UsageTracker {
    private const val KEY = "usage_today"
    private var day = ""
    private val seconds = HashMap<String, Int>()
    private var dirty = 0

    private fun today() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    @Synchronized
    private fun ensure(ctx: Context) {
        val d = today()
        if (d == day) return
        seconds.clear()
        day = d
        val raw = PolicyStore.prefs(ctx).getString(KEY, null) ?: return
        runCatching {
            val o = JSONObject(raw)
            if (o.optString("day") == d) {
                val apps = o.getJSONObject("apps")
                apps.keys().forEach { seconds[it] = apps.optInt(it) }
            }
        }
    }

    @Synchronized
    fun add(ctx: Context, pkg: String, secs: Int) {
        ensure(ctx)
        seconds[pkg] = (seconds[pkg] ?: 0) + secs
        dirty += secs
        if (dirty >= 30) save(ctx)
    }

    @Synchronized
    fun save(ctx: Context) {
        ensure(ctx)
        dirty = 0
        val o = JSONObject().put("day", day).put("apps", JSONObject(seconds as Map<*, *>))
        PolicyStore.prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    @Synchronized
    fun snapshot(ctx: Context): Map<String, Int> { ensure(ctx); return HashMap(seconds) }

    fun secondsFor(ctx: Context, pkg: String) = snapshot(ctx)[pkg] ?: 0

    fun total(ctx: Context, exclude: Set<String>) = snapshot(ctx).filterKeys { it !in exclude }.values.sum()

    // ------------------------------------------------------------ usage history

    private const val MAX_SESSIONS = 500
    /** Shorter stretches (a glance while switching apps) are not worth a line in the history. */
    const val MIN_SESSION_MS = 3_000L

    /** Keeps one stretch of use until the next sync sends it. Times are on the server's clock. */
    @Synchronized
    fun recordSession(ctx: Context, app: String, start: Long, end: Long) {
        if (end - start < MIN_SESSION_MS || app.isBlank()) return
        val prefs = PolicyStore.prefs(ctx)
        val arr = runCatching { org.json.JSONArray(prefs.getString(PolicyStore.KEY_SESSIONS, "[]")) }.getOrDefault(org.json.JSONArray())
        // The same app again right after (a notification shade, a quick switch): one stretch.
        val last = if (arr.length() > 0) arr.optJSONObject(arr.length() - 1) else null
        if (last != null && last.optString("a") == app && start - last.optLong("e") in 0..5_000) {
            last.put("e", end)
        } else {
            arr.put(JSONObject().put("a", app.take(120)).put("s", start).put("e", end))
        }
        while (arr.length() > MAX_SESSIONS) arr.remove(0)
        prefs.edit().putString(PolicyStore.KEY_SESSIONS, arr.toString()).apply()
    }

    @Synchronized
    fun pendingSessions(ctx: Context, max: Int = 300): org.json.JSONArray {
        val arr = runCatching { org.json.JSONArray(PolicyStore.prefs(ctx).getString(PolicyStore.KEY_SESSIONS, "[]")) }.getOrDefault(org.json.JSONArray())
        val out = org.json.JSONArray()
        for (i in 0 until minOf(max, arr.length())) out.put(arr.get(i))
        return out
    }

    /** The first [n] stretches were sent. */
    @Synchronized
    fun dropSessions(ctx: Context, n: Int) {
        val prefs = PolicyStore.prefs(ctx)
        val arr = runCatching { org.json.JSONArray(prefs.getString(PolicyStore.KEY_SESSIONS, "[]")) }.getOrDefault(org.json.JSONArray())
        val rest = org.json.JSONArray()
        for (i in n until arr.length()) rest.put(arr.get(i))
        prefs.edit().putString(PolicyStore.KEY_SESSIONS, rest.toString()).apply()
    }
}

/**
 * Times the app in front to the millisecond: started when it comes to the front, stopped when
 * another app does or the screen goes off. Screen time and time limits are counted from this,
 * so "5 minutes left" ends at 5 minutes, not at the next 10-second tick.
 */
class UsageClock {
    var pkg: String? = null
        private set
    private var since = 0L
    /** Wall time (server clock) when [pkg] came to the front, for the history. */
    var startedAt = 0L
        private set
    private val carry = HashMap<String, Long>()

    /** Milliseconds of [pkg] not yet added to the day's total. */
    fun pendingMs(nowUp: Long): Long = if (pkg == null) 0 else (nowUp - since).coerceAtLeast(0) + (carry[pkg] ?: 0)

    /**
     * Adds the time so far to the totals ([add] gets whole seconds) and keeps going with the
     * same app. Returns nothing.
     */
    fun flush(nowUp: Long, add: (String, Int) -> Unit) {
        val p = pkg ?: return
        val ms = (nowUp - since).coerceAtLeast(0) + (carry[p] ?: 0)
        since = nowUp
        val secs = (ms / 1000).toInt()
        carry[p] = ms - secs * 1000L
        if (secs > 0) add(p, secs)
    }

    /**
     * Another app came to the front (null: none counted, or the screen went off). Returns the
     * stretch that ended: (package, started, ended) on the wall clock, or null.
     */
    fun switchTo(next: String?, nowUp: Long, nowWall: Long, add: (String, Int) -> Unit): Triple<String, Long, Long>? {
        if (next == pkg) return null
        flush(nowUp, add)
        val ended = pkg?.let { Triple(it, startedAt, nowWall) }
        pkg = next
        since = nowUp
        startedAt = nowWall
        return ended
    }
}
