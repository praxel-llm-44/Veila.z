package app.veila

/** Clock and start-time arithmetic for locks and extra time, kept apart so it can be tested. */
object Timing {
    /** A delay longer than this is not "the time it took to arrive" (the phone was off, say). */
    const val MAX_DELAY_MS = 30_000L
    /** A reply slower than this says little about the clocks. */
    const val MAX_RTT_MS = 4_000L

    /**
     * Server clock minus phone clock, from one request: the server's time is taken as the middle
     * of the request. Keeps [prev] when the reply has no time or was too slow to tell.
     */
    fun offset(serverNow: Long, sentAt: Long, gotAt: Long, prev: Long): Long {
        if (serverNow <= 0) return prev
        val rtt = gotAt - sentAt
        if (rtt < 0 || rtt > MAX_RTT_MS) return prev
        return serverNow + rtt / 2 - gotAt
    }

    /**
     * When a lock or extra time ends on this device. [until] and [from] (when the parent gave it)
     * are the server's; [serverNow] is now on the server's clock. A new one starts from the moment
     * it arrived: a minute given is a full minute here. The same one seen again keeps its end;
     * one made longer keeps the same shift.
     */
    fun adjusted(until: Long, from: Long, serverNow: Long, prevServer: Long, prevLocal: Long): Long {
        if (until <= 0) return 0
        if (until == prevServer && prevLocal >= until) return prevLocal
        // Made longer while it was running: keep the shift it already had.
        if (prevServer in 1 until until && prevLocal > serverNow) {
            return until + (prevLocal - prevServer).coerceIn(0, MAX_DELAY_MS)
        }
        // Heard of it a moment after it was given: start it from now. Heard of it much later
        // (the phone was off or offline): it ran on the server's clock, as given.
        val delay = if (from > 0) serverNow - from else -1
        return if (delay in 0..MAX_DELAY_MS) until + delay else until
    }
}
