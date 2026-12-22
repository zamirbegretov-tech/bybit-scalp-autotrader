package com.antigem.scalptrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StrategyTest {
    @Test
    fun tpSl_long_hasTpAboveAndSlBelow() {
        val (tp, sl) = Strategy.tpSl(100.0, "LONG")
        assertTrue(tp > 100.0)
        assertTrue(sl < 100.0)
        assertEquals(100.4, tp, 1e-6)
        assertEquals(99.75, sl, 1e-6)
    }

    @Test
    fun tpSl_short_hasTpBelowAndSlAbove() {
        val (tp, sl) = Strategy.tpSl(100.0, "SHORT")
        assertTrue(tp < 100.0)
        assertTrue(sl > 100.0)
    }

    @Test
    fun positionQty_respectsRiskAndNoLeverage() {
        val (_, sl) = Strategy.tpSl(60_000.0, "LONG")
        val qty = Strategy.positionQty(1000.0, 1.0, 60_000.0, sl)
        // Риск 10 USDT при SL = 150 USDT -> 0.0667 BTC, но лимит без плеча = 1000/60000
        assertEquals(1000.0 / 60_000.0, qty, 1e-9)
        assertEquals(1000.0, qty * 60_000.0, 1e-6)
    }

    @Test
    fun positionQty_zeroOnInvalidInput() {
        assertEquals(0.0, Strategy.positionQty(0.0, 1.0, 100.0, 99.0), 1e-9)
        assertEquals(0.0, Strategy.positionQty(1000.0, 1.0, 100.0, 100.0), 1e-9)
    }

    @Test
    fun ema_and_rsi_onMonotonicSeries() {
        val closes = (1..50).map { 100.0 + it }
        assertTrue(Strategy.ema(closes, 9) > Strategy.ema(closes, 21))
        assertEquals(100.0, Strategy.rsi(closes, 14), 1e-6)
    }

    @Test
    fun signal_returnsNullOnTooFewCandles() {
        val candles = (1..10).map { Candle(it.toLong(), 100.0, 101.0, 99.0, 100.0, 1.0) }
        assertEquals(null, Strategy.signal("BTCUSDT", candles))
        assertTrue(abs(Strategy.fmt(100.0).toDouble() - 100.0) < 1e-9)
    }
}
