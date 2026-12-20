package app.veila

/**
 * Saves settings by itself: every change is saved shortly after the last touch, with no
 * "save" button. Changes made while a save is on its way are saved right after it. A failed
 * save (no internet) is tried again every few seconds until it goes through.
 *
 * Plain logic with injected timers, so it can be tested without a phone.
 */
class AutoSaver(
    private val delayMs: Long,
    private val retryMs: Long,
    /** Runs [task] after [ms]. */
    private val schedule: (ms: Long, task: () -> Unit) -> Unit,
    /** Saves the current settings; calls back with success and the server's note ("pending" = waits an hour). */
    private val save: (done: (ok: Boolean, note: String?) -> Unit) -> Unit,
    private val onState: (State) -> Unit,
) {
    enum class State { IDLE, WAITING, SAVING, SAVED, PENDING, FAILED }

    var state = State.IDLE
        private set
    private var generation = 0
    private var saving = false
    private var again = false
    /** How many saves went to the server (for tests and the status line). */
    var saves = 0
        private set

    private fun set(s: State) { state = s; onState(s) }

    /** Something changed: save it soon. */
    fun changed() {
        val g = ++generation
        if (saving) { again = true; return }
        set(State.WAITING)
        schedule(delayMs) { if (g == generation) run() }
    }

    /** Save now, without waiting (leaving the screen). */
    fun flush() {
        if (state == State.WAITING || state == State.FAILED) { generation++; run() }
    }

    val hasUnsaved: Boolean get() = state == State.WAITING || state == State.SAVING || state == State.FAILED

    private fun run() {
        if (saving) { again = true; return }
        saving = true
        set(State.SAVING)
        saves++
        save { ok, note ->
            saving = false
            when {
                !ok -> {
                    set(State.FAILED)
                    schedule(retryMs) { if (state == State.FAILED && !saving) run() }
                }
                again -> { again = false; run() }
                else -> set(if (note == "pending") State.PENDING else State.SAVED)
            }
        }
    }
}
