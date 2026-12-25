package app.veila

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mirror of web/lib/policy.ts. The phone only enforces; it never needs AI to read this.
 */
enum class Action { BLOCK, BLUR, ALLOW }

/**
 * Bedtime: the phone is locked (except essential and always-allowed apps) between
 * [start] and [end], minutes since midnight. [days] uses Calendar.DAY_OF_WEEK (1 = Sunday)
 * and names the day the bedtime starts on, so Friday 22:00-07:00 also covers Saturday morning.
 */
data class Bedtime(
    val enabled: Boolean = false,
    val start: Int = 21 * 60,
    val end: Int = 7 * 60,
    val days: Set<Int> = (1..7).toSet(),
) {
    fun activeAt(dayOfWeek: Int, minuteOfDay: Int): Boolean {
        if (!enabled || start == end) return false
        if (start < end) return dayOfWeek in days && minuteOfDay >= start && minuteOfDay < end
        val yesterday = if (dayOfWeek == 1) 7 else dayOfWeek - 1
        return (dayOfWeek in days && minuteOfDay >= start) || (yesterday in days && minuteOfDay < end)
    }

    companion object {
        fun fmt(min: Int) = "%02d:%02d".format(min / 60, min % 60)
        fun parse(s: String, fallback: Int): Int {
            val parts = s.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: return fallback
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            return if (h in 0..23 && m in 0..59) h * 60 + m else fallback
        }
    }
}

data class Policy(
    val mode: String,
    val sensitivity: String,
    val categories: Map<String, Action>,
    val blockedDomains: List<String>,
    val allowedDomains: List<String>,
    val blockedApps: List<String>,
    val allowedApps: List<String>,
    val blockedKeywords: List<String>,
    val blockMessageHe: String,
    val summaryHe: String,
    /** Built-in category words are blocked only inside ads unless this is on. */
    val textEverywhere: Boolean = false,
    val bedtime: Bedtime = Bedtime(),
    /** Total screen time per day in minutes, 0 = no limit. */
    val dailyLimitMin: Int = 0,
    /** App label -> minutes per day. */
    val appLimits: Map<String, Int> = emptyMap(),
    /** Apps that stay open during bedtime and after the time is up. */
    val alwaysAllowedApps: List<String> = emptyList(),
) {
    fun action(category: String): Action = categories[category] ?: Action.ALLOW
    fun hides(category: String): Boolean = action(category) != Action.ALLOW

    /** Same filtering rules (categories, sensitivity, where words apply), ignoring the lists. */
    fun sameRules(o: Policy) = sensitivity == o.sensitivity && textEverywhere == o.textEverywhere &&
        Policy.CATEGORY_LABELS.keys.all { action(it) == o.action(it) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("mode", mode)
        put("sensitivity", sensitivity)
        put("categories", JSONObject().apply {
            categories.forEach { (k, v) -> put(k, v.name.lowercase()) }
        })
        put("blocked_domains", JSONArray(blockedDomains))
        put("allowed_domains", JSONArray(allowedDomains))
        put("blocked_apps", JSONArray(blockedApps))
        put("allowed_apps", JSONArray(allowedApps))
        put("blocked_keywords", JSONArray(blockedKeywords))
        put("block_message_he", blockMessageHe)
        put("summary_he", summaryHe)
        put("text_everywhere", textEverywhere)
        put("bedtime", JSONObject().apply {
            put("enabled", bedtime.enabled)
            put("start", Bedtime.fmt(bedtime.start))
            put("end", Bedtime.fmt(bedtime.end))
            put("days", JSONArray(bedtime.days.sorted()))
        })
        put("daily_limit_min", dailyLimitMin)
        put("app_limits", JSONObject().apply { appLimits.forEach { (k, v) -> put(k, v) } })
        put("always_allowed_apps", JSONArray(alwaysAllowedApps))
    }

    companion object {
        val CATEGORY_LABELS = linkedMapOf(
            "nudity" to "עירום",
            "sexual_suggestive" to "תוכן מיני או חושפני",
            "immodest_ads" to "פרסומות לא צנועות",
            "violence" to "אלימות",
            "gore" to "דם ומראות קשים",
            "weapons" to "נשק",
            "drugs_alcohol" to "סמים ואלכוהול",
            "gambling" to "הימורים",
            "profanity" to "קללות וגסויות",
            "hate" to "שנאה והסתה",
            "self_harm" to "פגיעה עצמית",
            "dating" to "היכרויות",
            "horror" to "אימה",
        )

        val DEFAULT = Policy(
            mode = "self",
            sensitivity = "balanced",
            categories = mapOf(
                "nudity" to Action.BLOCK,
                "sexual_suggestive" to Action.BLUR,
                "immodest_ads" to Action.BLUR,
                "violence" to Action.ALLOW,
                "gore" to Action.BLUR,
                "weapons" to Action.ALLOW,
                "drugs_alcohol" to Action.ALLOW,
                "gambling" to Action.BLOCK,
                "profanity" to Action.ALLOW,
                "hate" to Action.ALLOW,
                "self_harm" to Action.BLOCK,
                "dating" to Action.ALLOW,
                "horror" to Action.ALLOW,
            ),
            blockedDomains = emptyList(),
            allowedDomains = emptyList(),
            blockedApps = emptyList(),
            allowedApps = emptyList(),
            blockedKeywords = emptyList(),
            blockMessageHe = "בחרת לחסום תוכן זה",
            summaryHe = "הגדרות ברירת מחדל: חסימת עירום, הימורים ופגיעה עצמית, וטשטוש תוכן חושפני ופרסומות לא צנועות.",
        )

        fun fromJson(o: JSONObject): Policy {
            fun list(key: String): List<String> {
                val arr = o.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
            }
            val cats = o.optJSONObject("categories") ?: JSONObject()
            val categories = CATEGORY_LABELS.keys.associateWith { key ->
                when (cats.optString(key, DEFAULT.action(key).name.lowercase())) {
                    "block" -> Action.BLOCK
                    "blur" -> Action.BLUR
                    else -> Action.ALLOW
                }
            }
            return Policy(
                mode = o.optString("mode", "self"),
                sensitivity = o.optString("sensitivity", "balanced"),
                categories = categories,
                blockedDomains = list("blocked_domains"),
                allowedDomains = list("allowed_domains"),
                blockedApps = list("blocked_apps"),
                allowedApps = list("allowed_apps"),
                blockedKeywords = list("blocked_keywords"),
                blockMessageHe = o.optString("block_message_he", DEFAULT.blockMessageHe),
                summaryHe = o.optString("summary_he", ""),
                textEverywhere = o.optBoolean("text_everywhere", false),
                bedtime = o.optJSONObject("bedtime")?.let { b ->
                    val days = b.optJSONArray("days")
                    Bedtime(
                        enabled = b.optBoolean("enabled", false),
                        start = Bedtime.parse(b.optString("start"), 21 * 60),
                        end = Bedtime.parse(b.optString("end"), 7 * 60),
                        days = if (days == null) (1..7).toSet()
                        else (0 until days.length()).map { days.optInt(it) }.filter { it in 1..7 }.toSet(),
                    )
                } ?: Bedtime(),
                dailyLimitMin = o.optInt("daily_limit_min", 0).coerceIn(0, 24 * 60),
                appLimits = o.optJSONObject("app_limits")?.let { m ->
                    m.keys().asSequence().associateWith { m.optInt(it, 0) }.filter { it.key.isNotBlank() && it.value > 0 }
                } ?: emptyMap(),
                alwaysAllowedApps = list("always_allowed_apps"),
            )
        }
    }
}

/** Shared storage between the settings screen and the accessibility service. */
object PolicyStore {
    const val PREFS = "veila"
    const val KEY_POLICY = "policy"
    const val KEY_PIN = "pin"
    const val KEY_BLOCKED_COUNT = "blocked_count"
    /** 0..100: how strongly hidden content is blurred (100 = fully opaque). */
    const val KEY_BLUR = "blur_strength"
    /** 0..3: battery saver, normal, fast, maximum. */
    const val KEY_SPEED = "speed"

    /** Parent-controlled device: pairing and the last values received from the parent. */
    const val KEY_DEVICE_TOKEN = "device_token"
    const val KEY_DEVICE_NAME = "device_name"
    const val KEY_LOCK_UNTIL = "lock_until"
    const val KEY_LAST_SYNC = "last_sync"
    const val KEY_REMOTE_VERSION = "remote_version"
    /** Extra time from a parent: time limits are paused until then. */
    const val KEY_PASS_UNTIL = "pass_until"
    /** "child" when this device belongs to a child profile, "self" for a self-mode user. */
    const val KEY_DEVICE_KIND = "device_kind"
    const val KEY_CHILD_NAME = "child_name"
    const val KEY_CHILD_ID = "child_id"
    /** A parent signed in on this child device: Veila's own settings screens stay open until then. */
    const val KEY_PARENT_UNLOCK_UNTIL = "parent_unlock_until"
    /** The signed-in account on this device (parent or self user), as JSON. */
    const val KEY_SESSION = "session"
    const val KEY_ACCOUNT_TYPE = "account_type"
    /** The parent code (salted hash from the server), checked on the device even offline. */
    const val KEY_PIN_HASH = "pin_hash"
    const val KEY_PIN_SALT = "pin_salt"
    const val KEY_PIN_FAILS = "pin_fails"
    const val KEY_PIN_BLOCK_UNTIL = "pin_block_until"
    /** A parent paused content filtering until then (time limits still apply). */
    const val KEY_FREE_UNTIL = "free_until"
    /** "black", "gray" or "white": the colour of the block screen. */
    const val KEY_BLOCK_COLOR = "block_color"
    /** The device's recent requests to the parent, as a JSON array from the server. */
    const val KEY_REQUESTS = "requests"
    const val KEY_PENDING_MANAGE = "pending_manage"
    const val KEY_PENDING_PIN = "pending_pin"
    /** A parent trying a child's settings on their own phone, for a few minutes. */
    /** Server clock minus this phone's clock (ms), so locks and extra time end on the second. */
    const val KEY_CLOCK_OFFSET = "clock_offset"
    /** The lock and extra time as the server sent them; the stored ones may start a moment later (see RemoteSync). */
    const val KEY_LOCK_SERVER = "lock_server"
    const val KEY_PASS_SERVER = "pass_server"
    /** Keep the usage history for the parents. */
    const val KEY_HISTORY = "history"
    /** Stretches of use not yet sent: JSON array of {a, s, e}. */
    const val KEY_SESSIONS = "sessions"
    /** Blocked words: "hide" (covered) or "blur" (blurred). */
    const val KEY_WORD_STYLE = "word_style"
    const val KEY_PREVIEW_UNTIL = "preview_until"
    const val KEY_PREVIEW_SETTINGS = "preview_settings"
    const val KEY_PREVIEW_NAME = "preview_name"

    fun isManaged(ctx: Context) = !prefs(ctx).getString(KEY_DEVICE_TOKEN, null).isNullOrEmpty()

    /** A child's device: the app is locked and only a parent can change anything. */
    fun isChildDevice(ctx: Context) = isManaged(ctx) && prefs(ctx).getString(KEY_DEVICE_KIND, "child") == "child"

    fun parentUnlocked(ctx: Context) = prefs(ctx).getLong(KEY_PARENT_UNLOCK_UNTIL, 0) > System.currentTimeMillis()

    /**
     * The time on the server's clock. Locks, extra time and pauses come from the server, so they
     * are compared with its clock: a phone whose clock is a few seconds off still ends them on the second.
     */
    fun now(ctx: Context): Long = System.currentTimeMillis() + prefs(ctx).getLong(KEY_CLOCK_OFFSET, 0)

    fun filterPaused(ctx: Context) = prefs(ctx).getLong(KEY_FREE_UNTIL, 0) > now(ctx)

    fun wordStyle(ctx: Context): String =
        previewSettings(ctx)?.optString("word_style")?.takeIf { it == "blur" || it == "hide" }
            ?: prefs(ctx).getString(KEY_WORD_STYLE, "hide") ?: "hide"

    fun blockColor(ctx: Context): String =
        previewSettings(ctx)?.optString("block_color")?.takeIf { it in setOf("black", "gray", "white") }
            ?: prefs(ctx).getString(KEY_BLOCK_COLOR, "black") ?: "black"

    /** The trial on a parent's own phone is on (never on a paired child's or self device). */
    fun previewActive(ctx: Context, now: Long = System.currentTimeMillis()) =
        !isManaged(ctx) && prefs(ctx).getLong(KEY_PREVIEW_UNTIL, 0) > now

    fun previewUntil(ctx: Context) = prefs(ctx).getLong(KEY_PREVIEW_UNTIL, 0)
    fun previewName(ctx: Context) = prefs(ctx).getString(KEY_PREVIEW_NAME, "").orEmpty()

    private fun previewSettings(ctx: Context): JSONObject? =
        if (!previewActive(ctx)) null
        else runCatching { JSONObject(prefs(ctx).getString(KEY_PREVIEW_SETTINGS, "{}")!!) }.getOrNull()

    /** Applies a child's settings ([settings] as the server sends them) to this phone for [minutes]. */
    fun startPreview(ctx: Context, name: String, settings: JSONObject, minutes: Int, now: Long = System.currentTimeMillis()) {
        prefs(ctx).edit()
            .putString(KEY_PREVIEW_SETTINGS, settings.toString())
            .putString(KEY_PREVIEW_NAME, name)
            .putLong(KEY_PREVIEW_UNTIL, now + minutes * 60_000L)
            .apply()
    }

    fun stopPreview(ctx: Context) {
        prefs(ctx).edit().remove(KEY_PREVIEW_UNTIL).remove(KEY_PREVIEW_SETTINGS).remove(KEY_PREVIEW_NAME).apply()
    }

    fun hasPin(ctx: Context) = !prefs(ctx).getString(KEY_PIN_HASH, null).isNullOrEmpty()

    /** Same hash as the server: sha256("salt:pin") in hex. */
    fun pinHash(salt: String, pin: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** Local check of the parent code, with the same 5-tries limit as the server. */
    fun checkPinLocal(ctx: Context, pin: String): PinResult {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val blocked = p.getLong(KEY_PIN_BLOCK_UNTIL, 0)
        if (blocked > now) return PinResult.Blocked(((blocked - now) / 60_000 + 1).toInt())
        val hash = p.getString(KEY_PIN_HASH, null)
        if (hash.isNullOrEmpty()) return PinResult.NoPin
        if (pinHash(p.getString(KEY_PIN_SALT, "").orEmpty(), pin) == hash) {
            p.edit().putInt(KEY_PIN_FAILS, 0).apply()
            return PinResult.Ok
        }
        val fails = p.getInt(KEY_PIN_FAILS, 0) + 1
        return if (fails >= 5) {
            p.edit().putInt(KEY_PIN_FAILS, 0).putLong(KEY_PIN_BLOCK_UNTIL, now + 5 * 60_000).apply()
            PinResult.Blocked(5)
        } else {
            p.edit().putInt(KEY_PIN_FAILS, fails).apply()
            PinResult.Wrong(5 - fails)
        }
    }

    sealed class PinResult {
        object Ok : PinResult()
        object NoPin : PinResult()
        data class Wrong(val left: Int) : PinResult()
        data class Blocked(val minutes: Int) : PinResult()
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(ctx: Context): Policy =
        previewSettings(ctx)?.let { s -> runCatching { Policy.fromJson(s.optJSONObject("policy") ?: JSONObject()) }.getOrNull() }
            ?: prefs(ctx).getString(KEY_POLICY, null)?.let {
            runCatching { Policy.fromJson(JSONObject(it)) }.getOrNull()
        } ?: Policy.DEFAULT

    fun save(ctx: Context, policy: Policy) {
        prefs(ctx).edit().putString(KEY_POLICY, policy.toJson().toString()).apply()
    }

    fun update(ctx: Context, change: (Policy) -> Policy) = save(ctx, change(load(ctx)))

    fun blurStrength(ctx: Context) = previewSettings(ctx)?.takeIf { it.has("blur") }?.optInt("blur", 70)?.coerceIn(0, 100)
        ?: prefs(ctx).getInt(KEY_BLUR, 70)
    fun speed(ctx: Context) = previewSettings(ctx)?.takeIf { it.has("speed") }?.optInt("speed", 2)?.coerceIn(0, 3)
        ?: prefs(ctx).getInt(KEY_SPEED, 2)

    fun incrementBlocked(ctx: Context) {
        val p = prefs(ctx)
        p.edit().putInt(KEY_BLOCKED_COUNT, p.getInt(KEY_BLOCKED_COUNT, 0) + 1).apply()
    }
}

/**
 * The "hidden" count shown to parents counts real things: each blocked picture, site, app,
 * search or line of text once, not every time the screen is redrawn over it. The same thing
 * seen again within [WINDOW_MS] is not counted again. Time limits and locks are not "hidden content".
 */
object HiddenCounter {
    const val WINDOW_MS = 10 * 60_000L
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun shouldCount(id: String, now: Long, windowMs: Long = WINDOW_MS): Boolean {
        val prev = seen[id]
        if (prev != null && now - prev < windowMs) return false
        seen[id] = now
        if (seen.size > 2000) {
            val it = seen.entries.iterator()
            while (it.hasNext()) if (now - it.next().value >= windowMs) it.remove()
        }
        return true
    }

    fun count(ctx: android.content.Context, id: String, now: Long = System.currentTimeMillis()) {
        if (shouldCount(id, now)) PolicyStore.incrementBlocked(ctx)
    }

    @Synchronized
    fun reset() = seen.clear()
}
