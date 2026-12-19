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
    val BASE: String = BuildConfig.API_BASE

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

    /** The block screen: asks the parent to allow something ("time", "site", "app", "content"). */
    fun sendRequest(ctx: Context, kind: String, target: String): JSONObject {
        val token = PolicyStore.prefs(ctx).getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: throw SyncError("unpaired")
        return post("/api/device/request", token, JSONObject().put("kind", kind).put("target", target.take(120)))
            .optJSONObject("request") ?: JSONObject()
    }

    fun unpairLocally(ctx: Context) {
        PolicyStore.prefs(ctx).edit()
            .remove(PolicyStore.KEY_DEVICE_TOKEN)
            .remove(PolicyStore.KEY_LOCK_UNTIL)
            .remove(PolicyStore.KEY_PASS_UNTIL)
            .remove(PolicyStore.KEY_REMOTE_VERSION)
            .remove(PolicyStore.KEY_DEVICE_KIND)
            .remove(PolicyStore.KEY_CHILD_NAME)
            .remove(PolicyStore.KEY_CHILD_ID)
            .remove(PolicyStore.KEY_PARENT_UNLOCK_UNTIL)
            .remove(PolicyStore.KEY_FREE_UNTIL)
            .remove(PolicyStore.KEY_PIN_HASH)
            .remove(PolicyStore.KEY_PIN_SALT)
            .remove(PolicyStore.KEY_REQUESTS)
            .apply()
    }

    /** Sends a report and applies the parent's current settings. Call off the main thread. */
    fun sync(ctx: Context) {
        val prefs = PolicyStore.prefs(ctx)
        val token = prefs.getString(PolicyStore.KEY_DEVICE_TOKEN, null) ?: return
        val usage = JSONObject()
        UsageTracker.snapshot(ctx).forEach { (pkg, secs) ->
            if (secs >= 60) usage.put(label(ctx, pkg), usage.optInt(label(ctx, pkg)) + secs / 60)
        }
        val report = JSONObject()
            .put("version", prefs.getInt(PolicyStore.KEY_REMOTE_VERSION, 0))
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("model", Build.MANUFACTURER + " " + Build.MODEL)
            .put("service_on", VeilaAccessibilityService.running)
            .put("blocked_count", prefs.getInt(PolicyStore.KEY_BLOCKED_COUNT, 0))
            .put("usage_min", usage)
            .put("platform", "android")
            .put("apps", org.json.JSONArray(launcherApps(ctx)))
        val res = try {
            post("/api/device/sync", token, report)
        } catch (e: SyncError) {
            if (e.message == "unpaired") unpairLocally(ctx)
            throw e
        }
        val edit = prefs.edit().putLong(PolicyStore.KEY_LAST_SYNC, System.currentTimeMillis())
        res.optString("name").takeIf { it.isNotEmpty() }?.let { edit.putString(PolicyStore.KEY_DEVICE_NAME, it) }
        edit.putLong(PolicyStore.KEY_LOCK_UNTIL, res.optLong("lock_until", 0))
        edit.putLong(PolicyStore.KEY_PASS_UNTIL, res.optLong("pass_until", 0))
        edit.putLong(PolicyStore.KEY_FREE_UNTIL, res.optLong("free_until", 0))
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
                edit.putInt(PolicyStore.KEY_REMOTE_VERSION, version)
            }
        }
        edit.apply()
    }

    /** Installed app names, so the parent can pick them from a list. */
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
