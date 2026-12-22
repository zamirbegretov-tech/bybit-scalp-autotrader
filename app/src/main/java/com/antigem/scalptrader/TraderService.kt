package com.antigem.scalptrader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

class TraderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotif("Сканирование рынка..."))
        if (loopJob == null) {
            loopJob = scope.launch {
                val prefs = Prefs(this@TraderService)
                val engine = TraderEngine(this@TraderService, prefs)
                while (isActive) {
                    val state = runCatching { engine.tick() }.getOrElse {
                        engine.load().apply { status = "Ошибка: ${it.message?.take(120)}" }
                    }
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIF_ID, buildNotif("${state.status} | ${prefs.symbol} ${Strategy.fmt(state.lastPrice)}"))
                    sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName))
                    delay(60_000) // 1 minute scalping loop
                }
            }
        }
        return START_STICKY
    }

    private fun buildNotif(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL, "Autotrader", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("Scalp Autotrader")
            .setContentText(text.take(120))
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        loopJob?.cancel(); scope.cancel(); super.onDestroy()
    }

    companion object {
        const val CHANNEL = "scalp_trader"
        const val NOTIF_ID = 1001
        const val ACTION_UPDATE = "com.antigem.scalptrader.UPDATE"
    }
}
