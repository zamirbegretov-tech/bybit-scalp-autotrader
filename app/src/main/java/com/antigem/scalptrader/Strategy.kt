package com.antigem.scalptrader

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object Strategy {
    // Simple scalping signal: EMA9/EMA21 crossover bias + RSI + last candle momentum.
    fun signal(symbol: String, candles: List<Candle>): Signal? {
        if (candles.size < 30) return null
        val closes = candles.map { it.c }
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val rsi = rsi(closes, 14)
        val last = candles.last()
        val prev = candles[candles.size - 2]
        val momentum = (last.c - prev.c) / prev.c * 100.0
        val spread = (ema9 - ema21) / ema21 * 100.0

        val longScore = score(spread > 0, rsi in 45.0..68.0, momentum > 0, last.c > ema9)
        val shortScore = score(spread < 0, rsi in 32.0..55.0, momentum < 0, last.c < ema9)

        return when {
            longScore >= 3 && abs(spread) > 0.01 -> Signal(symbol, "LONG", last.c,
                "EMA9>EMA21 (${fmt(spread)}%), RSI ${fmt(rsi)}, импульс ${fmt(momentum)}%", longScore)
            shortScore >= 3 && abs(spread) > 0.01 -> Signal(symbol, "SHORT", last.c,
                "EMA9<EMA21 (${fmt(spread)}%), RSI ${fmt(rsi)}, импульс ${fmt(momentum)}%", shortScore)
            else -> null
        }
    }

    private fun score(vararg conds: Boolean): Int = conds.count { it }

    fun ema(values: List<Double>, period: Int): Double {
        val k = 2.0 / (period + 1)
        var e = values.take(period).average()
        for (i in period until values.size) e = values[i] * k + e * (1 - k)
        return e
    }

    fun rsi(values: List<Double>, period: Int): Double {
        if (values.size <= period + 1) return 50.0
        var gains = 0.0; var losses = 0.0
        for (i in values.size - period until values.size) {
            val d = values[i] - values[i - 1]
            if (d >= 0) gains += d else losses += -d
        }
        val avgGain = gains / period
        val avgLoss = losses / period
        if (avgLoss == 0.0) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    fun tpSl(entry: Double, side: String): Pair<Double, Double> {
        val tpPct = 0.004 // 0.4%
        val slPct = 0.0025 // 0.25%
        return if (side == "LONG") entry * (1 + tpPct) to entry * (1 - slPct)
        else entry * (1 - tpPct) to entry * (1 + slPct)
    }

    /** Размер позиции в базовой валюте: риск = riskPct% баланса при достижении SL, без плеча. */
    fun positionQty(balance: Double, riskPct: Double, entry: Double, sl: Double): Double {
        val slDist = abs(entry - sl)
        if (balance <= 0.0 || entry <= 0.0 || slDist <= 0.0 || riskPct <= 0.0) return 0.0
        val byRisk = (balance * riskPct / 100.0) / slDist
        val byBalance = balance / entry // без плеча
        return min(byRisk, byBalance)
    }

    fun fmt(v: Double): String = String.format("%.3f", v)
}
