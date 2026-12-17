package app.veila

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mirror of web/lib/policy.ts. The phone only enforces; it never needs AI to read this.
 */
enum class Action { BLOCK, BLUR, ALLOW }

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
            blockMessageHe = "התוכן הוסתר כי הגדרת לחסום אותו",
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
            )
        }
    }
}

/** Shared storage between the settings screen and the accessibility service. */
object PolicyStore {
    const val PREFS = "veila"
    private const val KEY_POLICY = "policy"
    const val KEY_PIN = "pin"
    const val KEY_BLOCKED_COUNT = "blocked_count"
    /** 0..100: how strongly hidden content is blurred (100 = fully opaque). */
    const val KEY_BLUR = "blur_strength"
    /** 0..3: battery saver, normal, fast, maximum. */
    const val KEY_SPEED = "speed"

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(ctx: Context): Policy =
        prefs(ctx).getString(KEY_POLICY, null)?.let {
            runCatching { Policy.fromJson(JSONObject(it)) }.getOrNull()
        } ?: Policy.DEFAULT

    fun save(ctx: Context, policy: Policy) {
        prefs(ctx).edit().putString(KEY_POLICY, policy.toJson().toString()).apply()
    }

    fun update(ctx: Context, change: (Policy) -> Policy) = save(ctx, change(load(ctx)))

    fun blurStrength(ctx: Context) = prefs(ctx).getInt(KEY_BLUR, 70)
    fun speed(ctx: Context) = prefs(ctx).getInt(KEY_SPEED, 1)

    fun incrementBlocked(ctx: Context) {
        val p = prefs(ctx)
        p.edit().putInt(KEY_BLOCKED_COUNT, p.getInt(KEY_BLOCKED_COUNT, 0) + 1).apply()
    }
}
