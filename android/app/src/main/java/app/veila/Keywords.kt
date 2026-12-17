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

    /** Markers that a nearby image is an advertisement. */
    val AD_MARKERS = listOf("sponsored", "promoted", "ממומן", "מודעה", "פרסומת", "ad ·", "ad•")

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
        while (j >= 0 && text[j] in "הובלמשכ" && word.first() in 'א'..'ת' && prefixes < 3) { j--; prefixes++ }
        return j < 0 || !text[j].isLetterOrDigit()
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
