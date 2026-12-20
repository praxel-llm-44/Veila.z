package app.veila

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** The English label the phone shows for each known app (first English name, capitalised). */
private fun labelOf(entry: Pair<Set<String>, Set<String>>): String =
    entry.first.first { n -> n.all { it.code < 128 } }.split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

/** Every name a parent may type for a popular app blocks that app, under every package it ships as. */
@RunWith(Parameterized::class)
class AppNameBlocksItsAppTest(private val name: String, private val label: String, private val pkg: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "\"{0}\" blocks {2}")
        fun data(): List<Array<Any>> = Rules.APPS.flatMap { e ->
            e.first.flatMap { n -> e.second.map { p -> arrayOf<Any>(n, labelOf(e), p) } } +
                // also typed with capitals and extra spaces
                e.first.flatMap { n -> e.second.take(1).map { p -> arrayOf<Any>("  ${n.uppercase()} ", labelOf(e), p) } }
        }
    }

    @Test fun blocks() = assertTrue("\"$name\" should block $label ($pkg)", Rules.appMatches(name, label, pkg))
}

/** A name for one app never blocks a different app. */
@RunWith(Parameterized::class)
class AppNameSparesOtherAppsTest(private val name: String, private val label: String, private val pkg: String) {
    companion object {
        // Deliberate: blocking "YouTube" also blocks YouTube Music / Kids (same brand).
        private fun sameBrand(name: String, label: String) =
            label.lowercase().split(" ", ":").any { it == name.lowercase() } && name.length >= 4

        @JvmStatic
        @Parameterized.Parameters(name = "\"{0}\" spares {2}")
        fun data(): List<Array<Any>> {
            val rows = mutableListOf<Array<Any>>()
            for (a in Rules.APPS) for (b in Rules.APPS) {
                if (a === b) continue
                val label = labelOf(b)
                val pkg = b.second.firstOrNull() ?: continue
                if (b.second.intersect(a.second).isNotEmpty()) continue
                for (n in a.first) if (!sameBrand(n, label)) rows += arrayOf<Any>(n, label, pkg)
            }
            return rows
        }
    }

    @Test fun spares() = assertFalse("\"$name\" must not block $label ($pkg)", Rules.appMatches(name, label, pkg))
}

/** Apps not in the table: matched by label or package, never by a stray letter. */
@RunWith(Parameterized::class)
class AppNameUnknownAppsTest(private val name: String, private val label: String, private val pkg: String, private val expected: Boolean) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "\"{0}\" vs {1} = {3}")
        fun data(): List<Array<Any>> = listOf(
            arrayOf<Any>("Subway Surfers", "Subway Surfers", "com.kiloo.subwaysurf", true),
            arrayOf<Any>("subway", "Subway Surfers", "com.kiloo.subwaysurf", true),
            arrayOf<Any>("Among Us", "Among Us", "com.innersloth.spacemafia", true),
            arrayOf<Any>("among us", "Among Us", "com.innersloth.spacemafia", true),
            arrayOf<Any>("Candy Crush", "Candy Crush Saga", "com.king.candycrushsaga", true),
            arrayOf<Any>("candycrush", "Candy Crush Saga", "com.king.candycrushsaga", true),
            arrayOf<Any>("com.king.candycrushsaga", "Candy Crush Saga", "com.king.candycrushsaga", true),
            arrayOf<Any>("Duolingo", "Duolingo", "com.duolingo", true),
            arrayOf<Any>("Waze", "Waze", "com.waze", true),
            arrayOf<Any>("waze", "Waze", "com.waze", true),
            arrayOf<Any>("Geometry Dash", "Geometry Dash Lite", "com.robtopx.geometrydashlite", true),
            arrayOf<Any>("geometry", "Geometry Dash Lite", "com.robtopx.geometrydashlite", true),
            arrayOf<Any>("כאן", "כאן", "il.co.kan.app", true),
            arrayOf<Any>("מאקו", "מאקו", "com.keshet.mako.VOD", true),
            // must NOT match
            arrayOf<Any>("a", "Waze", "com.waze", false),
            arrayOf<Any>("ze", "Waze", "com.waze", false),
            arrayOf<Any>("az", "Waze", "com.waze", false),
            arrayOf<Any>("x", "Duolingo", "com.duolingo", false),
            arrayOf<Any>("x", "Xbox", "com.microsoft.xboxone.smartglass", false),
            arrayOf<Any>("com", "Waze", "com.waze", false),
            arrayOf<Any>("android", "Calculator", "com.android.calculator2", false),
            arrayOf<Any>("google", "Calculator", "com.google.android.calculator", false),
            arrayOf<Any>("crush", "Candy Crush Saga", "com.king.candycrushsaga", true),
            arrayOf<Any>("game", "Subway Surfers", "com.kiloo.subwaysurf", false),
            arrayOf<Any>("games", "Play Games", "com.google.android.play.games", true),
            arrayOf<Any>("mail", "Gmail", "com.google.android.gm", false),
            arrayOf<Any>("", "Waze", "com.waze", false),
            arrayOf<Any>("   ", "Waze", "com.waze", false),
            arrayOf<Any>("phone", "Phone", "com.samsung.android.dialer", true),
            arrayOf<Any>("camera", "Camera", "com.sec.android.app.camera", true),
            arrayOf<Any>("calculator", "Calculator", "com.sec.android.app.popupcalculator", true),
            arrayOf<Any>("calc", "Calculator", "com.sec.android.app.popupcalculator", true),
            arrayOf<Any>("lator", "Calculator", "com.sec.android.app.popupcalculator", false),
            arrayOf<Any>("tube", "YouTube", "com.google.android.youtube", false),
            arrayOf<Any>("gram", "Instagram", "com.instagram.android", false),
            arrayOf<Any>("chat", "Snapchat", "com.snapchat.android", false),
            arrayOf<Any>("book", "Facebook", "com.facebook.katana", false),
        )
    }

    @Test fun rule() = assertEquals("\"$name\" vs $label/$pkg", expected, Rules.appMatches(name, label, pkg))
}

/** Every blocked site, in every form a browser shows its address, is caught; its subdomains too. */
@RunWith(Parameterized::class)
class SiteBlockedInEveryFormTest(private val entry: String, private val url: String) {
    companion object {
        val SITES = listOf(
            "tiktok.com", "youtube.com", "instagram.com", "facebook.com", "pornhub.com", "xvideos.com", "roblox.com",
            "discord.com", "reddit.com", "twitch.tv", "kick.com", "omegle.com", "4chan.org", "bet365.com", "888casino.com",
            "poki.com", "crazygames.com", "chat.openai.com", "x.com", "web.whatsapp.com", "netflix.com", "ynet.co.il",
            "walla.co.il", "mako.co.il", "example.org",
        )
        private fun forms(d: String) = listOf(
            d, "https://$d", "http://$d", "https://www.$d", "www.$d", "$d/", "https://$d/some/page?x=1#top",
            "https://$d:443/a", d.uppercase(), "https://m.$d/watch", "sub.$d", "https://a.b.$d/",
            "$d.", "  https://$d  ", "https://user@$d/", "$d/path/with space",
        )
        private fun entries(d: String) = listOf(d, "https://www.${d.uppercase()}/", " $d ", "www.$d", "http://$d/path")

        @JvmStatic
        @Parameterized.Parameters(name = "{0} catches {1}")
        fun data(): List<Array<Any>> = SITES.flatMap { d -> entries(d).flatMap { e -> forms(d).map { f -> arrayOf<Any>(e, f) } } }
    }

    @Test fun caught() = assertTrue("$entry should block $url", Rules.blockedSite(url, listOf(entry), emptyList()) != null)
}

/** A blocked site never blocks a different site, even a look-alike. */
@RunWith(Parameterized::class)
class SiteSparesOthersTest(private val blocked: String, private val url: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0} spares {1}")
        fun data(): List<Array<Any>> {
            val s = SiteBlockedInEveryFormTest.SITES
            val rows = mutableListOf<Array<Any>>()
            for (a in s) for (b in s) if (a != b && !b.endsWith(".$a") && !a.endsWith(".$b")) rows += arrayOf<Any>(a, "https://$b/")
            for (a in s) {
                rows += arrayOf<Any>(a, "https://not$a/")
                rows += arrayOf<Any>(a, "https://$a.evil.net/")
                rows += arrayOf<Any>(a, "https://google.com/search?q=$a")
                rows += arrayOf<Any>(a, "search $a")
                rows += arrayOf<Any>(a, "")
            }
            return rows
        }
    }

    @Test fun spared() = assertNull("$blocked must not block $url", Rules.blockedSite(url, listOf(blocked), emptyList()))
}

/** A site the parent allowed (for example after the child asked) wins over a block of its parent domain. */
@RunWith(Parameterized::class)
class SiteAllowedWinsTest(private val blocked: String, private val allowed: String, private val url: String, private val expectBlocked: Boolean) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "block {0} allow {1}: {2} = {3}")
        fun data(): List<Array<Any>> {
            val rows = mutableListOf<Array<Any>>()
            for (d in SiteBlockedInEveryFormTest.SITES) {
                rows += arrayOf<Any>(d, "edu.$d", "https://edu.$d/x", false)
                rows += arrayOf<Any>(d, "edu.$d", "https://www.$d/", true)
                rows += arrayOf<Any>(d, d, "https://$d/", false)
                rows += arrayOf<Any>(d, "https://WWW.$d/", "https://m.$d/", false)
            }
            return rows
        }
    }

    @Test fun rule() = assertEquals(expectBlocked, Rules.blockedSite(url, listOf(blocked), listOf(allowed)) != null)
}

/** Address bars of the common browsers are recognised; look-alike ids in other apps are not. */
@RunWith(Parameterized::class)
class UrlBarTest(private val id: String, private val pkg: String, private val expected: Boolean) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0} in {1} = {2}")
        fun data(): List<Array<Any>> = listOf(
            arrayOf<Any>("com.android.chrome:id/url_bar", "com.android.chrome", true),
            arrayOf<Any>("com.chrome.beta:id/url_bar", "com.chrome.beta", true),
            arrayOf<Any>("com.sec.android.app.sbrowser:id/location_bar_edit_text", "com.sec.android.app.sbrowser", true),
            arrayOf<Any>("com.sec.android.app.sbrowser.beta:id/location_bar_edit_text", "com.sec.android.app.sbrowser.beta", true),
            arrayOf<Any>("org.mozilla.firefox:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox", true),
            arrayOf<Any>("com.microsoft.emmx:id/url_bar", "com.microsoft.emmx", true),
            arrayOf<Any>("com.opera.browser:id/url_field", "com.opera.browser", true),
            arrayOf<Any>("com.brave.browser:id/url_bar", "com.brave.browser", true),
            arrayOf<Any>("com.duckduckgo.mobile.android:id/omnibarTextInput", "com.duckduckgo.mobile.android", true),
            arrayOf<Any>("com.vivaldi.browser:id/url_bar", "com.vivaldi.browser", true),
            arrayOf<Any>("com.kiwibrowser.browser:id/url_bar", "com.kiwibrowser.browser", true),
            arrayOf<Any>("com.opera.mini.native:id/url_field", "com.opera.mini.native", true),
            arrayOf<Any>("org.mozilla.focus:id/mozac_browser_toolbar_url_view", "org.mozilla.focus", true),
            arrayOf<Any>("com.android.chrome:id/url", "com.android.chrome", true),
            arrayOf<Any>("com.whatsapp:id/url", "com.whatsapp", false),
            arrayOf<Any>("com.google.android.youtube:id/search_box", "com.google.android.youtube", false),
            arrayOf<Any>("com.instagram.android:id/url", "com.instagram.android", false),
            arrayOf<Any>("com.android.chrome:id/title", "com.android.chrome", false),
            arrayOf<Any>("com.whatsapp:id/text", "com.whatsapp", false),
            arrayOf<Any>("", "com.android.chrome", false),
        )
    }

    @Test fun rule() = assertEquals(expected, Rules.isUrlBar(id.ifEmpty { null }, pkg))
}

/** What the parent sets on the site reaches the phone exactly: every category with every choice. */
@RunWith(Parameterized::class)
class CategoryRoundTripTest(private val category: String, private val action: String, private val sensitivity: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}={1} ({2})")
        fun data(): List<Array<Any>> = Policy.CATEGORY_LABELS.keys.flatMap { c ->
            listOf("block", "blur", "allow").flatMap { a -> listOf("strict", "balanced", "relaxed").map { s -> arrayOf<Any>(c, a, s) } }
        }
    }

    @Test fun reachesThePhone() {
        val cats = JSONObject()
        Policy.CATEGORY_LABELS.keys.forEach { cats.put(it, "allow") }
        cats.put(category, action)
        val p = Policy.fromJson(JSONObject().put("mode", "parent").put("sensitivity", sensitivity).put("categories", cats))
        assertEquals(action, p.action(category).name.lowercase())
        assertEquals(action != "allow", p.hides(category))
        assertEquals(sensitivity, p.sensitivity)
        Policy.CATEGORY_LABELS.keys.filter { it != category }.forEach { assertFalse(it, p.hides(it)) }
        // and survives being stored on the phone
        val again = Policy.fromJson(p.toJson())
        assertEquals(p.action(category), again.action(category))
    }
}

/** The built-in words of a category are found on screen only when that category is hidden. */
@RunWith(Parameterized::class)
class CategoryWordsTest(private val category: String, private val word: String, private val action: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}/{1}/{2}")
        fun data(): List<Array<Any>> = Keywords.BY_CATEGORY.flatMap { (c, words) ->
            words.flatMap { w -> listOf("block", "blur", "allow").map { a -> arrayOf<Any>(c, w, a) } }
        }
    }

    private fun policy(): Policy {
        val cats = JSONObject(); Policy.CATEGORY_LABELS.keys.forEach { cats.put(it, "allow") }
        cats.put(category, action)
        return Policy.fromJson(JSONObject().put("categories", cats))
    }

    @Test fun inASentence() {
        val found = Keywords.match("check this: $word right here", policy())
        if (action == "allow") assertNull(found) else assertEquals(category, found)
    }

    @Test fun inCapitals() {
        val found = Keywords.match(word.uppercase(), policy())
        if (action == "allow") assertNull(found) else assertEquals(category, found)
    }
}

/** Words the parent added are found on screen everywhere, in any letter case and sentence. */
@RunWith(Parameterized::class)
class ParentWordsOnScreenTest(private val word: String, private val text: String, private val expected: Boolean) {
    companion object {
        private val WORDS = listOf("נשק", "רובה", "אקדח", "סכין", "קזינו", "טיקטוק", "פורטנייט", "gun", "knife", "fortnite", "casino", "skibidi", "פוקר", "bet")

        @JvmStatic
        @Parameterized.Parameters(name = "{0} in \"{1}\" = {2}")
        fun data(): List<Array<Any>> = WORDS.flatMap { w ->
            listOf(
                arrayOf<Any>(w, w, true),
                arrayOf<Any>(w, "תמונות של $w", true),
                arrayOf<Any>(w, "$w למכירה", true),
                arrayOf<Any>(w, w.uppercase(), true),
                arrayOf<Any>(w, "best ${w}s online", true),
                arrayOf<Any>(w, "(${w})", true),
                arrayOf<Any>(w, "שלום לכולם", false),
                arrayOf<Any>(w, "hello world", false),
            )
        }
    }

    @Test fun rule() {
        val p = Policy.fromJson(JSONObject().put("blocked_keywords", org.json.JSONArray(listOf(word))))
        assertEquals("\"$word\" in \"$text\"", expected, Keywords.match(text, p) == "keyword")
    }
}
