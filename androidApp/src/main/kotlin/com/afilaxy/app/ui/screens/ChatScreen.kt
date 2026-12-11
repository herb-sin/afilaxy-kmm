package com.afilaxy.app.ui.screens

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.WindowManager
import com.afilaxy.app.R
import com.afilaxy.domain.model.ChatMessage
import com.afilaxy.presentation.chat.ChatViewModel
import com.afilaxy.presentation.emergency.EmergencyViewModel
import com.afilaxy.util.FileLogger
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Tela de Chat
 * Comunicação em tempo real entre solicitante e helper
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    emergencyId: String,
    onNavigateBack: () -> Unit,
    onNavigateBackResolved: () -> Unit = onNavigateBack,
    viewModel: ChatViewModel = koinViewModel { parametersOf(emergencyId) },
    emergencyViewModel: EmergencyViewModel? = null
) {
    val state by viewModel.state.collectAsState()
    val listState = rememberLazyListState()
    var messageText by remember { mutableStateOf("") }
    var showResolveDialog by remember { mutableStateOf(false) }
    var showRatingDialog by remember { mutableStateOf(false) }
    var samuCalled by remember { mutableStateOf(false) }
    // Cartão SOS: tela cheia para ser mostrado a alguém próximo que
    // possa ligar ao SAMU 192 em nome do usuário em crise.
    var showSamuCard by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Erros do chat (ex.: localização indisponível) aparecem uma vez e somem
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    // Localização no chat: pede só a permissão de uso em primeiro plano, se ainda não houver
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) viewModel.shareLocation()
    }
    fun onShareLocationClick() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.shareLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    val reviewedId = state.reviewedId
    val isRequester = state.isRequester
    val resolvedByOther = state.isResolvedByOther
    val isResolved = resolvedByOther
    val resolvedBannerText = when {
        resolvedByOther -> "✅ Emergência encerrada pela outra parte"
        else -> "✅ Emergência encerrada — chat bloqueado"
    }

    // ADJUST_RESIZE + imePadding: quando o teclado abre, o conteúdo encolhe
    // de baixo para cima — o LazyColumn de mensagens fica visível acima do input,
    // e o input fica fixo logo acima do teclado. Melhor UX que ADJUST_PAN.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as? android.app.Activity)?.window
        val original = window?.attributes?.softInputMode
        @Suppress("DEPRECATION")
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose {
            original?.let { window.setSoftInputMode(it) }
        }
    }

    // Bloqueia back press — se emergência já encerrada pela outra parte, limpa estado e vai à home
    BackHandler {
        if (isResolved) onNavigateBackResolved()
        else showResolveDialog = true
    }

    LaunchedEffect(Unit) {
        FileLogger.log("INFO", "ChatScreen", "opened emergencyId=$emergencyId")
    }
    LaunchedEffect(state.messages.size) {
        FileLogger.log("DEBUG", "ChatScreen", "messages count=${state.messages.size} currentUserId=${state.currentUserId}")
        // Scroll para o Último item (mais recente) — lista está em ordem ascendente de timestamp
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }
    
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_title)) },
                navigationIcon = {
                    IconButton(onClick = {
                        // Se a outra parte já encerrou, limpa estado e vai direto à home
                        if (resolvedByOther) onNavigateBackResolved()
                        else showResolveDialog = true
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // Botão SAMU — só visível para o requester (quem está em crise)
                    if (!isResolved && isRequester && !samuCalled) {
                        TextButton(onClick = {
                            viewModel.onSamuCalled()
                            samuCalled = true
                            showSamuCard = true
                        }) {
                            Text("🚑 SAMU", color = MaterialTheme.colorScheme.error)
                        }
                    } else if (isRequester && samuCalled) {
                        TextButton(onClick = { showSamuCard = true }) {
                            Text("🚑 SAMU", color = MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
                        }
                    }
                    if (!resolvedByOther) {
                        TextButton(onClick = { showResolveDialog = true }) {
                            Text("Resolver", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()  // encolhe o conteúdo quando o teclado abre
        ) {
            // Área de mensagens — ocupa todo espaço restante acima do input
            Box(modifier = Modifier.weight(1f)) {
                if (state.messages.isEmpty()) {
                    // Estado vazio
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.chat_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    // Lista de mensagens em ordem cronológica (mais antiga no topo, mais recente em baixo)
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = state.messages,
                            key = { it.id }
                        ) { message ->
                            MessageBubble(
                                message = message,
                                currentUserId = state.currentUserId,
                                onOpenMap = { lat, lon -> openLocationInMaps(context, lat, lon) }
                            )
                        }
                    }
                }
                
                // Indicador de carregamento
                if (state.isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                    )
                }
            }

            // Banner de emergência encerrada
            if (isResolved) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = resolvedBannerText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        // Quando a outra parte encerrou: botão direto sem "Continuar no Chat"
                        if (resolvedByOther) {
                            TextButton(onClick = { onNavigateBackResolved() }) {
                                Text("Encerrar")
                            }
                        }
                    }
                }
            }

            Surface(shadowElevation = 8.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Compartilhar a localização atual, por decisão de quem está no chat
                    IconButton(
                        onClick = { onShareLocationClick() },
                        enabled = !isResolved && !state.isSharingLocation
                    ) {
                        if (state.isSharingLocation) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Filled.LocationOn,
                                contentDescription = "Compartilhar minha localização",
                                tint = if (!isResolved) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = messageText,
                        onValueChange = { if (!isResolved) messageText = it },
                        placeholder = {
                            Text(if (isResolved) "Emergência encerrada"
                                 else stringResource(R.string.chat_type_message))
                        },
                        enabled = !isResolved,
                        modifier = Modifier.weight(1f),
                        maxLines = 3
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = {
                            if (messageText.isNotBlank() && !isResolved) {
                                viewModel.sendMessage(messageText)
                                messageText = ""
                            }
                        },
                        enabled = messageText.isNotBlank() && !isResolved
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.chat_send),
                            tint = if (messageText.isNotBlank() && !isResolved)
                                MaterialTheme.colorScheme.primary
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
    
    if (showResolveDialog) {
        AlertDialog(
            onDismissRequest = { showResolveDialog = false },
            title = { Text("Encerrar Emergência") },
            text = { Text("A outra parte será avisada que a emergência foi encerrada.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResolveDialog = false
                        emergencyViewModel?.onResolveEmergency()
                        // Mostra avaliação se soubermos quem avaliar
                        if (reviewedId != null) showRatingDialog = true
                        else onNavigateBack()
                    }
                ) {
                    Text("Resolver")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResolveDialog = false }) {
                    Text("Continuar no Chat")
                }
            }
        )
    }

    if (showRatingDialog) {
        RatingDialog(
            onSubmit = { rating, comment ->
                showRatingDialog = false
                viewModel.submitReview(rating, comment)
                onNavigateBack()
            },
            onSkip = {
                showRatingDialog = false
                onNavigateBack()
            }
        )
    }

    // Cartão SOS — Dialog tela cheia de alto contraste para ser mostrado a um bystander
    if (showSamuCard) {
        SamuCardDialog(onDismiss = { showSamuCard = false })
    }
}

/** Abre a localização no app de mapas; sem app que trate geo:, cai no Google Maps pelo navegador. */
private fun openLocationInMaps(context: Context, latitude: Double, longitude: Double) {
    val geo = Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, geo))
    } catch (e: ActivityNotFoundException) {
        FileLogger.log("WARN", "ChatScreen", "sem app para geo:, abrindo no navegador (${e.message})")
        val web = Uri.parse("https://www.google.com/maps/search/?api=1&query=$latitude,$longitude")
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, web))
        } catch (e2: ActivityNotFoundException) {
            FileLogger.log("ERROR", "ChatScreen", "nenhum app abre o mapa: ${e2.message}")
        }
    }
}

// Mensagens de sistema são exibidas centralizadas — senderId == "system"
@Composable
private fun MessageBubble(
    message: ChatMessage,
    currentUserId: String?,
    onOpenMap: (Double, Double) -> Unit = { _, _ -> }
) {
    val isSystem = message.senderId == "system"
    if (isSystem) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = message.message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
        return
    }
    val isCurrentUser = message.senderId == currentUserId
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isCurrentUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isCurrentUser) 16.dp else 4.dp,
                bottomEnd = if (isCurrentUser) 4.dp else 16.dp
            ),
            color = if (isCurrentUser) 
                MaterialTheme.colorScheme.primaryContainer 
            else 
                MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Column(
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = message.senderName,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrentUser)
                        MaterialTheme.colorScheme.onPrimaryContainer
                    else
                        MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isCurrentUser)
                        MaterialTheme.colorScheme.onPrimaryContainer
                    else
                        MaterialTheme.colorScheme.onSecondaryContainer
                )
                if (message.isLocation) {
                    val lat = message.latitude
                    val lon = message.longitude
                    if (lat != null && lon != null) {
                        TextButton(
                            onClick = { onOpenMap(lat, lon) },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                        ) {
                            Text("Abrir no mapa")
                        }
                    } else {
                        // O servidor apaga as coordenadas quando a emergência encerra
                        Text(
                            text = "Disponível só durante a emergência",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// ── RatingDialog ──────────────────────────────────────────────────────────────

@Composable
private fun RatingDialog(
    onSubmit: (rating: Int, comment: String?) -> Unit,
    onSkip: () -> Unit
) {
    var selectedRating by remember { mutableStateOf(0) }
    var comment by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text("Como foi o atendimento?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Avalie a pessoa que te ajudou nesta emergência.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Estrelas
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 1..5) {
                        Text(
                            text = if (i <= selectedRating) "⭐" else "☆",
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.clickable { selectedRating = i }
                        )
                    }
                }
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    placeholder = { Text("Comentário opcional") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSubmit(
                        selectedRating.coerceAtLeast(1),
                        comment.trim().ifEmpty { null }
                    )
                }
            ) { Text("Enviar e Encerrar") }
        },
        dismissButton = {
            TextButton(onClick = onSkip) { Text("Pular") }
        }
    )
}

/**
 * Cartão SOS — Dialog tela cheia de alto contraste.
 * Projetado para ser MOSTRADO A ALGUÉM PRÓXIMO que possa ligar ao SAMU 192
 * em nome do usuário em crise de asma, que pode não conseguir falar.
 */
@Composable
private fun SamuCardDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1f, targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ), label = "scale"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFFB71C1C), Color(0xFF7B0000))
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .size(320.dp)
                    .align(Alignment.TopCenter)
                    .offset(y = (-60).dp)
                    .graphicsLayer(scaleX = scale, scaleY = scale)
                    .background(Color.White.copy(alpha = 0.05f), CircleShape)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(top = 48.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = "🆘", fontSize = 72.sp,
                    modifier = Modifier.graphicsLayer(scaleX = scale, scaleY = scale))
                Spacer(Modifier.height(20.dp))
                Text("PRECISO DE\nAJUDA IMEDIATA",
                    fontSize = 32.sp, fontWeight = FontWeight.Black,
                    color = Color.White, textAlign = TextAlign.Center, lineHeight = 38.sp)
                Spacer(Modifier.height(16.dp))
                Text("Estou com uma crise de Asma. Não consigo respirar direito e preciso de socorro. Por favor, ligue 192!",
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center, lineHeight = 25.sp)
                Spacer(Modifier.height(28.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(24.dp))
                Text("Por favor:", fontSize = 17.sp,
                    color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("192", fontSize = 80.sp, fontWeight = FontWeight.Black,
                    color = Color.White, textAlign = TextAlign.Center)
                Text("SAMU — ligue do SEU celular",
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "⚠️ Deixe este celular com a vítima — ela está trocando mensagens com quem vem ajudá-la.",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.88f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                Spacer(Modifier.height(24.dp))
                Surface(color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Quando atender, diga:", fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f))
                        listOf(
                            "Endereço completo, com ponto de referência, Cidade;",
                            "Nome, idade aproximada e sexo da vítima;",
                            "Crise de Asma e perigos adicionais;"
                        ).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("•", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                                Text(line, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                // Botão de discagem removido: o bystander deve ligar do SEU CELULAR,
                // mantendo o celular da vítima livre para continuar no chat com o helper.
                TextButton(onClick = onDismiss) {
                    Text("Fechar cartão", fontSize = 13.sp, color = Color.White.copy(alpha = 0.45f))
                }
            }
        }
    }
}
