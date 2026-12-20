package app.veila

/**
 * The matching rules behind "this app / this site is blocked", kept free of Android so every
 * case can be tested. A parent types names the way they say them ("טיקטוק", "YouTube",
 * "https://www.tiktok.com/"), the phone sees labels and package names ("TikTok",
 * "com.zhiliaoapp.musically") and browsers show addresses in many forms.
 */
object Rules {

    /** Popular apps: the names parents type (Hebrew and English) and their package names. */
    val APPS: List<Pair<Set<String>, Set<String>>> = listOf(
        setOf("tiktok", "טיקטוק", "טיק טוק") to setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
        setOf("youtube", "יוטיוב", "יו טיוב") to setOf("com.google.android.youtube", "com.google.android.apps.youtube.music", "app.revanced.android.youtube"),
        setOf("youtube kids", "יוטיוב קידס") to setOf("com.google.android.apps.youtube.kids"),
        setOf("instagram", "אינסטגרם", "אינסטה") to setOf("com.instagram.android", "com.instagram.lite"),
        setOf("facebook", "פייסבוק") to setOf("com.facebook.katana", "com.facebook.lite"),
        setOf("messenger", "מסנג'ר", "מסנגר") to setOf("com.facebook.orca"),
        setOf("whatsapp", "וואטסאפ", "ווטסאפ", "וואצאפ") to setOf("com.whatsapp", "com.whatsapp.w4b"),
        setOf("snapchat", "סנאפצ'ט", "סנאפצט", "סנפצ'ט", "סנאפ") to setOf("com.snapchat.android"),
        setOf("telegram", "טלגרם") to setOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"),
        setOf("discord", "דיסקורד") to setOf("com.discord"),
        setOf("roblox", "רובלוקס") to setOf("com.roblox.client"),
        setOf("minecraft", "מיינקראפט", "מיינקרפט") to setOf("com.mojang.minecraftpe"),
        setOf("fortnite", "פורטנייט") to setOf("com.epicgames.fortnite"),
        setOf("brawl stars", "בראול סטארס") to setOf("com.supercell.brawlstars"),
        setOf("clash royale", "קלאש רויאל") to setOf("com.supercell.clashroyale"),
        setOf("clash of clans", "קלאש אוף קלאנס") to setOf("com.supercell.clashofclans"),
        setOf("free fire", "פרי פייר") to setOf("com.dts.freefireth", "com.dts.freefiremax"),
        setOf("pubg", "פאבג'י") to setOf("com.tencent.ig"),
        setOf("netflix", "נטפליקס") to setOf("com.netflix.mediaclient"),
        setOf("twitch", "טוויץ'") to setOf("tv.twitch.android.app"),
        setOf("x", "twitter", "טוויטר") to setOf("com.twitter.android"),
        setOf("reddit", "רדיט") to setOf("com.reddit.frontpage"),
        setOf("pinterest", "פינטרסט") to setOf("com.pinterest"),
        setOf("threads", "ת'רדס") to setOf("com.instagram.barcelona"),
        setOf("tinder", "טינדר") to setOf("com.tinder"),
        setOf("chrome", "כרום", "גוגל כרום") to setOf("com.android.chrome"),
        setOf("samsung internet", "אינטרנט", "סמסונג אינטרנט") to setOf("com.sec.android.app.sbrowser"),
        setOf("firefox", "פיירפוקס") to setOf("org.mozilla.firefox"),
        setOf("spotify", "ספוטיפיי") to setOf("com.spotify.music"),
        setOf("play store", "חנות play", "גוגל פליי", "play חנות") to setOf("com.android.vending"),
        setOf("galaxy store", "גלקסי סטור") to setOf("com.sec.android.app.samsungapps"),
        setOf("chatgpt", "צ'אט gpt") to setOf("com.openai.chatgpt"),
        setOf("likee", "לייקי") to setOf("video.like"),
        setOf("kick", "קיק") to setOf("com.kick.mobile"),
        setOf("omegle", "אומגל") to setOf(),
    )

    /** Parts of package names shared by many apps: never a reason to block one. */
    private val VENDOR_WORDS = setOf(
        "android", "google", "samsung", "apps", "mobile", "client", "media", "service", "services", "system",
        "launcher", "provider", "settings", "microsoft", "facebook", "huawei", "xiaomi", "miui", "oneplus", "motorola",
    )

    private fun norm(s: String) = s.trim().lowercase().replace('׳', '\'').replace(Regex("\\s+"), " ")

    /** Packages a parent's name refers to, from the list of popular apps. */
    fun packagesFor(name: String): Set<String> {
        val n = norm(name)
        return APPS.filter { (names, _) -> n in names }.flatMap { it.second }.toSet()
    }

    /**
     * True when the app (its label and package) is the one the parent named. Short names must
     * match a whole word, so blocking "X" never blocks every app with an x in its name.
     */
    fun appMatches(name: String, label: String, pkg: String): Boolean {
        val n = norm(name)
        if (n.isEmpty()) return false
        val l = norm(label)
        val p = pkg.lowercase()
        if (l == n || p == n) return true
        val known = packagesFor(n)
        if (p in known) return true
        if (n.length < 4) return false
        // "YouTube" also blocks "YouTube Music"; "minecraft" matches "Minecraft: Pocket Edition".
        if (wordsStart(l, n)) return true
        // Apps we know by package are matched by package only: "Messenger" must not hit
        // Telegram ("org.telegram.messenger").
        if (known.isNotEmpty()) return false
        val compact = n.replace(" ", "")
        if (compact in VENDOR_WORDS) return false
        return compact.length >= 5 && p.split('.').drop(1).filter { it !in VENDOR_WORDS }.any { it == compact || it.startsWith(compact) }
    }

    /** [needle] starts a word in [hay] (and ends at a word end or keeps going as one word). */
    private fun wordsStart(hay: String, needle: String): Boolean {
        var i = hay.indexOf(needle)
        while (i >= 0) {
            val before = if (i == 0) ' ' else hay[i - 1]
            if (!before.isLetterOrDigit()) return true
            i = hay.indexOf(needle, i + 1)
        }
        return false
    }

    fun anyAppMatches(names: Collection<String>, label: String, pkg: String) = names.any { appMatches(it, label, pkg) }

    /** "https://www.Example.com:443/a?b" -> "example.com". Empty when there is no host. */
    fun host(raw: String): String {
        var s = raw.trim().lowercase()
        s = s.substringAfter("://", s)
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(' ')
        s = s.substringAfterLast('@').substringBefore(':').trimEnd('.')
        if (s.startsWith("www.")) s = s.removePrefix("www.")
        if (s.startsWith("m.") && s.count { it == '.' } >= 2) s = s.removePrefix("m.")
        return if (s.contains('.') && s.none { it.isWhitespace() }) s else ""
    }

    /** The blocked site [url] belongs to, or null. A site on the allowed list always wins. */
    fun blockedSite(url: String, blocked: Collection<String>, allowed: Collection<String>): String? {
        val h = host(url)
        if (h.isEmpty()) return null
        fun under(d: String) = d.isNotEmpty() && (h == d || h.endsWith(".$d"))
        if (allowed.map(::host).any(::under)) return null
        return blocked.map(::host).firstOrNull(::under)
    }

    /** View ids of the address bar in common Android browsers. */
    private val URL_BAR_IDS = listOf(
        ":id/url_bar", ":id/location_bar_edit_text", ":id/url_field", ":id/mozac_browser_toolbar_url_view",
        ":id/url", ":id/omnibarTextInput", ":id/search_box", ":id/addressbarEdit", ":id/address_bar_edit_text",
        ":id/sbrowser_url_bar", ":id/url_edittext", ":id/bro_omnibar_address_title_text",
    )
    private val BROWSERS = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta", "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.focus",
        "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native", "com.brave.browser",
        "com.duckduckgo.mobile.android", "com.vivaldi.browser", "com.kiwibrowser.browser", "com.yandex.browser",
        "com.mi.globalbrowser", "com.UCMobile.intl",
    )

    fun isUrlBar(viewId: String?, pkg: String?): Boolean {
        val id = viewId ?: return false
        if (URL_BAR_IDS.any { id.endsWith(it) }) {
            // ":id/url" and ":id/search_box" are too common in other apps: only inside browsers.
            val generic = id.endsWith(":id/url") || id.endsWith(":id/search_box")
            return !generic || pkg == null || pkg in BROWSERS || id.substringBefore(":id/") in BROWSERS
        }
        return false
    }

    fun isBrowser(pkg: String?) = pkg != null && pkg in BROWSERS

    private val QUERY_KEYS = listOf("q", "query", "search_query", "p", "text", "wd", "k", "search", "term", "keyword", "kw")

    /**
     * What a search asks for, from the address bar or a search box: the query of a search
     * address ("google.com/search?q=%D7%A0%D7%A9%D7%A7" -> "נשק"), or the text itself when
     * it is not an address (browsers show the search words instead of the address).
     */
    fun searchQuery(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        val h = host(t)
        if (h.isEmpty()) return t
        val q = t.substringAfter('?', "").substringBefore('#')
        if (q.isEmpty()) return ""
        val found = q.split('&').mapNotNull { part ->
            val k = part.substringBefore('=').lowercase()
            if (k in QUERY_KEYS && '=' in part) decode(part.substringAfter('=')) else null
        }
        return found.joinToString(" ").trim()
    }

    private fun decode(s: String): String = runCatching {
        java.net.URLDecoder.decode(s.replace("%(?![0-9a-fA-F]{2})".toRegex(), "%25"), "UTF-8")
    }.getOrDefault(s.replace('+', ' '))

    /** Search fields in apps (YouTube, Google, the Play Store, ...), by view id. */
    fun isSearchField(viewId: String?): Boolean {
        val id = viewId?.substringAfter(":id/", "")?.lowercase() ?: return false
        return id.isNotEmpty() && ("search" in id || "query" in id || id == "omnibox")
    }
}
