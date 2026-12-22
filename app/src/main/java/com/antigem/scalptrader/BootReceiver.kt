package com.antigem.scalptrader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!runCatching { Prefs(context).auto }.getOrDefault(false)) return
        ContextCompat.startForegroundService(context, Intent(context, TraderService::class.java))
    }
}
