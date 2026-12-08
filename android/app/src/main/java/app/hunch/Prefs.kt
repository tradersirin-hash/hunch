package app.hunch

import android.content.Context
import androidx.core.content.edit

/** Small local settings. Nothing secret lives here: a wallet address, a round id and display text. */
class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("hunch", Context.MODE_PRIVATE)

    var wallet: String?
        get() = p.getString("wallet", null)
        set(v) = p.edit { putString("wallet", v) }

    var network: String
        get() = p.getString("network", Wallet.DEVNET) ?: Wallet.DEVNET
        set(v) = p.edit { putString("network", v) }

    var practiceId: String?
        get() = p.getString("practiceId", null)
        set(v) = p.edit { putString("practiceId", v) }

    var reminders: Boolean
        get() = p.getBoolean("reminders", true)
        set(v) = p.edit { putBoolean("reminders", v) }

    /** Rounds sealed here whose result has not been shown in a notification yet. */
    var pendingResults: Set<String>
        get() = p.getStringSet("pendingResults", emptySet()) ?: emptySet()
        set(v) = p.edit { putStringSet("pendingResults", v) }

    var widgetTitle: String
        get() = p.getString("widgetTitle", "Hunch") ?: "Hunch"
        set(v) = p.edit { putString("widgetTitle", v) }

    var widgetBody: String
        get() = p.getString("widgetBody", "Open Hunch to see today's moment") ?: ""
        set(v) = p.edit { putString("widgetBody", v) }

    var widgetFoot: String
        get() = p.getString("widgetFoot", "") ?: ""
        set(v) = p.edit { putString("widgetFoot", v) }
}
