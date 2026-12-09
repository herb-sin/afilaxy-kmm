package com.afilaxy.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.afilaxy.domain.model.PendingPostCrisis
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Acompanhamento pós-crise como card na Home (substitui os dois AlertDialogs).
 *
 * Por que card e não diálogo: um diálogo modal escurece a Home e deixa o botão
 * "Solicitar Ajuda" fora de alcance; o card nunca bloqueia o SOS.
 *
 * Fluxo (espelha PostCrisisCardView.swift no iOS):
 *  1. Pergunta, um pedido por vez (mais recente primeiro): precisou de pronto-socorro/UPA
 *     ou de internação? Sim / Não / Prefiro não dizer.
 *  2. Depois do último pedido da fila, a orientação muda conforme as respostas:
 *     algum "Sim" → revisão médica em poucos dias + relatório; só "Não" → ACT (ou
 *     relatório, se o ACT está em dia). Só "Prefiro não dizer" → o card some.
 *  3. Lista de espera de especialistas parceiros, com consentimento explícito de contato.
 */
@Composable
fun PostCrisisCard(
    pending: List<PendingPostCrisis>,
    actDue: Boolean,
    onAnswer: (emergencyId: String, visited: Boolean) -> Unit,
    onDecline: (emergencyId: String) -> Unit,
    onJoinWaitlist: (emergencyId: String?) -> Unit,
    onNavigateToAct: () -> Unit,
    onNavigateToHealthReport: () -> Unit,
    /** Chamado ao entrar na etapa 2 — a Home mantém o item na lista mesmo com a fila vazia. */
    onFollowUpOpen: () -> Unit,
    onClose: () -> Unit,
) {
    var phase by rememberSaveable { mutableStateOf(PostCrisisPhase.QUESTION) }
    var anyAnswered by rememberSaveable { mutableStateOf(false) }
    var anyVisited by rememberSaveable { mutableStateOf(false) }
    var lastAnsweredId by rememberSaveable { mutableStateOf<String?>(null) }

    // Um pedido novo entrou na fila depois que o card foi fechado: recomeça o fluxo.
    val firstPendingId = pending.firstOrNull()?.emergencyId
    LaunchedEffect(firstPendingId) {
        if (firstPendingId != null && phase == PostCrisisPhase.DISMISSED) {
            phase = PostCrisisPhase.QUESTION
            anyAnswered = false
            anyVisited = false
            lastAnsweredId = null
        }
    }

    when (phase) {
        PostCrisisPhase.QUESTION -> {
            val current = pending.firstOrNull() ?: return
            QuestionContent(
                requestedAt = current.requestedAt,
                remaining = pending.size - 1,
                onAnswer = { visited ->
                    anyAnswered = true
                    anyVisited = anyVisited || visited
                    lastAnsweredId = current.emergencyId
                    if (pending.size == 1) {
                        phase = PostCrisisPhase.FOLLOW_UP
                        onFollowUpOpen()
                    }
                    onAnswer(current.emergencyId, visited)
                },
                onDecline = {
                    if (pending.size == 1) {
                        phase = if (anyAnswered) PostCrisisPhase.FOLLOW_UP else PostCrisisPhase.DISMISSED
                        if (anyAnswered) onFollowUpOpen()
                    }
                    onDecline(current.emergencyId)
                }
            )
        }
        PostCrisisPhase.FOLLOW_UP -> FollowUpContent(
            visited = anyVisited,
            actDue = actDue,
            onNavigateToAct = onNavigateToAct,
            onNavigateToHealthReport = onNavigateToHealthReport,
            onJoinWaitlist = { onJoinWaitlist(lastAnsweredId) },
            onClose = {
                phase = PostCrisisPhase.DISMISSED
                onClose()
            }
        )
        PostCrisisPhase.DISMISSED -> Unit
    }
}

private enum class PostCrisisPhase { QUESTION, FOLLOW_UP, DISMISSED }

@Composable
private fun QuestionContent(
    requestedAt: Long,
    remaining: Int,
    onAnswer: (Boolean) -> Unit,
    onDecline: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Sobre seu pedido de ajuda",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                requestLabel(requestedAt),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Depois desse pedido, você precisou de pronto-socorro/UPA ou de internação?",
                style = MaterialTheme.typography.bodyMedium
            )
            // Pergunta de pesquisa: as três opções têm o mesmo peso visual de propósito.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onAnswer(true) }, modifier = Modifier.weight(1f)) { Text("Sim") }
                OutlinedButton(onClick = { onAnswer(false) }, modifier = Modifier.weight(1f)) { Text("Não") }
            }
            OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) { Text("Prefiro não dizer") }
            if (remaining > 0) {
                Text(
                    if (remaining == 1) "Mais 1 pedido recente sem resposta"
                    else "Mais $remaining pedidos recentes sem resposta",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FollowUpContent(
    visited: Boolean,
    actDue: Boolean,
    onNavigateToAct: () -> Unit,
    onNavigateToHealthReport: () -> Unit,
    onJoinWaitlist: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (visited) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    if (visited) Icons.Default.LocalHospital else Icons.Default.Checklist,
                    contentDescription = null
                )
                Text(
                    if (visited) "Uma ida ao pronto-socorro pede revisão médica"
                    else "Que bom que não precisou de pronto-socorro",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            // O texto acompanha a ação principal: com o ACT em dia, o botão em destaque é o
            // relatório, e o texto não pode continuar pedindo o teste.
            Text(
                when {
                    visited ->
                        "Depois de uma crise que precisou de pronto-socorro ou internação, o ideal é " +
                            "passar por uma consulta de revisão nos próximos dias. Leve o seu relatório do " +
                            "Afilaxy. No SUS, comece pela sua UBS: ela pode encaminhar para pneumologia."
                    actDue ->
                        "Mesmo assim, toda crise é um sinal. O Teste de Controle da Asma mostra em " +
                            "1 minuto se o seu tratamento pode precisar de ajuste."
                    else ->
                        "Mesmo assim, toda crise é um sinal. Seu Teste de Controle da Asma está em dia: " +
                            "leve o relatório do Afilaxy na próxima consulta para o médico acompanhar suas crises."
                },
                style = MaterialTheme.typography.bodyMedium
            )

            // Ação principal: relatório para quem foi ao PS (revisão em poucos dias) ou quando o
            // ACT está em dia; senão, o ACT.
            val reportFirst = visited || !actDue
            Button(
                onClick = if (reportFirst) onNavigateToHealthReport else onNavigateToAct,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(if (reportFirst) Icons.Default.Description else Icons.Default.Checklist, contentDescription = null)
                Text(
                    if (reportFirst) "Gerar relatório para o médico" else "Fazer o Teste de Controle da Asma",
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            OutlinedButton(
                onClick = if (reportFirst) onNavigateToAct else onNavigateToHealthReport,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (reportFirst) "Fazer o Teste de Controle da Asma" else "Gerar relatório para o médico")
            }

            HorizontalDivider()
            SpecialistWaitlist(onJoinWaitlist = onJoinWaitlist)

            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("Fechar") }
        }
    }
}

@Composable
private fun SpecialistWaitlist(onJoinWaitlist: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(WaitlistStep.IDLE) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.MedicalServices, contentDescription = null)
            Text("Especialistas parceiros", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        when (step) {
            WaitlistStep.IDLE -> {
                Text(
                    "Ainda estamos formando uma rede de pneumologistas parceiros. " +
                        "Quer receber um aviso quando ela estiver disponível?",
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = { step = WaitlistStep.CONSENT }) { Text("Quero receber aviso") }
            }
            WaitlistStep.CONSENT -> {
                Text(
                    "Ao confirmar, você autoriza a equipe Afilaxy a entrar em contato pelo e-mail " +
                        "da sua conta sobre consultas com especialistas. Você pode retirar essa " +
                        "autorização quando quiser escrevendo para afilaxy@gmail.com.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        onJoinWaitlist()
                        step = WaitlistStep.DONE
                    }) { Text("Confirmar") }
                    TextButton(onClick = { step = WaitlistStep.IDLE }) { Text("Cancelar") }
                }
            }
            WaitlistStep.DONE -> Text(
                "Pronto! Vamos avisar você por e-mail quando houver especialistas parceiros.",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private enum class WaitlistStep { IDLE, CONSENT, DONE }

/** "Pedido de hoje às 07:12", "de ontem às 22:40" ou "de terça às 07:12". */
private fun requestLabel(requestedAt: Long): String {
    val locale = Locale.forLanguageTag("pt-BR")
    val time = SimpleDateFormat("HH:mm", locale).format(requestedAt)
    val req = Calendar.getInstance().apply { timeInMillis = requestedAt }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun Calendar.sameDay(o: Calendar) =
        get(Calendar.YEAR) == o.get(Calendar.YEAR) && get(Calendar.DAY_OF_YEAR) == o.get(Calendar.DAY_OF_YEAR)
    val day = when {
        req.sameDay(today) -> "hoje"
        req.sameDay(yesterday) -> "ontem"
        else -> SimpleDateFormat("EEEE", locale).format(requestedAt).substringBefore("-")
    }
    return "Pedido de $day às $time"
}
