package app.veila

/**
 * Which system screens a child may not open on a protected phone. Pure logic (tested on its own).
 */
object Tamper {
    const val GUARD = "🛡 ההגדרות של Veila מוגנות. רק הורה יכול לשנות אותן."
    const val RESET = "🛡 איפוס ההגדרות חסום במכשיר מוגן. רק הורה יכול."

    /** Settings, the uninstall dialog, permissions, Samsung's accessibility and device care, the Play Store. */
    fun guardedPackage(pkg: String): Boolean =
        pkg == "com.android.settings" || pkg.contains("packageinstaller") ||
            pkg == "com.samsung.android.settings" || pkg == "com.google.android.permissioncontroller" ||
            pkg == "com.samsung.accessibility" || pkg == "com.samsung.android.accessibility" ||
            pkg == "com.samsung.android.lool" || pkg == "com.samsung.android.sm.devicesecurity" ||
            pkg == "com.android.vending" || pkg == "com.google.android.settings.intelligence" ||
            // Digital Wellbeing (app timers, pause app) on Google and Samsung phones.
            pkg == "com.google.android.apps.wellbeing" || pkg == "com.samsung.android.forest"

    /**
     * Resets that would switch Veila's accessibility service off together with everything else.
     * Matched as a whole line (a setting's title), never as part of a sentence.
     */
    private val RESETS = listOf(
        "reset accessibility settings", "reset all accessibility settings", "reset all settings", "reset settings",
        "factory data reset", "erase all data (factory reset)", "erase all data", "reset to factory settings",
        "איפוס הגדרות נגישות", "איפוס הגדרות הנגישות", "אפס הגדרות נגישות", "איפוס כל ההגדרות", "אפס את כל ההגדרות",
        "איפוס הגדרות", "אפס הגדרות", "איפוס נתוני היצרן", "איפוס לנתוני היצרן", "איפוס להגדרות היצרן",
        "מחק את כל הנתונים", "מחיקת כל הנתונים", "מחק את כל הנתונים (איפוס להגדרות היצרן)",
        "сбросить настройки специальных возможностей", "сброс всех настроек", "сброс данных",
        "إعادة تعيين إعدادات إمكانية الوصول", "إعادة ضبط كل الإعدادات", "إعادة ضبط بيانات المصنع",
    )

    /** The words we put on Android's "activate device admin" screen: opening it can only turn protection on. */
    const val ACTIVATE_MARK = "מונע מהילד להסיר או לכבות את Veila"

    private fun norm(t: String) = t.trim().trimEnd('.', '…', ':', '?', '!', '؟').replace(Regex("\\s+"), " ").lowercase()

    /** Words on Android's "activate device admin app" screen (some phones leave out our explanation). */
    private val ACTIVATE_WORDS = listOf("activate", "הפעל", "הפעלה", "להפעיל")
    private val ADMIN_WORDS = listOf("admin", "מנהל", "ניהול")
    /** Never on the activate screen (which itself has an "uninstall" button): app info, accessibility switch, shortcuts. */
    private val NEVER_WORDS = listOf("force stop", "clear data", "storage", "shortcut", "use veila",
        "עצירה", "עצור", "נקה", "אחסון", "קיצור", "השתמש ב")

    /**
     * Null when the screen is fine; otherwise the message for the shield. [activating] is true for
     * a short while after "turn on protection" was tapped in the app.
     */
    fun verdict(pkg: String, texts: List<String>, appName: String, adminActive: Boolean, activating: Boolean = false): String? {
        if (!guardedPackage(pkg)) return null
        // Turning the protection on (Android's activate screen) stays open: it can only turn it on.
        if (!adminActive && texts.any { it.contains(ACTIVATE_MARK) }) return null
        if (!adminActive && activating && pkg.endsWith("settings") &&
            texts.any { t -> ACTIVATE_WORDS.any { t.lowercase().contains(it) } } &&
            texts.any { t -> ADMIN_WORDS.any { t.lowercase().contains(it) } } &&
            texts.none { t -> NEVER_WORDS.any { t.lowercase().contains(it) } }) return null
        val name = appName.lowercase()
        if (texts.any { it.lowercase().contains(name) }) return GUARD
        val lines = texts.mapTo(HashSet()) { norm(it) }
        if (RESETS.any { it in lines }) return RESET
        return null
    }
}
