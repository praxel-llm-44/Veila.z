package app.veila

/** Times a parent types: minutes (with a fraction) and seconds, and how they are written in Hebrew. */
object Durations {
    /** Longest custom time, in minutes (a day; a lock may be a week). */
    const val MAX_MIN = 24 * 60.0

    /**
     * Minutes from what was typed: "4.5" or "4,5" minutes, plus seconds. Null when empty,
     * not a number, under one second or over [max].
     */
    fun parse(minutes: String, seconds: String, max: Double = MAX_MIN): Double? {
        val m = minutes.trim().replace(',', '.')
        val s = seconds.trim().replace(',', '.')
        if (m.isEmpty() && s.isEmpty()) return null
        val mv = if (m.isEmpty()) 0.0 else m.toDoubleOrNull() ?: return null
        val sv = if (s.isEmpty()) 0.0 else s.toDoubleOrNull() ?: return null
        if (mv < 0 || sv < 0 || mv.isNaN() || sv.isNaN()) return null
        val total = mv + sv / 60.0
        // Whole seconds only: 4.5 minutes is 4:30.
        val secs = Math.round(total * 60)
        if (secs < 1 || secs > max * 60) return null
        return secs / 60.0
    }

    /** "דקה", "5 דקות", "4 דקות ו-30 שניות", "45 שניות", "שעה", "שעה ו-15 דקות". */
    fun text(min: Double): String {
        val secs = Math.round(min * 60)
        val h = secs / 3600
        val m = (secs % 3600) / 60
        val s = secs % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts += if (h == 1L) "שעה" else if (h == 2L) "שעתיים" else "$h שעות"
        if (m > 0) parts += if (m == 1L) "דקה" else "$m דקות"
        if (s > 0) parts += "$s שניות"
        if (parts.isEmpty()) return "0 שניות"
        return parts.dropLast(1).joinToString(", ").let { if (it.isEmpty()) parts.last() else "$it ו-${parts.last()}" }
    }
}
