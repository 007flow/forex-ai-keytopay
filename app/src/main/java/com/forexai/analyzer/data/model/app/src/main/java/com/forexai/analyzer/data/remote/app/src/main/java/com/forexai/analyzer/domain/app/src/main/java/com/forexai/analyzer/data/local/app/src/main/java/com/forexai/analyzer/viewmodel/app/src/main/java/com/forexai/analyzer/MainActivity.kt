package com.forexai.analyzer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forexai.analyzer.data.local.SessionManager
import com.forexai.analyzer.data.model.*
import com.forexai.analyzer.domain.TechnicalAnalysisEngine
import com.forexai.analyzer.viewmodel.ForexViewModel
import java.text.SimpleDateFormat
import java.util.*

private val BgDark = Color(0xFF0A0E17)
private val CardDark = Color(0xFF131A2A)
private val CardBorder = Color(0xFF222D45)
private val AccentGold = Color(0xFFF5B700)
private val AccentGreen = Color(0xFF00C853)
private val AccentRed = Color(0xFFFF3D00)
private val TextPrimary = Color(0xFFF3F6FA)
private val TextMuted = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {

    private val viewModel: ForexViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentGold,
                    secondary = AccentGreen,
                    background = BgDark,
                    surface = CardDark,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                ForexAiAppRoot(viewModel)
            }
        }
    }
}

@Composable
fun ForexAiAppRoot(viewModel: ForexViewModel) {
    val uiState by viewModel.uiState.collectAsState()

    uiState.statusMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.clearStatusMessage() },
            containerColor = CardDark,
            title = { Text("FOREX AI ANALYZER", color = AccentGold, fontWeight = FontWeight.Bold) },
            text = { Text(msg, color = TextPrimary) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearStatusMessage() }) {
                    Text("OK", color = AccentGold)
                }
            }
        )
    }

    if (!uiState.riskAccepted) {
        RiskDisclaimerScreen(onAccept = { viewModel.acceptRiskDisclaimer() })
        return
    }

    if (!uiState.isLoggedIn) {
        AccessAndPaymentFlowScreen(
            uiState = uiState,
            onSubmitRequest = { name, phone, plan -> viewModel.submitAccessRequest(name, phone, plan) },
            onSubmitProof = { proof -> viewModel.submitPaymentProof(proof) },
            onLoginWithCode = { code -> viewModel.loginWithAccessCode(code) },
            onAdminApprove = { id -> viewModel.adminApproveRequest(id) },
            onAdminValidate = { id -> viewModel.adminValidateRequest(id) }
        )
        return
    }

    MainDashboardScreen(uiState = uiState, viewModel = viewModel)
}

@Composable
fun RiskDisclaimerScreen(onAccept: () -> Unit) {
    var checked by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "AVISO LEGAL E DE RISCO",
                color = AccentRed,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                modifier = Modifier.border(1.dp, CardBorder, RoundedCornerShape(12.dp))
            ) {
                Text(
                    text = "A negociação de Forex, Ouro (XAU/USD) e Índices envolve risco elevado de perda e pode não ser adequada a todos os investidores.\n\n" +
                        "Os sinais BUY/SELL, probabilidades, zonas SMC e alvos projetados gerados pelo FOREX AI ANALYZER têm fins informativos e analíticos, não constituindo aconselhamento financeiro garantido.\n\n" +
                        "Opera sempre com gestão de risco rigorosa e apenas com capital que possas perder.",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { checked = !checked }
                    .padding(vertical = 8.dp)
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { checked = it },
                    colors = CheckboxDefaults.colors(checkedColor = AccentGold)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Li e compreendo os riscos de operar Forex e XAU/USD.",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
            }
        }

        Button(
            onClick = onAccept,
            enabled = checked,
            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text("ACEITAR E CONTINUAR", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun AccessAndPaymentFlowScreen(
    uiState: com.forexai.analyzer.viewmodel.MainUiState,
    onSubmitRequest: (String, String, PlanType) -> Unit,
    onSubmitProof: (String) -> Unit,
    onLoginWithCode: (String) -> Unit,
    onAdminApprove: (String) -> Unit,
    onAdminValidate: (String) -> Unit
) {
    var mode by remember { mutableIntStateOf(0) } // 0 = Planos/Pagamento, 1 = Entrar c/ Código, 2 = Admin
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf(PlanType.TESTE) }
    var proofText by remember { mutableStateOf("") }
    var accessCodeInput by remember { mutableStateOf("") }
    var adminPinInput by remember { mutableStateOf("") }
    var adminUnlocked by remember { mutableStateOf(false) }

    val activeReq = uiState.activeRequest

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("FOREX AI ANALYZER", color = AccentGold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Acesso por Plano em Metical (MT) via M-Pesa", color = TextMuted, fontSize = 13.sp)

            if (activeReq?.status == RequestStatus.EXPIRED) {
                Spacer(Modifier.height(8.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3A1111))) {
                    Text(
                        text = "O teu plano ${activeReq.selectedPlan.title} expirou. Solicita renovação ou insere um novo código de acesso.",
                        color = AccentRed,
                        modifier = Modifier.padding(12.dp),
                        fontSize = 13.sp
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    label = { Text("Planos & M-Pesa") }
                )
                FilterChip(
                    selected = mode == 1,
                    onClick = { mode = 1 },
                    label = { Text("Código Acesso") }
                )
                FilterChip(
                    selected = mode == 2,
                    onClick = { mode = 2 },
                    label = { Text("Admin") }
                )
            }
        }

        if (mode == 0) {
            if (activeReq != null && activeReq.status != RequestStatus.EXPIRED && activeReq.status != RequestStatus.ACTIVE_ACCESS) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier.fillMaxWidth().border(1.dp, AccentGold, RoundedCornerShape(12.dp))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ESTADO DO TEU PEDIDO #${activeReq.id}", color = AccentGold, fontWeight = FontWeight.Bold)
                            Text("Cliente: ${activeReq.userName} (${activeReq.userPhone})", color = TextPrimary)
                            Text("Plano: ${activeReq.selectedPlan.title} — ${activeReq.selectedPlan.priceMt} MT (${activeReq.selectedPlan.durationDays} dias)", color = TextPrimary)
                            Text("Etapa atual: ${activeReq.status.name}", color = AccentGreen, fontWeight = FontWeight.Bold)

                            when (activeReq.status) {
                                RequestStatus.PENDING_ADMIN_APPROVAL -> {
                                    Text("1. Pedido registado. Aguarda aprovação do Administrador para receberes o código de pagamento M-Pesa.", color = TextMuted, fontSize = 13.sp)
                                }
                                RequestStatus.WAITING_MPESA_PAYMENT -> {
                                    Text("2/3. Aprovado! Efetua o pagamento de ${activeReq.selectedPlan.priceMt} MT via M-Pesa usando a referência:", color = TextPrimary, fontSize = 13.sp)
                                    Text(
                                        text = activeReq.mpesaPaymentCode ?: "MPESA-PENDENTE",
                                        color = AccentGold,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    OutlinedTextField(
                                        value = proofText,
                                        onValueChange = { proofText = it },
                                        label = { Text("ID / Comprovativo M-Pesa") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = { onSubmitProof(proofText) },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("4. ENVIAR COMPROVATIVO DE PAGAMENTO", fontWeight = FontWeight.Bold)
                                    }
                                }
                                RequestStatus.PROOF_SUBMITTED -> {
                                    Text("Comprovativo enviado (${activeReq.paymentProofText}). Aguarda a validação do Administrador para gerar o teu código de acesso.", color = TextMuted, fontSize = 13.sp)
                                }
                                else -> {}
                            }
                        }
                    }
                }
            }

            item {
                Text("Escolhe o Plano (Preços em MT):", color = TextPrimary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                val plans = listOf(PlanType.TESTE, PlanType.SEMANAL, PlanType.QUINZENAL, PlanType.MENSAL, PlanType.VIP)
                plans.forEach { plan ->
                    val isSelected = selectedPlan == plan
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) AccentGold else CardBorder,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { selectedPlan = plan }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${plan.title} (${plan.durationDays} dias)", color = AccentGold, fontWeight = FontWeight.Bold)
                                Text("${plan.priceMt} MT", color = AccentGreen, fontWeight = FontWeight.Bold)
                            }
                            Text(plan.description, color = TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Teu Nome Completo") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Número M-Pesa (ex: 84/85...)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onSubmitRequest(name, phone, selectedPlan) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color.Black),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("SOLICITAR ACESSO (${selectedPlan.priceMt} MT)", fontWeight = FontWeight.Bold)
                }
            }
        } else if (mode == 1) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("ENTRAR COM CÓDIGO DE ACESSO", color = AccentGold, fontWeight = FontWeight.Bold)
                        Text("Insere o código gerado após validação do teu pagamento M-Pesa.", color = TextMuted, fontSize = 13.sp)
                        OutlinedTextField(
                            value = accessCodeInput,
                            onValueChange = { accessCodeInput = it },
                            label = { Text("Código de Acesso (ex: FAI-TES-12345)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onLoginWithCode(accessCodeInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color.Black),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("VALIDAR E ABRIR APP", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("PAINEL DO ADMINISTRADOR", color = AccentGold, fontWeight = FontWeight.Bold)
                        if (!adminUnlocked) {
                            OutlinedTextField(
                                value = adminPinInput,
                                onValueChange = { adminPinInput = it },
                                label = { Text("PIN de Administrador") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    if (adminPinInput == SessionManager.ADMIN_MASTER_PIN) {
                                        adminUnlocked = true
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("DESBLOQUEAR ADMIN")
                            }
                        } else {
                            if (uiState.allRequests.isEmpty()) {
                                Text("Sem pedidos registados.", color = TextMuted)
                            } else {
                                uiState.allRequests.forEach { req ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = BgDark),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("#${req.id} • ${req.userName} • ${req.selectedPlan.title} (${req.selectedPlan.priceMt} MT)", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text("Estado: ${req.status.name}", color = AccentGold, fontSize = 12.sp)
                                            req.mpesaPaymentCode?.let { Text("Ref M-Pesa: $it", color = TextMuted, fontSize = 12.sp) }
                                            req.paymentProofText?.let { Text("Comprovativo: $it", color = AccentGreen, fontSize = 12.sp) }
                                            req.accessCode?.let { Text("Código Gerado: $it", color = AccentGold, fontWeight = FontWeight.Bold, fontSize = 13.sp) }

                                            if (req.status == RequestStatus.PENDING_ADMIN_APPROVAL) {
                                                Button(
                                                    onClick = { onAdminApprove(req.id) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color.Black)
                                                ) {
                                                    Text("APROVAR & GERAR CÓDIGO M-PESA", fontSize = 12.sp)
                                                }
                                            }
                                            if (req.status == RequestStatus.PROOF_SUBMITTED) {
                                                Button(
                                                    onClick = { onAdminValidate(req.id) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black)
                                                ) {
                                                    Text("VALIDAR PAGAMENTO & GERAR ACESSO", fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MainDashboardScreen(
    uiState: com.forexai.analyzer.viewmodel.MainUiState,
    viewModel: ForexViewModel
) {
    val activeReq = uiState.activeRequest
    val plan = activeReq?.selectedPlan ?: PlanType.NONE

    val sdf = remember {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("GMT+2")
        }
    }
    val expiresText = activeReq?.expiresAtMillis?.takeIf { it > 0 }?.let { sdf.format(Date(it)) } ?: "-"

    Scaffold(
        containerColor = BgDark,
        topBar = {
            Column(modifier = Modifier.background(CardDark).padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("FOREX AI ANALYZER", color = AccentGold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    IconButton(onClick = { viewModel.refreshAllPairsNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = AccentGold)
                    }
                }
                Text(
                    text = "Plano: ${plan.title} • Expira: $expiresText (GMT+2)",
                    color = AccentGreen,
                    fontSize = 12.sp
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = CardDark) {
                NavigationBarItem(
                    selected = uiState.selectedTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    icon = { Icon(Icons.Default.ShowChart, contentDescription = null) },
                    label = { Text("Sinais") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    icon = { Icon(Icons.Default.Newspaper, contentDescription = null) },
                    label = { Text("Notícias") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == 2,
                    onClick = { viewModel.selectTab(2) },
                    icon = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
                    label = { Text("Conta") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (uiState.selectedTab) {
                0 -> SignalsTabContent(uiState = uiState, plan = plan, viewModel = viewModel)
                1 -> NewsTabContent(uiState = uiState, plan = plan)
                else -> AccountTabContent(
                    activeReq = activeReq,
                    expiresText = expiresText,
                    onLogout = { viewModel.logoutSession() },
                    onFeedback = { r, c -> viewModel.submitFeedback(r, c) }
                )
            }
        }
    }
}

@Composable
fun SignalsTabContent(
    uiState: com.forexai.analyzer.viewmodel.MainUiState,
    plan: PlanType,
    viewModel: ForexViewModel
) {
    val timeframes = listOf("M1", "M5", "M15", "H1", "H4", "D1")
    val selectedSignal = uiState.signals.find { it.pair == uiState.selectedPair } ?: uiState.signals.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Timeframes:", color = TextMuted, fontSize = 12.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(timeframes) { tf ->
                    val enabled = plan.hasCharts || tf in listOf("M15", "H1")
                    FilterChip(
                        selected = uiState.selectedTimeframe == tf,
                        onClick = { if (enabled) viewModel.selectTimeframe(tf) },
                        enabled = enabled,
                        label = { Text(tf) }
                    )
                }
            }
        }

        if (uiState.isLoadingMarket && uiState.signals.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentGold)
                }
            }
        }

        uiState.marketError?.let { err ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3A1111))) {
                    Text(err, color = AccentRed, modifier = Modifier.padding(12.dp), fontSize = 13.sp)
                }
            }
        }

        selectedSignal?.let { sig ->
            item {
                SimplePriceLineChart(
                    pair = sig.pair,
                    currentPrice = sig.currentPrice,
                    entryPrice = sig.entryPrice,
                    tpPrice = sig.takeProfit,
                    slPrice = sig.stopLoss
                )
            }
        }

        items(uiState.signals, key = { it.id }) { sig ->
            val canView = viewModel.canViewSignalDetails() || sig.pair == uiState.selectedPair
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                    .clickable {
                        if (viewModel.canViewSignalDetails()) {
                            viewModel.registerSignalViewed()
                        }
                        viewModel.selectPair(sig.pair)
                    }
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${sig.pair} (${sig.category} • ${sig.timeframe})", color = TextPrimary, fontWeight = FontWeight.Bold)
                        val dirColor = if (sig.direction == SignalDirection.BUY) AccentGreen else AccentRed
                        Text(sig.direction.name, color = dirColor, fontWeight = FontWeight.Bold)
                    }

                    Text("Atual: ${TechnicalAnalysisEngine.formatPrice(sig.pair, sig.currentPrice)} • ${sig.timestampFormatted}", color = TextMuted, fontSize = 12.sp)
                    Text("Força: ${sig.currencyStrengthSummary}", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)

                    if (canView) {
                        Text(
                            "Entrada: ${TechnicalAnalysisEngine.formatPrice(sig.pair, sig.entryPrice)} | TP: ${TechnicalAnalysisEngine.formatPrice(sig.pair, sig.takeProfit)} | SL: ${TechnicalAnalysisEngine.formatPrice(sig.pair, sig.stopLoss)}",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                        Text(
                            "Alvo Projetado Máx: ${TechnicalAnalysisEngine.formatPrice(sig.pair, sig.projectedTarget)} | Prob: ${sig.probabilityPercent}% | Conf: ${sig.confidencePercent}%",
                            color = AccentGreen,
                            fontSize = 12.sp
                        )
                        Text("Estado Ao Vivo: ${sig.liveStatus.name} | Resultado: ${sig.finalResult.name}", color = TextPrimary, fontSize = 12.sp)

                        if (plan.hasAdvancedIndicators) {
                            Text("RSI(14): ${"%.1f".format(sig.rsiValue)} | MACD Hist: ${"%.5f".format(sig.macdHistogram)} | ${sig.emaTrend}", color = TextMuted, fontSize = 12.sp)
                            Text("SMC: ${sig.smcContext}", color = AccentGold, fontSize = 12.sp)
                        }

                        Text("Motivo: ${sig.reason}", color = TextMuted, fontSize = 12.sp)
                        sig.lossReason?.let { lossMsg ->
                            Text(lossMsg, color = AccentRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Text("Limite de sinais do plano ${plan.title} atingido. Faz upgrade para sinais ilimitados.", color = AccentRed, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SimplePriceLineChart(
    pair: String,
    currentPrice: Double,
    entryPrice: Double,
    tpPrice: Double,
    slPrice: Double
) {
    val points = remember(pair, currentPrice) {
        listOf(
            entryPrice * 0.999,
            entryPrice,
            (entryPrice + currentPrice) / 2.0,
            currentPrice
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardDark),
        modifier = Modifier.fillMaxWidth().border(1.dp, CardBorder, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Gráfico Ao Vivo — $pair", color = AccentGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                "TP: ${TechnicalAnalysisEngine.formatPrice(pair, tpPrice)}  |  SL: ${TechnicalAnalysisEngine.formatPrice(pair, slPrice)}",
                color = TextMuted,
                fontSize = 11.sp
            )
            Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                val minVal = minOf(points.min(), tpPrice, slPrice)
                val maxVal = maxOf(points.max(), tpPrice, slPrice)
                val range = (maxVal - minVal).takeIf { it > 0.0 } ?: 1.0

                val path = Path()
                points.forEachIndexed { idx, value ->
                    val x = if (points.size == 1) size.width / 2f else (idx.toFloat() / (points.size - 1)) * size.width
                    val y = size.height - (((value - minVal) / range) * size.height).toFloat()
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }

                drawPath(
                    path = path,
                    color = AccentGold,
                    style = Stroke(width = 4f, cap = StrokeCap.Round)
                )

                val lastX = size.width
                val lastY = size.height - (((points.last() - minVal) / range) * size.height).toFloat()
                drawCircle(color = AccentGreen, radius = 7f, center = Offset(lastX, lastY))
            }
        }
    }
}

@Composable
fun NewsTabContent(
    uiState: com.forexai.analyzer.viewmodel.MainUiState,
    plan: PlanType
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Notícias Económicas & Calendário (GMT+2)", color = AccentGold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (!plan.hasNews) {
                Text("O teu plano ${plan.title} não inclui notícias completas. Faz upgrade para Quinzenal, Mensal ou VIP.", color = AccentRed, fontSize = 12.sp)
            }
        }

        if (plan.hasNews) {
            items(uiState.newsList, key = { it.id }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    modifier = Modifier.fillMaxWidth().border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${item.currency} • ${item.title}", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(item.impact, color = if (item.impact == "ALTO") AccentRed else AccentGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text("Hora Moçambique: ${item.timeMozambique} | Prev: ${item.forecast} | Ant: ${item.previous}", color = TextMuted, fontSize = 12.sp)
                        Text("Leitura IA: ${item.aiImpactNote}", color = AccentGreen, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun AccountTabContent(
    activeReq: AccessRequest?,
    expiresText: String,
    onLogout: () -> Unit,
    onFeedback: (Int, String) -> Unit
) {
    var rating by remember { mutableIntStateOf(5) }
    var comment by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("DADOS DA ASSINATURA", color = AccentGold, fontWeight = FontWeight.Bold)
                    Text("Utilizador: ${activeReq?.userName ?: "-"}", color = TextPrimary)
                    Text("Telefone M-Pesa: ${activeReq?.userPhone ?: "-"}", color = TextPrimary)
                    Text("Plano: ${activeReq?.selectedPlan?.title ?: "-"} (${activeReq?.selectedPlan?.priceMt ?: 0} MT)", color = TextPrimary)
                    Text("Código de Acesso: ${activeReq?.accessCode ?: "-"}", color = AccentGreen, fontWeight = FontWeight.Bold)
                    Text("Expira em: $expiresText (GMT+2)", color = TextMuted)
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                        Text("TERMINAR SESSÃO", color = AccentRed)
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("AVALIAÇÃO E FEEDBACK", color = AccentGold, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { star ->
                            FilterChip(
                                selected = rating == star,
                                onClick = { rating = star },
                                label = { Text("$star★") }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("Escreve o teu comentário...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onFeedback(rating, comment)
                            comment = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("ENVIAR FEEDBACK", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
