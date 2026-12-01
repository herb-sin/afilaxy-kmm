package com.afilaxy.domain.repository

import com.afilaxy.domain.model.Emergency
import com.afilaxy.domain.model.EmergencyStatus
import com.afilaxy.domain.model.Helper
import com.afilaxy.domain.model.Location
import kotlinx.coroutines.flow.Flow

interface EmergencyRepository {
    suspend fun createEmergency(emergency: Emergency): Result<String>
    suspend fun createEmergency(latitude: Double, longitude: Double): Result<String>
    suspend fun cancelEmergency(emergencyId: String): Result<Boolean>
    suspend fun activateHelper(latitude: Double, longitude: Double): Result<Boolean>
    suspend fun deactivateHelper(): Result<Boolean>
    suspend fun acceptEmergency(emergencyId: String): Result<Boolean>
    suspend fun getActiveEmergency(): Result<String?>
    suspend fun clearUserEmergencies(): Result<Boolean>
    suspend fun isHelperActive(): Result<Boolean>
    suspend fun findNearbyHelpers(location: Location, radiusKm: Double): Result<List<Helper>>
    suspend fun updateEmergencyStatus(emergencyId: String, status: EmergencyStatus): Result<Unit>
    suspend fun finishEmergency(emergencyId: String): Result<Boolean>
    suspend fun getUserEmergencyHistory(userId: String): Result<List<com.afilaxy.domain.model.EmergencyHistory>>
    fun observeNearbyEmergencies(latitude: Double, longitude: Double, radiusKm: Double): Flow<List<Emergency>>
    fun observeEmergencyStatus(emergencyId: String): Flow<String?>
    suspend fun getEmergencyExpiresAt(emergencyId: String): Long?
    /**
     * Inscrição na lista de espera de especialistas parceiros. Só é gravada com o
     * consentimento explícito de contato (LGPD: dado de saúde, finalidade declarada na tela).
     * @param emergencyId pedido de ajuda que originou o interesse, quando houver
     */
    suspend fun registerConsultationInterest(source: String, emergencyId: String?): Result<Unit>

    /**
     * Grava no próprio pedido de ajuda se, depois dele, a pessoa precisou ir ao
     * pronto-socorro/UPA ou foi internada — critério de crise grave da GINA.
     * Respondido no acompanhamento pós-crise; só o solicitante pode gravar (firestore.rules).
     */
    suspend fun registerPostCrisisEmergencyVisit(emergencyId: String, visited: Boolean): Result<Unit>

    /**
     * Grava que a pessoa preferiu não responder (emergencyVisitDeclined) — diferencia
     * "recusou" de "nunca foi perguntado" na análise dos dados.
     */
    suspend fun declinePostCrisisEmergencyVisit(emergencyId: String): Result<Unit>

    /** Pedidos do usuário atual ainda sem resposta pós-crise, dentro da janela de 60 min a 48 h. */
    suspend fun getPendingPostCrisis(nowMs: Long): Result<List<com.afilaxy.domain.model.PendingPostCrisis>>

}
