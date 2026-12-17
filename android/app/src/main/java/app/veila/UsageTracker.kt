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
}
