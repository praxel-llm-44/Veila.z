package app.veila

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** A failing task never takes the protection down; the next one still runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafeHandlerTest {
    @Test fun failuresAreSkipped() {
        val h = SafeHandler(Looper.getMainLooper())
        var ran = 0
        repeat(500) { i ->
            h.post { if (i % 3 == 0) throw IllegalStateException("odd screen $i") else ran++ }
            if (i % 7 == 0) h.post { throw OutOfMemoryError("big screenshot") }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(333, ran)
        assertEquals(167 + 72, h.failures)
        var after = false
        h.postDelayed({ after = true }, 50)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60))
        assertTrue("still runs tasks after failures", after)
    }
}

/** Before the accessibility settings open: what Veila reads and sends, asked once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DisclosureTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() { PolicyStore.prefs(ctx).edit().clear().commit(); Account.offlineForTests = true }

    @Test fun askedOnceThenRemembered() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.declaredMethods.first { it.name == "enableService" && it.parameterCount == 0 }.apply { isAccessible = true }.invoke(a) })
        Screens.idle()
        Screens.find(a.window.decorView, "פתח הגדרות נגישות")!!.performClick(); Screens.idle()
        val dlg = ShadowAlertDialog.getLatestAlertDialog() as android.app.AlertDialog
        val text = Screens.texts(dlg.window!!.decorView).joinToString(" ")
        for (must in listOf("נבדקים בטלפון עצמו", "לא נשלחים", "כמה דברים הוסתרו", "לא קוראת סיסמאות", "אפשר לכבות"))
            assertTrue("disclosure says: $must", must in text)
        assertTrue("settings not opened before consent", shadowOf(a).nextStartedActivity == null)
        dlg.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick(); Screens.idle()
        assertTrue("'not now' opens nothing", shadowOf(a).nextStartedActivity == null)
        Screens.find(a.window.decorView, "פתח הגדרות נגישות")!!.performClick(); Screens.idle()
        (ShadowAlertDialog.getLatestAlertDialog() as android.app.AlertDialog).getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); Screens.idle()
        assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).nextStartedActivity?.action)
        ShadowAlertDialog.reset()
        Screens.find(a.window.decorView, "פתח הגדרות נגישות")!!.performClick(); Screens.idle()
        assertTrue("asked only once", ShadowAlertDialog.getLatestAlertDialog() == null)
        assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).nextStartedActivity?.action)
        Account.offlineForTests = false
    }
}
