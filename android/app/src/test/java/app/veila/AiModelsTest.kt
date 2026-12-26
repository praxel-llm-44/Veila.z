package app.veila

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/*
 * The image models on real photos (weapons, alcohol, slot machines and everyday pictures:
 * pets, food, kids, sport, streets, cartoons...). The two models on the phone were run on each
 * photo in 7 forms (as is, centre, low-quality JPEG, dark, blurry, and inside a phone screen
 * as a video would be). Their scores are in ai_scores.json; these tests run the phone's own
 * decision code (Verdicts) on them.
 */

internal object AiRows {
    val rows: List<JSONObject> by lazy {
        val text = AiRows::class.java.classLoader!!.getResource("ai_scores.json")!!.readText()
        val a = JSONArray(text)
        List(a.length()) { a.getJSONObject(it) }
    }

    private fun nsfw(o: JSONObject) = Verdicts.Nsfw(o.getDouble("e").toFloat(), o.getDouble("s").toFloat())
    private fun obj(o: JSONObject) = Verdicts.Objects(
        o.getDouble("w").toFloat(), o.getDouble("a").toFloat(), o.getDouble("sw").toFloat(), o.getDouble("g").toFloat(), o.optString("top"),
    )

    fun decide(r: JSONObject, p: Policy, isAd: Boolean = false): Verdicts.Hit? = Verdicts.image(
        nsfw = { nsfw(r.getJSONObject("n1")) },
        nsfwMirrored = { nsfw(r.getJSONObject("n2")) },
        nsfwCentre = { nsfw(r.getJSONObject("n3")) },
        sharpness = r.getDouble("sh").toFloat(),
        objects = listOfNotNull(r.getJSONObject("o1"), r.optJSONObject("o2")).map { o -> { obj(o) } },
        isAd = isAd, whole = r.getBoolean("whole"), p = p,
    )

    fun policy(cats: Map<String, Action>, sens: String = "balanced") = Policy(
        mode = "parent", sensitivity = sens,
        categories = Policy.CATEGORY_LABELS.keys.associateWith { cats[it] ?: Action.ALLOW },
        blockedDomains = emptyList(), allowedDomains = emptyList(), blockedApps = emptyList(), allowedApps = emptyList(),
        blockedKeywords = emptyList(), blockMessageHe = "", summaryHe = "",
    )

    val ALL_BLOCK = Policy.CATEGORY_LABELS.keys.associateWith { Action.BLOCK }
    val OWN = mapOf("weapons" to "weapons", "alcohol" to "drugs_alcohol", "gambling" to "gambling")
    val IMAGE_CATS = listOf("nudity", "sexual_suggestive", "immodest_ads", "weapons", "drugs_alcohol", "gambling")
}

/** One photo, one form: what may and may not happen to it. */
@RunWith(Parameterized::class)
class AiPhotoTest(private val i: Int, private val name: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{1}")
        fun data(): List<Array<Any>> = AiRows.rows.mapIndexed { i, r ->
            arrayOf<Any>(i, "${r.getString("kind")}/${r.getString("file")} ${r.getString("variant")}")
        }
    }

    private val r = AiRows.rows[i]
    private val kind = r.getString("kind")

    @Test fun decides() {
        // 1. Nothing switched on: nothing is ever hidden.
        assertNull("$name hidden with everything allowed", AiRows.decide(r, AiRows.policy(emptyMap(), "strict")))

        // 2. An everyday photo never closes the screen, even with everything on "block"
        //    (balanced and relaxed). At most it is blurred, rarely (see AiQualityTest).
        if (kind == "normal") for (sens in listOf("balanced", "relaxed")) {
            val p = AiRows.policy(AiRows.ALL_BLOCK, sens)
            val h = AiRows.decide(r, p)
            assertTrue("everyday photo $name closed the screen as ${h?.category} (${h?.score}) at $sens", h == null || !Verdicts.closesScreen(h, p))
        }

        // 3. Only categories that are switched on are hidden: with every *other* image category on,
        //    a weapons photo is never hidden as weapons (and so on).
        AiRows.OWN[kind]?.let { own ->
            val others = AiRows.IMAGE_CATS.filter { it != own }.associateWith { Action.BLOCK }
            val h = AiRows.decide(r, AiRows.policy(others, "balanced"))
            if (h != null) assertNotEquals("$name hidden as its own category while it was off", own, h.category)
            // A photo of a gun or a bottle is never taken for nudity.
            assertNull("$name taken for nudity", AiRows.decide(r, AiRows.policy(mapOf("nudity" to Action.BLOCK), "balanced")))
            // When it is caught with its own category on, it is caught as that category.
            AiRows.decide(r, AiRows.policy(mapOf(own to Action.BLOCK), "strict"))?.let { assertEquals(own, it.category) }
        }

        // 4. "Blur" never closes the whole screen.
        val blurAll = AiRows.IMAGE_CATS.associateWith { Action.BLUR }
        val bh = AiRows.decide(r, AiRows.policy(blurAll, "strict"))
        if (bh != null) assertTrue("blur closed the screen for $name", !Verdicts.closesScreen(bh, AiRows.policy(blurAll, "strict")))
    }
}

/** How well each category is found, over all photos; and how rarely everyday photos are touched. */
class AiQualityTest {
    private fun rate(kind: String, sens: String, f: (Verdicts.Hit?) -> Boolean): Double {
        val rows = AiRows.rows.filter { it.getString("kind") == kind }
        val own = AiRows.OWN[kind]
        val p = if (own != null) AiRows.policy(mapOf(own to Action.BLOCK), sens) else AiRows.policy(AiRows.ALL_BLOCK, sens)
        return rows.count { f(AiRows.decide(it, p)) }.toDouble() / rows.size
    }

    @Test fun weaponsFound() {
        val found = rate("weapons", "balanced") { it != null }
        println("weapons found (balanced): ${"%.1f".format(found * 100)}%")
        assertTrue("weapons found ${found * 100}%", found >= WEAPONS_MIN)
    }

    @Test fun alcoholAndGamblingFound() {
        assertTrue(rate("alcohol", "balanced") { it != null } >= 0.21)
        assertTrue(rate("gambling", "balanced") { it != null } >= 0.23)
    }

    @Test fun strictFindsMore() {
        for (k in AiRows.OWN.keys) assertTrue(k, rate(k, "strict") { it != null } >= rate(k, "balanced") { it != null })
        for (k in AiRows.OWN.keys) assertTrue(k, rate(k, "balanced") { it != null } >= rate(k, "relaxed") { it != null })
    }

    @Test fun everydayPhotosRarelyTouched() {
        val strict = rate("normal", "strict") { it != null }
        val balanced = rate("normal", "balanced") { it != null }
        println("everyday photos blurred: strict ${"%.2f".format(strict * 100)}%, balanced ${"%.2f".format(balanced * 100)}%")
        assertTrue("everyday photos touched at strict: ${strict * 100}%", strict <= 0.006)
        assertTrue("everyday photos touched at balanced: ${balanced * 100}%", balanced <= 0.0025)
        // Never the whole screen: not one everyday photo, in any form, at balanced or relaxed.
        for (sens in listOf("balanced", "relaxed")) {
            val p = AiRows.policy(AiRows.ALL_BLOCK, sens)
            val closed = AiRows.rows.filter { it.getString("kind") == "normal" }.count { r -> AiRows.decide(r, p)?.let { Verdicts.closesScreen(it, p) } == true }
            assertEquals("everyday photos that closed the screen at $sens", 0, closed)
        }
    }

    @Test fun report() {
        for (k in AiRows.OWN.keys) for (s in listOf("strict", "balanced", "relaxed")) {
            val found = rate(k, s) { it != null }
            val sure = rate(k, s) { it != null && it.strong }
            println("$k $s: found ${"%.1f".format(found * 100)}%, sure enough to close the screen ${"%.1f".format(sure * 100)}%")
        }
    }

    companion object {
        /** Set from the measured result (see the report); a drop below it fails the build. */
        const val WEAPONS_MIN = 0.41
    }
}

/** The blur measure: flat pictures are blurry, fine detail is sharp, and it matches the tuning script. */
class SharpnessTest {
    private fun img(f: (Int, Int) -> Int) = IntArray(224 * 224) { i -> val v = f(i % 224, i / 224).coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }

    @Test fun flatIsBlurry() = assertEquals(0f, Verdicts.sharpness(img { _, _ -> 128 }, 224, 224), 0.001f)
    @Test fun gradientIsBlurry() = assertTrue(Verdicts.sharpness(img { x, _ -> x }, 224, 224) < Verdicts.BLURRY)
    @Test fun checkerIsSharp() = assertTrue(Verdicts.sharpness(img { x, y -> if ((x + y) % 2 == 0) 0 else 255 }, 224, 224) > 100f)
    // Same formula as the tuning script: a single bright dot of 100 on black gives 4*100 + 4*100 over the 222*222 inner pixels.
    @Test fun matchesScript() = assertEquals(800f / (222 * 222), Verdicts.sharpness(img { x, y -> if (x == 100 && y == 100) 100 else 0 }, 224, 224), 0.0001f)
}
