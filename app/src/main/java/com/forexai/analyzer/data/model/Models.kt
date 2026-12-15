package com.forexai.analyzer.data.model

enum class PlanType(
    val title: String,
    val priceMt: Int,
    val durationDays: Int,
    val maxSignals: Int, // -1 = ilimitado
    val hasNotifications: Boolean,
    val hasAdvancedIndicators: Boolean,
    val hasCharts: Boolean,
    val hasNews: Boolean,
    val isVip: Boolean,
    val description: String
) {
    NONE("Sem Plano Ativo", 0, 0, 0, false, false, false, false, false, "Acesso restrito"),
    TESTE(
        "TESTE", 500, 3, 2, false, false, false, false, false,
        "2 sinais de análise • Análise básica • Forex e Ouro • Sem notificações automáticas"
    ),
    SEMANAL(
        "SEMANAL", 2000, 7, 10, true, false, false, false, false,
        "Sinais limitados por 7 dias • Análise básica e intermédia • Notificações automáticas"
    ),
    QUINZENAL(
        "QUINZENAL", 3500, 15, -1, true, false, false, true, false,
        "Sinais ilimitados por 15 dias • Probabilidade e confiança • Notícias • Notificações"
    ),
    MENSAL(
        "MENSAL", 6500, 30, -1, true, true, true, true, false,
        "Sinais ilimitados 30 dias • RSI, MACD, EMA, S/R • Gráficos M1-D1 • Histórico • Notícias"
    ),
    VIP(
        "VIP", 10000, 30, -1, true, true, true, true, true,
        "Tudo do Mensal • Análises exclusivas • Notícias prioritárias • Sala VIP • Suporte prioritário"
    )
}

enum class RequestStatus {
    PENDING_ADMIN_APPROVAL, // 1. Pessoa pediu entrada e escolheu plano
    WAITING_MPESA_PAYMENT,  // 2/3. Admin aprovou -> App enviou código M-Pesa
    PROOF_SUBMITTED,        // 4. Pessoa pagou e enviou comprovante no app
    ACTIVE_ACCESS,          // 5/6. Admin validou -> App gerou código de acesso
    EXPIRED                 // Plano expirou -> bloqueio automático
}

data class AccessRequest(
    val id: String,
    val userName: String,
    val userPhone: String,
    val selectedPlan: PlanType,
    val status: RequestStatus,
    val mpesaPaymentCode: String? = null,
    val paymentProofText: String? = null,
    val accessCode: String? = null,
    val activatedAtMillis: Long = 0L,
    val expiresAtMillis: Long = 0L
)

data class Candle(
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0
)

enum class SignalDirection { BUY, SELL, NEUTRAL }

enum class SignalLiveStatus {
    MOVING_TO_TP,
    MOVING_TO_SL,
    AT_ENTRY
}

enum class SignalFinalResult {
    OPEN,
    HIT_TP,
    HIT_SL
}

data class TradingSignal(
    val id: String,
    val pair: String,
    val category: String, // "Principal" ou "Secundário"
    val timeframe: String,
    val direction: SignalDirection,
    val entryPrice: Double,
    val currentPrice: Double,
    val takeProfit: Double,
    val stopLoss: Double,
    val projectedTarget: Double, // Até onde o preço pode terminar
    val probabilityPercent: Int,
    val confidencePercent: Int,
    val currencyStrengthSummary: String, // Ex: "EUR fraco (28%), USD forte (81%)"
    val reason: String,
    val rsiValue: Double,
    val macdHistogram: Double,
    val emaTrend: String,
    val smcContext: String, // Liquidez, Order Block, FVG
    val supportLevel: Double,
    val resistanceLevel: Double,
    val liveStatus: SignalLiveStatus,
    val finalResult: SignalFinalResult = SignalFinalResult.OPEN,
    val touchedExpectedPrice: Boolean = false,
    val lossReason: String? = null, // Explica PORQUÊ deu Stop Loss
    val timestampFormatted: String
)

data class EconomicNewsItem(
    val id: String,
    val title: String, // CPI, PPI, NFP, Taxa de Juros
    val currency: String,
    val impact: String, // "ALTO", "MÉDIO"
    val timeMozambique: String, // Hora GMT+2 Maputo
    val forecast: String,
    val previous: String,
    val aiImpactNote: String
)
