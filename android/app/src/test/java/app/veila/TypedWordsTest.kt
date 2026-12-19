package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * A blocked word typed into any text field is erased at once, as if it was never typed.
 * Each row: what is in the field, the blocked words, what should remain (null = untouched),
 * and where the cursor goes.
 */
@RunWith(Parameterized::class)
class TypedWordsTest(private val text: String, private val words: List<String>, private val expected: String?, private val cursor: Int) {

    companion object {
        private fun c(text: String, words: List<String>, expected: String?, cursor: Int = -1) = arrayOf<Any?>(text, words, expected, cursor)
        private val SEX = listOf("סקס")
        private val CASINO = listOf("casino", "קזינו")

        @JvmStatic
        @Parameterized.Parameters(name = "{index}: \"{0}\" -> \"{2}\"")
        fun data(): List<Array<Any?>> = listOf(
            // Hebrew: the word, its continuations and prefix letters
            c("סקס", SEX, "", 0),
            c("סקסי", SEX, "", 0),
            c("שלום סקס", SEX, "שלום", 4),
            c("שלום סקסי", SEX, "שלום", 4),
            c("שלום סקסי וחברים", SEX, "שלום וחברים", 4),
            c("סקס ועוד", SEX, "ועוד", 0),
            c("והסקס", SEX, "", 0),
            c("בסקס", SEX, "", 0),
            c("לסקס", SEX, "", 0),
            c("שבסקס", SEX, "", 0),
            c("מה זה הסקס הזה", SEX, "מה זה הזה", 5),
            c("סקס ועוד סקס", SEX, "ועוד", 4),
            c("סקס סקס סקס", SEX, "", 0),
            c("שורה\nסקס", SEX, "שורה\n", 5),
            c("סקס-אפיל", SEX, "", 0),
            c("קזינו", CASINO, "", 0),
            c("בקזינו", CASINO, "", 0),
            c("הירשם לקזינו עכשיו", CASINO, "הירשם עכשיו", 5),
            c("קזינו!", CASINO, "!", 0),
            c("משחקי קזינו?", CASINO, "משחקי ?", 6),
            // English, any letter case
            c("casino", CASINO, "", 0),
            c("CASINO", CASINO, "", 0),
            c("Casino", CASINO, "", 0),
            c("casinos", CASINO, "", 0),
            c("best casino", CASINO, "best", 4),
            c("best casino bonus", CASINO, "best bonus", 4),
            c("Casinos are fun", CASINO, "are fun", 0),
            c("hi,casino", CASINO, "hi,", 3),
            c("casino.", CASINO, ".", 0),
            c("www.casino.com", CASINO, "www..com", 4),
            c("online-casino", CASINO, "online-", 7),
            // multi-word phrases
            c("see hot girls now", listOf("hot girls"), "see now", 3),
            c("hot girls", listOf("hot girls"), "", 0),
            c("HOT GIRLS", listOf("hot girls"), "", 0),
            c("hot girl", listOf("hot girls"), null),
            c("רובה סער", listOf("רובה סער"), "", 0),
            c("איפה קונים רובה סער", listOf("רובה סער"), "איפה קונים", 10),
            // several blocked words at once
            c("סקס וקזינו", SEX + CASINO, "", 0),
            c("a casino and סקס", SEX + CASINO, "a and", 5),
            c("פוקר וסקס", listOf("פוקר", "סקס"), "", 0),
            // words are trimmed and blank entries ignored
            c("שלום סקס", listOf("  סקס  "), "שלום", 4),
            c("שלום", listOf("", "  "), null),
            // the built-in test word always works
            c("abc veila-test-block", emptyList(), "abc", 3),
            c("veila-test-block", emptyList(), "", 0),
            // nothing to remove
            c("", SEX, null),
            c("שלום לכולם", SEX, null),
            c("hello world", CASINO, null),
            c("alphabet", listOf("bet"), null),
            c("abet", listOf("bet"), null),
            c("וcasino", CASINO, null),
            c("סקסופון", listOf("סקסופונים"), null),
            c("קז", CASINO, null),
            c("קזינ", CASINO, null),
            c("casin", CASINO, null),
            c("pokerface", listOf("bet"), null),
            c("alphabet soup", listOf("bet", "soup"), "alphabet", 8),
            // numbers and digits inside words
            c("casino777", CASINO, "", 0),
            c("777casino", CASINO, null),
            c("win 777 casino", CASINO, "win 777", 7),
            // Hebrew prefixes only before Hebrew words, at most three
            c("ושבהקזינו", CASINO, null),
            c("שבהקזינו", CASINO, "", 0),
            c("ובקזינו", CASINO, "", 0),
            // the rest of the text is never changed
            c("אני אוהב שוקולד", SEX, null),
            c("שוקולד סקס שוקולד", SEX, "שוקולד שוקולד", 6),
            c("  סקס", SEX, " ", 1),
            c("סקס  ", SEX, " ", 0),
            c("a\tcasino", CASINO, "a\t", 2),
        )
    }

    @Test fun strip() {
        val r = Keywords.stripTyped(text, words)
        if (expected == null) assertNull(r) else {
            assertEquals(expected, r?.first)
            assertEquals(cursor, r?.second)
        }
    }
}
