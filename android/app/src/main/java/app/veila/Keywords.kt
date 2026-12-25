package app.veila

/**
 * Text signals per category (Hebrew + English). Matching is a lowercase
 * "contains" on whole words where possible. Kept intentionally conservative:
 * the image model does the heavy lifting; text catches ads, titles and links.
 */
object Keywords {
    /** Always-on keyword used by the in-app system check. */
    const val TEST_TRIGGER = "veila-test-block"

    val BY_CATEGORY: Map<String, List<String>> = mapOf(
        "nudity" to listOf(
            "porn", "porno", "xxx", "nude", "nudes", "naked", "onlyfans", "hentai", "nsfw",
            "פורנו", "עירום", "עירומה", "סקס",
        ),
        "sexual_suggestive" to listOf(
            "sexy", "lingerie", "erotic", "hot girls", "strip club",
            "סקסי", "הלבשה תחתונה", "ארוטי", "חשפנות",
        ),
        "gambling" to listOf(
            "casino", "slots", "poker", "betting", "bet now", "jackpot", "free spins",
            "קזינו", "הימורים", "הימור", "פוקר", "ספינים", "ג'קפוט",
        ),
        "dating" to listOf(
            "tinder", "dating app", "hookup", "singles near you",
            "היכרויות", "טינדר", "דייטים",
        ),
        "drugs_alcohol" to listOf("cannabis", "weed", "vodka", "קנאביס", "ווד", "וודקה"),
        "violence" to listOf("beheading", "shooting video", "fight video", "עריפת ראש", "סרטון ירי"),
        "gore" to listOf("gore", "graphic content", "blood bath", "דם קשה", "תמונות קשות"),
        "self_harm" to listOf("suicide method", "self harm", "how to kill myself", "התאבדות", "פגיעה עצמית"),
        "profanity" to listOf("fuck", "shit", "bitch", "זונה", "בן זונה"),
        "hate" to listOf("kill all", "gas the"),
        "horror" to listOf("jumpscare", "horror movie", "סרט אימה"),
        "weapons" to listOf("buy gun", "assault rifle", "רובה סער"),
    )

    private const val HEB_PREFIXES = "הובלמשכ"
    /** Characters that keep a typed word going: "ג'קפוט", "סקס-אפיל". */
    private const val WORD_JOINERS = "'׳\"״-_"

    /** Markers that a nearby image is an advertisement. */
    val AD_MARKERS = listOf("sponsored", "promoted", "ממומן", "מודעה", "פרסומת", "ad ·", "ad•")

    /**
     * Searching for these is asking for the category: a search for "נשק" while weapons are
     * blocked closes the results. Broader than [BY_CATEGORY], since a search states intent
     * (a news article that says "נשק" is not blocked, a search for it is).
     */
    val SEARCH: Map<String, List<String>> = mapOf(
        "nudity" to listOf("porn", "porno", "xxx", "nude", "nudes", "naked", "onlyfans", "hentai", "nsfw", "sex", "פורנו", "עירום", "עירומה", "סקס", "ערום", "ערומה"),
        "sexual_suggestive" to listOf("sexy", "lingerie", "erotic", "bikini", "hot girls", "סקסי", "ביקיני", "הלבשה תחתונה", "ארוטי", "חשפנות"),
        "weapons" to listOf(
            "נשק", "כלי נשק", "רובה", "רובים", "אקדח", "אקדחים", "תת מקלע", "תחמושת", "רימון יד", "רימונים", "קלצ'ניקוב", "m16", "ak47", "ak-47", "glock", "גלוק",
            "gun", "guns", "rifle", "rifles", "pistol", "pistols", "handgun", "weapon", "weapons", "firearm", "firearms", "ammo", "ammunition", "shotgun", "sniper", "grenade",
        ),
        "drugs_alcohol" to listOf("סמים", "קנאביס", "גראס", "וויד", "חשיש", "קוקאין", "אלכוהול", "וודקה", "וויסקי", "drugs", "weed", "cannabis", "cocaine", "vodka", "whiskey", "alcohol", "beer"),
        "gambling" to listOf("casino", "slots", "poker", "betting", "roulette", "jackpot", "קזינו", "הימורים", "הימור", "פוקר", "רולטה", "ספינים", "ג'קפוט"),
        "dating" to listOf("tinder", "dating", "hookup", "טינדר", "היכרויות", "דייטים", "אתר היכרויות"),
        "violence" to listOf("fight video", "beheading", "shooting video", "מכות", "סרטון ירי", "עריפת ראש", "קטטה", "violence"),
        "gore" to listOf("gore", "graphic content", "תמונות קשות", "גופות", "blood"),
        "self_harm" to listOf("suicide", "self harm", "how to kill myself", "התאבדות", "פגיעה עצמית", "איך להתאבד"),
        "profanity" to listOf("fuck", "shit", "bitch", "זונה", "בן זונה", "קללות"),
        "hate" to listOf("nazi", "נאצי", "נאצים", "kill all"),
        "horror" to listOf("horror", "jumpscare", "סרט אימה", "סרטי אימה", "אימה", "scary video"),
    )

    /**
     * The category a search asks for, when the parent set that category to "block", or
     * "keyword" for one of the parent's own words. Null when the search is fine.
     */
    fun searchMatch(query: String, policy: Policy): String? {
        val t = query.lowercase().trim()
        if (t.isEmpty()) return null
        if (TEST_TRIGGER in t) return "test"
        for (kw in policy.blockedKeywords) {
            if (kw.isNotBlank() && startsWord(t, kw.trim().lowercase())) return "keyword"
        }
        for ((category, words) in SEARCH) {
            if (policy.action(category) != Action.BLOCK) continue
            for (w in words) if (containsWordLoose(t, w)) return category
        }
        return null
    }

    /** Words that look like a search word but mean something else: "לנשק" is "to kiss". */
    private val SEARCH_EXCEPT = setOf("לנשק", "ולנשק", "נשיקה", "נשיקות")

    /**
     * Whole words only (Hebrew prefix letters allowed), plus an English plural "s":
     * "guns" counts, "Sussex" and "אימהות" do not.
     */
    private fun containsWordLoose(text: String, word: String): Boolean {
        var i = text.indexOf(word)
        while (i >= 0) {
            var end = i + word.length
            if (word.last() in 'a'..'z' && end < text.length && text[end] == 's') end++
            val after = if (end >= text.length) ' ' else text[end]
            if (okBefore(text, i, word) && !after.isLetterOrDigit()) {
                var start = i
                while (start > 0 && text[start - 1].isLetterOrDigit()) start--
                if (text.substring(start, end) !in SEARCH_EXCEPT) return true
            }
            i = text.indexOf(word, i + 1)
        }
        return false
    }

    /** Categories that always apply wherever the text appears. */
    val ALWAYS = setOf("test", "keyword")

    /**
     * Returns the first matching category for [text] under [policy], or null.
     * "test" and "keyword" (words the user added) apply everywhere; built-in
     * category words are meant for ads, and the caller decides where they count.
     */
    fun match(text: String, policy: Policy): String? {
        val t = text.lowercase()
        if (TEST_TRIGGER in t) return "test"
        for (kw in policy.blockedKeywords) {
            if (kw.isNotBlank() && startsWord(t, kw.trim().lowercase())) return "keyword"
        }
        for ((category, words) in BY_CATEGORY) {
            if (!policy.hides(category)) continue
            for (w in words) if (containsWord(t, w)) return category
        }
        return null
    }

    /**
     * Typing a blocked word: returns [text] with every word that starts with one of [words]
     * removed (the whole word, with its Hebrew prefix letters and whatever was typed after it),
     * and where the cursor should go. Null when nothing is blocked.
     * "שלום סקסי" with "סקס" -> "שלום", cursor 4.
     */
    fun stripTyped(text: String, words: List<String>): Pair<String, Int>? {
        val list = (words + TEST_TRIGGER).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        var t = text
        var cursor = -1
        repeat(50) {
            val lower = t.map { it.lowercaseChar() }.joinToString("")
            var hit = -1
            var len = 0
            for (w in list) {
                var i = lower.indexOf(w)
                while (i >= 0) {
                    if (okBefore(lower, i, w)) { if (hit < 0 || i < hit) { hit = i; len = w.length }; break }
                    i = lower.indexOf(w, i + 1)
                }
            }
            if (hit < 0) return if (cursor < 0) null else t to cursor.coerceIn(0, t.length)
            // The word with its Hebrew prefix letters (ו, ה, ב, ...) and whatever letters follow it.
            var start = hit
            var prefixes = 0
            while (start > 0 && t[start - 1] in HEB_PREFIXES && t[hit] in 'א'..'ת' && prefixes < 3) { start--; prefixes++ }
            var end = hit + len
            while (end < t.length && (t[end].isLetterOrDigit() || t[end] in WORD_JOINERS)) end++
            // Don't leave a double space (or a trailing one) behind.
            if (start > 0 && t[start - 1] == ' ' && (end >= t.length || t[end] == ' ')) start--
            else if (start == 0 && end < t.length && t[end] == ' ') end++
            t = t.removeRange(start, end)
            cursor = start
        }
        return t to cursor.coerceIn(0, t.length)
    }

    /**
     * The word must start a word in [text] (a Hebrew prefix letter is fine) but may run on:
     * "bet" catches "betting", not "alphabet".
     */
    private fun startsWord(text: String, word: String): Boolean {
        if (word.isEmpty()) return false
        var i = text.indexOf(word)
        while (i >= 0) {
            if (okBefore(text, i, word)) return true
            i = text.indexOf(word, i + 1)
        }
        return false
    }

    /** Starts a word: nothing before it, or only Hebrew prefix letters (ו, ה, ב, ל, מ, ש, כ; up to 3). */
    private fun okBefore(text: String, i: Int, word: String): Boolean {
        var j = i - 1
        var prefixes = 0
        while (j >= 0 && text[j] in HEB_PREFIXES && word.first() in 'א'..'ת' && prefixes < 3) { j--; prefixes++ }
        return j < 0 || !text[j].isLetterOrDigit()
    }

    /**
     * Where [category] matched in [text]: (start, end) of each word, with its Hebrew prefix
     * letters and the rest of the word, so only the word itself is covered on the screen.
     */
    fun spans(text: String, policy: Policy, category: String): List<Pair<Int, Int>> {
        val t = text.lowercase()
        val words: List<String> = when (category) {
            "test" -> listOf(TEST_TRIGGER)
            "keyword" -> policy.blockedKeywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            else -> BY_CATEGORY[category] ?: return emptyList()
        }
        val whole = category != "keyword" && category != "test"
        val out = mutableListOf<Pair<Int, Int>>()
        for (w in words) {
            var i = t.indexOf(w)
            while (i >= 0) {
                val endW = i + w.length
                val after = if (endW >= t.length) ' ' else t[endW]
                if (okBefore(t, i, w) && (!whole || !after.isLetterOrDigit())) {
                    var start = i
                    var prefixes = 0
                    while (start > 0 && t[start - 1] in HEB_PREFIXES && t[i] in 'א'..'ת' && prefixes < 3) { start--; prefixes++ }
                    var end = endW
                    while (end < t.length && (t[end].isLetterOrDigit() || t[end] in WORD_JOINERS)) end++
                    out += start to end
                }
                i = t.indexOf(w, i + 1)
            }
        }
        // Overlapping matches become one span.
        val merged = mutableListOf<Pair<Int, Int>>()
        for (sp in out.sortedBy { it.first }) {
            val last = merged.lastOrNull()
            if (last != null && sp.first <= last.second) merged[merged.size - 1] = last.first to maxOf(last.second, sp.second)
            else merged += sp
        }
        return merged
    }

    private fun containsWord(text: String, word: String): Boolean {
        var i = text.indexOf(word)
        while (i >= 0) {
            val afterIdx = i + word.length
            val after = if (afterIdx >= text.length) ' ' else text[afterIdx]
            if (okBefore(text, i, word) && !after.isLetterOrDigit()) return true
            i = text.indexOf(word, i + 1)
        }
        return false
    }
}
