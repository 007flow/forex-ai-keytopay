package com.forexai.analyzer.data.remote

import com.forexai.analyzer.data.model.Candle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ForexMarketRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val symbolMap = mapOf(
        "XAU/USD" to "GC=F",
        "EUR/USD" to "EURUSD=X",
        "GBP/USD" to "GBPUSD=X",
        "USD/JPY" to "JPY=X",
        "US30" to "^DJI",
        "US100" to "^NDX",
        "USD/CHF" to "CHF=X",
        "AUD/USD" to "AUDUSD=X",
        "USD/CAD" to "CAD=X",
        "NZD/USD" to "NZDUSD=X"
    )

    private val intervalMap = mapOf(
        "M1" to Pair("1m", "1d"),
        "M5" to Pair("5m", "1d"),
        "M15" to Pair("15m", "5d"),
        "H1" to Pair("60m", "1mo"),
        "H4" to Pair("60m", "3mo"),
        "D1" to Pair("1d", "6mo")
    )

    suspend fun fetchRealMarketCandles(pair: String, timeframe: String = "M15"): Result<List<Candle>> =
        withContext(Dispatchers.IO) {
            try {
                val ticker = symbolMap[pair] ?: return@withContext Result.failure(Exception("Par não suportado"))
                val (interval, range) = intervalMap[timeframe] ?: Pair("15m", "5d")
                val url = "https://query1.finance.yahoo.com/v8/finance/chart/$ticker?interval=$interval&range=$range"

                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()

                val response = client.newCall(request).execute()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Erro HTTP ${response.code} ao obter cotação real"))
                }

                val body = response.body?.string() ?: return@withContext Result.failure(Exception("Resposta vazia"))
                val json = JSONObject(body)
                val resultObj = json.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
                val timestamps = resultObj.getJSONArray("timestamp")
                val quote = resultObj.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)

                val opens = quote.getJSONArray("open")
                val highs = quote.getJSONArray("high")
                val lows = quote.getJSONArray("low")
                val closes = quote.getJSONArray("close")

                val rawCandles = mutableListOf<Candle>()
                for (i in 0 until timestamps.length()) {
                    if (!opens.isNull(i) && !highs.isNull(i) && !lows.isNull(i) && !closes.isNull(i)) {
                        rawCandles.add(
                            Candle(
                                timestamp = timestamps.getLong(i) * 1000L,
                                open = opens.getDouble(i),
                                high = highs.getDouble(i),
                                low = lows.getDouble(i),
                                close = closes.getDouble(i)
                            )
                        )
                    }
                }

                if (rawCandles.size < 30) {
                    return@withContext Result.failure(Exception("Dados insuficientes para cálculo técnico real"))
                }

                val finalCandles = if (timeframe == "H4") {
                    rawCandles.chunked(4).map { group ->
                        Candle(
                            timestamp = group.first().timestamp,
                            open = group.first().open,
                            high = group.maxOf { it.high },
                            low = group.minOf { it.low },
                            close = group.last().close
                        )
                    }
                } else {
                    rawCandles
                }

                Result.success(finalCandles)
            } catch (e: Exception) {
                Result.failure(Exception("Sem ligação à API de preços reais: ${e.localizedMessage}"))
            }
        }
}
