package com.afilaxy.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.PermissionChecker
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import com.afilaxy.app.ui.components.RequestLocationPermission
import com.afilaxy.app.ui.components.PostCrisisCard
import com.afilaxy.app.ui.components.RiskWidget
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.afilaxy.app.ui.onboarding.CoachMarkTarget
import com.afilaxy.app.ui.onboarding.HomeCoachMarkState
import com.afilaxy.app.ui.onboarding.PostLoginTour
import com.afilaxy.domain.model.CheckInType
import com.afilaxy.domain.repository.AuthRepository
import com.afilaxy.domain.repository.CheckInRepository
import com.afilaxy.domain.repository.PreferencesRepository
import com.afilaxy.domain.repository.ReviewRepository
import com.afilaxy.presentation.auth.AuthViewModel
import com.afilaxy.presentation.emergency.EmergencyViewModel
import com.afilaxy.app.BuildConfig
import com.afilaxy.util.FileLogger
import java.util.Calendar
import org.koin.compose.koinInject
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreenNew(
    // Stats elevadas ao NavGraph — listener único por sessão
    weeklyCount: Int = -1,
    totalEmergencies: Int = -1,
    // Tour de boas-vindas: o véu é desenhado por cima do Scaffold, no NavGraph
    coachState: HomeCoachMarkState,
    onNavigateToEmergency: () -> Unit,
    onNavigateToCheckIn: ((type: String) -> Unit)? = null,
    onNavigateToAutocuidado: () -> Unit = {},
    onNavigateToHelp: () -> Unit = {},
    onNavigateToPharmacyMap: () -> Unit = {},
    onNavigateToHealthReport: () -> Unit = {},
    onNavigateToAct: () -> Unit = {},
    onNavigateToInhalerGuide: () -> Unit = {},
    onLogout: () -> Unit = {},
    viewModel: EmergencyViewModel = koinInject(),
    authViewModel: AuthViewModel = koinInject(),
    actViewModel: com.afilaxy.presentation.act.ActViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val emergencyState by viewModel.state.collectAsState()
    val authState by authViewModel.state.collectAsState()
    val actState by actViewModel.state.collectAsState()
    val prefsRepo: PreferencesRepository = koinInject()
    val reviewRepo: ReviewRepository = koinInject()
    val checkInRepository: CheckInRepository = koinInject()
    val authRepository: AuthRepository = koinInject()
    val scope = rememberCoroutineScope()
    var isHelperPending by rememberSaveable { mutableStateOf(false) }
    var helperIntended by rememberSaveable { mutableStateOf(false) }
    // Evita que LaunchedEffect(isHelperMode) resete isHelperPending na primeira composição
    var helperSyncedOnce by rememberSaveable { mutableStateOf(false) }
    var showHelperPermission by remember { mutableStateOf(false) }
    var showHelperConsentDialog by remember { mutableStateOf(false) }
    var npsEligible by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    val today = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }

    // NPS: uma vez, 7 dias após a primeira emergência e nunca nos 7 dias seguintes a um
    // pedido de ajuda (perguntar se recomendaria o app logo depois de uma crise é
    // insensível e distorce a nota). Sem registro da última, vale a primeira.
    LaunchedEffect(Unit) {
        npsEligible = com.afilaxy.domain.model.HomeRules.isNpsEligible(
            nowMs = System.currentTimeMillis(),
            firstEmergencyAt = prefsRepo.getString("first_emergency_at", null)?.toLongOrNull(),
            lastEmergencyAt = prefsRepo.getString("last_emergency_at", null)?.toLongOrNull(),
            alreadyShown = prefsRepo.getBoolean("nps_shown", false)
        )
    }

    // Acompanhamento pós-crise: pedidos sem resposta entre 60 min e 48 h, lidos do próprio
    // emergency_requests (todos os pedidos da janela, não só o último). Ver PostCrisisCard.
    LaunchedEffect(Unit) {
        viewModel.loadPendingPostCrisis()
    }

    // Teste de Controle da Asma (ACT) — carrega o último resultado para decidir
    // se o card de lembrete (28 dias desde o último, ou nunca feito) aparece na Home.
    LaunchedEffect(Unit) {
        actViewModel.loadLatest()
    }


    var showBackgroundLocationRationale by remember { mutableStateOf(false) }
    // Launcher para ACCESS_BACKGROUND_LOCATION (solicitado separadamente no Android 10+)
    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Independente do resultado (aceito ou negado), ativa o helper.
        // Sem "Sempre": helper funciona só em foreground.
        // Com "Sempre": helper funciona em background também.
        isHelperPending = true
        helperIntended = true
        viewModel.activateHelperWithLocation()
    }

    // Sincroniza o estado local com o ViewModel quando a operação conclui.
    // Na primeira composição, só sincroniza se não há operação pendente salva,
    // evitando apagar isHelperPending=true restaurado pelo rememberSaveable.
    LaunchedEffect(emergencyState.isHelperMode) {
        if (!helperSyncedOnce) {
            helperSyncedOnce = true
            if (!isHelperPending) helperIntended = emergencyState.isHelperMode
        } else {
            isHelperPending = false
            helperIntended = emergencyState.isHelperMode
        }
    }

    // Exibe o erro de ativação/desativação de helper; reseta o estado pendente para que
    // o toggle reflita a realidade (helper NÃO ativo em caso de falha).
    LaunchedEffect(emergencyState.error) {
        emergencyState.error?.let { error ->
            Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            if (isHelperPending) {
                isHelperPending = false
                helperIntended = emergencyState.isHelperMode
            }
        }
    }

    // Localização para o RiskWidget via FusedLocationProviderClient (mais confiável)
    var riskLat by remember { mutableStateOf(0.0) }
    var riskLng by remember { mutableStateOf(0.0) }
    LaunchedEffect(Unit) {
        try {
            val fusedClient = LocationServices.getFusedLocationProviderClient(context)
            @Suppress("MissingPermission")
            val loc = fusedClient.lastLocation.await()
            if (loc != null) {
                riskLat = loc.latitude
                riskLng = loc.longitude
            } else {
                // No cached location — request a fresh fix (up to 10s, balanced accuracy)
                @Suppress("MissingPermission")
                val fresh = withTimeoutOrNull(10_000) {
                    val req = CurrentLocationRequest.Builder()
                        .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                        .build()
                    fusedClient.getCurrentLocation(req, null).await()
                }
                if (fresh != null) {
                    riskLat = fresh.latitude
                    riskLng = fresh.longitude
                }
            }
        } catch (_: Exception) { /* Sem permissão — RiskWidget não exibido */ }
    }

    // Tour de boas-vindas — índices calculados na mesma ordem/condições dos itens da
    // LazyColumn abaixo, para que o overlay saiba a qual item rolar em cada passo.
    val hasRiskWidget = riskLat != 0.0 && riskLng != 0.0
    val checkInHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    // "Feito hoje" fica no aparelho; serverDoneSlots recebe o que o Firestore confirmou (abaixo).
    var serverDoneSlots by remember { mutableStateOf(emptySet<String>()) }
    val checkInMorningDone = prefsRepo.getBoolean("checkin_morning_done_$today", false) ||
        "MORNING" in serverDoneSlots
    val checkInEveningDone = prefsRepo.getBoolean("checkin_evening_done_$today", false) ||
        "EVENING" in serverDoneSlots
    // Janelas do check-in em HomeRules (shared), as mesmas do iOS.
    val checkInType: String? = if (onNavigateToCheckIn != null) {
        com.afilaxy.domain.model.HomeRules.checkInTypeFor(checkInHour, checkInMorningDone, checkInEveningDone)?.name
    } else null
    // Depois de reinstalar o app, ou com o check-in feito em outro aparelho, o cartão reaparecia.
    // Confere no Firestore o check-in que o cartão pediria e, se já existe, esconde o cartão.
    LaunchedEffect(checkInType) {
        val slot = checkInType ?: return@LaunchedEffect
        val uid = authRepository.getCurrentUserId() ?: return@LaunchedEffect
        val done = checkInRepository.getTodayCheckIn(uid, CheckInType.valueOf(slot)).getOrNull() != null
        if (done) {
            prefsRepo.putBoolean("checkin_${slot.lowercase()}_done_$today", true)
            serverDoneSlots = serverDoneSlots + slot
        }
    }

    // Nunca durante um pedido ativo: a pergunta é sobre crises que já passaram.
    // postCrisisFollowUpOpen segura o card na lista depois da última resposta (a fila já
    // esvaziou), para mostrar a orientação da etapa 2.
    var postCrisisFollowUpOpen by rememberSaveable { mutableStateOf(false) }
    val showPostCrisisCard = !emergencyState.hasActiveEmergency &&
        (emergencyState.pendingPostCrisis.isNotEmpty() || postCrisisFollowUpOpen)
    val actDue = com.afilaxy.domain.model.HomeRules.isActDue(actState.latestResult?.timestamp, System.currentTimeMillis())

    var nextItemIndex = 1 // 0 = HomeWelcomeCard
    if (hasRiskWidget) nextItemIndex++
    if (showPostCrisisCard) nextItemIndex++
    val checkInItemIndex = checkInType?.let { val i = nextItemIndex; nextItemIndex++; i }
    val emergencyItemIndex = nextItemIndex.also { nextItemIndex++ }
    val helperItemIndex = nextItemIndex.also { nextItemIndex++ }

    // Atualiza durante a composição, para os alvos já existirem quando o tour começar
    coachState.updateTargets(
        listOfNotNull(
            CoachMarkTarget(
                lazyListIndex = emergencyItemIndex,
                title = "Em crise de Asma, clique em 'Solicitar Ajuda'",
                description = "Avisamos pessoas próximas que podem ajudar. Em risco de vida, " +
                    "ligue também para o SAMU (192)."
            ),
            checkInItemIndex?.let {
                CoachMarkTarget(
                    lazyListIndex = it,
                    title = "Registre como você está",
                    description = "Dois check-ins por dia, de manhã e à noite, alimentam o " +
                        "motor de risco do Afilaxy para te ajudar a prever crises."
                )
            },
            CoachMarkTarget(
                lazyListIndex = helperItemIndex,
                title = "Quer ajudar?",
                description = "Ative o 'Modo Ajudante' para receber alerta de pessoas com crise " +
                    "de Asma perto de você. Você escolhe quando ativar e desativar."
            ),
        )
    )

    // Dispara sempre que o usuário acabou de concluir login/cadastro nesta sessão
    // (PostLoginTour.pending não é persistido — ver documentação da classe).
    LaunchedEffect(Unit) {
        if (PostLoginTour.pending) {
            PostLoginTour.pending = false
            coachState.start()
        }
    }
    // Rola até o card do passo atual; reage também quando a posição dele muda porque
    // outro card (risco, pós-crise, check-in) apareceu acima durante o carregamento.
    val coachTargetIndex = coachState.targets.getOrNull(coachState.currentStep)?.lazyListIndex
    // Ao terminar o tour ("Entendi" ou "Pular"), volta ao topo: o último passo deixava a Home
    // parada no meio da lista, no Modo Ajudante.
    var tourWasActive by remember { mutableStateOf(false) }
    LaunchedEffect(coachState.isActive, coachTargetIndex) {
        if (coachState.isActive && coachTargetIndex != null) {
            tourWasActive = true
            coachState.listState.animateScrollToItem(coachTargetIndex)
        } else if (!coachState.isActive && tourWasActive) {
            tourWasActive = false
            coachState.listState.animateScrollToItem(0)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        state = coachState.listState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Posição do próprio LazyColumn na tela — não muda com o scroll, capturada uma
            // vez e combinada com layoutInfo (offset por item) pelo HomeCoachMarkOverlay para
            // localizar o alvo em tempo real, sem depender de um callback preso a um frame
            // específico da animação de scroll (ver documentação em HomeCoachMarks.kt).
            .onGloballyPositioned { coachState.listBoundsInRoot = it.boundsInRoot() },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Header — card semanal (helper toggle movido para card próprio abaixo)
        item {
            HomeWelcomeCard(
                userName = authState.user?.displayName ?: authState.user?.name ?: "Usuário",
                weeklyCount = weeklyCount,
                totalEmergencies = totalEmergencies,
                onNavigateToAct = onNavigateToAct,
                onNavigateToHealthReport = onNavigateToHealthReport,
                // Botões de log visíveis apenas em builds de debug — ocultos em produção
            )
        }

        // Widget de risco de crise — visível apenas se localização disponível.
        // Passa weeklyCount e totalEmergencies do NavGraph (fonte autoritativa via SDK nativo)
        // para evitar problemas de tipo na re-leitura do Firestore via dev.gitlive.
        if (riskLat != 0.0 && riskLng != 0.0) {
            item {
                RiskWidget(
                    latitude = riskLat,
                    longitude = riskLng,
                    crises7d = weeklyCount,
                    crises30d = totalEmergencies
                )
            }
        }

        // Acompanhamento pós-crise — card (não diálogo) para nunca bloquear o "Solicitar Ajuda".
        // O item continua na lista depois da última resposta para mostrar a orientação.
        if (showPostCrisisCard) {
            item(key = "post_crisis") {
                PostCrisisCard(
                    pending = emergencyState.pendingPostCrisis,
                    actDue = actDue,
                    onAnswer = { id, visited -> viewModel.registerPostCrisisEmergencyVisit(id, visited) },
                    onDecline = { id -> viewModel.declinePostCrisisEmergencyVisit(id) },
                    onJoinWaitlist = { id -> viewModel.registerConsultationInterest("post_crisis_card", id) },
                    onNavigateToAct = onNavigateToAct,
                    onNavigateToHealthReport = onNavigateToHealthReport,
                    onFollowUpOpen = { postCrisisFollowUpOpen = true },
                    onClose = { postCrisisFollowUpOpen = false }
                )
            }
        }

        // Check-in card — exibido apenas se houver navegação e dentro da janela horária
        // (checkInType já calculado acima, em sincronia com o índice usado pelo tour).
        if (checkInType != null && checkInItemIndex != null) {
            item {
                HomeCheckInCard(type = checkInType, onNavigate = { onNavigateToCheckIn?.invoke(checkInType) })
            }
        }

        // Botão de Emergência Principal
        item {
            HomeEmergencyButton(
                onClick = onNavigateToEmergency,
                isActive = emergencyState.hasActiveEmergency
            )
        }

        // Modo Ajudante — card separado (espelha iOS ToggleCard)
        item {
            HomeHelperModeCard(
                isHelperMode = if (isHelperPending) helperIntended else emergencyState.isHelperMode,
                onHelperModeToggle = { enable ->
                    if (isHelperPending) return@HomeHelperModeCard
                    if (enable) {
                        val consentGiven = prefsRepo.getBoolean("helper_map_consent_v1", false)
                        if (consentGiven) showHelperPermission = true
                        else showHelperConsentDialog = true
                    } else {
                        isHelperPending = true
                        helperIntended = false
                        viewModel.deactivateHelper()
                    }
                }
            )
        }

        // Lembrete do ACT — aparece se nunca foi feito, ou se o último resultado
        // tem 28+ dias (janela retrospectiva do instrumento é de 4 semanas; actDue acima).
        // Fica depois do Modo Ajudante: os índices do tour guiado vão só até ele.
        if (actDue) {
            item {
                ActReminderCard(onClick = onNavigateToAct)
            }
        }

        // Pesquisa de recomendação (NPS) — card, não diálogo: um diálogo cobria o
        // "Solicitar Ajuda". Fica abaixo do SOS e some durante um pedido ou acompanhamento.
        if (npsEligible && !emergencyState.hasActiveEmergency && !showPostCrisisCard) {
            item(key = "nps") {
                NpsCard(
                    onSubmit = { score ->
                        npsEligible = false
                        prefsRepo.putBoolean("nps_shown", true)
                        scope.launch { reviewRepo.submitNps(score) }
                    },
                    onDismiss = {
                        npsEligible = false
                        prefsRepo.putBoolean("nps_shown", true)
                    }
                )
            }
        }

        // Acesso Rápido — Autocuidado e Comunidade em dois cartões
        item {
            HomeQuickAccessSection(onNavigateToAutocuidado = onNavigateToAutocuidado)
        }

        // Suporte Rápido — SAMU 192, Protocolo de Crise, Relatório de Saúde, Meu Controle, Guia de bombinha, Farmácias 24h
        item {
            HomeSupportLinksSection(
                onNavigateToHelp = onNavigateToHelp,
                onNavigateToPharmacyMap = onNavigateToPharmacyMap,
                onNavigateToHealthReport = onNavigateToHealthReport,
                latestAct = actState.latestResult,
                onNavigateToAct = onNavigateToAct,
                onNavigateToInhalerGuide = onNavigateToInhalerGuide
            )
        }
    }

    // Ícone de logout — topo direito, padronizado com iOS.
    // FilledIconButton com fundo surface garante contraste sobre o card vermelho.
    FilledIconButton(
        onClick = { showLogoutDialog = true },
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(end = 12.dp, top = 12.dp)
            .size(40.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.error
        )
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ExitToApp,
            contentDescription = "Sair da conta",
            modifier = Modifier.size(20.dp)
        )
    }
    } // Box

    // Dialog de consentimento LGPD + divulgação proeminente de localização (Google Play policy).
    // Exibido apenas na primeira ativação do Modo Ajudante.
    if (showHelperConsentDialog) {
        AlertDialog(
            onDismissRequest = {
                showHelperConsentDialog = false
                helperIntended = emergencyState.isHelperMode
            },
            icon = { Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Uso da sua localização no Modo Ajudante") },
            text = {
                Text(
                    "O Afilaxy coletará sua localização GPS para:\n\n" +
                    "• Avisar você de pedidos de ajuda próximos, inclusive em segundo plano\n\n" +
                    "Guardamos só sua posição aproximada (±100 m), apagada quando você desliga o modo. " +
                    "Quem pede ajuda vê só seu nome e a distância aproximada, nunca sua posição. " +
                    "Sua localização nunca é vendida.\n\n" +
                    "Você pode desativar o Modo Ajudante a qualquer momento.\n\n" +
                    "Consulte nossa Política de Privacidade em afilaxy.com/privacidade."
                )
            },
            confirmButton = {
                Button(onClick = {
                    prefsRepo.putBoolean("helper_map_consent_v1", true)
                    showHelperConsentDialog = false
                    showHelperPermission = true  // próximo passo: pedir permissão de localização
                }) {
                    Text("Concordar e Continuar")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showHelperConsentDialog = false
                    helperIntended = emergencyState.isHelperMode
                }) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Após a permissão foreground ser concedida, verifica se background também pode ser pedido.
    if (showHelperPermission) {
        RequestLocationPermission(
            skipProminentDisclosure = true,
            onPermissionGranted = {
                showHelperPermission = false
                // Verifica se ACCESS_BACKGROUND_LOCATION já foi concedida ou se o Android
                // é < 10 (sem conceito de background location separado).
                val alreadyHasBackground = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_BACKGROUND_LOCATION
                    ) == PermissionChecker.PERMISSION_GRANTED
                if (alreadyHasBackground) {
                    // Já tem tudo — ativa direto
                    isHelperPending = true
                    helperIntended = true
                    viewModel.activateHelperWithLocation()
                } else {
                    // Exibe diálogo de rationale antes do pedido de background
                    showBackgroundLocationRationale = true
                }
            },
            onPermissionDenied = {
                showHelperPermission = false
                isHelperPending = false
                helperIntended = emergencyState.isHelperMode
            }
        )
    }

    // Diálogo de explicação do "Permitir sempre" antes de solicitar a permissão de background.
    if (showBackgroundLocationRationale) {
        AlertDialog(
            onDismissRequest = {
                // Usuário fechou sem decidir — ativa helper sem background
                showBackgroundLocationRationale = false
                isHelperPending = true
                helperIntended = true
                viewModel.activateHelperWithLocation()
            },
            icon = { Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Localização em segundo plano") },
            text = {
                Text(
                    "Para receber alertas de emergência mesmo quando o Afilaxy estiver fechado, " +
                    "precisamos que você selecione \"Permitir sempre\" na próxima tela.\n\n" +
                    "Sem essa permissão, o Modo Ajudante funciona apenas enquanto o app estiver aberto."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showBackgroundLocationRationale = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }
                }) {
                    Text("Entendi, Permitir")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackgroundLocationRationale = false
                    // Ativa sem background — funciona em foreground
                    isHelperPending = true
                    helperIntended = true
                    viewModel.activateHelperWithLocation()
                }) {
                    Text("Agora não")
                }
            }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("Sair da Conta", fontWeight = FontWeight.Bold) },
            text = { Text("Deseja realmente sair? Você precisará fazer login novamente.") },
            confirmButton = {
                Button(
                    onClick = { showLogoutDialog = false; onLogout() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Sair") }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Componentes privados
// ---------------------------------------------------------------------------

private const val FREQUENT_CRISES_BODY =
    "Crises frequentes indicam que a asma pode não estar controlada. Vale conversar com um " +
        "médico sobre o seu tratamento — o teste e o relatório abaixo ajudam nessa conversa."

@Composable
private fun HomeWelcomeCard(
    userName: String,
    weeklyCount: Int,
    // Total acumulado de todas as semanas — nunca zera na virada de semana.
    totalEmergencies: Int = -1,
    onNavigateToAct: () -> Unit = {},
    onNavigateToHealthReport: () -> Unit = {},
) {
    // Cor do gradiente e mensagens dependem da contagem semanal. A escala só escurece com a
    // contagem (azul → âmbar → laranja → vermelho → vermelho-escuro): mais pedidos nunca
    // podem parecer mais "leves". Espelha WeeklyStatusCard.swift.
    val (gradientColors, headline, body) = when (weeklyCount) {
        -1 -> Triple(
            listOf(BrandBlue, BrandBlueLight),
            "Carregando seu status...",
            ""
        )
        0 -> Triple(
            listOf(BrandBlue, BrandBlueLight),
            "Essa semana você não precisou de ajuda.",
            "Continue assim — cuidar-se no dia a dia faz a diferença."
        )
        1 -> Triple(
            listOf(Color(0xFFA06000), Color(0xFFBF360C)),
            "Você fez 1 pedido de ajuda esta semana.",
            "Alguém parou o que estava fazendo para te ajudar, de graça. " +
                "Que isso te inspire a cuidar de você e da sua comunidade."
        )
        2 -> Triple(
            listOf(Color(0xFFE65100), Color(0xFFBF360C)),
            "2 pedidos de ajuda esta semana.",
            "Você não está só. Se as crises estão ficando frequentes, observe o que pode " +
                "estar desencadeando e mantenha a bombinha por perto."
        )
        3 -> Triple(
            listOf(Color(0xFFC62828), Color(0xFF8E0000)),
            "Você já pediu ajuda 3 vezes esta semana.",
            FREQUENT_CRISES_BODY
        )
        else -> Triple(
            listOf(Color(0xFF8E0000), Color(0xFF3E0000)),
            "Você já pediu ajuda $weeklyCount vezes esta semana.",
            FREQUENT_CRISES_BODY
        )
    }
    // Pelo GINA, sintomas ou uso do resgate mais de 2 vezes por semana já indicam asma não
    // controlada. A partir de 3 pedidos, o card troca o acolhimento por um alerta com ação.
    val showControlAlert = weeklyCount >= 3

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                brush = Brush.linearGradient(colors = gradientColors),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(20.dp)
    ) {
        Column {
            Text(
                text = "Olá, $userName!",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )

            // Status semanal
            if (weeklyCount == -1) {
                // Skeleton placeholder enquanto carrega
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(14.dp)
                        .background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                )
            } else {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp)
                )
                if (body.isNotEmpty()) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                // Pill de contagem — mostra total acumulado + contexto semanal
                if (weeklyCount >= 0) {
                    val total = if (totalEmergencies >= 0) totalEmergencies else weeklyCount
                    val pillText = when {
                        total == 0 -> "nenhum pedido ainda"
                        total == 1 && weeklyCount == 1 -> "1 pedido · 1 esta semana"
                        total == 1 -> "1 pedido no total"
                        weeklyCount > 0 -> "$total no total · $weeklyCount esta semana"
                        else -> "$total no total"
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.padding(top = 10.dp)
                    ) {
                        Text(
                            text = pillText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
                if (showControlAlert) {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onNavigateToAct,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = gradientColors.last()
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Fazer o Teste de Controle da Asma", fontWeight = FontWeight.SemiBold) }
                        OutlinedButton(
                            onClick = onNavigateToHealthReport,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Gerar relatório para o médico") }
                    }
                }
            }

        }
    }
}

@Composable
private fun HomeCheckInCard(type: String, onNavigate: () -> Unit) {
    val isMorning = type == "MORNING"
    val title = if (isMorning) "Check-in Matinal" else "Check-in Noturno"
    // Mesma pergunta que abre cada formulário (o matinal pergunta sobre humor, energia e sono).
    val subtitle = if (isMorning) "Como foi sua noite e manhã?" else "Como foi seu dia?"
    Surface(
        onClick = onNavigate,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HomeIconBox(
                icon = if (isMorning) Icons.Default.WbSunny else Icons.Default.Bedtime,
                background = MaterialTheme.colorScheme.surface
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            }
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Text(
                    text = "Responder",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** Ícone dentro de um quadrado arredondado, como nos cartões da Home do iOS. */
@Composable
private fun HomeIconBox(icon: ImageVector, background: Color, tint: Color = MaterialTheme.colorScheme.primary) {
    Surface(shape = RoundedCornerShape(12.dp), color = background, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ActReminderCard(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(Icons.Default.Checklist, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text("Teste de Controle da Asma (ACT)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("Avalie como sua asma esteve nas últimas 4 semanas", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HomeEmergencyButton(
    onClick: () -> Unit,
    isActive: Boolean
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp),
        colors = ButtonDefaults.buttonColors(
            // Vermelho quando sem emergência ativa (chama atenção para solicitar ajuda)
            // Azul primary quando emergência ativa (indica estado, não urgência para clicar)
            // Cores fixas: o texto é branco, e no tema escuro primary/error são tons claros.
            containerColor = if (isActive) com.afilaxy.app.ui.theme.PrimaryLight
                             else com.afilaxy.app.ui.theme.ErrorLight
        ),
        shape = RoundedCornerShape(16.dp),
        // Sem elevação: a sombra padrão do Material (mais forte embaixo/à direita) fazia o
        // recorte do tour de boas-vindas (HomeCoachMarkOverlay) parecer descentralizado — a
        // sombra vazava para fora dos limites reais do botão dentro da área clara do spotlight.
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Default.Emergency,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = Color.White
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = if (isActive) "Emergência Ativa" else "Solicitar Ajuda",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Modo Ajudante — card separado
// ---------------------------------------------------------------------------

@Composable
private fun HomeHelperModeCard(
    isHelperMode: Boolean,
    onHelperModeToggle: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                // Azul, não vermelho: vermelho fica reservado para emergência e alertas.
                HomeIconBox(
                    icon = Icons.Default.Favorite,
                    background = MaterialTheme.colorScheme.primaryContainer,
                    tint = if (isHelperMode) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column {
                    Text(
                        text = "Modo Ajudante",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (isHelperMode) "Você está disponível para ajudar"
                               else "Ative para receber pedidos de ajuda",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = isHelperMode,
                onCheckedChange = onHelperModeToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    }
}



// ---------------------------------------------------------------------------
// WhatsApp — grupo da comunidade
// ---------------------------------------------------------------------------

// Azul da marca (#00628F) e o tom seguinte do degradê, iguais aos do iOS (afiGradientStart/End).
private val BrandBlue = Color(0xFF00628F)
private val BrandBlueLight = Color(0xFF007CB4)

private const val WHATSAPP_GROUP_URL = "https://chat.whatsapp.com/BmSp54ER4hHBeow0KYCedL"

private fun openWhatsAppGroup(context: android.content.Context) {
    val uri = Uri.parse(WHATSAPP_GROUP_URL)
    val intent = Intent(Intent.ACTION_VIEW, uri)
    context.startActivity(intent)
}

// ---------------------------------------------------------------------------
// Acesso Rápido — Autocuidado e Comunidade
// ---------------------------------------------------------------------------

@Composable
private fun HomeSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun HomeQuickAccessSection(onNavigateToAutocuidado: () -> Unit) {
    val context = LocalContext.current
    Column {
        HomeSectionTitle("Acesso Rápido")
        // IntrinsicSize.Min + fillMaxHeight: os dois cartões ficam com a mesma altura
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.height(IntrinsicSize.Min)
        ) {
            HomeQuickAccessCard(
                title = "Autocuidado",
                subtitle = "Saúde e bem-estar",
                icon = Icons.Default.SelfImprovement,
                onClick = onNavigateToAutocuidado,
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            HomeQuickAccessCard(
                title = "Comunidade",
                subtitle = "Grupo no WhatsApp",
                icon = Icons.Default.Groups,
                onClick = { openWhatsAppGroup(context) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
    }
}

@Composable
private fun HomeQuickAccessCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeIconBox(icon = icon, background = MaterialTheme.colorScheme.primaryContainer)
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Suporte Rápido — SAMU 192, Protocolo de Crise, Relatório de Saúde, Meu Controle, Guia de bombinha, Farmácias 24h
// ---------------------------------------------------------------------------

@Composable
private fun HomeSupportLinksSection(
    onNavigateToHelp: () -> Unit,
    onNavigateToPharmacyMap: () -> Unit,
    onNavigateToHealthReport: () -> Unit,
    latestAct: com.afilaxy.domain.model.AsthmaControlTestResult?,
    onNavigateToAct: () -> Unit,
    onNavigateToInhalerGuide: () -> Unit
) {
    val context = LocalContext.current
    // Ícones no azul da marca; só o SAMU fica vermelho (emergência).
    val iconColor = MaterialTheme.colorScheme.primary
    Column {
        HomeSectionTitle("Suporte Rápido")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                HomeSupportLinkRow(
                    title = "SAMU 192",
                    subtitle = "Emergência médica",
                    icon = Icons.Default.Phone,
                    color = MaterialTheme.colorScheme.error
                ) {
                    val uri = Uri.parse("tel:192")
                    context.startActivity(Intent(Intent.ACTION_DIAL, uri))
                }
                HorizontalDivider()
                HomeSupportLinkRow(
                    title = "Protocolo de Crise",
                    subtitle = "Passos para emergência",
                    icon = Icons.AutoMirrored.Filled.List,
                    color = iconColor,
                    onClick = onNavigateToHelp
                )
                HorizontalDivider()
                HomeSupportLinkRow(
                    title = "Relatório de Saúde",
                    subtitle = "Compartilhar com seu médico",
                    icon = Icons.Default.Description,
                    color = iconColor,
                    onClick = onNavigateToHealthReport
                )
                HorizontalDivider()
                // Meu Controle — último ACT e histórico. Abre a tela do ACT, que avisa
                // antes de refazer com menos de 28 dias (janela de 4 semanas do teste).
                HomeSupportLinkRow(
                    title = "Meu Controle",
                    subtitle = latestAct?.let { act ->
                        val days = ((System.currentTimeMillis() - act.timestamp) / (24L * 60 * 60 * 1000)).toInt().coerceAtLeast(0)
                        val whenText = when (days) { 0 -> "hoje"; 1 -> "ontem"; else -> "há $days dias" }
                        "ACT: ${act.score} pontos · ${act.level.label} · $whenText"
                    } ?: "Teste de Controle da Asma",
                    icon = Icons.Default.Assessment,
                    color = iconColor,
                    onClick = onNavigateToAct
                )
                HorizontalDivider()
                // Guia do LEDAR/UFAL: só link + crédito de autoria (ver InhalerGuideScreen.kt)
                HomeSupportLinkRow(
                    title = "Como usar sua bombinha",
                    subtitle = "Guia de dispositivos inalatórios (LEDAR/UFAL)",
                    icon = Icons.Default.Air,
                    color = iconColor,
                    onClick = onNavigateToInhalerGuide
                )
                HorizontalDivider()
                HomeSupportLinkRow(
                    title = "Farmácias 24h",
                    subtitle = "Encontre medicamentos",
                    icon = Icons.Default.LocalPharmacy,
                    color = iconColor
                ) {
                    onNavigateToPharmacyMap()
                }
            }
        }
    }
}

@Composable
private fun HomeSupportLinkRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color,
            modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(imageVector = Icons.Default.ChevronRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

// ── NPS Card ──────────────────────────────────────────────────────────────────

@Composable
private fun NpsCard(
    onSubmit: (score: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(-1) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Você recomendaria o Afilaxy?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 0..5) NpsScoreButton(i, selected) { selected = i }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 6..10) NpsScoreButton(i, selected) { selected = i }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0 = pouco provável", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("10 = com certeza", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("Agora não") }
                Button(onClick = { onSubmit(selected) }, enabled = selected >= 0) { Text("Enviar") }
            }
        }
    }
}

// Todas as notas com a mesma cor: colorir por faixa (detrator/neutro/promotor) revela a
// classificação do NPS e puxa a resposta.
@Composable
private fun NpsScoreButton(score: Int, selected: Int, onSelect: () -> Unit) {
    val isSelected = score == selected
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = score.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
            )
        }
    }
}
