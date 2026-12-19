package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    private val sun = 1
    private val mon = 2
    private val sat = 7

    @Test fun bedtimeOffDoesNothing() = assertFalse(Bedtime(enabled = false).activeAt(mon, 23 * 60))

    @Test fun overnightBedtimeCoversLateEvening() = assertTrue(Bedtime(enabled = true).activeAt(mon, 22 * 60))

    @Test fun overnightBedtimeCoversNextMorning() = assertTrue(Bedtime(enabled = true).activeAt(mon, 6 * 60 + 59))

    @Test fun overnightBedtimeEndsOnTime() = assertFalse(Bedtime(enabled = true).activeAt(mon, 7 * 60))

    @Test fun afternoonIsFree() = assertFalse(Bedtime(enabled = true).activeAt(mon, 15 * 60))

    @Test fun morningBelongsToYesterdaysBedtime() {
        // Only Saturday night is a bedtime: Sunday 06:00 is locked, Sunday 22:00 is not.
        val b = Bedtime(enabled = true, start = 22 * 60, end = 7 * 60, days = setOf(sat))
        assertTrue(b.activeAt(sun, 6 * 60))
        assertFalse(b.activeAt(sun, 22 * 60))
        assertTrue(b.activeAt(sat, 23 * 60))
    }

    @Test fun daytimeWindow() {
        val school = Bedtime(enabled = true, start = 8 * 60, end = 13 * 60, days = setOf(mon))
        assertTrue(school.activeAt(mon, 9 * 60))
        assertFalse(school.activeAt(mon, 14 * 60))
        assertFalse(school.activeAt(sun, 9 * 60))
    }

    @Test fun jsonRoundTripKeepsEverything() {
        val p = Policy.DEFAULT.copy(
            blockedKeywords = listOf("שלום"),
            textEverywhere = true,
            bedtime = Bedtime(enabled = true, start = 21 * 60 + 30, end = 6 * 60 + 45, days = setOf(1, 2, 3)),
            dailyLimitMin = 120,
            appLimits = mapOf("YouTube" to 45),
            alwaysAllowedApps = listOf("WhatsApp"),
        )
        assertEquals(p, Policy.fromJson(p.toJson()))
    }

    @Test fun badTimesFallBack() = assertEquals(21 * 60, Bedtime.parse("99:00", 21 * 60))

    @Test fun presetsAreRecognised() {
        val kids = SettingsEditor.PRESETS.first { it.first == "kids" }.third(Policy.DEFAULT)
        assertTrue(kids.sameRules(kids.copy(blockedKeywords = listOf("x"))))
        assertFalse(kids.sameRules(Policy.DEFAULT))
        assertTrue(Policy.DEFAULT.sameRules(SettingsEditor.PRESETS.first { it.first == "recommended" }.third(Policy.DEFAULT)))
    }
}
