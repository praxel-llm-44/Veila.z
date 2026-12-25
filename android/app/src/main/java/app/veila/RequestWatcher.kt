package app.veila

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject

/**
 * On a parent's phone: checks every 15 minutes (and whenever the app refreshes) for new
 * requests from the children, and shows a notification for each one.
 */
class RequestWatcher : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { if (Account.signedIn(this)) notifyNew(this, Account.api(this, "GET", "/api/me")) }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val JOB_ID = 4242
        private const val CHANNEL = "requests"
        private const val KEY_SEEN = "seen_requests"
        private const val KEY_SEEN_LIST = "seen_requests_list"

        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(JOB_ID) != null) return
            js.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(ctx, RequestWatcher::class.java))
                    .setPeriodic(15 * 60_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build(),
            )
        }

        fun cancel(ctx: Context) = ctx.getSystemService(JobScheduler::class.java).cancel(JOB_ID)

        /** Shows a notification for every pending request not shown before. */
        fun notifyNew(ctx: Context, me: JSONObject) {
            val arr = me.optJSONArray("requests") ?: return
            val prefs = PolicyStore.prefs(ctx)
            // In order, so trimming keeps the newest (a set loses the order and could notify twice).
            val seen = LinkedHashSet(prefs.getString(KEY_SEEN_LIST, null)?.split(',')?.filter { it.isNotEmpty() }
                ?: runCatching { prefs.getStringSet(KEY_SEEN, emptySet())!!.toList() }.getOrDefault(emptyList()))
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "בקשות מהילדים", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val id = r.optString("id")
                if (r.optString("status") != "pending" || id in seen) continue
                seen += id
                val text = describe(r)
                runCatching {
                    nm.notify(id.hashCode(), Notification.Builder(ctx, CHANNEL)
                        .setSmallIcon(R.drawable.veila_logo)
                        .setContentTitle("🙋 בקשה חדשה")
                        .setContentText(text)
                        .setStyle(Notification.BigTextStyle().bigText(text))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build())
                }
            }
            prefs.edit().putString(KEY_SEEN_LIST, seen.toList().takeLast(200).joinToString(",")).apply()
        }

        fun describe(r: JSONObject): String {
            val who = r.optString("child_name").ifEmpty { "הילד" }
            val target = r.optString("target")
            val what = when (r.optString("kind")) {
                "time" -> "מבקש עוד זמן"
                "site" -> "מבקש לפתוח את האתר"
                "app" -> "מבקש לפתוח את"
                else -> "מבקש לראות תוכן שנחסם"
            }
            return "$who $what${if (target.isNotEmpty()) " $target" else ""}. אפשר לאשר באפליקציה."
        }
    }
}
