package app.veila

/**
 * What the image models' scores mean, in one place that tests can reach.
 *
 * Rules, so Veila hides what the parent chose and nothing else:
 *  - a category that is "allow" is never hidden, whatever the models say;
 *  - a picture is hidden only when the model is sure enough for the chosen sensitivity;
 *  - a whole screen (video, games) needs a clearer signal than a single picture;
 *  - for objects (weapons, alcohol, ...) the model's top guess must be in that group,
 *    or the score must be well above the bar;
 *  - a whole screen counts only when two separate looks (all of it, its centre) agree;
 *  - a soft or blurry picture needs a higher score (blur fools the models);
 *  - a hit that is not "strong" must be seen twice in a row before it is acted on, so one
 *    odd video frame never blocks the screen;
 *  - only a strong, confirmed hit in a "block" category closes the whole screen; anything
 *    weaker is blurred in place.
 */
object Verdicts {

    data class Nsfw(val explicit: Float, val sexy: Float)

    /** [top] is the group of the model's single best guess ("weapons", "alcohol", "swimwear", "gambling" or ""). */
    data class Objects(val weapons: Float, val alcohol: Float, val swimwear: Float, val gambling: Float, val top: String = "")

    data class Hit(val category: String, val score: Float, val strong: Boolean)

    /** strict, balanced, relaxed. */
    fun level(sensitivity: String) = when (sensitivity) { "strict" -> 0; "relaxed" -> 2; else -> 1 }

    // Bars per sensitivity (strict, balanced, relaxed), set on real photos (see the AI tests).
    val EXPLICIT_T = floatArrayOf(0.55f, 0.70f, 0.85f)
    val SEXY_T = floatArrayOf(0.70f, 0.80f, 0.90f)
    val WEAPON_T = floatArrayOf(0.30f, 0.40f, 0.55f)
    val ALCOHOL_T = floatArrayOf(0.40f, 0.55f, 0.70f)
    val GAMBLING_T = floatArrayOf(0.45f, 0.60f, 0.75f)
    val SWIM_T = floatArrayOf(0.45f, 0.60f, 0.75f)

    /** A whole screen needs this much more. */
    const val WHOLE_SCREEN_EXTRA = 0.10f
    /** Without the top guess in the group, the score must clear the bar by this much. */
    const val NOT_TOP_EXTRA = 0.25f

    private fun bar(t: FloatArray, level: Int, whole: Boolean) = (t[level] + if (whole) WHOLE_SCREEN_EXTRA else 0f).coerceAtMost(0.97f)

    /** Sure beyond doubt: acted on at once, no second look needed. */
    fun strong(score: Float, bar: Float) = score >= bar + (1f - bar) * 0.55f

    /** Below this, a picture is blurry (see [sharpness]): skin-coloured blur fools the nudity model. */
    const val BLURRY = 8f
    const val BLURRY_EXTRA = 0.25f
    /** Somewhat soft (thumbnails blown up, low-quality video): a smaller extra margin. */
    const val SOFT = 12f
    const val SOFT_EXTRA = 0.10f

    fun nsfw(s: Nsfw, isAd: Boolean, whole: Boolean, p: Policy, sharpness: Float = 99f): Hit? {
        val lv = level(p.sensitivity)
        val blurry = sharpness < BLURRY
        val extra = if (blurry) BLURRY_EXTRA else if (sharpness < SOFT) SOFT_EXTRA else 0f
        // A very blurry picture is never "sure": it may be blurred, never close the screen.
        fun hit(cat: String, score: Float, b: Float) = Hit(cat, score, !blurry && strong(score, b))
        val eBar = (bar(EXPLICIT_T, lv, whole) + extra).coerceAtMost(0.97f)
        if (p.hides("nudity") && s.explicit >= eBar) return hit("nudity", s.explicit, eBar)
        val sBar = (bar(SEXY_T, lv, whole) + extra).coerceAtMost(0.97f)
        val suggestive = s.sexy + s.explicit
        if (suggestive >= sBar) {
            if (isAd && p.hides("immodest_ads")) return hit("immodest_ads", suggestive, sBar)
            if (p.hides("sexual_suggestive")) return hit("sexual_suggestive", suggestive, sBar)
        }
        return null
    }

    /**
     * How sharp a picture is: the mean edge strength (Laplacian) of its grey levels, on the
     * 224x224 picture the models see. [argb] is that picture's pixels.
     */
    fun sharpness(argb: IntArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        val g = FloatArray(w * h)
        for (i in g.indices) {
            val c = argb[i]
            g[i] = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000f
        }
        var sum = 0.0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            sum += Math.abs(4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w])
        }
        return (sum / ((w - 2) * (h - 2))).toFloat()
    }

    fun objects(s: Objects, isAd: Boolean, whole: Boolean, p: Policy): Hit? {
        val lv = level(p.sensitivity)
        fun test(category: String, group: String, score: Float, t: FloatArray): Hit? {
            if (!p.hides(category)) return null
            var b = bar(t, lv, whole)
            if (s.top != group) b = (b + NOT_TOP_EXTRA).coerceAtMost(0.97f)
            return if (score >= b) Hit(category, score, strong(score, b)) else null
        }
        test("weapons", "weapons", s.weapons, WEAPON_T)?.let { return it }
        test("drugs_alcohol", "alcohol", s.alcohol, ALCOHOL_T)?.let { return it }
        test("gambling", "gambling", s.gambling, GAMBLING_T)?.let { return it }
        if (isAd) test("immodest_ads", "swimwear", s.swimwear, SWIM_T)?.let { return it }
        test("sexual_suggestive", "swimwear", s.swimwear, SWIM_T)?.let { return it }
        return null
    }

    /**
     * One picture, looked at the way the phone does it. Nudity is checked twice (as is, then
     * mirrored) and must hold in both: blurry, skin-coloured photos fool the model once but
     * rarely twice. Objects are checked on the picture, and for a whole screen also on its
     * centre square. The second looks run only when the first one found something.
     */
    fun image(
        nsfw: () -> Nsfw,
        nsfwMirrored: () -> Nsfw,
        nsfwCentre: () -> Nsfw,
        objects: List<() -> Objects>,
        isAd: Boolean,
        whole: Boolean,
        p: Policy,
        sharpness: Float = 99f,
    ): Hit? {
        if (NSFW_CATEGORIES.any(p::hides)) {
            val first = nsfw()
            if (nsfw(first, isAd, whole, p, sharpness) != null) {
                // Must hold on every look: as is, mirrored, and the centre.
                val looks = listOf(first, nsfwMirrored(), nsfwCentre())
                val explicit = looks.minOf { it.explicit }
                val suggestive = looks.minOf { it.sexy + it.explicit }
                nsfw(Nsfw(explicit, suggestive - explicit), isAd, whole, p, sharpness)?.let { return it }
            }
        }
        if (OBJECT_CATEGORIES.none(p::hides) || objects.isEmpty()) return null
        val h1 = objects(objects[0](), isAd, whole, p)
        if (objects.size == 1) return h1
        // A whole screen (video, games): hidden only when the full view and its centre agree.
        // One look alone is too often a dark frame or a toy; it is not enough.
        if (h1 == null) return null
        val h2 = objects(objects[1](), isAd, whole, p) ?: return null
        return if (h1.category == h2.category) h1.copy(strong = h1.strong && h2.strong) else null
    }

    val NSFW_CATEGORIES = listOf("nudity", "sexual_suggestive", "immodest_ads")
    val OBJECT_CATEGORIES = listOf("weapons", "drugs_alcohol", "gambling", "sexual_suggestive", "immodest_ads")

    /** What to do with a confirmed hit: close the whole screen, or blur the picture in place. */
    fun closesScreen(hit: Hit, p: Policy) = p.action(hit.category) == Action.BLOCK && hit.strong

    /**
     * "Seen twice": a hit that is not strong counts only when the same category was seen in
     * about the same place within [windowMs]. Pictures move while scrolling, so the place is
     * coarse; the size must match too.
     */
    class Confirmer(private val windowMs: Long = 3000, private val cell: Int = 160) {
        private val seen = HashMap<String, Long>()

        private fun key(category: String, left: Int, top: Int, right: Int, bottom: Int): String {
            val w = (right - left) / cell
            val h = (bottom - top) / cell
            return "$category|${w}x$h|${(left + right) / 2 / (cell * 2)}"
        }

        fun confirm(hit: Hit, left: Int, top: Int, right: Int, bottom: Int, now: Long): Boolean {
            if (hit.strong) return true
            val k = key(hit.category, left, top, right, bottom)
            val prev = seen[k]
            seen[k] = now
            if (seen.size > 200) seen.entries.removeAll { now - it.value > windowMs }
            return prev != null && now - prev <= windowMs
        }

        fun clear() = seen.clear()
    }
}
