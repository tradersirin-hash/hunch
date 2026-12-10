package app.hunch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps Hunch awake while the wallet is on screen. About a minute after another app comes to the
 * front, Android freezes the app behind it; a frozen Hunch misses the wallet's answer, and the
 * seal hangs until the session times out. A short foreground service (Android ends it after
 * about three minutes) keeps the app able to hear the wallet for as long as the player needs.
 */
class WalletSessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Wallet requests", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while your wallet is open for Hunch"
            },
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_hunch)
            .setContentTitle("Waiting for your wallet")
            .setContentText("Approve or decline the Hunch request in your wallet.")
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = stopSelf()

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    companion object {
        private const val CHANNEL = "wallet"
        private const val NOTIFICATION_ID = 7

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, WalletSessionService::class.java)) }
                .onFailure { Log.w("Hunch", "wallet session service not started", it) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, WalletSessionService::class.java)) }
        }
    }
}
