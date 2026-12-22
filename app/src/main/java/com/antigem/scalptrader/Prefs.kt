package com.antigem.scalptrader

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class Prefs(ctx: Context) {
    private val masterKey = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    private val sp = EncryptedSharedPreferences.create(
        ctx,
        "scalp_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var exchange: String get() = sp.getString("exchange", Exchange.BYBIT.name) ?: Exchange.BYBIT.name
        set(v) = sp.edit().putString("exchange", v).apply()
    var mode: String get() = sp.getString("mode", Mode.DEMO.name) ?: Mode.DEMO.name
        set(v) = sp.edit().putString("mode", v).apply()
    var symbol: String get() = sp.getString("symbol", "BTCUSDT") ?: "BTCUSDT"
        set(v) = sp.edit().putString("symbol", v).apply()
    var apiKey: String get() = sp.getString("apiKey", "") ?: ""
        set(v) = sp.edit().putString("apiKey", v).apply()
    var apiSecret: String get() = sp.getString("apiSecret", "") ?: ""
        set(v) = sp.edit().putString("apiSecret", v).apply()
    var auto: Boolean get() = sp.getBoolean("auto", false)
        set(v) = sp.edit().putBoolean("auto", v).apply()
    var riskPct: Float get() = sp.getFloat("riskPct", 1.0f)
        set(v) = sp.edit().putFloat("riskPct", v).apply()
    var demoBalance: Float get() = sp.getFloat("demoBalance", 1000f)
        set(v) = sp.edit().putFloat("demoBalance", v).apply()
}
