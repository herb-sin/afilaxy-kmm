package com.afilaxy.presentation.checkin

import com.afilaxy.domain.model.CheckInResponse
import com.afilaxy.domain.model.CheckInType
import com.afilaxy.domain.model.HealthSnapshot
import com.afilaxy.domain.repository.AuthRepository
import com.afilaxy.domain.repository.CheckInRepository
import com.afilaxy.domain.repository.EnvironmentalRepository
import com.afilaxy.domain.repository.HealthRepository
import com.afilaxy.domain.repository.LocationRepository
import com.afilaxy.domain.model.getCurrentTimeMillis
import com.afilaxy.util.Logger
import com.rickclephas.kmp.observableviewmodel.ViewModel
import com.rickclephas.kmp.observableviewmodel.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

data class CheckInState(
    val type: CheckInType = CheckInType.MORNING,
    val isLoading: Boolean = false,
    // Envio em andamento. Separado de isLoading (carga inicial) para a tela manter o
    // formulário, e as respostas, enquanto grava e quando a gravação falha.
    val isSubmitting: Boolean = false,
    // Check-in salvo só no aparelho: sem conexão, o Firestore guarda a gravação e a envia
    // quando a internet volta. A tela de conclusão avisa isso.
    val savedOffline: Boolean = false,
    val isSubmitted: Boolean = false,
    val alreadyDoneToday: Boolean = false,
    val showCriticalWellbeingCard: Boolean = false,
    val error: String? = null,
    val riskScore: Int? = null,
    val aqi: Int? = null,
    val temperature: Float? = null,
    val humidity: Float? = null,
    val healthSnapshot: HealthSnapshot? = null,
    val healthAvailable: Boolean = false,
    val healthPermissionsGranted: Boolean = false
)

class CheckInViewModel(
    private val checkInRepository: CheckInRepository,
    private val authRepository: AuthRepository,
    private val healthRepository: HealthRepository,
    // Opcionais para os testes antigos; o Koin injeta os dois.
    private val environmentalRepository: EnvironmentalRepository? = null,
    private val locationRepository: LocationRepository? = null
) : ViewModel() {

    private val _state = MutableStateFlow(CheckInState())
    val state: StateFlow<CheckInState> = _state.asStateFlow()

    // Busca do risco e do clima quando a tela não os recebeu prontos (ver loadContextIfMissing).
    private var contextJob: Job? = null

    fun initialize(
        type: CheckInType,
        riskScore: Int? = null,
        aqi: Int? = null,
        temperature: Float? = null,
        humidity: Float? = null
    ) {
        val userId = authRepository.getCurrentUserId() ?: return

        viewModelScope.coroutineScope.launch {
            _state.update {
                it.copy(
                    type = type, isLoading = true,
                    riskScore = riskScore, aqi = aqi,
                    temperature = temperature, humidity = humidity
                )
            }

            val existing = checkInRepository.getTodayCheckIn(userId, type).getOrNull()
            if (existing != null) {
                _state.update { it.copy(isLoading = false, alreadyDoneToday = true) }
                return@launch
            }
            if (riskScore == null) loadContextIfMissing(userId)

            val healthAvailable = healthRepository.isAvailable()
            val hasPerms = if (healthAvailable) {
                try { healthRepository.hasPermissions() } catch (e: Exception) { false }
            } else false
            val snapshot = if (hasPerms) {
                try { healthRepository.getSnapshot(isEvening = type == CheckInType.EVENING) }
                catch (e: Exception) { null }
            } else null

            _state.update {
                it.copy(
                    isLoading = false,
                    healthAvailable = healthAvailable,
                    healthPermissionsGranted = hasPerms,
                    healthSnapshot = snapshot
                )
            }
        }
    }

    // O check-in grava o risco, o AQI e o clima do momento, que são contexto para a análise
    // dos dados. Eles vinham só da tela anterior: no Android a rota do check-in criava um
    // RiskViewModel novo, que nunca calculava nada, e todo check-in saía com os quatro campos
    // nulos (no iOS, quando a Home ainda não tinha carregado o risco). Agora, se não vieram
    // prontos, o próprio check-in calcula. Sem localização ou sem rede, seguem nulos, como antes.
    private fun loadContextIfMissing(userId: String) {
        val envRepo = environmentalRepository ?: return
        val locRepo = locationRepository ?: return
        if (!locRepo.hasLocationPermission()) return
        contextJob = viewModelScope.coroutineScope.launch {
            val score = withTimeoutOrNull(CONTEXT_TIMEOUT_MS) {
                val location = locRepo.getCurrentLocation() ?: return@withTimeoutOrNull null
                envRepo.calculateRiskScore(userId, location.latitude, location.longitude).getOrNull()
            }
            if (score == null) {
                Logger.w(TAG, "Check-in sem risco e clima: localização ou cálculo indisponível")
                return@launch
            }
            _state.update {
                it.copy(
                    riskScore = score.score, aqi = score.aqi,
                    temperature = score.temperature, humidity = score.humidity
                )
            }
        }
    }

    fun reloadHealthSnapshot() {
        val type = _state.value.type
        viewModelScope.coroutineScope.launch {
            val hasPerms = try { healthRepository.hasPermissions() } catch (e: Exception) { false }
            val snapshot = if (hasPerms) {
                try { healthRepository.getSnapshot(isEvening = type == CheckInType.EVENING) }
                catch (e: Exception) { null }
            } else null
            _state.update {
                it.copy(healthPermissionsGranted = hasPerms, healthSnapshot = snapshot)
            }
        }
    }

    fun requestHealthPermissions() {
        viewModelScope.coroutineScope.launch {
            val granted = try { healthRepository.requestPermissions() } catch (e: Exception) { false }
            if (granted) reloadHealthSnapshot()
        }
    }

    fun dismissCriticalCard() {
        _state.update { it.copy(showCriticalWellbeingCard = false) }
    }

    fun submitMorningCheckIn(
        morningMoodGood: Boolean,
        morningEnergyGood: Boolean,
        nighttimeAwakening: Boolean
    ) {
        val critical = !nighttimeAwakening && !morningMoodGood && !morningEnergyGood
        submit(critical) { userId, now ->
            CheckInResponse(
                userId = userId,
                type = CheckInType.MORNING.name,
                timestamp = getCurrentTimeMillis(),
                morningMoodGood = morningMoodGood,
                morningEnergyGood = morningEnergyGood,
                nighttimeAwakening = nighttimeAwakening,
                riskScore = _state.value.riskScore,
                aqi = _state.value.aqi,
                temperature = _state.value.temperature,
                humidity = _state.value.humidity,
                hourOfDay = now.hour,
                dayOfWeek = now.dayOfWeek.ordinal + 1,
                monthOfYear = now.month.number
            )
        }
    }

    fun submitEveningCheckIn(
        selfCareGood: Boolean,
        rescueInhalerUses: Int,
        daytimeBreathingEase: Boolean,
        activityAsPlanned: Boolean,
        dailyMedication: String? // opcional: DailyMedication.*, null = não respondeu
    ) {
        val critical = !selfCareGood && !daytimeBreathingEase && !activityAsPlanned
        submit(critical) { userId, now ->
            CheckInResponse(
                userId = userId,
                type = CheckInType.EVENING.name,
                timestamp = getCurrentTimeMillis(),
                selfCareGood = selfCareGood,
                rescueInhalerUses = rescueInhalerUses,
                dailyMedication = dailyMedication,
                daytimeBreathingEase = daytimeBreathingEase,
                activityAsPlanned = activityAsPlanned,
                riskScore = _state.value.riskScore,
                aqi = _state.value.aqi,
                temperature = _state.value.temperature,
                humidity = _state.value.humidity,
                hourOfDay = now.hour,
                dayOfWeek = now.dayOfWeek.ordinal + 1,
                monthOfYear = now.month.number
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // Toda falha do envio vira mensagem na tela e linha no log. Antes, sem usuário na sessão
    // o envio retornava calado.
    //
    // Sem conexão, o Firestore aplica a gravação no cache local na hora, mas só conclui o
    // set() quando o servidor confirma. Esperar por isso deixava a tela girando até a rede
    // voltar, e parecia que o "Confirmar" não fazia nada. Agora, se o servidor não responde
    // em OFFLINE_GRACE_MS, o check-in é dado como salvo no aparelho; a gravação continua e é
    // enviada quando a conexão voltar (o documento tem id fixo por dia, então não duplica).
    private fun submit(
        critical: Boolean,
        build: (userId: String, now: kotlinx.datetime.LocalDateTime) -> CheckInResponse
    ) {
        if (_state.value.isSubmitting) return
        val userId = authRepository.getCurrentUserId()
        if (userId == null) {
            Logger.e(TAG, "Check-in sem usuário na sessão")
            _state.update { it.copy(error = SESSION_ERROR) }
            return
        }
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isSubmitting = true, error = null) }
            // Se o risco e o clima ainda estão sendo buscados, espera um pouco por eles. Não
            // passa disso: o contexto é complemento e não pode atrasar o registro.
            contextJob?.let { job -> withTimeoutOrNull(CONTEXT_WAIT_ON_SUBMIT_MS) { job.join() } }
            val save = async { checkInRepository.saveCheckIn(build(userId, now)) }
            // O prazo só para de esperar: não cancela a gravação, que segue em `save`.
            val result = withTimeoutOrNull(OFFLINE_GRACE_MS) { save.await() }
            when {
                result == null -> {
                    Logger.w(TAG, "Servidor sem resposta em ${OFFLINE_GRACE_MS / 1000}s: check-in salvo no aparelho")
                    _state.update {
                        it.copy(
                            isSubmitting = false, isSubmitted = true, savedOffline = true,
                            showCriticalWellbeingCard = critical
                        )
                    }
                }
                result.isSuccess -> _state.update {
                    it.copy(isSubmitting = false, isSubmitted = true, showCriticalWellbeingCard = critical)
                }
                else -> {
                    val e = result.exceptionOrNull()
                    Logger.e(TAG, "Falha ao gravar check-in: ${e?.message}", e)
                    _state.update {
                        it.copy(isSubmitting = false, error = "$SAVE_ERROR (${e?.let { x -> x::class.simpleName }})")
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "CheckInViewModel"
        const val OFFLINE_GRACE_MS = 5_000L
        const val CONTEXT_TIMEOUT_MS = 15_000L
        const val CONTEXT_WAIT_ON_SUBMIT_MS = 3_000L
        const val SESSION_ERROR = "Sua sessão não foi encontrada. Saia da conta e entre de novo para registrar o check-in."
        const val SAVE_ERROR = "Não foi possível salvar o check-in. Tente de novo."
    }
}
