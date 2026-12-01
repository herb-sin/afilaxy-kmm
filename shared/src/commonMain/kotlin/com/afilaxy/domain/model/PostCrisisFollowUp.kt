package com.afilaxy.domain.model

/**
 * Pedido de ajuda que ainda espera a resposta do acompanhamento pós-crise
 * ("precisou de pronto-socorro/UPA ou de internação?").
 *
 * A pendência vem do próprio documento em emergency_requests (sem
 * emergencyVisitAnsweredAt), e não de uma chave local no aparelho: assim todos os
 * pedidos da janela são perguntados, não só o último, e a resposta vale em
 * qualquer aparelho em que a pessoa entrar.
 */
data class PendingPostCrisis(
    val emergencyId: String,
    val requestedAt: Long
)

object PostCrisisFollowUp {
    /** Espera depois do pedido antes de perguntar (a crise precisa ter passado). */
    const val MIN_DELAY_MS: Long = 60L * 60 * 1000

    /** Depois disso a lembrança fica imprecisa e a pergunta deixa de aparecer. */
    const val MAX_AGE_MS: Long = 48L * 60 * 60 * 1000

    /** Prazo de revisão do Teste de Controle da Asma (janela de 4 semanas do instrumento). */
    const val ACT_VALIDITY_MS: Long = 28L * 24 * 60 * 60 * 1000

    /**
     * Seleciona, dos pedidos do usuário, os que estão na janela e sem resposta,
     * do mais recente para o mais antigo.
     *
     * @param requests pares (emergencyId, timestamp do pedido, já respondido?)
     */
    fun selectPending(
        requests: List<Triple<String, Long, Boolean>>,
        nowMs: Long
    ): List<PendingPostCrisis> = requests
        .filter { (_, requestedAt, answered) ->
            val elapsed = nowMs - requestedAt
            !answered && requestedAt > 0 && elapsed >= MIN_DELAY_MS && elapsed <= MAX_AGE_MS
        }
        .map { (id, requestedAt, _) -> PendingPostCrisis(id, requestedAt) }
        .sortedByDescending { it.requestedAt }
}
