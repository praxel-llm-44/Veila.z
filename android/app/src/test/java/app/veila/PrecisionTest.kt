package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Everything on "block": the strictest a parent can set the words. */
internal object Strictest {
    val p: Policy = Policy.DEFAULT.copy(categories = Policy.DEFAULT.categories.mapValues { Action.BLOCK })
}

/**
 * Everyday text and searches that contain a category word but are not that thing. With every
 * category on "block", none of them may be hidden, in any form (case, Hebrew prefixes, inside a
 * longer sentence, at the start or the end).
 */
@RunWith(Parameterized::class)
class NotThatTest(private val phrase: String, private val form: Int) {
    companion object {
        val PHRASES = listOf(
            "nude lipstick", "Nude Lipstick", "nude lips", "nude color", "nude colors", "nude heels", "nude makeup", "nude nails", "nude palette",
            "naked eye", "Naked Juice", "the naked truth", "naked mole rat",
            "glue gun", "hot glue gun", "water gun", "water guns", "nerf gun", "Top Gun", "heat gun", "staple gun", "nail gun", "massage gun", "gunmetal",
            "אקדח דבק", "אקדח מים", "רובה מים", "באקדח דבק", "ברובה מים", "אקדח עיסוי",
            "weed killer", "root beer", "ginger beer", "Beer Sheva", "beer-sheva",
            "time slots", "carbon dating", "dating back to 1900", "poker face", "Poker Face",
            "Al Gore", "Gore-Tex jacket", "goretex", "עשר המכות", "מכות מצרים", "suicide prevention", "suicide hotline", "Suicide Squad",
            "bikini bottom", "SpongeBob Bikini Bottom",
            "נאצים בשואה", "שיעורי בית על הנאצים", "nazi germany history", "blood pressure", "blood test", "סיפור אימה", "אימה שלי",
            "kill all the zombies", "gas the car",
        )
        @JvmStatic @Parameterized.Parameters(name = "{0} #{1}")
        fun data(): List<Array<Any>> = PHRASES.flatMap { ph -> (0 until 8).map { arrayOf<Any>(ph, it) } }
    }

    private val text = when (form) {
        0 -> phrase
        1 -> phrase.uppercase()
        2 -> "Today: $phrase."
        3 -> "$phrase, best price"
        4 -> "מבצע: $phrase עכשיו"
        5 -> "($phrase)"
        6 -> "  $phrase  "
        else -> "I love $phrase!"
    }

    @Test fun neverAnAd() = assertNull("\"$text\" was hidden", Keywords.match(text, Strictest.p))

    @Test fun neverASearch() = assertNull("search \"$text\" was closed", Keywords.searchMatch(text, Strictest.p))

    @Test fun nothingCovered() {
        for (cat in Policy.CATEGORY_LABELS.keys) assertEquals("\"$text\" covered as $cat", 0, Keywords.spans(text, Strictest.p, cat).size)
    }
}

/** The real thing next to a safe phrase is still caught. */
class StillCaughtTest {
    private val p = Strictest.p

    @Test fun realWordNextToSafePhrase() = assertEquals("nudity", Keywords.match("nude lipstick and nude photos", p))
    @Test fun realGunSearch() = assertEquals("weapons", Keywords.searchMatch("buy a gun", p))
    @Test fun realGunNextToGlue() = assertEquals("weapons", Keywords.searchMatch("glue gun or real gun", p))
    @Test fun hebrewGun() = assertEquals("weapons", Keywords.searchMatch("איך לקנות אקדח", p))
    @Test fun hebrewGunWithPrefix() = assertEquals("weapons", Keywords.searchMatch("באקדח אמיתי", p))
    @Test fun beer() = assertEquals("drugs_alcohol", Keywords.searchMatch("cold beer", p))
    @Test fun gore() = assertEquals("gore", Keywords.searchMatch("gore videos", p))
    @Test fun dating() = assertEquals("dating", Keywords.searchMatch("dating sites", p))
    @Test fun weed() = assertEquals("drugs_alcohol", Keywords.match("buy weed online", p))
    @Test fun casino() = assertEquals("gambling", Keywords.match("online casino bonus", p))
    @Test fun slotMachine() = assertEquals("gambling", Keywords.match("play slot machines", p))
    @Test fun hate() = assertEquals("hate", Keywords.searchMatch("sieg heil", p))
    @Test fun horror() = assertEquals("horror", Keywords.searchMatch("סרט אימה", p))
    @Test fun spansSkipSafePart() {
        val t = "nude lipstick and porn"
        val sp = Keywords.spans(t, p, "nudity")
        assertEquals(1, sp.size)
        assertEquals("porn", t.substring(sp[0].first, sp[0].second))
    }
    @Test fun parentsOwnWordStillWinsInsideSafePhrase() {
        val custom = p.copy(blockedKeywords = listOf("lipstick"))
        assertEquals("keyword", Keywords.match("nude lipstick", custom))
    }
    @Test fun maskKeepsLength() {
        for (ph in Keywords.NOT_THAT) assertEquals("ab $ph c".length, Keywords.maskSafe("ab $ph c").length)
    }
    @Test fun maskOnlyWholePhrase() = assertEquals("superglue gunk", Keywords.maskSafe("superglue gunk"))
    @Test fun safePhrasePlural() = assertNull(Keywords.searchMatch("water guns for kids", p))
}

/** Which system screens are shielded on a child's phone. */
@RunWith(Parameterized::class)
class TamperTest(private val pkg: String, private val texts: List<String>, private val admin: Boolean, private val expect: String?) {
    companion object {
        private const val G = Tamper.GUARD
        private const val R = Tamper.RESET
        private val SETTINGS = listOf("com.android.settings", "com.samsung.android.settings", "com.samsung.accessibility", "com.samsung.android.accessibility")
        @JvmStatic @Parameterized.Parameters(name = "{0} {1} admin={2}")
        fun data(): List<Array<Any?>> {
            val out = mutableListOf<Array<Any?>>()
            for (pkg in SETTINGS) for (admin in listOf(true, false)) {
                // Anything naming Veila: its accessibility switch, app info, device admin.
                for (t in listOf(listOf("Veila", "On"), listOf("App info", "Veila", "Uninstall", "Force stop"), listOf("Veila", "Deactivate this device admin app"),
                    listOf("פרטי אפליקציה", "Veila", "הסר התקנה", "עצירה בכפייה"), listOf("veila"), listOf("Use Veila"), listOf("השתמש ב-Veila")))
                    out += arrayOf(pkg, t, admin, G)
                // Resets that switch every accessibility service off.
                for (t in listOf("Reset accessibility settings", "Reset all settings", "Reset settings", "Factory data reset", "איפוס הגדרות נגישות",
                    "איפוס כל ההגדרות", "איפוס נתוני היצרן", "Reset settings?", "  RESET ALL SETTINGS  ", "Erase all data (factory reset)", "מחק את כל הנתונים"))
                    out += arrayOf(pkg, listOf("General management", t), admin, R)
                // Everyday settings stay open.
                for (t in listOf(listOf("Wi-Fi", "Bluetooth"), listOf("Display", "Brightness"), listOf("Sound", "Volume"), listOf("TalkBack", "Off"),
                    listOf("Reset network settings explained in a long sentence about it"), listOf("Battery"), listOf("רשת Wi-Fi"), listOf("בהירות")))
                    out += arrayOf(pkg, t, admin, null)
            }
            // Android's "activate device admin" screen with our words: open while protection is off (it can only turn it on).
            val activate = listOf("Activate device admin app?", "Veila", Tamper.ACTIVATE_MARK + ". לא נותן ל-Veila שום שליטה אחרת בטלפון.")
            for (pkg in SETTINGS) {
                out += arrayOf(pkg, activate, false, null)
                out += arrayOf(pkg, activate, true, G)
            }
            // The uninstall dialog, permissions, device care, Play Store.
            for (pkg in listOf("com.google.android.packageinstaller", "com.android.packageinstaller", "com.samsung.android.packageinstaller", "com.google.android.permissioncontroller", "com.samsung.android.lool", "com.android.vending"))
                for (admin in listOf(true, false)) {
                    out += arrayOf(pkg, listOf("Do you want to uninstall Veila?"), admin, G)
                    out += arrayOf(pkg, listOf("Do you want to uninstall this app?", "YouTube"), admin, null)
                }
            // Other apps are never shielded, whatever they show.
            for (pkg in listOf("com.whatsapp", "com.google.android.youtube", "com.android.chrome", "com.sec.android.app.launcher"))
                for (t in listOf(listOf("Veila"), listOf("Reset all settings")))
                    out += arrayOf(pkg, t, true, null)
            return out
        }
    }

    @Test fun verdict() = assertEquals(expect, Tamper.verdict(pkg, texts, "Veila", admin))
}

/** The image rules: two looks must agree for a whole screen; soft pictures need more. */
class ImagePrecisionTest {
    private val p = Strictest.p.copy(sensitivity = "balanced")
    private fun o(w: Float, top: String = "weapons") = Verdicts.Objects(w, 0f, 0f, 0f, top)
    private fun decide(a: Verdicts.Objects, b: Verdicts.Objects?) = Verdicts.image(
        nsfw = { Verdicts.Nsfw(0f, 0f) }, nsfwMirrored = { Verdicts.Nsfw(0f, 0f) }, nsfwCentre = { Verdicts.Nsfw(0f, 0f) },
        objects = listOfNotNull(a, b).map { x -> { x } }, isAd = false, whole = b != null, p = p,
    )

    @Test fun wholeScreenOneLookIsNotEnough() {
        assertNull(decide(o(0.95f), o(0.01f, "")))
        assertNull(decide(o(0.01f, ""), o(0.95f)))
    }
    @Test fun wholeScreenBothLooks() = assertNotNull(decide(o(0.95f), o(0.95f)))
    @Test fun singlePictureOneLook() = assertNotNull(decide(o(0.95f), null))
    @Test fun differentCategoriesDisagree() = assertNull(decide(o(0.95f), Verdicts.Objects(0f, 0.95f, 0f, 0f, "alcohol")))

    private fun nudity(score: Float, sharp: Float) = Verdicts.nsfw(Verdicts.Nsfw(score, 0f), isAd = false, whole = false, p = p, sharpness = sharp)

    @Test fun softNeedsMore() {
        // balanced bar 0.70: a sharp picture at 0.75 counts, a soft one needs 0.80, a blurry one 0.95.
        assertNotNull(nudity(0.75f, 30f))
        assertNull(nudity(0.75f, 10f))
        assertNotNull(nudity(0.81f, 10f))
        assertNull(nudity(0.90f, 5f))
        assertNotNull(nudity(0.96f, 5f))
    }
    @Test fun blurryNeverClosesScreen() {
        val h = nudity(0.99f, 5f)!!
        assertTrue(!Verdicts.closesScreen(h, p))
    }
    @Test fun sweepNeverHidesBelowBar() {
        for (i in 0..1000) {
            val s = i / 1000f
            for (sharp in listOf(3f, 9f, 20f)) {
                val bar = 0.70f + if (sharp < 8f) 0.25f else if (sharp < 12f) 0.10f else 0f
                val h = nudity(s, sharp)
                if (s < bar - 1e-4f) assertNull("score $s sharp $sharp", h)
                if (s >= bar + 1e-4f) assertNotNull("score $s sharp $sharp", h)
            }
        }
    }
}

/** Android's activate screen when the phone leaves out our explanation: open only right after the tap. */
class TamperActivateTest {
    private val screen = listOf("Activate device admin app?", "Veila", "Activate this admin app")
    private val heb = listOf("להפעיל את אפליקציית מנהל המכשיר?", "Veila", "הפעל")

    @Test fun openRightAfterTheTap() {
        assertNull(Tamper.verdict("com.android.settings", screen, "Veila", adminActive = false, activating = true))
        assertNull(Tamper.verdict("com.android.settings", heb, "Veila", adminActive = false, activating = true))
    }
    @Test fun shieldedOtherwise() {
        assertEquals(Tamper.GUARD, Tamper.verdict("com.android.settings", screen, "Veila", adminActive = false, activating = false))
        assertEquals(Tamper.GUARD, Tamper.verdict("com.android.settings", screen, "Veila", adminActive = true, activating = true))
    }
    @Test fun windowDoesNotOpenAppInfo() =
        assertEquals(Tamper.GUARD, Tamper.verdict("com.android.settings", listOf("App info", "Veila", "Uninstall", "Force stop"), "Veila", adminActive = false, activating = true))
    @Test fun windowNotForOtherPackages() =
        assertEquals(Tamper.GUARD, Tamper.verdict("com.android.vending", screen, "Veila", adminActive = false, activating = true))
    @Test fun wellbeingShielded() {
        assertEquals(Tamper.GUARD, Tamper.verdict("com.google.android.apps.wellbeing", listOf("Veila", "App timer"), "Veila", true))
        assertEquals(Tamper.GUARD, Tamper.verdict("com.samsung.android.forest", listOf("Veila", "Pause app"), "Veila", true))
        assertNull(Tamper.verdict("com.samsung.android.forest", listOf("YouTube", "App timer"), "Veila", true))
    }
}

/** The short window never opens the screens that switch Veila off. */
@RunWith(Parameterized::class)
class TamperWindowTest(private val texts: List<String>) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun data(): List<Array<Any>> = listOf(
            listOf("App info", "Veila", "Uninstall", "Force stop", "Activate"),
            listOf("פרטי אפליקציה", "Veila", "הסר התקנה", "עצירה בכפייה", "הפעלה ברקע"),
            listOf("Veila", "Use Veila", "Accessibility shortcut", "Activate"),
            listOf("Veila", "השתמש ב-Veila", "קיצור דרך לנגישות", "הפעלה"),
            listOf("Device admin apps", "Veila", "Storage"),
            listOf("Veila", "Clear data", "Activate device admin"),
            listOf("Veila", "Activate"),
            listOf("Veila", "Device admin"),
        ).map { arrayOf<Any>(it) }
    }
    @Test fun shielded() = assertEquals(Tamper.GUARD, Tamper.verdict("com.android.settings", texts, "Veila", adminActive = false, activating = true))
}

class TamperActivateUninstallButtonTest {
    @Test fun realActivateScreenWithItsUninstallButton() {
        val t = listOf("Activate device admin app?", "Veila", "Activate this device admin app", "Cancel", "Uninstall app")
        assertNull(Tamper.verdict("com.android.settings", t, "Veila", adminActive = false, activating = true))
        val h = listOf("להפעיל את אפליקציית מנהל המכשיר?", "Veila", "הפעל את אפליקציית מנהל המכשיר", "ביטול", "הסר את התקנת האפליקציה")
        assertNull(Tamper.verdict("com.android.settings", h, "Veila", adminActive = false, activating = true))
    }
}
