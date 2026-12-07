package com.afilaxy.data.fake

import com.afilaxy.domain.model.EmergencyHistory
import com.afilaxy.domain.model.Emergency
import com.afilaxy.domain.model.EmergencyStatus
import com.afilaxy.domain.model.Helper
import com.afilaxy.domain.model.Location
import com.afilaxy.domain.repository.EmergencyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Fake implementation of EmergencyRepository for testing
 */
class FakeEmergencyRepository(
    private var shouldSucceed: Boolean = true,
    private var activeEmergencyId: String? = null,
    private var nearbyHelpers: List<Helper> = emptyList()
) : EmergencyRepository {

    private val statusFlow = MutableStateFlow<String?>(null)
    var createEmergencyCallCount = 0
    var cancelEmergencyCallCount = 0
    var activateHelperCallCount = 0
    var deactivateHelperCallCount = 0
    var notifyCallCount = 0

    /** Quando definido, substitui o resultado da criação (ex.: EmergencyOfflineException). */
    var createEmergencyResult: Result<String>? = null

    override suspend fun createEmergency(emergency: Emergency): Result<String> {
        createEmergencyCallCount++
        createEmergencyResult?.let { return it }
        return if (shouldSucceed) Result.success("test-emergency-id")
        else Result.failure(Exception("Erro ao criar emergência"))
    }

    override suspend fun createEmergency(latitude: Double, longitude: Double): Result<String> {
        createEmergencyCallCount++
        return if (shouldSucceed) {
            activeEmergencyId = "test-emergency-id"
            Result.success("test-emergency-id")
        } else Result.failure(Exception("Erro ao criar emergência"))
    }

    override suspend fun cancelEmergency(emergencyId: String): Result<Boolean> {
        cancelEmergencyCallCount++
        return if (shouldSucceed) {
            activeEmergencyId = null
            Result.success(true)
        } else Result.failure(Exception("Erro ao cancelar emergência"))
    }

    override suspend fun activateHelper(latitude: Double, longitude: Double): Result<Boolean> {
        activateHelperCallCount++
        return if (shouldSucceed) Result.success(true)
        else Result.failure(Exception("Erro ao ativar helper"))
    }

    override suspend fun deactivateHelper(): Result<Boolean> {
        deactivateHelperCallCount++
        return if (shouldSucceed) Result.success(true)
        else Result.failure(Exception("Erro ao desativar helper"))
    }

    override suspend fun acceptEmergency(emergencyId: String): Result<Boolean> {
        return if (shouldSucceed) Result.success(true)
        else Result.failure(Exception("Erro ao aceitar emergência"))
    }

    override suspend fun getActiveEmergency(): Result<String?> {
        return Result.success(activeEmergencyId)
    }

    override suspend fun clearUserEmergencies(): Result<Boolean> {
        return if (shouldSucceed) {
            activeEmergencyId = null
            Result.success(true)
        } else Result.failure(Exception("Erro ao limpar emergências"))
    }

    override suspend fun isHelperActive(): Result<Boolean> {
        return Result.success(false)
    }

    override suspend fun findNearbyHelpers(location: Location, radiusKm: Double): Result<List<Helper>> {
        return if (shouldSucceed) Result.success(nearbyHelpers)
        else Result.failure(Exception("Erro ao buscar helpers"))
    }

    override suspend fun updateEmergencyStatus(emergencyId: String, status: EmergencyStatus): Result<Unit> {
        statusFlow.value = status.dbValue
        return if (shouldSucceed) Result.success(Unit)
        else Result.failure(Exception("Erro ao atualizar status"))
    }

    override suspend fun finishEmergency(emergencyId: String): Result<Boolean> {
        return if (shouldSucceed) Result.success(true)
        else Result.failure(Exception("Erro ao finalizar emergência"))
    }

    override suspend fun getUserEmergencyHistory(userId: String): Result<List<EmergencyHistory>> {
        return if (shouldSucceed) Result.success(
            listOf(
                EmergencyHistory("h1", userId, "Test User", null, null, -23.5, -46.6, "resolved", 1000L),
                EmergencyHistory("h2", "other-user", "Other User", userId, "Test Helper", -23.6, -46.7, "cancelled", 2000L)
            )
        ) else Result.failure(Exception("Erro ao carregar histórico"))
    }

    override fun observeNearbyEmergencies(latitude: Double, longitude: Double, radiusKm: Double): Flow<List<Emergency>> {
        return MutableStateFlow(emptyList())
    }

    override fun observeEmergencyStatus(emergencyId: String): Flow<String?> = statusFlow

    override suspend fun getEmergencyExpiresAt(emergencyId: String): Long? = null

    var registerConsultationInterestCallCount = 0
    var lastConsultationInterestSource: String? = null
    var lastConsultationInterestEmergencyId: String? = null

    override suspend fun registerConsultationInterest(source: String, emergencyId: String?): Result<Unit> {
        registerConsultationInterestCallCount++
        lastConsultationInterestSource = source
        lastConsultationInterestEmergencyId = emergencyId
        return if (shouldSucceed) Result.success(Unit)
        else Result.failure(Exception("Erro ao registrar interesse"))
    }

    var lastPostCrisisEmergencyVisit: Pair<String, Boolean>? = null

    override suspend fun registerPostCrisisEmergencyVisit(emergencyId: String, visited: Boolean): Result<Unit> {
        lastPostCrisisEmergencyVisit = emergencyId to visited
        return if (shouldSucceed) Result.success(Unit)
        else Result.failure(Exception("Erro ao registrar ida ao pronto-socorro"))
    }

    var lastPostCrisisDeclined: String? = null

    override suspend fun declinePostCrisisEmergencyVisit(emergencyId: String): Result<Unit> {
        lastPostCrisisDeclined = emergencyId
        return if (shouldSucceed) Result.success(Unit)
        else Result.failure(Exception("Erro ao registrar recusa"))
    }

    var pendingPostCrisis: List<com.afilaxy.domain.model.PendingPostCrisis> = emptyList()

    override suspend fun getPendingPostCrisis(nowMs: Long): Result<List<com.afilaxy.domain.model.PendingPostCrisis>> =
        if (shouldSucceed) Result.success(pendingPostCrisis)
        else Result.failure(Exception("Erro ao carregar pendências"))

    // Test helpers
    fun setShouldSucceed(value: Boolean) { shouldSucceed = value }
    fun setActiveEmergencyId(id: String?) { activeEmergencyId = id }
    fun setNearbyHelpers(helpers: List<Helper>) { nearbyHelpers = helpers }
    fun emitStatus(status: String?) { statusFlow.value = status }
}
