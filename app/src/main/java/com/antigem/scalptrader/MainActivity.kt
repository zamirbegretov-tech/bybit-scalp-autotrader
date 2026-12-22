package com.antigem.scalptrader

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var engine: TraderEngine
    private val ui = MainScope()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        engine = TraderEngine(this, prefs)

        val exchangeSpinner = findViewById<Spinner>(R.id.exchangeSpinner)
        val modeSpinner = findViewById<Spinner>(R.id.modeSpinner)
        exchangeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Exchange.values().map { it.label })
        modeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Mode.values().map { it.label })

        findViewById<EditText>(R.id.symbolInput).setText(prefs.symbol)
        findViewById<EditText>(R.id.riskInput).setText(prefs.riskPct.toString())
        findViewById<EditText>(R.id.apiKeyInput).setText(prefs.apiKey)
        findViewById<EditText>(R.id.apiSecretInput).setText(prefs.apiSecret)
        findViewById<Switch>(R.id.autoSwitch).isChecked = prefs.auto
        exchangeSpinner.setSelection(Exchange.values().indexOf(runCatching { Exchange.valueOf(prefs.exchange) }.getOrDefault(Exchange.BYBIT)).coerceAtLeast(0))
        modeSpinner.setSelection(Mode.values().indexOf(runCatching { Mode.valueOf(prefs.mode) }.getOrDefault(Mode.DEMO)).coerceAtLeast(0))

        findViewById<Button>(R.id.saveBtn).setOnClickListener {
            val chosenMode = Mode.values()[modeSpinner.selectedItemPosition]
            if (chosenMode == Mode.REAL && prefs.mode != Mode.REAL.name) {
                AlertDialog.Builder(this)
                    .setTitle("Включить REAL?")
                    .setMessage("В этом режиме приложение отправляет реальные ордера на биржу и может потерять деньги. Используйте ключи только с правом торговли и минимальную сумму. Продолжить?")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Я понимаю риск") { _, _ -> applySettings() }
                    .show()
            } else {
                applySettings()
            }
        }

        findViewById<Button>(R.id.scanBtn).setOnClickListener {
            Toast.makeText(this, "Сканирую...", Toast.LENGTH_SHORT).show()
            ui.launch {
                val state = withContext(Dispatchers.IO) { engine.tick() }
                render(state)
            }
        }

        findViewById<Button>(R.id.resetBtn).setOnClickListener {
            prefs.demoBalance = 1000f
            getFileStreamPath("paper_state.json")?.delete()
            Toast.makeText(this, "Демо-счёт сброшен", Toast.LENGTH_SHORT).show()
            render()
        }

        askNotifPermission()
        ensureService()
        render()
    }

    private fun applySettings() {
        val exchangeSpinner = findViewById<Spinner>(R.id.exchangeSpinner)
        val modeSpinner = findViewById<Spinner>(R.id.modeSpinner)
        prefs.symbol = findViewById<EditText>(R.id.symbolInput).text.toString().trim().uppercase().ifEmpty { "BTCUSDT" }
        prefs.riskPct = (findViewById<EditText>(R.id.riskInput).text.toString().toFloatOrNull() ?: 1.0f).coerceIn(0.1f, 10.0f)
        prefs.apiKey = findViewById<EditText>(R.id.apiKeyInput).text.toString().trim()
        prefs.apiSecret = findViewById<EditText>(R.id.apiSecretInput).text.toString().trim()
        prefs.auto = findViewById<Switch>(R.id.autoSwitch).isChecked
        prefs.exchange = Exchange.values()[exchangeSpinner.selectedItemPosition].name
        prefs.mode = Mode.values()[modeSpinner.selectedItemPosition].name
        Toast.makeText(this, "Сохранено (${prefs.mode})", Toast.LENGTH_SHORT).show()
        ensureService()
        render()
    }

    private fun ensureService() {
        val i = Intent(this, TraderService::class.java)
        if (prefs.auto) {
            ContextCompat.startForegroundService(this, i)
        } else {
            stopService(i)
        }
    }

    private fun askNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val f = IntentFilter(TraderService.ACTION_UPDATE)
        ContextCompat.registerReceiver(this, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        render()
    }

    override fun onStop() {
        runCatching { unregisterReceiver(receiver) }
        super.onStop()
    }

    private fun render(state: TraderEngine.State = engine.load()) {
        findViewById<TextView>(R.id.statusText).text = "Статус: ${state.status}"
        findViewById<TextView>(R.id.priceText).text = if (state.lastPrice > 0) "Цена ${prefs.symbol}: ${Strategy.fmt(state.lastPrice)}" else "Цена: —"
        findViewById<TextView>(R.id.signalText).text = "Сигнал: ${state.lastSignal}"
        val pos = state.position
        findViewById<TextView>(R.id.positionText).text = if (pos == null) "Позиция: нет" else {
            val pnl = if (state.lastPrice > 0) {
                val pct = if (pos.side == "LONG") (state.lastPrice - pos.entry) / pos.entry * 100.0 else (pos.entry - state.lastPrice) / pos.entry * 100.0
                " | PnL ${Strategy.fmt(pct)}%"
            } else ""
            "Позиция: ${pos.side} ${pos.symbol}\nВход: ${Strategy.fmt(pos.entry)}  TP: ${Strategy.fmt(pos.tp)}  SL: ${Strategy.fmt(pos.sl)}$pnl"
        }
        findViewById<TextView>(R.id.balanceText).text = "Демо-баланс: ${Strategy.fmt(state.balance)} USDT (старт ${Strategy.fmt(prefs.demoBalance.toDouble())})"
        val df = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        val hist = state.history.takeLast(10).reversed().joinToString("\n") {
            "${df.format(Date(it.time))} ${it.symbol} ${it.side} ${Strategy.fmt(it.pnlPct)}% (${it.reason})"
        }
        findViewById<TextView>(R.id.historyText).text = if (hist.isBlank()) "История: пусто" else "История (последние):\n$hist"
    }

    override fun onDestroy() { ui.cancel(); super.onDestroy() }
}
