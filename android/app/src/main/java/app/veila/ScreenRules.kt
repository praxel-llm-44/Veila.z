package app.veila

/**
 * Reads one screen's text (from the accessibility tree) and decides what to do, without
 * touching Android: the service collects the nodes, this decides. Kept separate so it can be
 * tested and timed on thousands of screens.
 */
object ScreenRules {

    class Node(
        val text: String?,
        val viewId: String?,
        val pkg: String?,
        val editable: Boolean,
        val left: Int, val top: Int, val right: Int, val bottom: Int,
        /** Whether an "ad" marker is near this node. Only asked when it matters (it is slow). */
        val nearAd: () -> Boolean = { false },
    ) {
        val area: Long get() = (right - left).toLong().coerceAtLeast(0) * (bottom - top).toLong().coerceAtLeast(0)
        val empty: Boolean get() = right <= left || bottom <= top
    }

    /**
     * Text to hide: the node, the category, and where in its text the words are ([spans]),
     * so only the words are covered. [wholeOk]: the whole node may be covered if the words'
     * places on the screen are not known.
     */
    data class TextHit(val node: Node, val category: String, val spans: List<Pair<Int, Int>> = emptyList(), val wholeOk: Boolean = true)

    data class Result(
        /** A blocked site in the address bar. */
        val blockedDomain: String? = null,
        /** The address bar showed some address (so an old site block can go). */
        val sawAddress: Boolean = false,
        /** A search for a blocked category: (category, the words searched). */
        val search: Pair<String, String>? = null,
        /** A search box or address bar was seen with a search that is fine. */
        val sawSearch: Boolean = false,
        val textHits: List<TextHit> = emptyList(),
        /** Text fields that still hold a blocked word (typed earlier, pasted, filled in): erased. */
        val fieldsToClean: List<Node> = emptyList(),
    )

    /** A text match never veils more than this share of the screen. */
    const val MAX_TEXT_VEIL_SHARE = 0.25f

    fun decide(nodes: List<Node>, p: Policy, screenArea: Long): Result {
        var blockedDomain: String? = null
        var sawAddress = false
        var search: Pair<String, String>? = null
        var sawSearch = false
        val hits = ArrayList<TextHit>()
        val fields = ArrayList<Node>()
        for (n in nodes) {
            val text = n.text
            if (text.isNullOrBlank()) continue
            val urlBar = Rules.isUrlBar(n.viewId, n.pkg)
            if (urlBar && Rules.host(text).isNotEmpty()) sawAddress = true
            if (urlBar && blockedDomain == null) blockedDomain = Rules.blockedSite(text, p.blockedDomains, p.allowedDomains)
            if (urlBar || (n.editable && Rules.isSearchField(n.viewId))) {
                val q = Rules.searchQuery(text)
                if (q.isNotEmpty()) {
                    sawSearch = true
                    if (search == null) Keywords.searchMatch(q, p)?.let { search = it to q }
                }
                continue
            }
            val cat = Keywords.match(text, p) ?: continue
            // A text field is not covered (the child must see what they type): a word the parent
            // blocked is erased from it instead, even one typed long ago.
            if (n.editable) {
                if (cat in Keywords.ALWAYS) fields += n
                continue
            }
            if (n.empty) continue
            val fair = n.area <= screenArea * MAX_TEXT_VEIL_SHARE
            // Words the parent blocked are hidden wherever they are, even in a long text: only
            // the word is covered, so the size of the text does not matter.
            val always = cat in Keywords.ALWAYS
            if (!fair && !always) continue
            // Built-in words only count inside ads, unless the parent asked for everywhere.
            val applies = always || p.textEverywhere || n.nearAd()
            if (applies) hits += TextHit(n, cat, Keywords.spans(text, p, cat), wholeOk = fair)
        }
        return Result(blockedDomain, sawAddress, search, sawSearch, hits, fields)
    }
}
