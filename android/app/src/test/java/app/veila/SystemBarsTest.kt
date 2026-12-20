package app.veila

import android.content.Context
import android.graphics.Insets
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * Android 15 draws apps under the status bar and the phone's own buttons. The tab bar
 * (ילדים / פעילות / פרופיל) must sit above the buttons, and content below the status bar,
 * for gesture navigation, three-button navigation and taller bars.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SystemBarsTest(private val navDp: Int, private val statusDp: Int) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "nav {0}dp, status {1}dp")
        fun data() = listOf(arrayOf<Any>(16, 24), arrayOf<Any>(48, 24), arrayOf<Any>(63, 32), arrayOf<Any>(0, 0))
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear()
            .putString(PolicyStore.KEY_SESSION, Account.Session("a", "r", System.currentTimeMillis() + 3_600_000, "p@example.com").toJson())
            .commit()
    }

    @After fun tearDown() { Account.offlineForTests = false }

    private fun parentHome(a: MainActivity) {
        val me = JSONObject().put("user", JSONObject().put("email", "p@example.com"))
            .put("profile", JSONObject().put("name", "זוהר").put("account_type", "parent").put("family_id", "f1"))
            .put("family", JSONObject().put("id", "f1").put("name", "המשפחה").put("has_pin", false).put("members", JSONArray()))
            .put("children", JSONArray().put(JSONObject().put("id", "c1").put("name", "זוהר ילד").put("settings", JSONObject()).put("devices", JSONArray())))
            .put("activity", JSONArray()).put("requests", JSONArray())
        MainActivity::class.java.getDeclaredField("me").apply { isAccessible = true }.set(a, me)
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.getDeclaredMethod("parentHome").apply { isAccessible = true }.invoke(a) })
        Screens.idle()
    }

    private fun currentRoot(a: MainActivity): FrameLayout {
        val frame = MainActivity::class.java.getDeclaredField("frame").apply { isAccessible = true }.get(a) as FrameLayout
        return frame.getChildAt(frame.childCount - 1) as FrameLayout
    }

    private fun insets(a: MainActivity): WindowInsets {
        val d = a.resources.displayMetrics.density
        return WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (statusDp * d).toInt(), 0, 0))
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (navDp * d).toInt()))
            .build()
    }

    private fun open(): Pair<MainActivity, FrameLayout> {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Screens.idle()
        parentHome(a)
        val root = currentRoot(a)
        root.dispatchApplyWindowInsets(insets(a))
        return a to root
    }

    @Test fun tabBarSitsAboveThePhoneButtons() {
        val (a, root) = open()
        val d = a.resources.displayMetrics.density
        val bar = (0 until root.childCount).map { root.getChildAt(it) }.firstOrNull { it !is ScrollView }
        assertNotNull("tab bar", bar)
        val lp = bar!!.layoutParams as FrameLayout.LayoutParams
        assertEquals((navDp * d).toInt() + (10 * d).toInt(), lp.bottomMargin)
        assertTrue(lp.bottomMargin >= (navDp * d).toInt())
    }

    @Test fun contentStartsBelowTheStatusBar() {
        val (a, root) = open()
        val scroll = root.getChildAt(0) as ScrollView
        assertEquals((statusDp * a.resources.displayMetrics.density).toInt(), scroll.paddingTop)
    }

    @Test fun lastCardCanScrollAboveTheTabBar() {
        val (a, root) = open()
        val d = a.resources.displayMetrics.density
        val scroll = root.getChildAt(0) as ScrollView
        assertTrue(scroll.paddingBottom >= (navDp * d).toInt() + (92 * d).toInt())
    }

    @Test fun tabsAreAllThere() {
        val (_, root) = open()
        val t = Screens.texts(root).joinToString("|")
        assertTrue(t.contains("ילדים")); assertTrue(t.contains("פעילות")); assertTrue(t.contains("פרופיל"))
    }
}
