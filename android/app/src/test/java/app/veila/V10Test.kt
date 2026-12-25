package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

/*
 * v0.10: exact times (to the second), custom minutes, usage timing, and blocked words hidden
 * only where they are and erased from anything typed, even mid-sentence.
 */

private fun words(list: List<String>, cats: Map<String, Action> = emptyMap(), everywhere: Boolean = false) = Policy(
    mode = "parent", sensitivity = "balanced",
    categories = Policy.CATEGORY_LABELS.keys.associateWith { cats[it] ?: Action.ALLOW },
    blockedDomains = emptyList(), allowedDomains = emptyList(), blockedApps = emptyList(), allowedApps = emptyList(),
    blockedKeywords = list, blockMessageHe = "", summaryHe = "", textEverywhere = everywhere,
)

/** A lock or extra time arriving late on the phone: the phone still gives the whole time. */
@RunWith(Parameterized::class)
class ArrivalDelayTest(private val seed: Int) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "case {0}")
        fun data() = (0 until 1500).map { arrayOf<Any>(it) }
    }

    @Test fun fullTimeFromArrival() {
        val r = Random(seed)
        val given = 1_800_000_000_000L + r.nextLong(0, 86_400_000)
        val length = (r.nextInt(1, 7200) * 1000L)
        val until = given + length
        val delay = r.nextLong(0, 12_000)
        val heard = given + delay
        // First time the phone hears of it.
        val local = Timing.adjusted(until, given, heard, 0, 0)
        assertEquals("ends a full ${length}ms after it arrived", heard + length, local)
        // The same one again on every later sync: the end does not move.
        var t = heard
        repeat(r.nextInt(1, 6)) {
            t += r.nextLong(500, 10_000)
            if (t < local) assertEquals(local, Timing.adjusted(until, given, t, until, local))
        }
        // Made longer by another parent while running: same shift, longer end.
        if (heard + 1000 < local) {
            val more = r.nextInt(1, 600) * 1000L
            val longer = Timing.adjusted(until + more, given + delay + 500, heard + 1000, until, local)
            assertEquals(local + more, longer)
        }
    }

    @Test fun limitsAndEdges() {
        val r = Random(seed + 99_000)
        val now = 1_800_000_000_000L + r.nextLong(0, 1_000_000)
        // Ended long ago and never heard of: stays ended.
        assertTrue(Timing.adjusted(now - 5, now - 60_000, now, 0, 0) <= now)
        // A 5-second gift heard 8 seconds late: still 5 seconds from now.
        assertEquals(now + 5_000, Timing.adjusted(now - 3_000, now - 8_000, now, 0, 0))
        assertEquals(0, Timing.adjusted(0, 0, now, now + 10, now + 20))
        // No start time known: the server's end as is.
        assertEquals(now + 60_000, Timing.adjusted(now + 60_000, 0, now, 0, 0))
        // A phone that was off for an hour does not get an extra hour: the time ran as given.
        val u = now + 600_000
        assertEquals(u, Timing.adjusted(u, now - 3_600_000, now, 0, 0))
        // The server's clock behind the start (clock noise): never shorter.
        assertEquals(u, Timing.adjusted(u, now + 500, now, 0, 0))
    }
}

/** The phone's clock may be off: the server's time is worked out from each request. */
@RunWith(Parameterized::class)
class ClockOffsetTest(private val seed: Int) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "case {0}")
        fun data() = (0 until 800).map { arrayOf<Any>(it) }
    }

    @Test fun offsetWithinHalfTheRoundTrip() {
        val r = Random(seed)
        val skew = r.nextLong(-120_000, 120_000) // phone clock minus server clock
        val sent = 1_800_000_000_000L + r.nextLong(0, 1_000_000)
        val up = r.nextLong(5, 900); val down = r.nextLong(5, 900)
        val serverNow = sent - skew + up
        val got = sent + up + down
        val off = Timing.offset(serverNow, sent, got, 777)
        // The true offset is -skew; the estimate is off by at most half the round trip.
        assertTrue("off=$off skew=$skew", kotlin.math.abs(off + skew) <= (up + down) / 2 + 1)
        // A lock ending at server time X ends at the phone's X - offset: within the same bound.
        val lockEnd = serverNow + 60_000
        val phoneEnd = lockEnd - off
        assertTrue(kotlin.math.abs(phoneEnd - (lockEnd + skew)) <= (up + down) / 2 + 1)
    }

    @Test fun slowOrMissingKeepsTheLast() {
        val r = Random(seed)
        val sent = 1_800_000_000_000L
        assertEquals(42, Timing.offset(0, sent, sent + 100, 42))
        assertEquals(42, Timing.offset(sent, sent, sent + Timing.MAX_RTT_MS + 1 + r.nextLong(0, 5000), 42))
        assertEquals(42, Timing.offset(sent, sent + 10, sent, 42))
    }
}

/** What a parent types as a custom time. */
@RunWith(Parameterized::class)
class CustomTimeTest(private val minutes: Int) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0} min")
        fun data() = (0..120).map { arrayOf<Any>(it) }
    }

    @Test fun everySecondOfEveryMinute() {
        for (sec in 0..59) {
            val v = Durations.parse(if (minutes == 0) "" else "$minutes", if (sec == 0) "" else "$sec")
            val total = minutes * 60 + sec
            if (total == 0) { assertNull(v); continue }
            assertEquals("$minutes:$sec", total.toDouble(), v!! * 60, 1e-6)
            // Written back exactly.
            val t = Durations.text(v)
            if (minutes % 60 > 0) assertTrue(t, t.contains(if (minutes % 60 == 1) "דקה" else "${minutes % 60} דקות"))
            if (sec > 0) assertTrue(t, t.contains("$sec שניות"))
            if (minutes >= 60) assertTrue(t, t.contains("שעה") || t.contains("שעתיים"))
        }
    }

    @Test fun fractions() {
        val m = minutes
        assertEquals((m * 60 + 30) / 60.0, Durations.parse("$m.5", "")!!, 1e-9)
        assertEquals((m * 60 + 30) / 60.0, Durations.parse("$m,5", "")!!, 1e-9)
        assertEquals((m * 60 + 15) / 60.0, Durations.parse("$m.25", "")!!, 1e-9)
        assertEquals((m * 60 + 45) / 60.0, Durations.parse(" $m.75 ", " ")!!, 1e-9)
        // Fraction plus seconds.
        assertEquals((m * 60 + 30 + 10) / 60.0, Durations.parse("$m.5", "10")!!, 1e-9)
    }
}

class CustomTimeEdgesTest {
    @Test fun refused() {
        for (bad in listOf("abc" to "", "" to "x", "-1" to "", "1" to "-5", "" to "", " " to " ", "1e400" to "", "NaN" to "", "0" to "0", "0.001" to ""))
            assertNull("$bad", Durations.parse(bad.first, bad.second))
        assertNull(Durations.parse("1441", ""))
        assertEquals(1440.0, Durations.parse("1440", "")!!, 1e-9)
        assertEquals(10080.0, Durations.parse("10080", "", 7 * 24 * 60.0)!!, 1e-9)
        assertEquals(1 / 60.0, Durations.parse("", "1")!!, 1e-9)
        assertEquals(90 / 60.0, Durations.parse("", "90")!!, 1e-9)
    }

    @Test fun texts() {
        assertEquals("דקה", Durations.text(1.0))
        assertEquals("5 דקות", Durations.text(5.0))
        assertEquals("4 דקות ו-30 שניות", Durations.text(4.5))
        assertEquals("45 שניות", Durations.text(0.75))
        assertEquals("שעה", Durations.text(60.0))
        assertEquals("שעה ו-15 דקות", Durations.text(75.0))
        assertEquals("שעתיים, 3 דקות ו-5 שניות", Durations.text(123 + 5 / 60.0))
        assertEquals("9 דקות", Durations.text(9.0))
    }
}

/** Screen time counted to the millisecond, however the apps are switched. */
@RunWith(Parameterized::class)
class UsageClockTest(private val seed: Int) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "day {0}")
        fun data() = (0 until 600).map { arrayOf<Any>(it) }
    }

    @Test fun totalsAndStretchesExact() {
        val r = Random(seed)
        val clock = UsageClock()
        val apps = listOf("yt", "wa", "game", "chrome", null)
        val counted = HashMap<String, Int>()
        val trueMs = HashMap<String, Long>()
        val stretches = ArrayList<Triple<String, Long, Long>>()
        var up = 1_000L; var wall = 1_800_000_000_000L
        var cur: String? = null
        repeat(r.nextInt(5, 80)) {
            val next = apps[r.nextInt(apps.size)]
            clock.switchTo(next, up, wall) { p, s -> counted[p] = (counted[p] ?: 0) + s }?.let { stretches += it }
            cur = next
            // Stay a while, with a 10-second tick now and then.
            var stay = r.nextLong(1, 400_000)
            while (stay > 0) {
                val step = minOf(stay, r.nextLong(1, 10_001))
                up += step; wall += step; stay -= step
                cur?.let { trueMs[it] = (trueMs[it] ?: 0) + step }
                if (r.nextInt(3) == 0) clock.flush(up) { p, s -> counted[p] = (counted[p] ?: 0) + s }
            }
        }
        clock.switchTo(null, up, wall) { p, s -> counted[p] = (counted[p] ?: 0) + s }?.let { stretches += it }
        for ((app, ms) in trueMs) {
            // Whole seconds counted; the rest (under a second) is carried, never lost or doubled.
            assertEquals("$app", ms / 1000, (counted[app] ?: 0).toLong())
        }
        // Each stretch is exactly the time the app was in front.
        val byApp = stretches.groupBy { it.first }.mapValues { (_, l) -> l.sumOf { it.third - it.second } }
        for ((app, ms) in trueMs) assertEquals(app, ms, byApp[app] ?: 0)
        assertEquals(0, clock.pendingMs(up))
    }

    @Test fun pendingSeenLive() {
        val r = Random(seed)
        val clock = UsageClock()
        clock.switchTo("yt", 0, 0) { _, _ -> }
        val t = r.nextLong(1, 100_000)
        assertEquals(t, clock.pendingMs(t))
        var added = 0
        clock.flush(t) { _, s -> added += s }
        assertEquals((t / 1000).toInt(), added)
        assertEquals(t % 1000, clock.pendingMs(t))
    }
}

/** The user's case: a blocked word typed after or before other words is still erased. */
@RunWith(Parameterized::class)
class ErasedMidSentenceTest(private val word: String) {
    companion object {
        val WORDS = listOf("שלום", "משחק", "טיקטוק", "פורטנייט", "סודי", "חבר", "צבע", "ילד", "game", "tiktok", "Fortnite", "secret", "roblox", "בננה", "יוטיוב", "גלידה", "רובלוקס", "ערוץ", "dance", "kiss")
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun data() = WORDS.map { arrayOf<Any>(it) }
        val BEFORE = listOf("", "אבא תודה רבה ", "אמא ", "hi ", "מה ", "שלחתי לך ", "1 2 3 ", "😀 ", "אני רוצה ", "ok, ", "\u200fאבא ", "יש לי ")
        val AFTER = listOf("", " בבקשה", " עכשיו", "!", "?", ".", " 😀", " tomorrow", ", תודה", " אבא", "\n", "  ")
    }

    @Test fun everyPlace() {
        val p = words(listOf(word))
        for (b in BEFORE) for (a in AFTER) {
            val text = b + word + a
            val (clean, cursor) = Keywords.stripTyped(text, p.blockedKeywords) ?: error("not erased: [$text]")
            assertTrue("[$text] → [$clean]", !clean.lowercase().contains(word.lowercase()))
            // What was around it stays.
            assertTrue("[$text] → [$clean]", clean.contains(b.trim().take(3)) && clean.contains(a.trim().take(3)))
            assertTrue(cursor in 0..clean.length)
            // Hidden on the screen too, at exactly that place.
            val spans = Keywords.spans(text, p, "keyword")
            assertEquals("[$text]", 1, spans.size)
            assertEquals("[$text]", word.lowercase(), text.substring(spans[0].first, spans[0].second).lowercase())
        }
    }

    @Test fun withHebrewPrefixAndLonger() {
        val p = words(listOf(word))
        val forms = if (word.first() in 'א'..'ת') listOf("ה$word", "ו$word", "וה$word", "ב$word", "${word}ים", "ש$word!") else listOf("${word}s", "${word.uppercase()}", "${word}_2")
        for (f in forms) for (b in listOf("", "אבא תודה רבה ")) {
            val text = "$b$f אחרי"
            val r = Keywords.stripTyped(text, p.blockedKeywords) ?: error("not erased: [$text]")
            assertTrue("[$text] → [${r.first}]", !r.first.lowercase().contains(word.lowercase()))
            assertTrue("[$text] → [${r.first}]", r.first.endsWith("אחרי"))
            val sp = Keywords.spans(text, p, "keyword")
            assertEquals(1, sp.size)
            assertTrue(text.substring(sp[0].first, sp[0].second).lowercase().contains(word.lowercase()))
        }
    }

    @Test fun twiceInOneText() {
        val p = words(listOf(word))
        val text = "$word ועוד $word וגם ${word}!"
        val r = Keywords.stripTyped(text, p.blockedKeywords)!!
        assertTrue(r.first, !r.first.lowercase().contains(word.lowercase()))
        assertEquals(3, Keywords.spans(text, p, "keyword").size)
    }

    @Test fun notInsideOtherWords() {
        val p = words(listOf(word))
        val text = "x${word}y"
        if (word.first() !in 'א'..'ת') assertNull(Keywords.stripTyped(text, p.blockedKeywords))
    }
}

/** Where words are hidden on the screen, and text fields cleaned. */
class ScreenWordsTest {
    private fun node(text: String, editable: Boolean = false, w: Int = 600, h: Int = 60) =
        ScreenRules.Node(text, "id/x", "com.whatsapp", editable, 0, 0, w, h)
    private val area = 1080L * 2400

    @Test fun parentWordInHugeTextHidesOnlyTheWord() {
        val p = words(listOf("פורטנייט"))
        val long = "שלום ".repeat(200) + "בוא נשחק פורטנייט היום " + "תודה ".repeat(200)
        val d = ScreenRules.decide(listOf(node(long, w = 1080, h = 2200)), p, area)
        assertEquals(1, d.textHits.size)
        val h = d.textHits[0]
        assertEquals(false, h.wholeOk)
        assertEquals("פורטנייט", long.substring(h.spans[0].first, h.spans[0].second))
    }

    @Test fun builtInWordsInHugeTextStillSkipped() {
        val p = words(emptyList(), mapOf("weapons" to Action.BLOCK), everywhere = true)
        val long = "שלום ".repeat(400) + " רובה סער "
        assertEquals(0, ScreenRules.decide(listOf(node(long, w = 1080, h = 2200)), p, area).textHits.size)
    }

    @Test fun textFieldWithOldWordIsCleanedNotCovered() {
        val p = words(listOf("סודי"))
        val d = ScreenRules.decide(listOf(node("זה סודי מאוד", editable = true)), p, area)
        assertEquals(0, d.textHits.size)
        assertEquals(1, d.fieldsToClean.size)
    }

    @Test fun textFieldWithBuiltInWordIsLeftAlone() {
        val p = words(emptyList(), mapOf("weapons" to Action.BLOCK), everywhere = true)
        val d = ScreenRules.decide(listOf(node("רובה סער", editable = true)), p, area)
        assertEquals(0, d.fieldsToClean.size)
        assertEquals(0, d.textHits.size)
    }

    @Test fun spansForCategoryWords() {
        val p = words(emptyList(), mapOf("weapons" to Action.BLUR), everywhere = true)
        val text = "מכירה של רובה סער ישן"
        val d = ScreenRules.decide(listOf(node(text)), p, area)
        assertEquals(1, d.textHits.size)
        val sp = d.textHits[0].spans
        assertTrue(sp.isNotEmpty())
        assertTrue(sp.all { text.substring(it.first, it.second).contains("רובה סער") })
    }

    @Test fun manyScreens() {
        val r = Random(7)
        val pool = ErasedMidSentenceTest.WORDS
        var checked = 0
        repeat(600) {
            val w = pool[r.nextInt(pool.size)]
            val p = words(listOf(w))
            val nodes = (0 until r.nextInt(1, 12)).map { i ->
                val has = r.nextInt(3) == 0
                val t = SAFE_TEXTS[r.nextInt(SAFE_TEXTS.size)] + if (has) " $w" else ""
                node(t, editable = r.nextInt(5) == 0) to has
            }
            val d = ScreenRules.decide(nodes.map { it.first }, p, area)
            for ((n, has) in nodes) {
                // SAFE_TEXTS never contain these words on their own.
                if (SAFE_TEXTS.none { Keywords.stripTyped(it, listOf(w)) != null }) {
                    val covered = d.textHits.any { it.node === n } || d.fieldsToClean.any { it === n }
                    assertEquals("${n.text} / $w", has, covered)
                    if (has && !n.editable) assertTrue(d.textHits.first { it.node === n }.spans.isNotEmpty())
                    checked++
                }
            }
        }
        assertTrue(checked > 1000)
    }
}
