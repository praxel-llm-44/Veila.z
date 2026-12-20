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

    data class TextHit(val node: Node, val category: String)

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
    )

    /** A text match never veils more than this share of the screen. */
    const val MAX_TEXT_VEIL_SHARE = 0.25f

    fun decide(nodes: List<Node>, p: Policy, screenArea: Long): Result {
        var blockedDomain: String? = null
        var sawAddress = false
        var search: Pair<String, String>? = null
        var sawSearch = false
        val hits = ArrayList<TextHit>()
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
            // Never hide what the user is typing: inputs and search boxes.
            if (n.editable) continue
            val cat = Keywords.match(text, p) ?: continue
            val fair = !n.empty && n.area <= screenArea * MAX_TEXT_VEIL_SHARE
            if (!fair) continue
            // Built-in words only count inside ads, unless the parent asked for everywhere.
            val applies = cat in Keywords.ALWAYS || p.textEverywhere || n.nearAd()
            if (applies) hits += TextHit(n, cat)
        }
        return Result(blockedDomain, sawAddress, search, sawSearch, hits)
    }
}
