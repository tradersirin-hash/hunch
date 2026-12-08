package app.hunch

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import kotlinx.coroutines.runBlocking
import java.util.Locale

/** Home-screen widget: today's moment, your state in it, and your streak. Text only, absolute times. */
class HunchWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context)
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                runBlocking {
                    val prefs = Prefs(app)
                    runCatching { ProxyClient(BuildConfig.HUNCH_PROXY_URL).today(prefs.wallet) }.onSuccess { save(app, it, null, it.now) }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        fun save(context: Context, today: Today, me: Me?, now: Long) {
            val prefs = Prefs(context)
            val d = today.daily
            val mine = d.mine
            prefs.widgetTitle = if (now < d.closesAt) "Today ${Fmt.localClock(d.opensAt)}" else "Tomorrow ${Fmt.localClock(today.next.opensAt)}"
            prefs.widgetBody = when {
                now < d.opensAt -> "Today's moment at ${Fmt.localClock(d.opensAt)}. 3 markets, 3 minutes."
                now < d.closesAt && mine == null -> "Open until ${Fmt.localClock(d.closesAt)}. Tap to call."
                d.state == "resolved" && mine?.points != null -> "Today: ${Fmt.signed(mine.points)} points, ${mine.hits}/${mine.scored} right"
                mine != null -> "Sealed ✓ Result at ${Fmt.localClock(d.resolveAt)}"
                d.state == "resolved" -> "Today's round is scored."
                else -> "Closed. Result at ${Fmt.localClock(d.resolveAt)}"
            }
            if (me != null) {
                prefs.widgetFoot = "Streak ${me.streak}d · skill ${me.skill?.let { String.format(Locale.US, "%.2f", it) } ?: "-"}"
            }
            render(context)
        }

        fun render(context: Context) {
            val prefs = Prefs(context)
            val views = RemoteViews(context.packageName, R.layout.widget_hunch).apply {
                setTextViewText(R.id.widget_title, prefs.widgetTitle)
                setTextViewText(R.id.widget_body, prefs.widgetBody)
                setTextViewText(R.id.widget_foot, prefs.widgetFoot)
                setOnClickPendingIntent(R.id.widget_root, Reminders.openApp(context, null))
            }
            val manager = AppWidgetManager.getInstance(context)
            runCatching { manager.updateAppWidget(ComponentName(context, HunchWidget::class.java), views) }
        }
    }
}
