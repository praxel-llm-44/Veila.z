package app.veila

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Uninstall protection on a child's phone: turned on in setup, off only by a parent, gone when disconnected. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdminProtectionTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dpm get() = ctx.getSystemService(DevicePolicyManager::class.java)

    @Before fun setUp() {
        Account.offlineForTests = true
        PolicyStore.prefs(ctx).edit().clear().commit()
        dpm.removeActiveAdmin(VeilaAdmin.component(ctx))
    }

    @After fun tearDown() {
        Account.offlineForTests = false
        VeilaAccessibilityService.running = false
    }

    private fun parentMode(): Activity {
        Screens.childDevice(ctx); Screens.setPin(ctx, "4826")
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ASK_PARENT, true).putExtra(MainActivity.EXTRA_REQUEST_KIND, "time")).setup().get()
        Screens.idle()
        Screens.firstEdit(a.window.decorView)!!.setText("4826")
        Screens.find(a.window.decorView, "כניסה")!!.performClick()
        Thread.sleep(150); Screens.idle()
        return a
    }

    @Test fun offShowsTheButtonAndOpensAndroidsScreen() {
        val a = parentMode()
        val all = Screens.all(a)
        assertTrue(all, all.contains("🔒 הגנה מפני הסרה"))
        val b = Screens.find(a.window.decorView, "הפעלת הגנה מפני הסרה")
        assertNotNull(all, b)
        assertNull("no 'allow uninstall' while it is off", Screens.find(a.window.decorView, "לאפשר הסרה של Veila"))
        b!!.performClick(); Screens.idle()
        val started = shadowOf(a).nextStartedActivity
        assertEquals(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, started.action)
        assertEquals(VeilaAdmin.component(ctx), started.getParcelableExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, android.content.ComponentName::class.java))
        assertTrue(started.getStringExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION)!!.contains(Tamper.ACTIVATE_MARK))
        assertTrue("short window to activate", VeilaAdmin.activating(ctx))
    }

    @Test fun onShowsItAndParentCanTurnItOff() {
        shadowOf(dpm).setActiveAdmin(VeilaAdmin.component(ctx))
        assertTrue(VeilaAdmin.isActive(ctx))
        val a = parentMode()
        val all = Screens.all(a)
        assertTrue(all, all.contains("🔒 הגנה מפני הסרה פועלת"))
        val off = Screens.find(a.window.decorView, "לאפשר הסרה של Veila")
        assertNotNull(all, off)
        off!!.performClick(); Screens.idle()
        val d = ShadowDialog.getLatestDialog() as AlertDialog
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Screens.idle()
        assertTrue("still active after the parent turned it off", !VeilaAdmin.isActive(ctx))
    }

    @Test fun cancelKeepsItOn() {
        shadowOf(dpm).setActiveAdmin(VeilaAdmin.component(ctx))
        val a = parentMode()
        Screens.find(a.window.decorView, "לאפשר הסרה של Veila")!!.performClick(); Screens.idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); Screens.idle()
        assertTrue(VeilaAdmin.isActive(ctx))
    }

    @Test fun setupAsksForItOnceVeilaIsOn() {
        Screens.childDevice(ctx)
        VeilaAccessibilityService.running = true
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); Screens.idle()
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.declaredMethods.first { it.name == "enableService" && it.parameterCount == 0 }.apply { isAccessible = true }.invoke(a) })
        Screens.idle()
        assertNotNull(Screens.all(a), Screens.find(a.window.decorView, "הפעלת הגנה מפני הסרה"))
    }

    @Test fun selfUserIsNeverAsked() {
        VeilaAccessibilityService.running = true
        PolicyStore.prefs(ctx).edit().putString(PolicyStore.KEY_SESSION,
            Account.Session("a", "r", System.currentTimeMillis() + 3_600_000, "p@example.com").toJson()).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); Screens.idle()
        MainActivity::class.java.getDeclaredMethod("replace", Function0::class.java).apply { isAccessible = true }
            .invoke(a, { MainActivity::class.java.declaredMethods.first { it.name == "enableService" && it.parameterCount == 0 }.apply { isAccessible = true }.invoke(a) })
        Screens.idle()
        assertNull(Screens.find(a.window.decorView, "הפעלת הגנה מפני הסרה"))
    }

    @Test fun disconnectRemovesIt() {
        Screens.childDevice(ctx)
        shadowOf(dpm).setActiveAdmin(VeilaAdmin.component(ctx))
        RemoteSync.unpairLocally(ctx)
        assertTrue(!VeilaAdmin.isActive(ctx))
    }

    @Test fun reportSaysSo() {
        assertTrue(!VeilaAdmin.isActive(ctx))
        shadowOf(dpm).setActiveAdmin(VeilaAdmin.component(ctx))
        assertTrue(VeilaAdmin.isActive(ctx))
    }

    @Test fun disableMessageIsHebrewAndClear() {
        val msg = VeilaAdmin().onDisableRequested(ctx, Intent()).toString()
        assertTrue(msg.contains("רק הורה"))
    }

    @Test fun manifestDeclaresTheReceiverWithNoPowers() {
        val info = ctx.packageManager.getReceiverInfo(VeilaAdmin.component(ctx), android.content.pm.PackageManager.GET_META_DATA)
        assertEquals("android.permission.BIND_DEVICE_ADMIN", info.permission)
        val xml = ctx.resources.getXml(R.xml.device_admin)
        val tags = mutableListOf<String>()
        while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) tags += xml.name
        assertEquals(listOf("device-admin", "uses-policies"), tags)
    }
}
