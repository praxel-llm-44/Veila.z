package app.veila

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The blur used for "blur" content: smooth (no blocks or stripes), strong, and safe on any size. */
class BlurTest {
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(c: Int) = (c shr 16) and 0xFF

    @Test fun flatColourStaysFlat() {
        val c = argb(255, 40, 120, 200)
        val px = IntArray(20 * 10) { c }
        Blur.box(px, 20, 10, 3)
        assertTrue(px.all { it == c })
    }

    @Test fun alphaIsKept() {
        val px = IntArray(16 * 16) { argb(255, it % 255, 0, 0) }
        Blur.box(px, 16, 16, 2)
        assertTrue(px.all { (it ushr 24) == 255 })
    }

    @Test fun sharpEdgeBecomesAGradient() {
        val w = 40; val h = 4
        val px = IntArray(w * h) { if (it % w < w / 2) argb(255, 0, 0, 0) else argb(255, 255, 0, 0) }
        Blur.box(px, w, h, 3)
        val row = (0 until w).map { red(px[w + it]) }
        assertTrue(row.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(row.toSet().size > 10)
    }

    @Test fun noStripesAcrossTheImage() {
        val w = 30; val h = 30
        val px = IntArray(w * h) { if ((it / w) % 2 == 0) argb(255, 255, 255, 255) else argb(255, 0, 0, 0) }
        Blur.box(px, w, h, 4)
        val middle = (5 until 25).map { y -> red(px[y * w + 15]) }
        assertTrue(middle.max() - middle.min() < 40)
    }

    @Test fun detailIsUnreadable() {
        val w = 24; val h = 24
        val px = IntArray(w * h) { if ((it % w + it / w) % 2 == 0) argb(255, 255, 255, 255) else argb(255, 0, 0, 0) }
        Blur.box(px, w, h, 3)
        assertTrue(px.all { red(it) in 90..170 })
    }

    @Test fun radiusZeroDoesNothing() {
        val px = IntArray(9) { argb(255, it * 20, 0, 0) }
        val before = px.copyOf()
        Blur.box(px, 3, 3, 0)
        assertTrue(px.contentEquals(before))
    }

    @Test fun tinyImagesAreSafe() {
        for ((w, h) in listOf(1 to 1, 1 to 7, 7 to 1, 2 to 2, 3 to 50)) {
            val px = IntArray(w * h) { argb(255, 100, 100, 100) }
            Blur.box(px, w, h, 5)
            assertTrue(px.all { it == argb(255, 100, 100, 100) })
        }
    }

    @Test fun strongerSettingBlursMore() {
        val (f0, r0) = Blur.params(0)
        val (f99, r99) = Blur.params(99)
        assertTrue(f99 > f0)
        assertTrue(r99 > r0)
        assertEquals(4 to 2, Blur.params(0))
        for (s in 0..98) {
            val (fa, ra) = Blur.params(s); val (fb, rb) = Blur.params(s + 1)
            assertTrue(fb >= fa && rb >= ra)
        }
    }

    @Test fun outOfRangeStrengthIsClamped() {
        assertEquals(Blur.params(0), Blur.params(-20))
        assertEquals(Blur.params(99), Blur.params(500))
    }
}
