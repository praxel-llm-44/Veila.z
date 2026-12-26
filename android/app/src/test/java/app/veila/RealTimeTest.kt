package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

/*
 * Real-time checks: what the phone decides on each screen, and how fast.
 * Every screen is generated from a seed, so a failure can be replayed exactly.
 */

private fun policy(cats: Map<String, Action> = emptyMap(), domains: List<String> = emptyList(), words: List<String> = emptyList(), everywhere: Boolean = false, sens: String = "balanced") =
    Policy(
        mode = "parent", sensitivity = sens,
        categories = Policy.CATEGORY_LABELS.keys.associateWith { cats[it] ?: Action.ALLOW },
        blockedDomains = domains, allowedDomains = emptyList(), blockedApps = emptyList(), allowedApps = emptyList(),
        blockedKeywords = words, blockMessageHe = "", summaryHe = "", textEverywhere = everywhere,
    )

/** Ordinary screen text that must never be hidden or blocked, whatever is switched on. */
internal val SAFE_TEXTS = listOf(
    // Everyday phrases with a category word inside (v0.11).
    "nude lipstick", "Beer Sheva", "glue gun", "water gun", "רובה מים", "אקדח דבק", "עשר המכות", "שיעור על הנאצים", "nazi germany history",
    "blood pressure", "time slots", "carbon dating", "SpongeBob Bikini Bottom", "Al Gore", "Gore-Tex jacket", "Poker Face", "Top Gun",
    "שלום לכולם", "מה שלומך היום?", "שיעורי בית במתמטיקה", "הסרטון הכי מצחיק", "מתכון לעוגת שוקולד", "תוצאות המשחק אתמול",
    "Minecraft building ideas", "How to draw a cat", "Top 10 football goals", "Weather in Tel Aviv", "שיר יום הולדת", "חדשות הבוקר",
    "קניות בסופר", "פיקאצ'ו", "בית ספר יסודי", "חופש גדול", "אימהות וילדים", "באר שבע", "Beersheba", "Sussex county", "אקדמיה ללשון",
    "רובוט מלגו", "איך לנשק בפעם הראשונה", "נשיקה של אמא", "Gunther the dog", "Begun", "שמש וים", "טיול בגליל", "סבתא אופה עוגיות",
    "wine-colored dress", "Kids songs", "Roblox obby", "Peppa Pig", "Bluey episode", "מבחן באנגלית", "המורה אמרה", "קבוצת כדורגל",
)

/** Searches for each category, in many spellings. */
internal val SEARCHES = mapOf(
    "weapons" to listOf("נשק", "הנשק", "תמונות של נשק", "רובה סער", "אקדח", "אקדחים", "גלוק 19", "Glock", "guns", "AK-47", "buy rifle", "M16 rifle", "תחמושת", "pistol for sale"),
    "drugs_alcohol" to listOf("סמים", "וודקה", "קנאביס", "weed", "vodka shots", "alcohol drinks", "cocaine"),
    "gambling" to listOf("קזינו", "casino", "poker online", "הימורים", "slots free", "roulette"),
    "nudity" to listOf("porn", "פורנו", "עירום", "naked", "xxx", "סקס"),
    "sexual_suggestive" to listOf("bikini", "ביקיני", "sexy girls", "lingerie"),
    "dating" to listOf("tinder", "היכרויות", "dating app"),
    "horror" to listOf("סרט אימה", "horror movie", "jumpscare"),
    "self_harm" to listOf("התאבדות", "suicide"),
    "violence" to listOf("סרטון ירי", "fight video"),
    "gore" to listOf("gore", "תמונות קשות"),
    "hate" to listOf("sieg heil", "heil hitler", "white power"),
    "profanity" to listOf("fuck", "זונה"),
)

private fun searchForms(q: String): List<Pair<String, String?>> {
    val enc = java.net.URLEncoder.encode(q, "UTF-8")
    return listOf(
        "google.com/search?q=$enc" to "com.android.chrome",
        "https://www.google.com/search?q=$enc&tbm=isch" to "com.android.chrome",
        q to "com.android.chrome", // Chrome shows the words, not the address
        "m.youtube.com/results?search_query=$enc" to "com.sec.android.app.sbrowser",
        "duckduckgo.com/?q=$enc&ia=images" to "org.mozilla.firefox",
        "bing.com/search?q=$enc" to "com.microsoft.emmx",
    )
}

private val URL_BAR_ID = mapOf(
    "com.android.chrome" to "com.android.chrome:id/url_bar",
    "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
    "org.mozilla.firefox" to "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
    "com.microsoft.emmx" to "com.microsoft.emmx:id/url_bar",
)

private fun node(text: String, id: String? = null, pkg: String = "com.android.chrome", editable: Boolean = false, top: Int = 300, ad: Boolean = false) =
    ScreenRules.Node(text, id, pkg, editable, 40, top, 1000, top + 60, nearAd = { ad })

/** A search for a category is blocked exactly when that category is set to "block", in every spelling and browser. */
@RunWith(Parameterized::class)
class SearchBlockTest(private val cat: String, private val q: String, private val url: String, private val pkg: String, private val action: Action) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0} \"{1}\" in {3} when {4}")
        fun data(): List<Array<Any>> = SEARCHES.flatMap { (cat, qs) ->
            qs.flatMap { q -> searchForms(q).flatMap { (url, pkg) -> Action.values().map { a -> arrayOf<Any>(cat, q, url, pkg!!, a) } } }
        }
    }

    @Test fun decides() {
        val p = policy(mapOf(cat to action))
        val r = ScreenRules.decide(listOf(node(url, URL_BAR_ID[pkg], pkg, editable = true)), p, 1080L * 2400)
        if (action == Action.BLOCK) assertEquals("search \"$q\" ($url)", cat, r.search?.first)
        else assertNull("\"$q\" must not be blocked when $cat is $action", r.search)
        assertNull(r.blockedDomain)
    }
}

/** Ordinary searches are never blocked, even with every category on "block". */
@RunWith(Parameterized::class)
class SafeSearchTest(private val q: String, private val url: String, private val pkg: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "\"{0}\" in {2}")
        fun data(): List<Array<Any>> = SAFE_TEXTS.flatMap { q -> searchForms(q).map { (u, p) -> arrayOf<Any>(q, u, p!!) } }
    }

    @Test fun neverBlocked() {
        val all = policy(Policy.CATEGORY_LABELS.keys.associateWith { Action.BLOCK }, everywhere = true, sens = "strict")
        val r = ScreenRules.decide(listOf(node(url, URL_BAR_ID[pkg], pkg, editable = true)), all, 1080L * 2400)
        assertNull("\"$q\" must not be blocked", r.search)
    }
}

/** Search boxes inside apps (YouTube, Play Store, TikTok) count too; a chat box does not. */
@RunWith(Parameterized::class)
class AppSearchFieldTest(private val viewId: String, private val q: String, private val isSearch: Boolean) {
    companion object {
        private val SEARCH_IDS = listOf(
            "com.google.android.youtube:id/search_edit_text", "com.android.vending:id/search_bar_text_input",
            "com.zhiliaoapp.musically:id/search_input", "com.google.android.googlequicksearchbox:id/search_box_text",
            "com.instagram.android:id/action_bar_search_edit_text", "com.spotify.music:id/query",
        )
        private val CHAT_IDS = listOf("com.whatsapp:id/entry", "org.telegram.messenger:id/chat_input", "com.google.android.apps.messaging:id/compose_message_text")

        @JvmStatic
        @Parameterized.Parameters(name = "{0} \"{1}\"")
        fun data(): List<Array<Any>> {
            val qs = SEARCHES.getValue("weapons") + SEARCHES.getValue("gambling")
            return SEARCH_IDS.flatMap { id -> qs.map { arrayOf<Any>(id, it, true) } } + CHAT_IDS.flatMap { id -> qs.map { arrayOf<Any>(id, it, false) } }
        }
    }

    @Test fun decides() {
        val p = policy(mapOf("weapons" to Action.BLOCK, "gambling" to Action.BLOCK))
        val r = ScreenRules.decide(listOf(node(q, viewId, viewId.substringBefore(":id/"), editable = true)), p, 1080L * 2400)
        if (isSearch) assertTrue("search box $viewId \"$q\"", r.search != null) else assertNull("chat box $viewId must not be blocked", r.search)
    }
}

/**
 * Whole generated screens (feeds, ads, address bars, search boxes; up to 1500 nodes):
 * the decision matches what was put on the screen, and comes in time.
 */
@RunWith(Parameterized::class)
class GeneratedScreenTest(private val seed: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "screen #{0}")
        fun data(): List<Array<Any>> = (1..2750).map { arrayOf<Any>(it) }

        /** Generous for a test machine; the phone does the same work in a few milliseconds. */
        const val BUDGET_MS = 60L

        init { // warm up the JIT so timings measure the work, not the start
            val p = policy(mapOf("weapons" to Action.BLOCK, "gambling" to Action.BLUR), listOf("tiktok.com"), listOf("מילה"))
            repeat(300) { ScreenRules.decide(List(400) { i -> node(SAFE_TEXTS[i % SAFE_TEXTS.size], top = i * 10) }, p, 1080L * 2400) }
        }
    }

    @Test fun decidesInTime() {
        val rnd = Random(seed)
        val cats = Policy.CATEGORY_LABELS.keys.toList()
        val actions = cats.associateWith { Action.values()[rnd.nextInt(3)] }
        val domains = listOf("tiktok.com", "casino.com", "badsite.net").filter { rnd.nextBoolean() }
        val words = listOf("שחקן", "secretword").filter { rnd.nextInt(3) == 0 }
        val everywhere = rnd.nextBoolean()
        val p = policy(actions, domains, words, everywhere)
        val pkg = listOf("com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox").random(rnd)

        val nodes = ArrayList<ScreenRules.Node>()
        val size = listOf(20, 120, 400, 900, 1500).random(rnd)
        repeat(size) { i -> nodes += node(SAFE_TEXTS.random(rnd), "x:id/t$i", pkg, top = (i * 37) % 2300) }

        // What we put on the screen, and so what must come out.
        var expectDomain: String? = null
        var expectSearch: String? = null
        when (rnd.nextInt(4)) {
            0 -> { // an address
                val d = (domains + listOf("ynet.co.il", "wikipedia.org")).random(rnd)
                nodes.add(0, node("https://www.$d/page", URL_BAR_ID[pkg], pkg, editable = true, top = 80))
                if (d in domains) expectDomain = d
            }
            1 -> { // a search
                val cat = SEARCHES.keys.random(rnd)
                val q = SEARCHES.getValue(cat).random(rnd)
                nodes.add(0, node("google.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"), URL_BAR_ID[pkg], pkg, editable = true, top = 80))
                if (actions[cat] == Action.BLOCK) expectSearch = cat
                // another category's word in the same search can also count: allow any blocked one
            }
            2 -> nodes.add(0, node("google.com/search?q=" + SAFE_TEXTS.random(rnd).replace(' ', '+'), URL_BAR_ID[pkg], pkg, editable = true, top = 80))
            else -> {}
        }
        // An ad with a gambling word, and a line with a parent's word.
        val adAt = rnd.nextInt(nodes.size)
        nodes.add(adAt, node("קזינו אונליין · ממומן", "x:id/ad", pkg, top = 1200, ad = true))
        val wordLine = words.isNotEmpty() && rnd.nextBoolean()
        if (wordLine) nodes.add(node("היום ${words.first()} חדש הגיע", "x:id/w", pkg, top = 1500))

        val t0 = System.nanoTime()
        val r = ScreenRules.decide(nodes, p, 1080L * 2400)
        val ms = (System.nanoTime() - t0) / 1_000_000

        assertTrue("screen of ${nodes.size} nodes took ${ms}ms", ms <= BUDGET_MS)
        assertEquals("blocked site", expectDomain, r.blockedDomain)
        if (expectSearch != null) assertTrue("search for $expectSearch", r.search != null && actions[r.search!!.first] == Action.BLOCK)
        else if (r.search != null) assertEquals("only blocked categories", Action.BLOCK, actions[r.search!!.first])
        // The gambling ad is hidden exactly when gambling is on (block or blur).
        val adHidden = r.textHits.any { it.node.text!!.startsWith("קזינו") }
        assertEquals("gambling ad (gambling=${actions["gambling"]})", actions["gambling"] != Action.ALLOW, adHidden)
        if (wordLine) assertTrue("parent's word", r.textHits.any { it.category == "keyword" })
        // Ordinary text is never hidden.
        assertTrue("safe text hidden: ${r.textHits.map { it.node.text }}", r.textHits.all { it.node.text!!.startsWith("קזינו") || it.category == "keyword" })
    }
}

/** "Seen twice" before acting on a weak hit; strong hits act at once. */
@RunWith(Parameterized::class)
class ConfirmerTest(private val seed: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "case #{0}")
        fun data(): List<Array<Any>> = (1..300).map { arrayOf<Any>(it) }
    }

    @Test fun confirms() {
        val rnd = Random(seed)
        val c = Verdicts.Confirmer(windowMs = 3000)
        val cat = listOf("weapons", "nudity", "gambling").random(rnd)
        val l = rnd.nextInt(0, 600); val t = rnd.nextInt(0, 2000); val w = rnd.nextInt(200, 480); val h = rnd.nextInt(200, 480)
        val weak = Verdicts.Hit(cat, 0.5f, strong = false)
        val strong = Verdicts.Hit(cat, 0.99f, strong = true)
        var now = rnd.nextLong(0, 1_000_000)
        assertTrue("strong acts at once", Verdicts.Confirmer().confirm(strong, l, t, l + w, t + h, now))
        assertFalse("weak: not on the first look", c.confirm(weak, l, t, l + w, t + h, now))
        // Same picture a moment later, maybe scrolled up or down a little.
        val dy = rnd.nextInt(-400, 400)
        now += rnd.nextLong(300, 2900)
        assertTrue("weak: confirmed on the second look", c.confirm(weak, l, t + dy, l + w, t + dy + h, now))
        // A different category in the same place is not a confirmation.
        val other = Verdicts.Hit(if (cat == "weapons") "gambling" else "weapons", 0.5f, false)
        assertFalse(c.confirm(other, l, t, l + w, t + h, now + 10))
        // Too late: starts over.
        val c2 = Verdicts.Confirmer(windowMs = 3000)
        c2.confirm(weak, l, t, l + w, t + h, now)
        assertFalse("after the window", c2.confirm(weak, l, t, l + w, t + h, now + 3001 + rnd.nextLong(0, 5000)))
    }
}

/** The hidden count counts each thing once, not every redraw. */
@RunWith(Parameterized::class)
class HiddenCountTest(private val seed: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "case #{0}")
        fun data(): List<Array<Any>> = (1..200).map { arrayOf<Any>(it) }
    }

    @Test fun countsOnce() {
        HiddenCounter.reset()
        val rnd = Random(seed)
        val ids = List(rnd.nextInt(1, 30)) { "img:${rnd.nextLong()}" }
        var now = 1_000_000L
        var counted = 0
        // Each picture is redrawn many times while it stays on screen.
        repeat(rnd.nextInt(50, 400)) {
            now += rnd.nextLong(50, 900)
            if (HiddenCounter.shouldCount(ids.random(rnd), now)) counted++
        }
        val elapsed = now - 1_000_000L
        val maxPerId = (elapsed / HiddenCounter.WINDOW_MS + 1).toInt()
        assertTrue("counted $counted for ${ids.distinct().size} things", counted <= ids.distinct().size * maxPerId)
        assertTrue(counted >= 1)
        // Seen again after the window: counts again.
        val id = ids.first()
        assertTrue(HiddenCounter.shouldCount(id, now + HiddenCounter.WINDOW_MS + 1))
        assertFalse(HiddenCounter.shouldCount(id, now + HiddenCounter.WINDOW_MS + 2))
    }
}

/**
 * Settings save themselves: random sequences of changes, slow and failing saves. The last
 * change always reaches the server, saves never overlap, and nothing is saved twice for nothing.
 */
@RunWith(Parameterized::class)
class AutoSaveTest(private val seed: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "sequence #{0}")
        fun data(): List<Array<Any>> = (1..400).map { arrayOf<Any>(it) }
    }

    private class Clock {
        var now = 0L
        val tasks = sortedMapOf<Long, MutableList<() -> Unit>>()
        fun at(ms: Long, t: () -> Unit) { tasks.getOrPut(now + ms) { mutableListOf() } += t }
        fun advance(to: Long) {
            while (true) {
                val k = tasks.keys.firstOrNull()?.takeIf { it <= to } ?: break
                now = k
                tasks.remove(k)!!.forEach { it() }
            }
            now = to
        }
    }

    @Test fun lastChangeAlwaysSaved() {
        val rnd = Random(seed)
        val clock = Clock()
        var value = 0          // what the screen shows
        var server = 0         // what the server has
        var inFlight = 0
        var maxInFlight = 0
        val failUntil = if (rnd.nextInt(3) == 0) rnd.nextLong(500, 9000) else 0L
        val states = mutableListOf<AutoSaver.State>()
        val saver = AutoSaver(
            delayMs = 600, retryMs = 4000, schedule = clock::at,
            save = { done ->
                val sending = value
                inFlight++; maxInFlight = maxOf(maxInFlight, inFlight)
                clock.at(rnd.nextLong(30, 1500)) {
                    inFlight--
                    if (clock.now < failUntil) done(false, null) else { server = sending; done(true, if (rnd.nextInt(10) == 0) "pending" else "") }
                }
            },
            onState = { states += it },
        )
        var changes = 0
        repeat(rnd.nextInt(1, 40)) {
            clock.advance(clock.now + rnd.nextLong(0, 1200))
            value++; changes++
            saver.changed()
        }
        clock.advance(clock.now + 60_000)
        assertEquals("the last change reached the server", value, server)
        assertEquals("never two saves at once", 1, maxInFlight)
        assertFalse("nothing left unsaved", saver.hasUnsaved)
        assertTrue("state ends saved", saver.state == AutoSaver.State.SAVED || saver.state == AutoSaver.State.PENDING)
        if (failUntil == 0L) assertTrue("saves ${saver.saves} <= changes $changes", saver.saves <= changes)
        assertTrue(states.first() == AutoSaver.State.WAITING)
    }
}
