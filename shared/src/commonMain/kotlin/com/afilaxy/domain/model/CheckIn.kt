package com.afilaxy.domain.model

import kotlinx.serialization.Serializable

/** Respostas possíveis para CheckInResponse.dailyMedication. */
object DailyMedication {
    const val TAKEN = "taken"       // "Sim"
    const val MISSED = "missed"     // "Não"
    const val NOT_USED = "not_used" // "Não uso remédio diário"
}

/** Tipos de check-in disponíveis. */
enum class CheckInType { MORNING, EVENING }

/**
 * Resposta de um check-in — gravada no Firestore para análise de bem-estar.
 * Campos de bem-estar e contexto ambiental capturados no momento da resposta.
 */
@Serializable
data class CheckInResponse(
    val id: String = "",
    val userId: String,
    val type: String,                  // CheckInType.name
    val timestamp: Long,

    // ── Bem-estar matinal (humor, energia) ────────────────────────────────
    val morningMoodGood: Boolean? = null,   // "Me sinto bem esta manhã"
    val morningEnergyGood: Boolean? = null, // "Estou com boa energia"

    // ── Bem-estar noturno (autocuidado) ───────────────────────────────────
    val selfCareGood: Boolean? = null, // "Me cuidei bem hoje"

    // Autorrelato — quantas vezes usou a bombinha de resgate no dia (só no check-in noturno,
    // que olha para o dia inteiro já vivido). Usado pelo motor de risco para aproximar o
    // critério da GINA de uso de resgate >2x/semana. Null = pergunta não respondida/não exibida.
    val rescueInhalerUses: Int? = null,

    // Autorrelato opcional (check-in noturno, formVersion >= 5) — "Tomei hoje os remédios que
    // uso todos os dias?": DailyMedication.TAKEN / MISSED / NOT_USED, ou null se não respondeu.
    // Aproxima a adesão ao tratamento de manutenção sem mencionar asma na pergunta.
    val dailyMedication: String? = null,

    // ── Sinais adicionais de bem-estar, usados pelo motor de risco para aproximar outros
    // critérios do Controle da GINA (despertar noturno, sintomas diurnos, limitação de
    // atividades). Perguntas genéricas de bem-estar na UI — nunca mencionam asma/sintomas.
    val nighttimeAwakening: Boolean? = null,   // matinal: "Meu sono foi tranquilo, sem interrupções?"
    val daytimeBreathingEase: Boolean? = null, // noturno: "Respirei com facilidade ao longo do dia?"
    val activityAsPlanned: Boolean? = null,    // noturno: "Consegui fazer tudo que tinha planejado hoje?"

    // ── Contexto ambiental capturado automaticamente ───────────────────────
    val riskScore: Int? = null,
    val aqi: Int? = null,
    val temperature: Float? = null,
    val humidity: Float? = null,

    // ── Contexto temporal ─────────────────────────────────────────────────
    val hourOfDay: Int? = null,
    val dayOfWeek: Int? = null,           // 1=seg, 7=dom
    val monthOfYear: Int? = null
)
