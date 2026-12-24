package app.veila

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log

/**
 * A Handler whose tasks can't crash the app: a failure in one scan (an odd screen, low memory
 * while copying a screenshot) is logged and skipped, and the next scan runs as usual.
 */
class SafeHandler(looper: Looper) : Handler(looper) {
    @Volatile var failures = 0
        private set

    override fun dispatchMessage(msg: Message) {
        try {
            super.dispatchMessage(msg)
        } catch (t: Throwable) {
            failures++
            Log.w("Veila", "task failed, skipped", t)
        }
    }
}
