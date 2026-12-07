package com.afilaxy.domain.model

const val EMERGENCY_TIMEOUT_MS = 180_000L // 3 minutes — used in ViewModel and Repository

/**
 * Prazo para o servidor confirmar a criação de um pedido de ajuda. Sem confirmação, o
 * pedido é dado como não enviado: a tela orienta a ligar para o 192 e o pedido que ficou
 * na fila local do Firestore é cancelado (ver EmergencyRepositoryImpl.createEmergency).
 * Cobre as novas tentativas por timing do App Check (3 s + 5 s) com folga.
 */
const val EMERGENCY_CREATE_TIMEOUT_MS = 15_000L

/** Pedido de ajuda não confirmado pelo servidor dentro de [EMERGENCY_CREATE_TIMEOUT_MS]. */
class EmergencyOfflineException :
    Exception("Sem conexão. Seu pedido de ajuda não foi enviado.")
