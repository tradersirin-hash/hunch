package app.hunch

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.runBlocking

/**
 * Two reminders, both from AlarmManager so the app needs no extra libraries:
 * the daily moment (when the round opens) and the result of a sealed round.
 * Without the exact-alarm permission the moment reminder fires up to ten minutes early,
 * with a live countdown in the notification.
 */
object Reminders {
    const val CHANNEL_MOMENT = "moment"
    const val CHANNEL_RESULT = "result"
    const val ACTION_MOMENT = "app.hunch.MOMENT"
    const val ACTION_RESULT = "app.hunch.RESULT"
    const val EXTRA_ROUND = "round"
    private const val EXTRA_OPENS = "opensAt"
    private const val EXTRA_CLOSES = "closesAt"
    private const val EXTRA_TRY = "try"
    private const val RESULT_DELAY_MS = 150_000L // the proxy scores a round about two minutes after it resolves

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MOMENT, "Daily moment", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When the daily round opens"
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_RESULT, "Results", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When a sealed round is scored"
        })
    }

    /** Schedules the next daily opening that has not started yet. */
    fun scheduleDaily(context: Context, today: Today) {
        val target = if (today.now < today.daily.opensAt) today.daily else today.next
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = momentIntent(context, target.id, target.opensAt, target.closesAt)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.opensAt, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, target.opensAt - 10 * 60_000, 10 * 60_000, pi)
        }
    }

    fun cancelDaily(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(momentIntent(context, "", 0, 0))
    }

    fun scheduleResult(context: Context, roundId: String, resolveAt: Long, attempt: Int = 0) {
        val am = context.getSystemService(AlarmManager::class.java)
        val at = if (attempt == 0) resolveAt + RESULT_DELAY_MS else System.currentTimeMillis() + 60_000
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_RESULT)
            .putExtra(EXTRA_ROUND, roundId)
            .putExtra(EXTRA_TRY, attempt)
        val pi = PendingIntent.getBroadcast(context, roundId.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun momentIntent(context: Context, id: String, opensAt: Long, closesAt: Long): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_MOMENT)
            .putExtra(EXTRA_ROUND, id)
            .putExtra(EXTRA_OPENS, opensAt)
            .putExtra(EXTRA_CLOSES, closesAt)
        return PendingIntent.getBroadcast(context, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun openApp(context: Context, roundId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUND, roundId)
        return PendingIntent.getActivity(context, roundId.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun canNotify(context: Context) =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    internal fun postMoment(context: Context, roundId: String, opensAt: Long, closesAt: Long) {
        if (!canNotify(context)) return
        val now = System.currentTimeMillis()
        if (now > closesAt) return
        val before = now < opensAt
        val n = NotificationCompat.Builder(context, CHANNEL_MOMENT)
            .setSmallIcon(R.drawable.ic_stat_hunch)
            .setContentTitle(if (before) "Today's Hunch opens at ${Fmt.localClock(opensAt)}" else "Today's Hunch is open")
            .setContentText(if (before) "3 markets, 3 minutes to call them." else "3 markets. Call them before ${Fmt.localClock(closesAt)}.")
            .setWhen(if (before) opensAt else closesAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(closesAt - now)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context, roundId))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(1, n) }
    }

    internal fun postResult(context: Context, round: Round) {
        val seal = round.mine ?: return
        if (!canNotify(context)) return
        val symbols = round.cards?.map { it.symbol } ?: emptyList()
        val lines = symbols.mapIndexed { i, sym ->
            val r = seal.result?.getOrNull(i)
            val c = seal.calls.getOrNull(i)
            val mark = when {
                r == null -> ""
                r.void -> "void"
                r.hit -> "✓ ${Fmt.signed(r.points)}"
                else -> "✗ ${Fmt.signed(r.points)}"
            }
            "$sym ${if (c?.dir == 'U') "▲" else "▼"}${c?.conf}%  $mark"
        }
        val title = "${if (round.isDaily) "Daily Hunch" else "Practice"}: ${Fmt.signed(seal.points)} points, ${seal.hits ?: 0}/${seal.scored ?: 0} right"
        val n = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_hunch)
            .setContentTitle(title)
            .setContentText(lines.joinToString("  ·  "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(openApp(context, round.id))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(round.id.hashCode(), n) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                runBlocking { handle(app, intent) }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }

    private suspend fun handle(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        val api = ProxyClient(BuildConfig.HUNCH_PROXY_URL)
        when (intent.action) {
            Reminders.ACTION_MOMENT -> {
                val id = intent.getStringExtra(Reminders.EXTRA_ROUND) ?: return
                if (!prefs.reminders) return
                Reminders.postMoment(context, id, intent.getLongExtra("opensAt", 0), intent.getLongExtra("closesAt", 0))
                // Look up the next opening and refresh the widget; the alarm for tomorrow comes from here.
                runCatching { api.today(prefs.wallet) }.onSuccess { today ->
                    Reminders.scheduleDaily(context, today.copy(daily = today.next))
                    HunchWidget.save(context, today, null, today.now)
                }
            }
            Reminders.ACTION_RESULT -> {
                val id = intent.getStringExtra(Reminders.EXTRA_ROUND) ?: return
                val attempt = intent.getIntExtra("try", 0)
                val round = runCatching { api.round(id, prefs.wallet) }.getOrNull()
                if (round?.state == "resolved") {
                    prefs.pendingResults = prefs.pendingResults - id
                    Reminders.postResult(context, round)
                    runCatching { api.today(prefs.wallet) }.onSuccess { HunchWidget.save(context, it, null, it.now) }
                } else if (attempt < 15) {
                    Reminders.scheduleResult(context, id, 0, attempt + 1)
                }
            }
        }
    }
}

/** Alarms do not survive a reboot or an update; this puts the daily one back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                val prefs = Prefs(app)
                val api = ProxyClient(BuildConfig.HUNCH_PROXY_URL)
                if (prefs.reminders) {
                    runBlocking { runCatching { api.today(prefs.wallet) } }
                        .onSuccess { Reminders.scheduleDaily(app, it) }
                }
                // Alarms do not survive a reboot or an update: set the result alarm again for every sealed round still waiting.
                for (id in prefs.pendingResults) {
                    runBlocking { runCatching { api.round(id, prefs.wallet) } }
                        .onSuccess { r -> if (r.mine != null) Reminders.scheduleResult(app, r.id, r.resolveAt) else prefs.pendingResults = prefs.pendingResults - id }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
