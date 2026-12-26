package app.veila

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Uninstall protection on a child's phone. While Veila is an active device admin, Android refuses
 * to uninstall it or switch it off from App info. It asks for no powers over the phone. Only a
 * parent removes it: in parent mode on the phone, or by disconnecting the phone from the account.
 */
class VeilaAdmin : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "ההגנה של Veila מונעת הסרה של האפליקציה בטלפון של ילד. רק הורה יכול לכבות אותה, ממצב הורה."

    override fun onDisabled(context: Context, intent: Intent) {
        // Tell the parents at once (the sync reports admin_on = false).
        PolicyStore.prefs(context).edit().putLong(KEY_OFF_AT, System.currentTimeMillis()).apply()
        if (PolicyStore.isChildDevice(context)) Thread { runCatching { RemoteSync.sync(context) } }.start()
    }

    override fun onEnabled(context: Context, intent: Intent) {
        PolicyStore.prefs(context).edit().remove(KEY_OFF_AT).apply()
        if (PolicyStore.isChildDevice(context)) Thread { runCatching { RemoteSync.sync(context) } }.start()
    }

    companion object {
        const val KEY_OFF_AT = "admin_off_at"

        fun component(ctx: Context) = ComponentName(ctx, VeilaAdmin::class.java)

        fun isActive(ctx: Context): Boolean =
            runCatching { ctx.getSystemService(DevicePolicyManager::class.java).isAdminActive(component(ctx)) }.getOrDefault(false)

        const val KEY_ACTIVATING_UNTIL = "admin_activating_until"

        /** "Turn on protection" was just tapped: Android's activate screen stays open for 2 minutes. */
        fun activating(ctx: Context) = PolicyStore.prefs(ctx).getLong(KEY_ACTIVATING_UNTIL, 0) > System.currentTimeMillis()

        /** The system screen that turns the protection on (the user taps "Activate"). */
        fun activateIntent(ctx: Context): Intent {
            PolicyStore.prefs(ctx).edit().putLong(KEY_ACTIVATING_UNTIL, System.currentTimeMillis() + 120_000).apply()
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(ctx))
            .putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "מונע מהילד להסיר או לכבות את Veila. לא נותן ל-Veila שום שליטה אחרת בטלפון. הורה יכול לכבות את זה בכל רגע ממצב הורה.",
            )
        }

        /** Parent mode or disconnecting: the app can be uninstalled again. */
        fun remove(ctx: Context) {
            runCatching { if (isActive(ctx)) ctx.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(component(ctx)) }
        }
    }
}
