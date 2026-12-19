package app.veila

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The parent code is checked on the phone with the same hash the server stores. */
class ParentCodeTest {
    @Test fun sameHashAsTheServer() =
        assertEquals("5b4225e79f462a3315df2babb6b09f793b3d4f70c2ee9aba028d7053eec3eb68", PolicyStore.pinHash("a1b2c3d4e5f60718", "4826"))

    @Test fun emptySaltStillHashes() =
        assertEquals("676250cf1b576231eb29f876a1b384e413bfdf1d49c0f26c3784557752c0b3f1", PolicyStore.pinHash("", "0000"))

    @Test fun differentCodesDiffer() = assertNotEquals(PolicyStore.pinHash("s", "1234"), PolicyStore.pinHash("s", "1235"))

    @Test fun differentSaltsDiffer() = assertNotEquals(PolicyStore.pinHash("a", "1234"), PolicyStore.pinHash("b", "1234"))

    @Test fun hashIsHex64() {
        val h = PolicyStore.pinHash("salt", "987654")
        assertEquals(64, h.length)
        assertTrue(h.all { it in "0123456789abcdef" })
    }
}

/** Settings from the server, as the phone reads them. */
class DraftTest {
    @Test fun blockColourRoundTrip() {
        for (c in listOf("black", "gray", "white")) {
            val d = Draft.fromJson(JSONObject().put("block_color", c))
            assertEquals(c, d.blockColor)
            assertEquals(c, Draft.fromJson(d.toJson()).blockColor)
        }
    }

    @Test fun unknownColourFallsBackToBlack() = assertEquals("black", Draft.fromJson(JSONObject().put("block_color", "pink")).blockColor)

    @Test fun missingColourIsBlack() = assertEquals("black", Draft.fromJson(JSONObject()).blockColor)

    @Test fun defaultSpeedIsFast() = assertEquals(2, Draft.fromJson(JSONObject()).speed)

    @Test fun speedIsClampedWhenSaved() {
        assertEquals(3, Draft(Policy.DEFAULT, 70, 9, "").toJson().getInt("speed"))
        assertEquals(0, Draft(Policy.DEFAULT, 70, -4, "").toJson().getInt("speed"))
    }

    @Test fun copyIsIndependent() {
        val a = Draft.fromJson(JSONObject().put("block_color", "gray"))
        val b = a.copy()
        b.blockColor = "white"
        assertEquals("gray", a.blockColor)
        assertFalse(a.same(b))
    }

    @Test fun sameDetectsNoChange() {
        val a = Draft.fromJson(JSONObject().put("speed", 1).put("blur", 40))
        assertTrue(a.same(a.copy()))
    }
}

/** Reaction speed: each level is at least as fast as the one before. */
class SpeedTest {
    @Test fun fasterLevelsReactSooner() {
        val levels = (0..3).map { VeilaAccessibilityService.speedFor(it) }
        levels.zipWithNext().forEach { (a, b) ->
            assertTrue(b.debounceMs <= a.debounceMs)
            assertTrue(b.periodicMs <= a.periodicMs)
            assertTrue(b.maxImages >= a.maxImages)
        }
    }

    @Test fun instantHasNoDelay() = assertEquals(0L, VeilaAccessibilityService.speedFor(3).debounceMs)

    @Test fun unknownLevelIsTheDefault() = assertEquals(VeilaAccessibilityService.speedFor(2), VeilaAccessibilityService.speedFor(42))
}
