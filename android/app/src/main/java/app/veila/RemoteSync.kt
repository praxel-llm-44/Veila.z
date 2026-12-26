package app.veila

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Parent control from another phone or computer. The parent manages this device on the
 * Veila website; the phone asks every few minutes for new settings and sends back screen
 * time and how many things were hidden. Images and screen content never leave the phone.
 */
object RemoteSync {
    @Volatile var BASE: String = BuildConfig.API_BASE

    class SyncError(message: String) : Exception(message)

    /** Connects this phone to a parent with the code shown on the parent's screen. */
    fun pair(ctx: Context, code: String, name: String) {
        val clean = code.uppercase().filter { it.isLetterOrDigit() }
        val res = post("/api/device/pair", null, JSONObject().put("code", clean).put("name", name))
        val token = res.optString("device_token")
        if (token.isEmpty()) throw SyncError(res.optString("error", "הקוד לא תקין"))
        PolicyStore.prefs(ctx).edit()
            .putString(PolicyStore.KEY_DEVICE_TOKEN, token)
            .putString(PolicyStore.KEY_DEVICE_NAME, name)
            .putString(PolicyStore.KEY_DEVICE_KIND, res.optString("kind", "child"))
            .putString(PolicyStore.KEY_CHILD_NAME, res.optString("child_name"))
            .remove(PolicyStore.KEY_REMOTE_VERSION)
            .apply()
        sync(ctx)
    }

    /** A parent signed in on this device: checks the account manages it. */
    fun parentCheck(ctx: Context, parent: Account.Session): JSONObject {
        val token = PolicyStore.prefs(ctx).getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: throw SyncError("unpaired")
        return Account.call("POST", "$BASE/api/device/parent-check", JSONObject(), mapOf(
            "Authorization" to "Bearer $token",
            "X-Parent-Token" to parent.access,
        ))
    }

    /** A parent typed the parent code on this device: checks it with the server. */
    fun parentCheckPin(ctx: Context, pin: String): JSONObject {
        val token = PolicyStore.prefs(ctx).getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: throw SyncError("unpaired")
        return Account.call("POST", "$BASE/api/device/parent-check", JSONObject(), mapOf(
            "Authorization" to "Bearer $token",
            "X-Parent-Pin" to pin,
        ))
    }

    /**
     * A parent on this device (after the parent code): give time, lock, pause the filter or save
     * settings for this child. An empty body returns the child's current settings.
     */
    fun manage(ctx: Context, pin: String, body: JSONObject): JSONObject {
        val token = PolicyStore.prefs(ctx).getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: throw SyncError("unpaired")
        return Account.call("POST", "$BASE/api/device/manage", body, mapOf(
            "Authorization" to "Bearer $token",
            "X-Parent-Pin" to pin,
        ))
    }

    /**
     * Like [manage] for time, lock and filter pause, but also works with no internet: the change
     * applies on this device at once and is sent to the server on the next sync. Returns true when
     * the server already has it, false when it was saved here to send later.
     */
    fun manageOrQueue(ctx: Context, pin: String, minutes: Map<String, Number>, now: Long = PolicyStore.now(ctx)): Boolean {
        val body = JSONObject().apply { minutes.forEach { (k, v) -> put(k, v) } }
        try {
            manage(ctx, pin, body)
            return true
        } catch (e: Account.ApiError) {
            if (e.status != 0) throw e
        }
        val prefs = PolicyStore.prefs(ctx)
        val queue = runCatching { JSONObject(prefs.getString(PolicyStore.KEY_PENDING_MANAGE, "{}")!!) }.getOrDefault(JSONObject())
        val edit = prefs.edit()
        fun ms(m: Number) = Math.round(m.toDouble() * 60) * 1000L
        fun until(m: Number) = if (m.toDouble() > 0) now + ms(m) else 0L
        minutes["lock_minutes"]?.let { m ->
            edit.putLong(PolicyStore.KEY_LOCK_UNTIL, until(m)); queue.put("lock_until", until(m))
            // The server ends extra time when it locks (and the reverse), so only one is sent.
            if (m.toDouble() > 0) { edit.putLong(PolicyStore.KEY_PASS_UNTIL, 0); queue.remove("pass_until") }
        }
        minutes["pass_minutes"]?.let { m ->
            val base = maxOf(now, prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0))
            val u = if (m.toDouble() > 0) base + ms(m) else 0L
            edit.putLong(PolicyStore.KEY_PASS_UNTIL, u); queue.put("pass_until", u)
            if (m.toDouble() > 0) { edit.putLong(PolicyStore.KEY_LOCK_UNTIL, 0); queue.remove("lock_until") }
        }
        minutes["free_minutes"]?.let { m -> edit.putLong(PolicyStore.KEY_FREE_UNTIL, until(m)); queue.put("free_until", until(m)) }
        edit.putString(PolicyStore.KEY_PENDING_MANAGE, queue.toString())
            // Kept only until the next successful sync, on the child's own device.
            .putString(PolicyStore.KEY_PENDING_PIN, pin)
            .apply()
        return false
    }

    /** True while parent changes made with no internet wait to reach the server. */
    fun hasQueued(ctx: Context) = PolicyStore.prefs(ctx).getString(PolicyStore.KEY_PENDING_MANAGE, null) != null

    /** Sends parent changes made offline. Kept when there is still no internet; dropped if the code changed meanwhile. */
    internal fun flushQueue(ctx: Context, now: Long = System.currentTimeMillis(), send: (JSONObject) -> Unit = { b ->
        manage(ctx, PolicyStore.prefs(ctx).getString(PolicyStore.KEY_PENDING_PIN, "").orEmpty(), b)
    }) {
        val prefs = PolicyStore.prefs(ctx)
        val raw = prefs.getString(PolicyStore.KEY_PENDING_MANAGE, null) ?: return
        val q = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        fun left(u: Long) = ((u - now + 59_999) / 60_000).toInt()
        try {
            for ((key, field) in listOf("lock_until" to "lock_minutes", "free_until" to "free_minutes", "pass_until" to "pass_minutes")) {
                if (!q.has(key)) continue
                val u = q.optLong(key)
                when {
                    u == 0L -> send(JSONObject().put(field, 0))
                    u <= now -> Unit // already over
                    field == "pass_minutes" -> { send(JSONObject().put(field, 0)); send(JSONObject().put(field, left(u).coerceAtMost(24 * 60))) }
                    else -> send(JSONObject().put(field, left(u).coerceAtMost(if (field == "lock_minutes") 7 * 24 * 60 else 24 * 60)))
                }
            }
        } catch (e: Account.ApiError) {
            if (e.status == 0 || e.status >= 500) throw e
            // 403/409/429: the code was changed or blocked: the parent's newer state wins.
        }
        prefs.edit().remove(PolicyStore.KEY_PENDING_MANAGE).remove(PolicyStore.KEY_PENDING_PIN).apply()
    }

    /** The block screen: asks the parent to allow something ("time", "site", "app", "content"). */
    fun sendRequest(ctx: Context, kind: String, target: String): JSONObject {
        val token = PolicyStore.prefs(ctx).getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: throw SyncError("unpaired")
        return post("/api/device/request", token, JSONObject().put("kind", kind).put("target", target.take(120)))
            .optJSONObject("request") ?: JSONObject()
    }

    fun unpairLocally(ctx: Context) {
        // Disconnected by a parent: the app may be uninstalled again.
        VeilaAdmin.remove(ctx)
        PolicyStore.prefs(ctx).edit()
            .remove(PolicyStore.KEY_DEVICE_TOKEN)
            .remove(PolicyStore.KEY_LOCK_UNTIL)
            .remove(PolicyStore.KEY_PASS_UNTIL)
            .remove(PolicyStore.KEY_LOCK_SERVER)
            .remove(PolicyStore.KEY_PASS_SERVER)
            .remove(PolicyStore.KEY_HISTORY)
            .remove(PolicyStore.KEY_SESSIONS)
            .remove(PolicyStore.KEY_REMOTE_VERSION)
            .remove(PolicyStore.KEY_DEVICE_KIND)
            .remove(PolicyStore.KEY_CHILD_NAME)
            .remove(PolicyStore.KEY_CHILD_ID)
            .remove(PolicyStore.KEY_PARENT_UNLOCK_UNTIL)
            .remove(PolicyStore.KEY_FREE_UNTIL)
            .remove(PolicyStore.KEY_PIN_HASH)
            .remove(PolicyStore.KEY_PIN_SALT)
            .remove(PolicyStore.KEY_REQUESTS)
            .remove(PolicyStore.KEY_PENDING_MANAGE)
            .remove(PolicyStore.KEY_PENDING_PIN)
            .apply()
    }

    /** Sends a report and applies the parent's current settings. Call off the main thread. */
    fun sync(ctx: Context) {
        val prefs = PolicyStore.prefs(ctx)
        val token = prefs.getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: return
        try {
            flushQueue(ctx)
        } catch (e: Account.ApiError) {
            if (e.status == 401) { unpairLocally(ctx); throw SyncError("unpaired") }
            throw SyncError(e.message ?: "אין חיבור לאינטרנט")
        }
        val usage = JSONObject()
        UsageTracker.snapshot(ctx).forEach { (pkg, secs) ->
            if (secs >= 60) usage.put(label(ctx, pkg), usage.optInt(label(ctx, pkg)) + secs / 60)
        }
        val report = JSONObject()
            .put("version", prefs.getInt(PolicyStore.KEY_REMOTE_VERSION, 0))
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("model", Build.MANUFACTURER + " " + Build.MODEL)
            .put("service_on", VeilaAccessibilityService.running)
            .put("admin_on", VeilaAdmin.isActive(ctx))
            .put("blocked_count", prefs.getInt(PolicyStore.KEY_BLOCKED_COUNT, 0))
            .put("usage_min", usage)
            .put("platform", "android")
        // The installed-apps list rarely changes: send it every 10 minutes, not on every quick sync.
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastAppsAt > 10 * 60_000L) { report.put("apps", org.json.JSONArray(launcherApps(ctx))); lastAppsAt = nowMs }
        // Stretches of use for the history (only kept while the parent has it on).
        val sessions = if (prefs.getBoolean(PolicyStore.KEY_HISTORY, false)) UsageTracker.pendingSessions(ctx) else org.json.JSONArray()
        if (sessions.length() > 0) report.put("sessions", sessions)
        val sentAt = System.currentTimeMillis()
        val res = try {
            post("/api/device/sync", token, report)
        } catch (e: SyncError) {
            if (e.message == "unpaired") unpairLocally(ctx)
            throw e
        }
        val gotAt = System.currentTimeMillis()
        if (sessions.length() > 0) UsageTracker.dropSessions(ctx, sessions.length())
        val edit = prefs.edit().putLong(PolicyStore.KEY_LAST_SYNC, gotAt)
        res.optString("name").takeIf { it.isNotEmpty() }?.let { edit.putString(PolicyStore.KEY_DEVICE_NAME, it) }
        val offset = Timing.offset(res.optLong("server_now", 0), sentAt, gotAt, prefs.getLong(PolicyStore.KEY_CLOCK_OFFSET, 0))
        edit.putLong(PolicyStore.KEY_CLOCK_OFFSET, offset)
        val serverNow = gotAt + offset
        applyTimes(prefs, edit, res.optLong("lock_until", 0), res.optLong("lock_from", 0),
            res.optLong("pass_until", 0), res.optLong("pass_from", 0), serverNow)
        edit.putLong(PolicyStore.KEY_FREE_UNTIL, res.optLong("free_until", 0))
        if (res.has("history")) edit.putBoolean(PolicyStore.KEY_HISTORY, res.optBoolean("history"))
        res.optJSONObject("pin")?.let { pin ->
            edit.putString(PolicyStore.KEY_PIN_HASH, pin.optString("hash")).putString(PolicyStore.KEY_PIN_SALT, pin.optString("salt"))
        }
        if (res.has("pin") && res.isNull("pin")) edit.remove(PolicyStore.KEY_PIN_HASH).remove(PolicyStore.KEY_PIN_SALT)
        res.optJSONArray("requests")?.let { edit.putString(PolicyStore.KEY_REQUESTS, it.toString()) }
        res.optString("kind").takeIf { it.isNotEmpty() }?.let { edit.putString(PolicyStore.KEY_DEVICE_KIND, it) }
        res.optString("child_name").takeIf { it.isNotEmpty() }?.let { edit.putString(PolicyStore.KEY_CHILD_NAME, it) }
        res.optString("child_id").takeIf { it.isNotEmpty() }?.let { edit.putString(PolicyStore.KEY_CHILD_ID, it) }
        val version = res.optInt("version", 0)
        res.optJSONObject("settings")?.let { s ->
            if (version != prefs.getInt(PolicyStore.KEY_REMOTE_VERSION, -1)) {
                s.optJSONObject("policy")?.let { edit.putString(PolicyStore.KEY_POLICY, Policy.fromJson(it).toJson().toString()) }
                if (s.has("blur")) edit.putInt(PolicyStore.KEY_BLUR, s.optInt("blur", 70).coerceIn(0, 100))
                if (s.has("speed")) edit.putInt(PolicyStore.KEY_SPEED, s.optInt("speed", 1).coerceIn(0, 3))
                if (s.has("pin")) edit.putString(PolicyStore.KEY_PIN, s.optString("pin"))
                edit.putString(PolicyStore.KEY_BLOCK_COLOR, s.optString("block_color", "black").takeIf { it in setOf("black", "gray", "white") } ?: "black")
                edit.putString(PolicyStore.KEY_WORD_STYLE, s.optString("word_style", "hide").takeIf { it == "blur" } ?: "hide")
                if (s.has("history")) edit.putBoolean(PolicyStore.KEY_HISTORY, s.optBoolean("history"))
                edit.putInt(PolicyStore.KEY_REMOTE_VERSION, version)
            }
        }
        edit.apply()
    }

    /**
     * The lock and the extra time, started from the moment this device heard about them: a
     * parent's "1 more minute" is a full minute on the child's screen, not a minute minus the
     * time it took to arrive. The server's own values are kept to see when they change.
     */
    private fun applyTimes(
        prefs: android.content.SharedPreferences, edit: android.content.SharedPreferences.Editor,
        lockUntil: Long, lockFrom: Long, passUntil: Long, passFrom: Long, serverNow: Long,
    ) {
        val lockAdj = Timing.adjusted(lockUntil, lockFrom, serverNow,
            prefs.getLong(PolicyStore.KEY_LOCK_SERVER, 0), prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, 0))
        val passAdj = Timing.adjusted(passUntil, passFrom, serverNow,
            prefs.getLong(PolicyStore.KEY_PASS_SERVER, 0), prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0))
        edit.putLong(PolicyStore.KEY_LOCK_SERVER, lockUntil).putLong(PolicyStore.KEY_LOCK_UNTIL, lockAdj)
        edit.putLong(PolicyStore.KEY_PASS_SERVER, passUntil).putLong(PolicyStore.KEY_PASS_UNTIL, passAdj)
    }

    /**
     * About once a second while the screen is on: asks only whether a parent changed something
     * (a quick call). Returns true when a full sync is needed.
     */
    fun pingChanged(ctx: Context): Boolean {
        val prefs = PolicyStore.prefs(ctx)
        val token = prefs.getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: return false
        if (Account.offlineForTests) return false
        val res = get("/api/device/ping", token) ?: return false
        return res.optInt("v", -1) != prefs.getInt(PolicyStore.KEY_REMOTE_VERSION, 0) ||
            res.optLong("l", 0) != prefs.getLong(PolicyStore.KEY_LOCK_SERVER, 0) ||
            res.optLong("p", 0) != prefs.getLong(PolicyStore.KEY_PASS_SERVER, 0) ||
            res.optLong("f", 0) != prefs.getLong(PolicyStore.KEY_FREE_UNTIL, 0)
    }

    private fun get(path: String, token: String): JSONObject? {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4_000
            c.readTimeout = 4_000
            c.setRequestProperty("Authorization", "Bearer $token")
            val code = c.responseCode
            if (code == 401) throw SyncError("unpaired")
            if (code !in 200..299) return null
            return runCatching { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) }.getOrNull()
        } catch (e: java.io.IOException) {
            return null
        } finally {
            c.disconnect()
        }
    }

    /** Installed app names, so the parent can pick them from a list. */
    @Volatile private var lastAppsAt = 0L

    private fun launcherApps(ctx: Context): List<String> {
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        return ctx.packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .map { it.loadLabel(ctx.packageManager).toString() }
            .distinct().sorted().take(500)
    }

    private fun label(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
    }.getOrDefault(pkg)

    private fun post(path: String, token: String?, body: JSONObject): JSONObject {
        if (Account.offlineForTests) throw SyncError("אין חיבור לאינטרנט")
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (code == 401 || code == 404 && path.endsWith("/sync")) throw SyncError("unpaired")
            if (code !in 200..299) throw SyncError(json.optString("error", "שגיאת שרת ($code)"))
            return json
        } finally {
            c.disconnect()
        }
    }
}
