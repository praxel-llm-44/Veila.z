package app.veila

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Veila account on this phone: sign-up and sign-in with Supabase Auth (e-mail and
 * password), and calls to the Veila server as that user. Only public keys live in the app.
 */
object Account {
    /** Supabase Auth. A var only so tests can point it at the stand-in database. */
    @Volatile var SUPABASE_URL = "https://rxibebuzchrdqtuuuswm.supabase.co"
    private const val SUPABASE_KEY = "sb_publishable_ZGQbWvQRiJDdWSDsiKRXLA_uGrCGpNW"
    @Volatile var BASE: String = BuildConfig.API_BASE

    class ApiError(message: String, val status: Int = 0, val code: String = "") : Exception(message)

    /** Tests run the app without a network: every call fails as if there were no internet. */
    @Volatile
    var offlineForTests = false

    data class Session(val access: String, val refresh: String, val expiresAt: Long, val email: String) {
        fun toJson() = JSONObject().put("a", access).put("r", refresh).put("e", expiresAt).put("m", email).toString()
        companion object {
            fun parse(s: String?) = runCatching {
                val o = JSONObject(s!!)
                Session(o.getString("a"), o.getString("r"), o.getLong("e"), o.optString("m"))
            }.getOrNull()
        }
    }

    private val HE = mapOf(
        "invalid_credentials" to "האימייל או הסיסמה לא נכונים",
        "email_not_confirmed" to "צריך לאשר את האימייל קודם. חפשו את המייל מ-Veila (גם בספאם).",
        "user_already_exists" to "כבר יש חשבון עם האימייל הזה. נסו להתחבר.",
        "email_exists" to "כבר יש חשבון עם האימייל הזה. נסו להתחבר.",
        "weak_password" to "הסיסמה חלשה מדי. לפחות 8 תווים, עם אותיות ומספרים.",
        "over_email_send_rate_limit" to "נשלחו יותר מדי מיילים. חכו כמה דקות ונסו שוב.",
        "over_request_rate_limit" to "יותר מדי ניסיונות. חכו דקה ונסו שוב.",
        "validation_failed" to "האימייל לא תקין",
        "email_address_invalid" to "האימייל לא תקין",
    )

    fun session(ctx: Context): Session? = Session.parse(PolicyStore.prefs(ctx).getString(PolicyStore.KEY_SESSION, null))
    fun signedIn(ctx: Context) = session(ctx) != null

    private fun store(ctx: Context, o: JSONObject, fallbackEmail: String = ""): Session {
        val s = Session(
            o.getString("access_token"),
            o.getString("refresh_token"),
            System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000,
            o.optJSONObject("user")?.optString("email")?.takeIf { it.isNotEmpty() } ?: fallbackEmail,
        )
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_SESSION, s.toJson()).apply()
        return s
    }

    /**
     * The password sign-in, straight with Supabase. An account opened before confirmation mails were
     * dropped (never confirmed) goes once through Veila's server, which confirms it: Supabase only
     * says "not confirmed" after the password was right.
     */
    private fun passwordToken(email: String, password: String): JSONObject {
        val creds = JSONObject().put("email", email.trim()).put("password", password)
        return try {
            auth("token?grant_type=password", creds)
        } catch (e: ApiError) {
            if (e.code != "email_not_confirmed") throw e
            call("POST", "$BASE/api/auth/login", creds, emptyMap(), ::authError)
        }
    }

    /** Signs in without keeping the session (a parent on the child's phone). */
    fun signInTransient(email: String, password: String): Session {
        val o = passwordToken(email, password)
        return Session(o.getString("access_token"), o.getString("refresh_token"), System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000, email.trim())
    }

    fun signIn(ctx: Context, email: String, password: String): Session = store(ctx, passwordToken(email, password), email.trim())

    /** Opens the account (confirmed at once by Veila's server, no mail to wait for) and signs in. Always true. */
    fun signUp(ctx: Context, email: String, password: String, name: String): Boolean {
        var existed = false
        try {
            call("POST", "$BASE/api/auth/signup", JSONObject().put("email", email.trim()).put("password", password).put("name", name), emptyMap(), ::authError)
        } catch (e: ApiError) {
            if (e.code != "user_already_exists") throw e
            existed = true
        }
        try {
            signIn(ctx, email, password)
        } catch (e: ApiError) {
            if (existed && e.code == "invalid_credentials") throw ApiError("כבר יש חשבון עם האימייל הזה. התחברו אליו, או לחצו \"שכחתי סיסמה\".", e.status, e.code)
            throw e
        }
        return true
    }

    private fun authError(o: JSONObject): String {
        val code = o.optString("error_code").ifEmpty { o.optString("code") }.ifEmpty { o.optString("error") }
        return HE[code] ?: o.optString("msg").ifEmpty { o.optString("error") }.ifEmpty { o.optString("error_description") }.ifEmpty { "משהו השתבש, נסו שוב" }
    }

    fun resend(email: String) { auth("resend", JSONObject().put("type", "signup").put("email", email.trim())) }

    fun sendReset(email: String) {
        val redirect = java.net.URLEncoder.encode("$BASE/login?reset=1", "UTF-8")
        auth("recover?redirect_to=$redirect", JSONObject().put("email", email.trim()))
    }

    fun signOut(ctx: Context) {
        val s = session(ctx)
        PolicyStore.prefs(ctx).edit().remove(PolicyStore.KEY_SESSION).remove(PolicyStore.KEY_ACCOUNT_TYPE).remove(KEY_ME_CACHE).apply()
        if (s != null) runCatching { auth("logout", JSONObject(), s.access) }
    }

    @Synchronized
    private fun fresh(ctx: Context): Session {
        val s = session(ctx) ?: throw ApiError("צריך להתחבר", 401)
        if (s.expiresAt - System.currentTimeMillis() > 60_000) return s
        return try {
            store(ctx, auth("token?grant_type=refresh_token", JSONObject().put("refresh_token", s.refresh)), s.email)
        } catch (e: ApiError) {
            if (e.status in 400..499) PolicyStore.prefs(ctx).edit().remove(PolicyStore.KEY_SESSION).apply()
            throw ApiError("צריך להתחבר מחדש", 401)
        }
    }

    /** Calls the Veila API as the signed-in user. Off the main thread. */
    fun api(ctx: Context, method: String, path: String, body: JSONObject? = null): JSONObject =
        call(method, "$BASE$path", body, mapOf("Authorization" to "Bearer ${fresh(ctx).access}")).also { r ->
            // The account as last seen, so the app opens at once next time (then refreshes).
            if (path == "/api/me" && r.has("user")) PolicyStore.prefs(ctx).edit().putString(KEY_ME_CACHE, r.toString()).apply()
        }

    const val KEY_ME_CACHE = "me_cache"

    /** The account as last loaded, for an instant start. Null when signed out or never loaded. */
    fun cachedMe(ctx: Context): JSONObject? =
        if (!signedIn(ctx)) null else PolicyStore.prefs(ctx).getString(KEY_ME_CACHE, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** Calls the Veila API with an explicit session (a parent on the child's phone). */
    fun apiAs(s: Session, method: String, path: String, body: JSONObject? = null): JSONObject =
        call(method, "$BASE$path", body, mapOf("Authorization" to "Bearer ${s.access}"))

    private fun auth(path: String, body: JSONObject, token: String? = null): JSONObject {
        val headers = mutableMapOf("apikey" to SUPABASE_KEY)
        if (token != null) headers["Authorization"] = "Bearer $token"
        return call("POST", "$SUPABASE_URL/auth/v1/$path", body, headers, ::authError)
    }

    fun call(
        method: String,
        url: String,
        body: JSONObject?,
        headers: Map<String, String>,
        errorText: (JSONObject) -> String = { it.optString("error").ifEmpty { "שגיאת שרת" } },
    ): JSONObject {
        if (offlineForTests) throw ApiError("אין חיבור לאינטרנט")
        val c = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw ApiError("אין חיבור לאינטרנט")
        }
        try {
            c.requestMethod = method
            c.connectTimeout = 12_000
            c.readTimeout = 20_000
            c.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(text) }.getOrElse { runCatching { JSONObject().put("items", JSONArray(text)) }.getOrDefault(JSONObject()) }
            if (code !in 200..299) throw ApiError(errorText(json), code,
                json.optString("error_code").ifEmpty { json.optString("code") }.ifEmpty { json.optString("error") })
            return json
        } catch (e: java.io.IOException) {
            throw ApiError("אין חיבור לאינטרנט")
        } finally {
            c.disconnect()
        }
    }
}
