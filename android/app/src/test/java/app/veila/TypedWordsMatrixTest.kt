package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Every blocked word in every typical place a child might type it: alone, between words, with
 * punctuation, with Hebrew prefix letters, in capitals. The word must be gone, the other words
 * must stay, and the field must not be left with stray spaces.
 */
@RunWith(Parameterized::class)
class TypedWordsMatrixTest(private val word: String, private val text: String, private val keep: List<String>) {
    companion object {
        private val HEB = listOf("סקס", "קזינו", "הימורים", "פורנו", "נשק", "רובה", "אקדח", "סמים")
        private val ENG = listOf("casino", "porn", "gun", "drugs", "poker", "bet365", "nude")
        private val BLOCKED = HEB + ENG

        private fun contexts(w: String, hebrew: Boolean): List<Pair<String, List<String>>> {
            val (a, b) = if (hebrew) "שלום" to "עכשיו" else "hello" to "now"
            val list = mutableListOf(
                w to emptyList(),
                "$a $w" to listOf(a),
                "$w $b" to listOf(b),
                "$a $w $b" to listOf(a, b),
                "$a, $w" to listOf(a),
                "$w! $b" to listOf(b),
                "$a\n$w" to listOf(a),
                "$w $w" to emptyList(),
                "$a $w $a $w" to listOf(a),
            )
            if (hebrew) listOf("ו", "ה", "ב", "ל", "מ", "ש", "וה", "שב").forEach { p -> list += "$a $p$w" to listOf(a) }
            else {
                list += w.uppercase() to emptyList()
                list += "$a ${w.replaceFirstChar { it.uppercase() }}" to listOf(a)
                list += "$a ${w}s" to listOf(a)
            }
            return list
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}: \"{1}\"")
        fun data(): List<Array<Any>> =
            HEB.flatMap { w -> contexts(w, true).map { (t, k) -> arrayOf<Any>(w, t, k) } } +
                ENG.flatMap { w -> contexts(w, false).map { (t, k) -> arrayOf<Any>(w, t, k) } }
    }

    @Test fun wordIsErasedOthersStay() {
        val r = Keywords.stripTyped(text, listOf(word))
        assertNotNull("should change \"$text\"", r)
        val (out, cursor) = r!!
        assertFalse("\"$out\" still has $word", out.lowercase().contains(word.lowercase()))
        keep.forEach { k -> assertTrue("\"$out\" lost $k", out.contains(k)) }
        assertFalse("double space in \"$out\"", out.contains("  "))
        assertFalse("leading space in \"$out\"", out.startsWith(" "))
        assertTrue("cursor $cursor out of \"$out\"", cursor in 0..out.length)
    }

    @Test fun sameTextWithAllWordsListed() {
        val r = Keywords.stripTyped(text, BLOCKED)
        assertNotNull(r)
        BLOCKED.forEach { w -> assertFalse(r!!.first.lowercase().contains(w.lowercase()) && text.lowercase().contains(w.lowercase())) }
    }
}

/** Text without any blocked word is never touched. */
@RunWith(Parameterized::class)
class TypedWordsCleanTextTest(private val text: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "\"{0}\"")
        fun data(): List<Array<Any>> = listOf(
            "", " ", "שלום", "שלום עולם", "מה נשמע?", "אני הולך לבית ספר", "שיעורי בית במתמטיקה",
            "hello", "hello world", "How are you?", "see you at 5", "123456", "😀👍", "www.google.com",
            "קז", "ינו", "רוב", "גן", "gu n", "po rn", "ca sino", "שלום\nלכולם", "a-b-c", "\"ציטוט\"",
            "מסיבת יום הולדת", "homework", "פיצה עם זיתים", "משחק כדורגל", "music", "dance",
        ).map { arrayOf<Any>(it) }
    }

    @Test fun untouched() = assertNull(Keywords.stripTyped(text, listOf("סקס", "קזינו", "casino", "porn", "gun", "נשק")))
}

/** The rules for a new parent code (sign-up and change), every length and mistake. */
@RunWith(Parameterized::class)
class PinRulesTest(private val pin: String, private val again: String, private val ok: Boolean) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "\"{0}\"/\"{1}\" ok={2}")
        fun data(): List<Array<Any>> {
            val rows = mutableListOf<Array<Any>>()
            for (n in 0..10) {
                val p = "1234567890".take(n)
                rows += arrayOf<Any>(p, p, n in 4..8)
                if (n > 0) rows += arrayOf<Any>(p, p.dropLast(1) + "9", false)
                rows += arrayOf<Any>(p, "", false)
            }
            for (bad in listOf("12a4", "12 4", "-123", "12.4", "１２３４", "١٢٣٤", "۱۲۳۴", "abcd", "12345a", " 1234", "1234 ", "+1234"))
                rows += arrayOf<Any>(bad, bad, false)
            for (good in listOf("0000", "9999", "0123", "00000000", "13579", "246810"))
                rows += arrayOf<Any>(good, good, true)
            return rows
        }
    }

    @Test fun rule() = assertEquals("\"$pin\"/\"$again\"", ok, MainActivity.pinProblem(pin, again) == null)
}
