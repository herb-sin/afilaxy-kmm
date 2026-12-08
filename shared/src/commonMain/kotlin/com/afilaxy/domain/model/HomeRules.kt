package com.afilaxy.domain.model

/**
 * Regras de exibição da Home, usadas por Android (HomeScreenNew) e iOS (HomeView).
 * Antes cada plataforma tinha a sua cópia — a janela do check-in, por exemplo, já divergiu.
 */
object HomeRules {

    /** Manhã começa às 5h: de madrugada a resposta ocuparia o check-in do dia. */
    const val MORNING_START_HOUR = 5

    /** Fim (exclusivo) da janela do check-in matinal. */
    const val MORNING_END_HOUR = 14

    /** Início da janela do check-in noturno (vai até o fim do dia). */
    const val EVENING_START_HOUR = 18

    /** Espera da pesquisa de recomendação: após o 1º pedido de ajuda e após o último. */
    const val NPS_WAIT_MS: Long = 7L * 24 * 60 * 60 * 1000

    /** Check-in a oferecer na Home nesta hora, ou null fora das janelas / já respondido. */
    fun checkInTypeFor(hour: Int, morningDone: Boolean, eveningDone: Boolean): CheckInType? = when {
        hour in MORNING_START_HOUR until MORNING_END_HOUR && !morningDone -> CheckInType.MORNING
        hour >= EVENING_START_HOUR && !eveningDone -> CheckInType.EVENING
        else -> null
    }

    /** ACT nunca feito ou com 28+ dias (janela retrospectiva de 4 semanas do instrumento). */
    fun isActDue(lastActTimestamp: Long?, nowMs: Long): Boolean =
        lastActTimestamp == null || nowMs - lastActTimestamp >= PostCrisisFollowUp.ACT_VALIDITY_MS

    /**
     * Pesquisa de recomendação: uma vez, 7 dias após o primeiro pedido de ajuda e nunca nos
     * 7 dias seguintes a um pedido (perguntar logo depois de uma crise é insensível e distorce
     * a nota). Sem registro do último pedido, vale o primeiro.
     */
    fun isNpsEligible(nowMs: Long, firstEmergencyAt: Long?, lastEmergencyAt: Long?, alreadyShown: Boolean): Boolean {
        if (alreadyShown || firstEmergencyAt == null) return false
        val last = lastEmergencyAt ?: firstEmergencyAt
        return nowMs - firstEmergencyAt >= NPS_WAIT_MS && nowMs - last >= NPS_WAIT_MS
    }
}
