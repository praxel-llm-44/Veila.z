package app.veila

import android.graphics.Bitmap
import android.graphics.Rect

/**
 * A smooth, strong blur for "blur" veils: the region is shrunk, box-blurred three times
 * (close to a gaussian) and drawn back up with filtering. No pixel blocks or stripes.
 */
object Blur {
    /** Shrink factor and blur radius for a strength 0..99. */
    fun params(strength: Int): Pair<Int, Int> {
        val s = strength.coerceIn(0, 99)
        return (4 + s * 12 / 100) to (2 + s * 6 / 100)
    }

    fun region(screen: Bitmap, rect: Rect, strength: Int): Bitmap? {
        val r = Rect(rect)
        if (!r.intersect(0, 0, screen.width, screen.height) || r.width() < 4 || r.height() < 4) return null
        val (factor, radius) = params(strength)
        val w = maxOf(8, r.width() / factor)
        val h = maxOf(8, r.height() / factor)
        val crop = Bitmap.createBitmap(screen, r.left, r.top, r.width(), r.height())
        val small = Bitmap.createScaledBitmap(crop, w, h, true)
        if (small !== crop) crop.recycle()
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        box(px, w, h, radius, 3)
        val out = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true).also { small.recycle() }
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /** In-place box blur of ARGB pixels, [passes] times horizontally and vertically, edges clamped. */
    fun box(px: IntArray, w: Int, h: Int, radius: Int, passes: Int = 3) {
        if (radius < 1 || w < 1 || h < 1) return
        val tmp = IntArray(px.size)
        repeat(passes) {
            pass(px, tmp, w, h, radius, horizontal = true)
            pass(tmp, px, w, h, radius, horizontal = false)
        }
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val k = i.coerceIn(0, len - 1)
                return if (horizontal) src[line * w + k] else src[k * w + line]
            }
            var a = 0; var rr = 0; var g = 0; var b = 0
            for (i in -r..r) { val c = at(i); a += c ushr 24; rr += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF }
            for (i in 0 until len) {
                val idx = if (horizontal) line * w + i else i * w + line
                dst[idx] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (b / div)
                val out = at(i - r); val inn = at(i + r + 1)
                a += (inn ushr 24) - (out ushr 24)
                rr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }
}
