package com.forexai.analyzer.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.forexai.analyzer.data.local.SessionManager
import com.forexai.analyzer.data.model.*
import com.forexai.analyzer.data.remote.ForexMarketRepository
import com.forexai.analyzer.domain.TechnicalAnalysisEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MainUiState(
    val riskAccepted: Boolean = false,
    val isLoggedIn: Boolean = false,
    val activeRequest: AccessRequest? = null,
    val allRequests: List<AccessRequest> = emptyList(),
    val selectedTab: Int = 0,
    val selectedPair: String = "XAU/USD",
    val selectedTimeframe: String = "M15",
    val signals: List<TradingSignal> = emptyList(),
    val isLoadingMarket: Boolean = false,
    val marketError: String? = null,
    val statusMessage: String? = null,
    val newsList: List<EconomicNewsItem> = emptyList()
)

class ForexViewModel(app: Application) : AndroidViewModel(app) {

    val sessionManager = SessionManager(app.applicationContext)
    private val marketRepo = ForexMarketRepository()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var liveRefreshJob: Job? = null

    private val principalPairs = listOf("XAU/USD", "EUR/USD", "GBP/USD", "USD/JPY", "US30", "US100")
    private val secondaryPairs = listOf("USD/CHF", "AUD/USD", "USD/CAD", "NZD/USD")

    init {
        refreshSessionState()
        loadEconomicNews()
        startLiveMarketLoop()
    }

    fun refreshSessionState() {
        val activeReq = sessionManager.getActiveUserRequest()
        val loggedIn = sessionManager.isLoggedInWithAccessCode &&
            activeReq != null &&
            activeReq.status == RequestStatus.ACTIVE_ACCESS

        _uiState.value = _uiState.value.copy(
            riskAccepted = sessionManager.riskAccepted,
            isLoggedIn = loggedIn,
            activeRequest = activeReq,
            allRequests = sessionManager.getAllRequests()
        )
    }

    fun acceptRiskDisclaimer() {
        sessionManager.riskAccepted = true
        refreshSessionState()
    }

    fun submitAccessRequest(name: String, phone: String, plan: PlanType) {
        if (name.isBlank() || phone.isBlank()) {
            _uiState.value = _uiState.value.copy(statusMessage = "Preenche o teu nome e número M-Pesa.")
            return
        }
        sessionManager.submitAccessRequest(name.trim(), phone.trim(), plan)
        refreshSessionState()
        _uiState.value = _uiState.value.copy(
            statusMessage = "Pedido enviado ao Administrador para aprovação do plano ${plan.title}."
        )
    }

    fun submitPaymentProof(proof: String) {
        val reqId = _uiState.value.activeRequest?.id ?: return
        if (proof.isBlank()) {
            _uiState.value = _uiState.value.copy(statusMessage = "Insere o ID ou comprovativo do pagamento M-Pesa.")
            return
        }
        sessionManager.submitPaymentProof(reqId, proof.trim())
        refreshSessionState()
        _uiState.value = _uiState.value.copy(
            statusMessage = "Comprovativo enviado! Aguarda a validação final do Administrador."
        )
    }

    fun loginWithAccessCode(code: String) {
        val result = sessionManager.loginWithAccessCode(code)
        result.onSuccess {
            refreshSessionState()
            _uiState.value = _uiState.value.copy(
                statusMessage = "Acesso ativado com sucesso! Bem-vindo ao FOREX AI ANALYZER."
            )
            refreshAllPairsNow()
        }.onFailure { err ->
            refreshSessionState()
            _uiState.value = _uiState.value.copy(
                statusMessage = err.message ?: "Falha ao validar código."
            )
        }
    }

    fun logoutSession() {
        sessionManager.isLoggedInWithAccessCode = false
        refreshSessionState()
    }

    fun adminApproveRequest(requestId: String) {
        sessionManager.adminApproveAndGenerateMpesaCode(requestId)
        refreshSessionState()
        _uiState.value = _uiState.value.copy(statusMessage = "Pedido aprovado e código M-Pesa gerado.")
    }

    fun adminValidateRequest(requestId: String) {
        sessionManager.adminValidateProofAndGenerateAccessCode(requestId)
        refreshSessionState()
        _uiState.value = _uiState.value.copy(statusMessage = "Pagamento validado e código de acesso gerado.")
    }

    fun selectTab(tabIndex: Int) {
        _uiState.value = _uiState.value.copy(selectedTab = tabIndex)
    }

    fun selectPair(pair: String) {
        _uiState.value = _uiState.value.copy(selectedPair = pair)
        refreshAllPairsNow()
    }

    fun selectTimeframe(tf: String) {
        _uiState.value = _uiState.value.copy(selectedTimeframe = tf)
        refreshAllPairsNow()
    }

    fun canViewSignalDetails(): Boolean {
        val req = _uiState.value.activeRequest ?: return false
        if (req.status != RequestStatus.ACTIVE_ACCESS) return false
        if (req.selectedPlan.maxSignals == -1) return true
        return sessionManager.signalsViewedCount < req.selectedPlan.maxSignals
    }

    fun registerSignalViewed() {
        val req = _uiState.value.activeRequest ?: return
        if (req.selectedPlan.maxSignals != -1) {
            sessionManager.signalsViewedCount = sessionManager.signalsViewedCount + 1
        }
    }

    fun submitFeedback(rating: Int, comment: String) {
        sessionManager.saveFeedback(rating, comment)
        _uiState.value = _uiState.value.copy(statusMessage = "Obrigado pelo teu feedback ($rating★)!")
    }

    fun clearStatusMessage() {
        _uiState.value = _uiState.value.copy(statusMessage = null)
    }

    private fun startLiveMarketLoop() {
        liveRefreshJob?.cancel()
        liveRefreshJob = viewModelScope.launch {
            while (isActive) {
                refreshAllPairsNow()
                delay(20_000L)
            }
        }
    }

    fun refreshAllPairsNow() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMarket = true, marketError = null)
            val tf = _uiState.value.selectedTimeframe
            val existingMap = _uiState.value.signals.associateBy { it.pair }
            val computedSignals = mutableListOf<TradingSignal>()
            var lastError: String? = null

            val allPairs = principalPairs.map { it to "Principal" } + secondaryPairs.map { it to "Secundário" }

            for ((pair, category) in allPairs) {
                val res = marketRepo.fetchRealMarketCandles(pair, tf)
                res.onSuccess { candles ->
                    val signal = TechnicalAnalysisEngine.analyzePair(
                        pair = pair,
                        category = category,
                        timeframe = tf,
                        candles = candles,
                        existingSignal = existingMap[pair]
                    )
                    computedSignals.add(signal)
                }.onFailure { err ->
                    lastError = err.message
                }
            }

            _uiState.value = _uiState.value.copy(
                signals = if (computedSignals.isNotEmpty()) computedSignals else _uiState.value.signals,
                isLoadingMarket = false,
                marketError = if (computedSignals.isEmpty()) lastError else null
            )
            refreshSessionState()
        }
    }

    private fun loadEconomicNews() {
        _uiState.value = _uiState.value.copy(
            newsList = listOf(
                EconomicNewsItem(
                    id = "n1",
                    title = "CPI (Inflação Mensal EUA)",
                    currency = "USD",
                    impact = "ALTO",
                    timeMozambique = "14:30 (GMT+2)",
                    forecast = "0.3%",
                    previous = "0.3%",
                    aiImpactNote = "Valores acima de 0.3% fortalecem o USD e pressionam XAU/USD e EUR/USD em baixa."
                ),
                EconomicNewsItem(
                    id = "n2",
                    title = "Decisão de Taxa de Juros (BCE)",
                    currency = "EUR",
                    impact = "ALTO",
                    timeMozambique = "15:15 (GMT+2)",
                    forecast = "3.50%",
                    previous = "3.50%",
                    aiImpactNote = "Tom hawkish impulsiona EUR/USD; atenção a picos de liquidez em M15/H1."
                ),
                EconomicNewsItem(
                    id = "n3",
                    title = "Vendas a Retalho Reino Unido",
                    currency = "GBP",
                    impact = "MÉDIO",
                    timeMozambique = "09:00 (GMT+2)",
                    forecast = "0.4%",
                    previous = "0.2%",
                    aiImpactNote = "Impacto moderado em GBP/USD com possível varredura de máximas/mínimas recentes."
                )
            )
        )
    }

    override fun onCleared() {
        liveRefreshJob?.cancel()
        super.onCleared()
    }
}
