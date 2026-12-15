package com.forexai.analyzer.domain

import com.forexai.analyzer.data.model.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

object TechnicalAnalysisEngine {

    fun calculateEMA(closes: List<Double>, period: Int): List<Double> {
        if (closes.isEmpty()) return emptyList()
        val k = 2.0 / (period + 1)
        val emaList = mutableListOf(closes.first())
        for (i in 1 until closes.size) {
            val ema = closes[i] * k + emaList.last() * (1 - k)
            emaList.add(ema)
        }
        return emaList
    }

    fun calculateRSI(closes: List<Double>, period: Int = 14): Double {
        if (closes.size <= period) return 50.0
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in (closes.size - period) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gainSum += diff else lossSum -= diff
        }
        val avgGain = gainSum / period
        val avgLoss = lossSum / period
        if (avgLoss == 0.0) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    fun calculateMACDHistogram(closes: List<Double>): Double {
        if (closes.size < 26) return 0.0
        val ema12 = calculateEMA(closes, 12)
        val ema26 = calculateEMA(closes, 26)
        val macdLine = ema12.zip(ema26) { a, b -> a - b }
        val signalLine = calculateEMA(macdLine, 9)
        return macdLine.last() - signalLine.last()
    }

    fun analyzePair(
        pair: String,
        category: String,
        timeframe: String,
        candles: List<Candle>,
        existingSignal: TradingSignal? = null
    ): TradingSignal {
        val closes = candles.map { it.close }
        val currentPrice = closes.last()
        val rsi = calculateRSI(closes, 14)
        val macdHist = calculateMACDHistogram(closes)
        val ema20 = calculateEMA(closes, 20).last()
        val ema50 = calculateEMA(closes, 50).last()

        val recentCandles = candles.takeLast(30)
        val support = recentCandles.minOf { it.low }
        val resistance = recentCandles.maxOf { it.high }
        val atr = recentCandles.map { it.high - it.low }.average()

        val c1 = candles[candles.size - 3]
        val c3 = candles[candles.size - 1]
        val bullishFvg = c3.low > c1.high
        val bearishFvg = c3.high < c1.low

        val liquiditySweptLow = currentPrice > support && recentCandles.takeLast(5).any { it.low <= support * 1.0005 }
        val liquiditySweptHigh = currentPrice < resistance && recentCandles.takeLast(5).any { it.high >= resistance * 0.9995 }

        val smcBuilder = mutableListOf<String>()
        if (bullishFvg) smcBuilder.add("FVG Altista detetado")
        if (bearishFvg) smcBuilder.add("FVG Baixista detetado")
        if (liquiditySweptLow) smcBuilder.add("Varredura de Liquidez no Suporte + Order Block de Compra")
        if (liquiditySweptHigh) smcBuilder.add("Varredura de Liquidez na Resistência + Order Block de Venda")
        if (smcBuilder.isEmpty()) smcBuilder.add("Estrutura institucional em equilíbrio (aguardando mitigação de OB)")

        var bullScore = 50
        if (ema20 > ema50) bullScore += 15 else bullScore -= 15
        if (currentPrice > ema20) bullScore += 10 else bullScore -= 10
        if (macdHist > 0) bullScore += 10 else bullScore -= 10
        if (rsi < 35) bullScore += 12
        if (rsi > 65) bullScore -= 12
        if (bullishFvg || liquiditySweptLow) bullScore += 8
        if (bearishFvg || liquiditySweptHigh) bullScore -= 8

        bullScore = bullScore.coerceIn(15, 88)

        val parts = pair.split("/")
        val baseAsset = parts.getOrElse(0) { pair }
        val quoteAsset = parts.getOrElse(1) { "USD" }

        val direction: SignalDirection
        val probability: Int
        val confidence: Int
        val strengthSummary: String
        val reason: String
        val tp: Double
        val sl: Double
        val projectedEnd: Double

        if (bullScore >= 53) {
            direction = SignalDirection.BUY
            probability = bullScore
            confidence = (bullScore - 4).coerceIn(50, 86)
            strengthSummary = "$baseAsset FORTE ($bullScore%) vs $quoteAsset FRACO (${100 - bullScore}%)"
            sl = currentPrice - (atr * 1.5)
            tp = currentPrice + (atr * 2.6)
            projectedEnd = currentPrice + (atr * 3.1)
            reason = "Tendência de alta (EMA20 > EMA50), RSI em ${"%.1f".format(rsi)} e ${smcBuilder.first()}."
        } else {
            direction = SignalDirection.SELL
            probability = 100 - bullScore
            confidence = (probability - 4).coerceIn(50, 86)
            strengthSummary = "$baseAsset FRACO ($bullScore%) vs $quoteAsset FORTE (${100 - bullScore}%)"
            sl = currentPrice + (atr * 1.5)
            tp = currentPrice - (atr * 2.6)
            projectedEnd = currentPrice - (atr * 3.1)
            reason = "Pressão vendedora (EMA20 < EMA50), RSI em ${"%.1f".format(rsi)} e ${smcBuilder.first()}."
        }

        val activeEntry = existingSignal?.entryPrice ?: currentPrice
        val activeTp = existingSignal?.takeProfit ?: tp
        val activeSl = existingSignal?.stopLoss ?: sl
        val activeDir = existingSignal?.direction ?: direction

        val liveStatus = when (activeDir) {
            SignalDirection.BUY -> when {
                currentPrice > activeEntry -> SignalLiveStatus.MOVING_TO_TP
                currentPrice < activeEntry -> SignalLiveStatus.MOVING_TO_SL
                else -> SignalLiveStatus.AT_ENTRY
            }
            SignalDirection.SELL -> when {
                currentPrice < activeEntry -> SignalLiveStatus.MOVING_TO_TP
                currentPrice > activeEntry -> SignalLiveStatus.MOVING_TO_SL
                else -> SignalLiveStatus.AT_ENTRY
            }
            SignalDirection.NEUTRAL -> SignalLiveStatus.AT_ENTRY
        }

        var finalResult = SignalFinalResult.OPEN
        var touchedExpected = false
        var lossExplanation: String? = null

        if (activeDir == SignalDirection.BUY) {
            if (currentPrice >= activeTp) {
                finalResult = SignalFinalResult.HIT_TP
                touchedExpected = true
            } else if (currentPrice <= activeSl) {
                finalResult = SignalFinalResult.HIT_SL
                touchedExpected = false
                lossExplanation = "Stop Loss atingido: quebra do suporte em ${formatPrice(pair, support)} e inversão do fluxo institucional (RSI caiu para ${"%.1f".format(rsi)})."
            }
        } else if (activeDir == SignalDirection.SELL) {
            if (currentPrice <= activeTp) {
                finalResult = SignalFinalResult.HIT_TP
                touchedExpected = true
            } else if (currentPrice >= activeSl) {
                finalResult = SignalFinalResult.HIT_SL
                touchedExpected = false
                lossExplanation = "Stop Loss atingido: rompimento da resistência em ${formatPrice(pair, resistance)} por forte entrada compradora (RSI subiu para ${"%.1f".format(rsi)})."
            }
        }

        val sdf = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("GMT+2")
        }

        return TradingSignal(
            id = existingSignal?.id ?: "${pair}_$timeframe",
            pair = pair,
            category = category,
            timeframe = timeframe,
            direction = activeDir,
            entryPrice = activeEntry,
            currentPrice = currentPrice,
            takeProfit = activeTp,
            stopLoss = activeSl,
            projectedTarget = existingSignal?.projectedTarget ?: projectedEnd,
            probabilityPercent = probability,
            confidencePercent = confidence,
            currencyStrengthSummary = strengthSummary,
            reason = reason,
            rsiValue = rsi,
            macdHistogram = macdHist,
            emaTrend = if (ema20 > ema50) "ALTA (EMA20 > EMA50)" else "BAIXA (EMA20 < EMA50)",
            smcContext = smcBuilder.joinToString(" • "),
            supportLevel = support,
            resistanceLevel = resistance,
            liveStatus = liveStatus,
            finalResult = finalResult,
            touchedExpectedPrice = touchedExpected,
            lossReason = lossExplanation,
            timestampFormatted = "${sdf.format(Date())} (GMT+2)"
        )
    }

    fun formatPrice(pair: String, price: Double): String {
        return when {
            pair.contains("JPY") -> "%.3f".format(Locale.US, price)
            pair.contains("XAU") || pair.contains("US30") || pair.contains("US100") -> "%.2f".format(Locale.US, price)
            else -> "%.5f".format(Locale.US, price)
        }
    }
}
