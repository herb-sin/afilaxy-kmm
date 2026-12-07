package com.afilaxy.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.afilaxy.app.R
import com.afilaxy.app.ui.components.RequestLocationPermission
import com.afilaxy.presentation.emergency.EmergencyViewModel
import com.afilaxy.util.FileLogger
import org.koin.androidx.compose.koinViewModel

/**
 * Tela de Emergência
 * Exibe lista de helpers próximos e permite criar emergência
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyScreen(
    onNavigateBack: () -> Unit,
    onNavigateToRequest: (String) -> Unit,
    viewModel: EmergencyViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var showLocationPermission by remember { mutableStateOf(false) }
    // Guarda local (não no ViewModel) — evita disparar onNavigateToRequest mais de uma vez
    // durante recomposições desta MESMA visita à tela. Ao contrário do antigo guard no
    // ViewModel (Set persistente, só limpo no logout), este reseta sempre que o usuário
    // reentra na tela — corrige o bug onde voltar da tela de detalhes e tocar em
    // "Emergência Ativa" de novo caía numa tela em branco (o auto-redirect ficava travado
    // para sempre para aquele emergencyId, mesmo a emergência continuando ativa).
    val navigatedIds = remember { mutableSetOf<String>() }

    // Navegar para EmergencyRequestScreen após criar emergência
    LaunchedEffect(Unit) {
        // Desbloqueio defensivo: reseta isLoading se estava travado de um accept anterior
        viewModel.resetStuckLoading()
    }

    LaunchedEffect(state.emergencyId, state.hasActiveEmergency, state.isRequester) {
        val id = state.emergencyId
        FileLogger.log(
            "DEBUG", "EmergencyScreen",
            "hasActive=${state.hasActiveEmergency} isRequester=${state.isRequester} isLoading=${state.isLoading} emergencyId=$id"
        )
        if (id != null && state.hasActiveEmergency && state.isRequester
            && id !in navigatedIds) {
            navigatedIds.add(id)
            onNavigateToRequest(id)
        }
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.emergency_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            if (!state.hasActiveEmergency) {
                Button(
                    onClick = {
                        if (!state.isCreatingEmergency && !state.hasActiveEmergency) {
                            showLocationPermission = true
                        }
                    },
                    enabled = !state.isLoading && !state.isCreatingEmergency,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    // Durante a criação o botão só ficava desabilitado, sem indicação nenhuma —
                    // sem conexão, parecia que o toque não tinha feito nada.
                    if (state.isLoading || state.isCreatingEmergency) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onError
                        )
                        if (state.isCreatingEmergency) {
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Enviando pedido…", style = MaterialTheme.typography.titleMedium)
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.emergency_create),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(12.dp))
            }

            // SAMU sempre ao alcance: ligar não depende de internet. Antes o botão só aparecia
            // na tela seguinte, depois que o pedido era criado.
            OutlinedButton(
                onClick = { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:192"))) },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ligar SAMU 192", style = MaterialTheme.typography.titleMedium)
            }

            if (state.creationOffline) {
                Spacer(modifier = Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Sem conexão: seu pedido de ajuda não foi enviado",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "Se estiver em crise, ligue 192 agora. Quando a internet voltar, você pode pedir ajuda de novo.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            } else if (state.error != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = state.error ?: "",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            
            if (showLocationPermission) {
                RequestLocationPermission(
                    requiresBackground = false,
                    onPermissionGranted = {
                        showLocationPermission = false
                        viewModel.onCreateEmergency()
                    },
                    onPermissionDenied = {
                        showLocationPermission = false
                        Toast.makeText(
                            context,
                            "Permissão de localização necessária para criar uma emergência.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
        }
    }
}

