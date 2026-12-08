package com.afilaxy.app.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.afilaxy.domain.model.CheckInType
import com.afilaxy.domain.model.DailyMedication
import com.afilaxy.domain.model.HealthSnapshot
import com.afilaxy.presentation.checkin.CheckInViewModel
import org.koin.androidx.compose.koinViewModel


@Composable
fun CheckInScreen(
    type: CheckInType,
    quickAnswer: Boolean? = null,
    riskScore: Int? = null,
    aqi: Int? = null,
    temperature: Float? = null,
    humidity: Float? = null,
    onDone: () -> Unit,
    viewModel: CheckInViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(type) {
        viewModel.initialize(type, riskScore, aqi, temperature, humidity)
    }

    // quickAnswer=true → tudo ok, auto-submit com defaults positivos
    LaunchedEffect(quickAnswer, state.isLoading) {
        if (quickAnswer == true && !state.isLoading && !state.isSubmitting &&
            !state.alreadyDoneToday && !state.isSubmitted
        ) {
            when (type) {
                CheckInType.MORNING -> viewModel.submitMorningCheckIn(
                    morningMoodGood = true, morningEnergyGood = true,
                    nighttimeAwakening = true
                )
                CheckInType.EVENING -> viewModel.submitEveningCheckIn(
                    selfCareGood = true,
                    rescueInhalerUses = 0,
                    daytimeBreathingEase = true, activityAsPlanned = true,
                    dailyMedication = null // a resposta rápida não pergunta sobre remédios
                )
            }
        }
    }

    LaunchedEffect(state.error) {
        // Limpa depois de mostrar: sem isso, o mesmo erro numa segunda tentativa não reaparecia.
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            state.isLoading -> CheckInLoading()
            state.showCriticalWellbeingCard -> CriticalWellbeingCard(
                onDismiss = { viewModel.dismissCriticalCard(); onDone() },
                onOpenGuide = { viewModel.dismissCriticalCard(); onDone() }
            )
            state.alreadyDoneToday || state.isSubmitted -> CheckInDone(type, state.savedOffline, onDone)
            type == CheckInType.MORNING -> MorningCheckInContent(
                healthSnapshot = state.healthSnapshot,
                healthAvailable = state.healthAvailable,
                healthPermissionsGranted = state.healthPermissionsGranted,
                onHealthPermissionGranted = { viewModel.reloadHealthSnapshot() },
                submitting = state.isSubmitting,
                onSubmit = { mood, energy, awakening -> viewModel.submitMorningCheckIn(mood, energy, awakening) }
            )
            type == CheckInType.EVENING -> EveningCheckInContent(
                healthSnapshot = state.healthSnapshot,
                healthAvailable = state.healthAvailable,
                healthPermissionsGranted = state.healthPermissionsGranted,
                onHealthPermissionGranted = { viewModel.reloadHealthSnapshot() },
                submitting = state.isSubmitting,
                onSubmit = { selfCare, rescue, breathing, activity, medication ->
                    viewModel.submitEveningCheckIn(selfCare, rescue, breathing, activity, medication)
                }
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

// ── Check-in Matinal ──────────────────────────────────────────────────────────

@Composable
private fun MorningCheckInContent(
    healthSnapshot: HealthSnapshot?,
    healthAvailable: Boolean,
    healthPermissionsGranted: Boolean,
    onHealthPermissionGranted: () -> Unit,
    submitting: Boolean,
    onSubmit: (morningMoodGood: Boolean, morningEnergyGood: Boolean, nighttimeAwakening: Boolean) -> Unit
) {
    // Sem resposta pré-marcada (null): só vale o que o usuário escolher. Antes as respostas
    // começavam em "Sim" e um toque direto em "Confirmar" gravava um dia bom.
    var morningMoodGood by remember { mutableStateOf<Boolean?>(null) }    // "Me sinto bem esta manhã"
    var morningEnergyGood by remember { mutableStateOf<Boolean?>(null) }  // "Estou com boa energia"
    var nighttimeAwakening by remember { mutableStateOf<Boolean?>(null) } // "Meu sono foi tranquilo, sem interrupções?"
    val canSubmit = morningMoodGood != null && morningEnergyGood != null && nighttimeAwakening != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFBF360C), Color(0xFFA06000))))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("🌅", fontSize = 64.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                "Check-in Matinal",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 14.sp, fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Como foi sua noite e manhã?",
                color = Color.White, fontSize = 22.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )

            // Sem aviso de risco antes das perguntas: ele induzia a resposta (e mostrava o
            // índice de risco como se fosse qualidade do ar). Ver CHECKIN_FORM_VERSION.
            Spacer(Modifier.height(16.dp))

            HealthCard(
                snapshot = healthSnapshot,
                available = healthAvailable,
                permissionsGranted = healthPermissionsGranted,
                onPermissionGranted = onHealthPermissionGranted,
                cardBackground = Color.White.copy(alpha = 0.18f)
            )

            Spacer(Modifier.height(12.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.15f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    YesNoItem(
                        label = "Me sinto bem esta manhã",
                        value = morningMoodGood,
                        onChange = { morningMoodGood = it },
                        selectedTextColor = MORNING_ACCENT
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                    YesNoItem(
                        label = "Estou com boa energia",
                        value = morningEnergyGood,
                        onChange = { morningEnergyGood = it },
                        selectedTextColor = MORNING_ACCENT
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                    YesNoItem(
                        label = "Meu sono foi tranquilo, sem interrupções",
                        value = nighttimeAwakening,
                        onChange = { nighttimeAwakening = it },
                        selectedTextColor = MORNING_ACCENT
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            Button(
                onClick = {
                    val mood = morningMoodGood ?: return@Button
                    val energy = morningEnergyGood ?: return@Button
                    val sleep = nighttimeAwakening ?: return@Button
                    onSubmit(mood, energy, sleep)
                },
                enabled = canSubmit && !submitting,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White, contentColor = MORNING_ACCENT,
                    disabledContainerColor = Color.White.copy(alpha = 0.3f),
                    disabledContentColor = Color.White.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = MORNING_ACCENT
                    )
                } else {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Confirmar", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }

            if (!canSubmit) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Responda todas as perguntas para confirmar.",
                    color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "Sua resposta ajuda a entender seu padrão de risco.",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 11.sp, textAlign = TextAlign.Center
            )
        }
    }
}

// ── Check-in Noturno ──────────────────────────────────────────────────────────

@Composable
private fun EveningCheckInContent(
    healthSnapshot: HealthSnapshot?,
    healthAvailable: Boolean,
    healthPermissionsGranted: Boolean,
    onHealthPermissionGranted: () -> Unit,
    submitting: Boolean,
    onSubmit: (
        selfCareGood: Boolean, rescueInhalerUses: Int,
        daytimeBreathingEase: Boolean, activityAsPlanned: Boolean,
        dailyMedication: String?
    ) -> Unit
) {
    // Sem resposta pré-marcada (null), inclusive na bombinha: antes o padrão era "Sim" e
    // 0 usos, e um toque direto em "Confirmar" gravava um dia bom sem uso de resgate.
    var selfCareGood by remember { mutableStateOf<Boolean?>(null) }         // "Me cuidei bem hoje"
    var rescueInhalerUses by remember { mutableStateOf<Int?>(null) }
    var daytimeBreathingEase by remember { mutableStateOf<Boolean?>(null) } // "Respirei com facilidade ao longo do dia?"
    var activityAsPlanned by remember { mutableStateOf<Boolean?>(null) }    // "Consegui fazer tudo que tinha planejado hoje?"
    var dailyMedication by remember { mutableStateOf<String?>(null) }       // opcional, fora do canSubmit

    val canSubmit = selfCareGood != null && rescueInhalerUses != null &&
        daytimeBreathingEase != null && activityAsPlanned != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A237E), Color(0xFF283593))))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("🌙", fontSize = 64.sp)
            Spacer(Modifier.height(12.dp))
            Text("Check-in Noturno", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                "Como foi seu dia?",
                color = Color.White, fontSize = 22.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(16.dp))

            HealthCard(
                snapshot = healthSnapshot,
                available = healthAvailable,
                permissionsGranted = healthPermissionsGranted,
                onPermissionGranted = onHealthPermissionGranted,
                cardBackground = Color.White.copy(alpha = 0.12f)
            )

            Spacer(Modifier.height(12.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.12f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    YesNoItem(
                        label = "Me cuidei bem hoje",
                        value = selfCareGood, onChange = { selfCareGood = it },
                        selectedTextColor = EVENING_ACCENT
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                    YesNoItem(
                        label = "Respirei com facilidade ao longo do dia",
                        value = daytimeBreathingEase, onChange = { daytimeBreathingEase = it },
                        selectedTextColor = EVENING_ACCENT
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                    YesNoItem(
                        label = "Consegui fazer tudo que tinha planejado hoje",
                        value = activityAsPlanned, onChange = { activityAsPlanned = it },
                        selectedTextColor = EVENING_ACCENT
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            RescueInhalerUsesCard(
                value = rescueInhalerUses,
                onChange = { rescueInhalerUses = it }
            )

            Spacer(Modifier.height(12.dp))

            DailyMedicationCard(
                value = dailyMedication,
                onChange = { dailyMedication = it }
            )

            Spacer(Modifier.height(24.dp))

            Button(
                onClick = {
                    val selfCare = selfCareGood ?: return@Button
                    val rescue = rescueInhalerUses ?: return@Button
                    val breathing = daytimeBreathingEase ?: return@Button
                    val activity = activityAsPlanned ?: return@Button
                    onSubmit(selfCare, rescue, breathing, activity, dailyMedication)
                },
                enabled = canSubmit && !submitting,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    disabledContainerColor = Color.White.copy(alpha = 0.3f)
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = EVENING_ACCENT
                    )
                } else {
                    Text(
                        "Confirmar",
                        color = if (canSubmit) EVENING_ACCENT else Color.White.copy(alpha = 0.5f),
                        fontWeight = FontWeight.Bold, fontSize = 16.sp
                    )
                }
            }

            if (!canSubmit) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Responda todas as perguntas para confirmar.",
                    color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "Seus dados ajudam a melhorar seu cuidado.",
                color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp, textAlign = TextAlign.Center
            )
        }
    }
}

// ── Contador de uso da bombinha de resgate (só no check-in noturno) ──────────
// Alimenta o motor de risco (ver EnvironmentalRepositoryImpl.RiskScoreEngine) como
// aproximação do critério da GINA de uso de resgate >2x/semana.

@Composable
private fun RescueInhalerUsesCard(
    value: Int?, // null = ainda não respondido
    onChange: (Int) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.12f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("💊", fontSize = 18.sp)
                Text(
                    "Quantas vezes usou a bombinha de resgate hoje?",
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium
                )
            }
            Text(
                "Isso ajuda a acompanhar se o uso está dentro do esperado.",
                color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0, 1, 2, 3).forEach { option ->
                    val selected = value == option
                    val label = if (option == 3) "3+" else option.toString()
                    Surface(
                        onClick = { onChange(option) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (selected) 0.dp else 1.dp,
                            color = Color.White.copy(alpha = 0.3f)
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (selected) EVENING_ACCENT else Color.White,
                                fontWeight = FontWeight.Bold, fontSize = 15.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Remédios de uso diário (opcional, só no check-in noturno) ────────────────
// Aproxima a adesão ao tratamento de manutenção para a pesquisa (formVersion 5). Não entra
// no canSubmit: quem não quiser responder confirma o check-in do mesmo jeito (grava null).

@Composable
private fun DailyMedicationCard(
    value: String?, // null = não respondido
    onChange: (String?) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.12f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Tomei hoje os remédios que uso todos os dias (opcional)",
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    DailyMedication.TAKEN to "Sim",
                    DailyMedication.MISSED to "Não",
                    DailyMedication.NOT_USED to "Não uso"
                ).forEach { (option, label) ->
                    val selected = value == option
                    Surface(
                        // Tocar de novo na opção marcada desfaz a resposta (volta a "não respondido").
                        onClick = { onChange(if (selected) null else option) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (selected) 0.dp else 1.dp,
                            color = Color.White.copy(alpha = 0.3f)
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (selected) EVENING_ACCENT else Color.White,
                                fontWeight = FontWeight.Bold, fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Card de saúde do smartwatch ───────────────────────────────────────────────

@Composable
private fun HealthCard(
    snapshot: HealthSnapshot?,
    available: Boolean,
    permissionsGranted: Boolean,
    onPermissionGranted: () -> Unit,
    cardBackground: Color
) {
    if (!available) return  // dispositivo sem suporte → não exibe nada

    Card(
        colors = CardDefaults.cardColors(containerColor = cardBackground),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (permissionsGranted && snapshot != null) {
            // ── Dados disponíveis ─────────────────────────────────────────────
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Watch, contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Smartwatch", color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    snapshot.avgHeartRateBpm?.let {
                        HealthDataChip("🫀", "$it bpm")
                    }
                    snapshot.sleepDurationHours?.let { h ->
                        val label = buildString {
                            append("${h.toInt()}h")
                            snapshot.sleepInterruptions?.takeIf { it > 0 }?.let { append(" · ${it}↑") }
                        }
                        HealthDataChip("💤", label)
                    }
                    snapshot.minSpo2Percent?.let {
                        val color = when {
                            it < 93f -> Color(0xFFEF5350)
                            it < 95f -> Color(0xFFFFCC02)
                            else -> Color.White
                        }
                        HealthDataChip("🫁", "${it.toInt()}%", textColor = color)
                    }
                }
            }
        } else {
            // ── Sem permissão → botão de conexão ─────────────────────────────
            Row(
                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        "Conectar smartwatch",
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Dados de sono e FC enriquecem o risco",
                        color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp
                    )
                }
                // Launcher extraído em composable separado para respeitar regra de hooks
                HealthConnectPermissionButton(onGranted = onPermissionGranted)
            }
        }
    }
}

@Composable
private fun HealthDataChip(emoji: String, label: String, textColor: Color = Color.White) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 13.sp)
        Spacer(Modifier.width(3.dp))
        Text(label, color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

// Health Connect em standby — stub vazio até CNPJ/conta organização aprovada.
@Composable
private fun HealthConnectPermissionButton(onGranted: () -> Unit) {
}

// ── Pergunta Sim/Não sem resposta pré-marcada ────────────────────────────────

private val MORNING_ACCENT = Color(0xFFBF360C) // 5,6:1 sobre branco (texto do botão)
private val EVENING_ACCENT = Color(0xFF1A237E)

@Composable
private fun YesNoItem(
    label: String,
    value: Boolean?, // null = ainda não respondido
    onChange: (Boolean) -> Unit,
    selectedTextColor: Color
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(true to "Sim", false to "Não").forEach { (option, text) ->
                val selected = value == option
                Surface(
                    onClick = { onChange(option) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                    border = androidx.compose.foundation.BorderStroke(
                        width = if (selected) 0.dp else 1.dp,
                        color = Color.White.copy(alpha = 0.3f)
                    )
                ) {
                    Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text,
                            color = if (selected) selectedTextColor else Color.White,
                            fontWeight = FontWeight.Bold, fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}

// ── Card de bem-estar crítico ─────────────────────────────────────────────────

@Composable
private fun CriticalWellbeingCard(onDismiss: () -> Unit, onOpenGuide: () -> Unit) {
    val uriHandler = LocalUriHandler.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF212121)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF2C2C2C))
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("⚠️", fontSize = 48.sp)
                Text(
                    "Percebemos um dia difícil",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    "Você registrou bem-estar muito baixo. Sabe como agir se precisar de apoio?",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        uriHandler.openUri("https://afilaxy.com/guia")
                        onOpenGuide()
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = com.afilaxy.app.ui.theme.SuccessLight),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Ver Guia de Suporte", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        "Estou bem",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

// ── Estados auxiliares ────────────────────────────────────────────────────────

@Composable
private fun CheckInDone(type: CheckInType, savedOffline: Boolean, onDone: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF1B5E20)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("✅", fontSize = 72.sp)
            Spacer(Modifier.height(16.dp))
            Text(
                if (type == CheckInType.MORNING) "Obrigado!\nContinue cuidando de você durante o dia."
                else "Obrigado pelo registro!\nSeus dados ajudam a entender seu bem-estar.",
                color = Color.White, fontSize = 18.sp,
                textAlign = TextAlign.Center, lineHeight = 26.sp
            )
            if (savedOffline) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Sem conexão agora: o registro fica salvo no aparelho e é enviado quando a internet voltar.",
                    color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp,
                    textAlign = TextAlign.Center, lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White)
            ) {
                Text("Voltar", color = Color(0xFF1B5E20), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CheckInLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
