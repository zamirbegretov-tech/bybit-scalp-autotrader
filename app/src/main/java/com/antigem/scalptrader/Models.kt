package com.antigem.scalptrader

data class Candle(val t: Long, val o: Double, val h: Double, val l: Double, val c: Double, val v: Double)

data class Signal(
    val symbol: String,
    val side: String, // LONG or SHORT
    val price: Double,
    val reason: String,
    val score: Int
)

data class PaperPosition(
    val symbol: String,
    val side: String,
    val entry: Double,
    val qty: Double,
    val tp: Double,
    val sl: Double,
    val openedAt: Long
)

data class TradeResult(
    val time: Long,
    val symbol: String,
    val side: String,
    val entry: Double,
    val exit: Double,
    val pnlPct: Double,
    val reason: String
)

enum class Exchange(val label: String) { BYBIT("Bybit"), BINANCE("Binance") }
enum class Mode(val label: String) {
    DEMO("DEMO (локальный paper, без ордеров)"),
    TESTNET("TESTNET (тестовая биржа)"),
    REAL("REAL (реальные ордера, риск!)")
}

data class OrderResult(val ok: Boolean, val message: String)
