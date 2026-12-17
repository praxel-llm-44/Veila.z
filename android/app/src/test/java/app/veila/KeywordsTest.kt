package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeywordsTest {
    private val p = Policy.DEFAULT

    @Test fun englishWordIsCaught() = assertEquals("gambling", Keywords.match("Best online CASINO bonus", p))

    @Test fun hebrewWordIsCaught() = assertEquals("gambling", Keywords.match("הירשם לקזינו עכשיו", p))

    @Test fun hebrewPrefixIsCaught() = assertEquals("gambling", Keywords.match("בקזינו החדש", p))

    @Test fun wordInsideAnotherWordIsIgnored() = assertNull(Keywords.match("a tweed jacket and a slotsy", p))

    @Test fun allowedCategoryIsIgnored() = assertNull(Keywords.match("Watch the fight video", p))

    @Test fun categoryTurnedOnIsCaught() {
        val strict = p.copy(categories = p.categories + ("violence" to Action.BLOCK))
        assertEquals("violence", Keywords.match("Watch the fight video", strict))
    }

    @Test fun customKeywordIsCaught() {
        val custom = p.copy(blockedKeywords = listOf("ספוילר"))
        assertEquals("keyword", Keywords.match("ספוילרים לעונה הבאה", custom))
    }

    @Test fun testTriggerAlwaysWorks() {
        val nothing = p.copy(categories = p.categories.mapValues { Action.ALLOW })
        assertEquals("test", Keywords.match("שורת בדיקה: veila-test-block", nothing))
    }

    @Test fun userWordsAlwaysApply() = assertEquals(true, "keyword" in Keywords.ALWAYS && "gambling" !in Keywords.ALWAYS)

    @Test fun textEverywhereIsOffByDefault() = assertEquals(false, Policy.DEFAULT.textEverywhere)

    @Test fun twoHebrewPrefixesAreCaught() = assertEquals("gambling", Keywords.match("ובקזינו", p))

    @Test fun userWordCatchesLongerForms() {
        val custom = p.copy(blockedKeywords = listOf("bet"))
        assertEquals("keyword", Keywords.match("Betting tips", custom))
    }

    @Test fun userWordInsideAnotherWordIsIgnored() {
        val custom = p.copy(blockedKeywords = listOf("ass"))
        assertNull(Keywords.match("first class tickets", custom))
    }

    @Test fun userHebrewWordWithPrefix() {
        val custom = p.copy(blockedKeywords = listOf("בננה"))
        assertEquals("keyword", Keywords.match("שייק הבננה הכי טוב", custom))
    }

    @Test fun normalTextPasses() = assertNull(Keywords.match("מזג האוויר מחר: שמשי וחם, 28 מעלות", p))
}
