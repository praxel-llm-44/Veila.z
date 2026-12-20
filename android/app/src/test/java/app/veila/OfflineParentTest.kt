package app.veila

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A parent on the child's phone with no internet: time, lock and filter pause apply on the
 * device at once and reach the server when the connection is back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineParentTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = PolicyStore.prefs(ctx)
    private val now = 1_800_000_000_000L
    private val min = 60_000L

    @Before fun setUp() {
        Account.offlineForTests = true
        prefs.edit().clear().commit()
        Screens.childDevice(ctx)
    }

    @After fun tearDown() { Account.offlineForTests = false }

    private fun queue() = JSONObject(prefs.getString(PolicyStore.KEY_PENDING_MANAGE, "{}")!!)
    private fun sent(at: Long = now): List<String> {
        val out = mutableListOf<String>()
        RemoteSync.flushQueue(ctx, at) { out += it.toString() }
        return out
    }

    @Test fun moreTimeAppliesAtOnce() {
        assertFalse(RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 30), now))
        assertEquals(now + 30 * min, prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0))
    }

    @Test fun moreTimeAddsUp() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 30), now)
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 15), now)
        assertEquals(now + 45 * min, prefs.getLong(PolicyStore.KEY_PASS_UNTIL, 0))
    }

    @Test fun moreTimeEndsLock() {
        prefs.edit().putLong(PolicyStore.KEY_LOCK_UNTIL, now + 60 * min).commit()
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 15), now)
        assertEquals(0L, prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, -1))
    }

    @Test fun lockAppliesAtOnce() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 60), now)
        assertEquals(now + 60 * min, prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, 0))
    }

    @Test fun lockEndsExtraTime() {
        prefs.edit().putLong(PolicyStore.KEY_PASS_UNTIL, now + 60 * min).commit()
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 30), now)
        assertEquals(0L, prefs.getLong(PolicyStore.KEY_PASS_UNTIL, -1))
    }

    @Test fun unlockAppliesAtOnce() {
        prefs.edit().putLong(PolicyStore.KEY_LOCK_UNTIL, now + 60 * min).commit()
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 0), now)
        assertEquals(0L, prefs.getLong(PolicyStore.KEY_LOCK_UNTIL, -1))
    }

    @Test fun pauseFilterAppliesAtOnce() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        assertEquals(now + 10 * min, prefs.getLong(PolicyStore.KEY_FREE_UNTIL, 0))
    }

    @Test fun restoreFilterAppliesAtOnce() {
        prefs.edit().putLong(PolicyStore.KEY_FREE_UNTIL, now + 10 * min).commit()
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 0), now)
        assertEquals(0L, prefs.getLong(PolicyStore.KEY_FREE_UNTIL, -1))
    }

    @Test fun changesAreQueued() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        assertTrue(RemoteSync.hasQueued(ctx))
        assertEquals(now + 10 * min, queue().getLong("free_until"))
    }

    @Test fun nothingQueuedAtStart() = assertFalse(RemoteSync.hasQueued(ctx))

    @Test fun flushSendsRemainingMinutes() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 60), now)
        assertEquals(listOf("{\"lock_minutes\":40}"), sent(now + 20 * min))
    }

    @Test fun flushSendsPassAsResetThenRemaining() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 30), now)
        assertEquals(listOf("{\"pass_minutes\":0}", "{\"pass_minutes\":20}"), sent(now + 10 * min))
    }

    @Test fun flushSkipsWhatAlreadyEnded() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        assertEquals(emptyList<String>(), sent(now + 11 * min))
    }

    @Test fun flushSendsEnds() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 0), now)
        assertEquals(listOf("{\"free_minutes\":0}"), sent())
    }

    @Test fun flushClearsTheQueue() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        sent()
        assertFalse(RemoteSync.hasQueued(ctx))
        assertEquals("", prefs.getString(PolicyStore.KEY_PENDING_PIN, ""))
    }

    @Test fun flushKeepsQueueWithoutInternet() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        runCatching { RemoteSync.flushQueue(ctx, now) { throw Account.ApiError("אין חיבור לאינטרנט", 0) } }
        assertTrue(RemoteSync.hasQueued(ctx))
    }

    @Test fun flushKeepsQueueOnServerError() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        runCatching { RemoteSync.flushQueue(ctx, now) { throw Account.ApiError("שגיאת שרת", 500) } }
        assertTrue(RemoteSync.hasQueued(ctx))
    }

    @Test fun flushDropsQueueWhenCodeChanged() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        RemoteSync.flushQueue(ctx, now) { throw Account.ApiError("קוד שגוי", 403) }
        assertFalse(RemoteSync.hasQueued(ctx))
    }

    @Test fun flushDropsQueueWhenBlocked() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        RemoteSync.flushQueue(ctx, now) { throw Account.ApiError("נחסם", 429) }
        assertFalse(RemoteSync.hasQueued(ctx))
    }

    @Test fun lastChangeWins() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 60), now)
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 0), now)
        assertEquals(listOf("{\"lock_minutes\":0}"), sent())
    }

    @Test fun lockCappedAtAWeek() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 8 * 24 * 60), now)
        assertEquals(listOf("{\"lock_minutes\":${7 * 24 * 60}}"), sent())
    }

    @Test fun lockAfterTimeSendsOnlyTheLock() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 30), now)
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 30), now)
        assertEquals(listOf("{\"lock_minutes\":30}"), sent())
    }

    @Test fun timeAfterLockSendsOnlyTheTime() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("lock_minutes" to 30), now)
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("pass_minutes" to 15), now)
        assertEquals(listOf("{\"pass_minutes\":0}", "{\"pass_minutes\":15}"), sent())
    }

    @Test fun unpairForgetsQueueAndCode() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        RemoteSync.unpairLocally(ctx)
        assertFalse(RemoteSync.hasQueued(ctx))
        assertEquals(null, prefs.getString(PolicyStore.KEY_PENDING_PIN, null))
    }

    @Test fun pausedFilterReadByService() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), System.currentTimeMillis())
        assertTrue(PolicyStore.filterPaused(ctx))
    }

    @Test fun syncWithoutInternetKeepsQueue() {
        RemoteSync.manageOrQueue(ctx, "1234", mapOf("free_minutes" to 10), now)
        runCatching { RemoteSync.sync(ctx) }
        assertTrue(RemoteSync.hasQueued(ctx))
        assertEquals(now + 10 * min, prefs.getLong(PolicyStore.KEY_FREE_UNTIL, 0))
    }
}
