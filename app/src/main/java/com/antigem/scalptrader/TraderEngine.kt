package com.antigem.scalptrader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class TraderEngine(private val ctx: Context, private val prefs: Prefs) {
    private val client = ExchangeClient(prefs)
    private val file = File(ctx.filesDir, "paper_state.json")

    data class State(
        var balance: Double = 1000.0,
        var position: PaperPosition? = null,
        val history: MutableList<TradeResult> = mutableListOf(),
        var lastSignal: String = "—",
        var lastPrice: Double = 0.0,
        var status: String = "Ожидание"
    )

    fun load(): State {
        if (!file.exists()) return State(balance = prefs.demoBalance.toDouble())
        return runCatching {
            val o = JSONObject(file.readText())
            val pos = o.optJSONObject("position")?.let {
                PaperPosition(it.getString("symbol"), it.getString("side"), it.getDouble("entry"),
                    it.getDouble("qty"), it.getDouble("tp"), it.getDouble("sl"), it.getLong("openedAt"))
            }
            val hist = mutableListOf<TradeResult>()
            val arr = o.optJSONArray("history") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i)
                hist.add(TradeResult(t.getLong("time"), t.getString("symbol"), t.getString("side"),
                    t.getDouble("entry"), t.getDouble("exit"), t.getDouble("pnlPct"), t.getString("reason")))
            }
            State(o.optDouble("balance", 1000.0), pos, hist,
                o.optString("lastSignal", "—"), o.optDouble("lastPrice", 0.0), o.optString("status", "Ожидание"))
        }.getOrElse { State(balance = prefs.demoBalance.toDouble()) }
    }

    fun save(s: State) {
        val o = JSONObject()
        o.put("balance", s.balance)
        o.put("lastSignal", s.lastSignal)
        o.put("lastPrice", s.lastPrice)
        o.put("status", s.status)
        s.position?.let {
            o.put("position", JSONObject().apply {
                put("symbol", it.symbol); put("side", it.side); put("entry", it.entry)
                put("qty", it.qty); put("tp", it.tp); put("sl", it.sl); put("openedAt", it.openedAt)
            })
        }
        val arr = JSONArray()
        s.history.takeLast(100).forEach {
            arr.put(JSONObject().apply {
                put("time", it.time); put("symbol", it.symbol); put("side", it.side)
                put("entry", it.entry); put("exit", it.exit); put("pnlPct", it.pnlPct); put("reason", it.reason)
            })
        }
        o.put("history", arr)
        file.writeText(o.toString())
    }

    fun tick(): State {
        val s = load()
        val symbol = prefs.symbol.trim().ifEmpty { "BTCUSDT" }
        try {
            val candles = client.fetchCandles(symbol, 80)
            val price = candles.lastOrNull()?.c ?: 0.0
            s.lastPrice = price

            // Manage open demo position
            val pos = s.position
            if (pos != null) {
                if (pos.symbol != symbol) {
                    // Не проверяем TP/SL ценой другого инструмента.
                    s.status = "Открыта позиция ${pos.symbol}: сначала закройте или сбросьте демо-счёт"
                    save(s)
                    return s
                }
                val exitReason = when {
                    pos.side == "LONG" && price >= pos.tp -> "TP"
                    pos.side == "LONG" && price <= pos.sl -> "SL"
                    pos.side == "SHORT" && price <= pos.tp -> "TP"
                    pos.side == "SHORT" && price >= pos.sl -> "SL"
                    else -> null
                }
                if (exitReason != null) {
                    val pnlPct = if (pos.side == "LONG") (price - pos.entry) / pos.entry * 100.0 else (pos.entry - price) / pos.entry * 100.0
                    val pnlUsdt = pos.qty * pos.entry * (pnlPct / 100.0)
                    s.balance += pnlUsdt
                    s.history.add(TradeResult(System.currentTimeMillis(), pos.symbol, pos.side, pos.entry, price, pnlPct, exitReason))
                    s.position = null
                    s.status = "Закрыто $exitReason ${Strategy.fmt(pnlPct)}%"
                    // Не открываем новую позицию в том же тике после TP/SL.
                    save(s)
                    return s
                } else {
                    s.status = "В позиции ${pos.side} $symbol"
                }
            }

            // Look for new signal
            val signal = Strategy.signal(symbol, candles)
            if (signal != null) {
                s.lastSignal = "${signal.side} score=${signal.score} @ ${Strategy.fmt(signal.price)} | ${signal.reason}"
                if (prefs.auto && s.position == null) {
                    val (tp, sl) = Strategy.tpSl(signal.price, signal.side)
                    val qty = Strategy.positionQty(s.balance, prefs.riskPct.toDouble(), signal.price, sl)
                    if (qty <= 0.0) {
                        s.status = "Ошибка: некорректный размер позиции"
                    } else {
                        // TESTNET / REAL отправляют ордер; DEMO симулирует локально.
                        val result = client.placeMarketOrder(symbol, signal.side, qty, tp, sl)
                        if (result.ok) {
                            s.position = PaperPosition(symbol, signal.side, signal.price, qty, tp, sl, System.currentTimeMillis())
                            s.status = "Открыто ${signal.side} (${result.message.take(80)})"
                        } else {
                            s.status = "Ордер отклонён: ${result.message.take(120)}"
                        }
                    }
                } else if (s.position == null) {
                    s.status = "Сигнал: ${signal.side} (авто выкл)"
                }
            } else if (s.position == null) {
                s.status = "Нет сигнала"
                s.lastSignal = "Нет чёткого сигнала. Цена ${Strategy.fmt(price)}"
            }
        } catch (e: Exception) {
            s.status = "Ошибка: ${e.message?.take(120)}"
        }
        save(s)
        return s
    }
}
