package com.antigem.scalptrader

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

class ExchangeClient(private val prefs: Prefs) {
    private val http = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun ex(): Exchange = runCatching { Exchange.valueOf(prefs.exchange) }.getOrDefault(Exchange.BYBIT)
    private fun mode(): Mode = runCatching { Mode.valueOf(prefs.mode) }.getOrDefault(Mode.DEMO)
    private fun testnet(): Boolean = mode() == Mode.TESTNET

    private fun bybitHost(): String = if (testnet()) "https://api-testnet.bybit.com" else "https://api.bybit.com"
    private fun binanceHost(): String = if (testnet()) "https://testnet.binancefuture.com" else "https://fapi.binance.com"

    fun fetchCandles(symbol: String, limit: Int = 60): List<Candle> {
        return when (ex()) {
            Exchange.BYBIT -> fetchBybit(symbol, limit)
            Exchange.BINANCE -> fetchBinance(symbol, limit)
        }
    }

    fun tickerPrice(symbol: String): Double {
        val candles = fetchCandles(symbol, 2)
        return candles.lastOrNull()?.c ?: 0.0
    }

    private fun fetchBybit(symbol: String, limit: Int): List<Candle> {
        val url = "${bybitHost()}/v5/market/kline?category=linear&symbol=$symbol&interval=1&limit=$limit"
        val body = get(url)
        val list = JSONObject(body).optJSONObject("result")?.optJSONArray("list")
            ?: error("Bybit: нет свечей в ответе")
        val out = ArrayList<Candle>(list.length())
        for (i in 0 until list.length()) {
            val a = list.getJSONArray(i)
            // [start, open, high, low, close, volume, turnover]
            out.add(Candle(a.getLong(0), a.getString(1).toDouble(), a.getString(2).toDouble(),
                a.getString(3).toDouble(), a.getString(4).toDouble(), a.getString(5).toDouble()))
        }
        return out.sortedBy { it.t }
    }

    private fun fetchBinance(symbol: String, limit: Int): List<Candle> {
        val url = "${binanceHost()}/fapi/v1/klines?symbol=$symbol&interval=1m&limit=$limit"
        val arr = org.json.JSONArray(get(url))
        val out = ArrayList<Candle>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.getJSONArray(i)
            out.add(Candle(a.getLong(0), a.getString(1).toDouble(), a.getString(2).toDouble(),
                a.getString(3).toDouble(), a.getString(4).toDouble(), a.getString(5).toDouble()))
        }
        return out
    }

    /**
     * DEMO: ордер не отправляется. TESTNET / REAL: подписанный ордер на соответствующем хосте.
     * Возвращает OrderResult, чтобы движок не открывал paper-позицию при ошибке биржи.
     */
    fun placeMarketOrder(symbol: String, side: String, qty: Double, tp: Double, sl: Double): OrderResult {
        if (mode() == Mode.DEMO) return OrderResult(true, "DEMO: ордер не отправлялся")
        val key = prefs.apiKey.trim()
        val secret = prefs.apiSecret.trim()
        if (key.isEmpty() || secret.isEmpty()) return OrderResult(false, "Ошибка: нет API ключей для ${mode().name}")
        return when (ex()) {
            Exchange.BYBIT -> placeBybit(symbol, side, qty, tp, sl, key, secret)
            Exchange.BINANCE -> placeBinance(symbol, side, qty, tp, sl, key, secret)
        }
    }

    private fun placeBybit(symbol: String, side: String, qty: Double, tp: Double, sl: Double, key: String, secret: String): OrderResult {
        val ts = System.currentTimeMillis().toString()
        val recv = "5000"
        val body = JSONObject().apply {
            put("category", "linear")
            put("symbol", symbol)
            put("side", if (side == "LONG") "Buy" else "Sell")
            put("orderType", "Market")
            put("qty", trimQty(qty))
            put("timeInForce", "IOC")
            put("takeProfit", fmtPrice(tp))
            put("stopLoss", fmtPrice(sl))
        }.toString()
        val signPayload = ts + key + recv + body
        val sign = hmacSha256(secret, signPayload)
        val req = Request.Builder()
            .url("${bybitHost()}/v5/order/create")
            .post(body.toRequestBody("application/json".toMediaType()))
            .addHeader("X-BAPI-API-KEY", key)
            .addHeader("X-BAPI-TIMESTAMP", ts)
            .addHeader("X-BAPI-RECV-WINDOW", recv)
            .addHeader("X-BAPI-SIGN", sign)
            .build()
        http.newCall(req).execute().use { resp ->
            val r = resp.body?.string().orEmpty()
            val ok = resp.isSuccessful && runCatching { JSONObject(r).optInt("retCode", -1) == 0 }.getOrDefault(false)
            return OrderResult(ok, "Bybit ${mode().name} HTTP ${resp.code}: ${r.take(300)}")
        }
    }

    private fun placeBinance(symbol: String, side: String, qty: Double, tp: Double, sl: Double, key: String, secret: String): OrderResult {
        // TP/SL для Binance Futures выставляются отдельными ордерами, здесь только MARKET.
        val ts = System.currentTimeMillis()
        val q = trimQty(qty)
        val sideName = if (side == "LONG") "BUY" else "SELL"
        val params = "symbol=$symbol&side=$sideName&type=MARKET&quantity=$q&timestamp=$ts"
        val sign = hmacSha256(secret, params)
        val url = "${binanceHost()}/fapi/v1/order?$params&signature=$sign"
        val req = Request.Builder().url(url).post("".toRequestBody(null))
            .addHeader("X-MBX-APIKEY", key).build()
        http.newCall(req).execute().use { resp ->
            val r = resp.body?.string().orEmpty()
            val ok = resp.isSuccessful && runCatching { JSONObject(r).optLong("orderId", 0L) > 0 }.getOrDefault(false)
            return OrderResult(ok, "Binance ${mode().name} HTTP ${resp.code}: ${r.take(300)} (TP/SL отдельно)")
        }
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).get().header("User-Agent", "ScalpAutotrader/0.2").build()
        http.newCall(req).execute().use { resp ->
            val b = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: ${b.take(200)}")
            return b
        }
    }

    private fun hmacSha256(secret: String, payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun trimQty(q: Double): String {
        val v = abs(q)
        val s = when {
            v >= 100 -> String.format("%.2f", v)
            v >= 1 -> String.format("%.3f", v)
            v >= 0.01 -> String.format("%.4f", v)
            else -> String.format("%.6f", v)
        }
        return s.trimEnd('0').trimEnd('.')
    }

    private fun fmtPrice(p: Double): String = when {
        p >= 1000 -> String.format("%.1f", p)
        p >= 1 -> String.format("%.2f", p)
        p >= 0.01 -> String.format("%.4f", p)
        else -> String.format("%.6f", p)
    }
}
