package com.afilaxy.presentation.emergency

import com.afilaxy.domain.model.EMERGENCY_TIMEOUT_MS
import com.afilaxy.domain.model.EmergencyStatus
import com.afilaxy.domain.usecase.CreateEmergencyUseCase
import com.afilaxy.domain.repository.EmergencyRepository
import com.afilaxy.domain.repository.LocationRepository
import com.rickclephas.kmp.observableviewmodel.ViewModel
import com.rickclephas.kmp.observableviewmodel.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel compartilhado para Emergências
 */
class EmergencyViewModel(
    private val emergencyRepository: EmergencyRepository,
    private val locationRepository: LocationRepository,
    private val createEmergencyUseCase: CreateEmergencyUseCase
) : ViewModel() {
    private companion object {
        const val HELPER_RADIUS_KM = 0.25           // 250 metros
        const val OBSERVER_RETRY_DELAY_MS = 3_000L  // 3 segundos entre tentativas
    }

    private val _state = MutableStateFlow(EmergencyState())
    val state: StateFlow<EmergencyState> = _state.asStateFlow()
    
    /** Pré-carrega o emergencyId no estado quando a tela abre via notificação.
     *  Sempre sobrescreve — o ID anterior pode ser de uma emergência já encerrada. */
    fun preloadEmergencyId(emergencyId: String) {
        if (_state.value.emergencyId != emergencyId) {
            _state.update { it.copy(emergencyId = emergencyId, hasActiveEmergency = false) }
        }
    }

    /**
     * Reseta isLoading caso esteja travado sem nenhuma operação ativa.
     * Chamado ao abrir EmergencyScreen para desbloquear botões após um timeout
     * silencioso de AcceptEmergency (TimeoutCancellationException escapou do launch).
     */
    fun resetStuckLoading() {
        val s = _state.value
        val stuck = (s.isLoading || s.isCreatingEmergency) && !s.hasActiveEmergency
        if (stuck) {
            com.afilaxy.util.Logger.w("EmergencyViewModel",
                "resetStuckLoading: isLoading=${s.isLoading} isCreatingEmergency=${s.isCreatingEmergency} sem emergência ativa — corrigido")
            _state.update { it.copy(isLoading = false, isCreatingEmergency = false) }
        }
    }

    fun fetchEmergencyExpiresAt(emergencyId: String) {
        viewModelScope.coroutineScope.launch {
            try {
                val doc = emergencyRepository.getEmergencyExpiresAt(emergencyId)
                if (doc != null) _state.update { it.copy(emergencyExpiresAt = doc) }
            } catch (e: Exception) {
                com.afilaxy.util.Logger.e("EmergencyViewModel", "fetchEmergencyExpiresAt failed: ${e.message}")
            }
        }
    }

    /** Injetado quando o Firestore não retornou expiresAt (tipo incompatível ou campo ausente).
     *  Usa 3 minutos a partir de agora como estimativa conservadora para destravar o countdown. */
    fun applyFallbackExpiresAt() {
        if (_state.value.emergencyExpiresAt == null) {
            _state.update { it.copy(emergencyExpiresAt = com.afilaxy.domain.model.getCurrentTimeMillis() + EMERGENCY_TIMEOUT_MS) }
        }
    }

    private var statusObservedId: String? = null
    private var statusObserverJob: Job? = null

    fun observeEmergencyStatus(emergencyId: String) {
        if (statusObservedId == emergencyId) return
        statusObservedId = emergencyId
        statusObserverJob?.cancel()
        statusObserverJob = viewModelScope.coroutineScope.launch {
            try {
                emergencyRepository.observeEmergencyStatus(emergencyId)
                    .collect { status ->
                        _state.update { it.copy(emergencyStatus = status) }
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // deixa o job cancelar normalmente
            } catch (e: Exception) {
                // Rede de segurança: sem isso, um erro do Firestore aqui (ex.: regra negada)
                // propaga sem tratamento e derruba o app inteiro (era exatamente esse o bug
                // corrigido ao mover a leitura para emergency_pings — ver EmergencyRepositoryImpl).
                com.afilaxy.util.Logger.e("EmergencyViewModel", "observeEmergencyStatus failed emergencyId=$emergencyId", e)
                statusObservedId = null
            }
        }
    }
    
    fun onCreateEmergency() {
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isCreatingEmergency = true, error = null, creationOffline = false) }
            try {
                // Obter localização
                val location = locationRepository.getCurrentLocation()
                if (location == null) {
                    _state.update {
                        it.copy(isCreatingEmergency = false, error = "Erro ao obter localização")
                    }
                    return@launch
                }

                _state.update {
                    it.copy(userLatitude = location.latitude, userLongitude = location.longitude)
                }

                // Criar emergência via use case (inclui validação de coordenadas)
                val emergency = com.afilaxy.domain.model.Emergency.create(
                    id = "",
                    userId = "",
                    userName = "",
                    location = location
                )
                createEmergencyUseCase.execute(emergency)
                    .onSuccess { emergencyId ->
                        com.afilaxy.util.Logger.d("EmergencyViewModel", "onCreateEmergency success emergencyId=$emergencyId")
                        // Sempre desativa o helper antes de assumir o papel de requester —
                        // mesmo que isHelperMode=false no estado, o device pode estar registrado
                        // na coleção 'helpers' de uma sessão anterior (auto-match prevention).
                        try { emergencyRepository.deactivateHelper() } catch (_: Exception) {}
                        val expiresAt = com.afilaxy.domain.model.getCurrentTimeMillis() + EMERGENCY_TIMEOUT_MS
                        _state.update {
                            it.copy(
                                emergencyId = emergencyId,
                                hasActiveEmergency = true,
                                isCreatingEmergency = false,
                                isHelperMode = false,
                                isRequester = true,
                                emergencyExpiresAt = expiresAt,
                                error = null
                            )
                        }
                        observeEmergencyStatus(emergencyId)
                        findNearbyHelpers()
                    }
                    .onFailure { exception ->
                        com.afilaxy.util.Logger.e("EmergencyViewModel", "onCreateEmergency failed: ${exception.message}", exception)
                        _state.update {
                            it.copy(
                                isCreatingEmergency = false,
                                error = exception.message ?: "Erro ao criar emergência",
                                // A tela troca a mensagem pequena por um aviso para ligar 192.
                                creationOffline = exception is com.afilaxy.domain.model.EmergencyOfflineException
                            )
                        }
                    }
            } catch (e: Exception) {
                // Garante que isCreatingEmergency não trava em true após qualquer exceção inesperada
                com.afilaxy.util.Logger.e("EmergencyViewModel", "onCreateEmergency unexpected: ${e.message}", e)
                _state.update { it.copy(isCreatingEmergency = false, error = "Erro inesperado. Tente novamente.") }
            }
        }
    }
    
    /** Limpa apenas o estado local — sem I/O. Seguro para chamar do iOS. */
    fun onClearEmergencyState() {
        _state.update {
            it.copy(
                emergencyId = null,
                hasActiveEmergency = false,
                isLoading = false,
                nearbyHelpers = emptyList(),
                emergencyStatus = null,
                isRequester = false,
                emergencyExpiresAt = null  // CRÍTICO: evita stale expiresAt de emergência anterior
            )
        }
        // Para o observer explicitamente — onCancelEmergency também faz isso,
        // mas onClearEmergencyState é chamado independentemente (ex: logout, iOS freezeSwift).
        statusObserverJob?.cancel()
        statusObserverJob = null
        statusObservedId = null
    }

    /**
     * Cancela todos os coroutines de observação em longa duração.
     * Chamado pelo iOS em freezeSwift() durante o logout, ANTES de onClearEmergencyState().
     * Sem isso, os Jobs continuam rodando no viewModelScope e quando o Firestore emite um
     * evento pós-logout o runtime Kotlin/Native aborta (SIGABRT).
     */
    fun cancelAllObservations() {
        statusObserverJob?.cancel()
        statusObserverJob = null
        statusObservedId = null

        incomingEmergenciesObserverJob?.cancel()
        incomingEmergenciesObserverJob = null
        emergencyObserverStarted = false
    }

    fun onCancelEmergency() {
        val emergencyId = _state.value.emergencyId ?: return
        // Limpa estado local imediatamente — independente do resultado do Firestore
        _state.update {
            it.copy(
                emergencyId = null,
                hasActiveEmergency = false,
                isLoading = false,
                nearbyHelpers = emptyList(),
                emergencyStatus = null,
                emergencyExpiresAt = null  // CRÍTICO: evita stale expiresAt de emergência anterior
            )
        }
        // Para o observer ANTES de limpar o guard — evita que o job antigo emita
        // status=cancelled e sobrescreva o estado de uma emergência futura.
        statusObserverJob?.cancel()
        statusObserverJob = null
        statusObservedId = null
        viewModelScope.coroutineScope.launch {
            emergencyRepository.cancelEmergency(emergencyId)
        }
    }
    
    fun onToggleHelperMode(enable: Boolean) {
        _state.update {
            it.copy(
                isHelperMode = enable,
                isLoading = false,
                error = null
            )
        }
    }

    fun activateHelperWithLocation() {
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val location = locationRepository.getCurrentLocation()
            if (location == null) {
                _state.update { it.copy(isLoading = false, error = "Erro ao obter localização") }
                return@launch
            }
            emergencyRepository.activateHelper(location.latitude, location.longitude)
                .onSuccess {
                    _state.update {
                        it.copy(
                            isHelperMode = true,
                            isLoading = false,
                            userLatitude = location.latitude,
                            userLongitude = location.longitude
                        )
                    }
                    // Layer 1 — observer ligado ao helper mode, coordenadas garantidas
                    startObservingIncomingEmergencies(location.latitude, location.longitude)
                }
                .onFailure { e ->
                    _state.update { it.copy(isLoading = false, error = "Erro ao ativar helper: ${e.message}") }
                }
        }
    }

    fun deactivateHelper() {
        viewModelScope.coroutineScope.launch {
            emergencyRepository.deactivateHelper()
            _state.update { it.copy(isHelperMode = false, isLoading = false) }
        }
    }

    /** Chamado no logout: cancela emergência ativa e desativa helper mode. */
    fun onLogout() {
        viewModelScope.coroutineScope.launch {
            val emergencyId = _state.value.emergencyId
            if (_state.value.hasActiveEmergency && emergencyId != null) {
                emergencyRepository.cancelEmergency(emergencyId)
            }
            if (_state.value.isHelperMode) {
                emergencyRepository.deactivateHelper()
            }
            _state.update { EmergencyState() }
            // Limpa sets de sessão — evita dados da conta anterior vazarem para a próxima
            _notifiedEmergencyIds.clear()
            _declinedEmergencyIds.clear()
            statusObserverJob?.cancel()
            statusObserverJob = null
            statusObservedId = null
            incomingEmergenciesObserverJob?.cancel()
            incomingEmergenciesObserverJob = null
            emergencyObserverStarted = false
        }
    }

    fun onAcceptEmergency(emergencyId: String) {
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            emergencyRepository.acceptEmergency(emergencyId)
                .onSuccess {
                    com.afilaxy.util.Logger.d("EmergencyViewModel", "onAcceptEmergency success emergencyId=$emergencyId")
                    _state.update {
                        it.copy(
                            emergencyId = emergencyId,
                            hasActiveEmergency = true,
                            isRequester = false,
                            isLoading = false
                        )
                    }
                }
                .onFailure { exception ->
                    com.afilaxy.util.Logger.e(
                        "EmergencyViewModel",
                        "onAcceptEmergency failed emergencyId=$emergencyId: ${exception.message}"
                    )
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = exception.message ?: "Erro ao aceitar emergência"
                        )
                    }
                }
        }
    }

    fun onResolveEmergency() {
        val emergencyId = _state.value.emergencyId ?: return
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            emergencyRepository.updateEmergencyStatus(emergencyId, EmergencyStatus.RESOLVED)
                .onSuccess {
                    _state.update {
                        it.copy(
                            emergencyId = null,
                            hasActiveEmergency = false,
                            isRequester = false,
                            isLoading = false,
                            nearbyHelpers = emptyList(),
                            emergencyStatus = null
                        )
                    }
                    statusObservedId = null
                }
                .onFailure { exception ->
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = exception.message ?: "Erro ao resolver emergência"
                        )
                    }
                }
        }
    }
    
    private var emergencyObserverStarted = false
    private var incomingEmergenciesObserverJob: Job? = null

    fun startObservingIncomingEmergencies(latitude: Double, longitude: Double) {
        if (emergencyObserverStarted) return
        emergencyObserverStarted = true
        observeIncomingEmergencies(latitude, longitude)
    }

    // Set persistente de IDs já notificados — sobrevive a recomposições do Compose
    private val _notifiedEmergencyIds = mutableSetOf<String>()

    fun isAlreadyNotified(emergencyId: String): Boolean = emergencyId in _notifiedEmergencyIds

    fun markAsNotified(emergencyId: String) { _notifiedEmergencyIds.add(emergencyId) }

    // Pedidos que o ajudante recusou nesta sessão: saem da lista de pedidos recebidos para
    // que o app não reabra a tela de aceite deles quando a lista mudar.
    private val _declinedEmergencyIds = mutableSetOf<String>()

    fun declineIncomingEmergency(emergencyId: String) {
        _declinedEmergencyIds.add(emergencyId)
        _state.update { state ->
            state.copy(incomingEmergencies = state.incomingEmergencies.filterNot { it.id == emergencyId })
        }
    }

    private fun observeIncomingEmergencies(latitude: Double, longitude: Double) {
        incomingEmergenciesObserverJob?.cancel()
        incomingEmergenciesObserverJob = viewModelScope.coroutineScope.launch {
            try {
                emergencyRepository.observeNearbyEmergencies(latitude, longitude, HELPER_RADIUS_KM)
                    .collect { emergencies ->
                        val notDeclined = emergencies.filterNot { it.id in _declinedEmergencyIds }
                        _state.update { it.copy(incomingEmergencies = notDeclined) }
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // deixa o job cancelar normalmente
            } catch (e: Exception) {
                com.afilaxy.util.Logger.e("EmergencyViewModel", "observeIncomingEmergencies failed", e)
                emergencyObserverStarted = false
                // Reinicia o observer após 3s para recuperar de erros transitórios
                kotlinx.coroutines.delay(OBSERVER_RETRY_DELAY_MS)
                val lat = _state.value.userLatitude
                val lon = _state.value.userLongitude
                if (_state.value.isHelperMode && lat != 0.0 && lon != 0.0) {
                    startObservingIncomingEmergencies(lat, lon)
                }
            } finally {
                emergencyObserverStarted = false
            }
        }
    }

    private fun findNearbyHelpers() {
        val latitude = _state.value.userLatitude
        val longitude = _state.value.userLongitude
        
        if (latitude == 0.0 && longitude == 0.0) return
        
        viewModelScope.coroutineScope.launch {
            emergencyRepository.findNearbyHelpers(
                location = com.afilaxy.domain.model.Location(
                    latitude = latitude,
                    longitude = longitude,
                    timestamp = com.afilaxy.domain.model.getCurrentTimeMillis()
                ),
                radiusKm = HELPER_RADIUS_KM // ~250m — resposta a pé em ~3 min
            )
                .onSuccess { helpers ->
                    _state.update { it.copy(nearbyHelpers = helpers) }
                }
        }
    }
    
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /** Inscreve na lista de espera de especialistas parceiros — só depois que a pessoa
     *  confirmou o consentimento de contato na tela. Fire-and-forget: a UI já mostra a
     *  confirmação; uma falha aqui não deve bloquear a pessoa. */
    fun registerConsultationInterest(source: String, emergencyId: String?) {
        viewModelScope.coroutineScope.launch {
            emergencyRepository.registerConsultationInterest(source, emergencyId)
                .onFailure { e ->
                    com.afilaxy.util.Logger.e("EmergencyViewModel", "registerConsultationInterest failed: ${e.message}", e)
                }
        }
    }

    /** Carrega os pedidos sem resposta pós-crise (janela de 60 min a 48 h). Chamado ao abrir a Home. */
    fun loadPendingPostCrisis() {
        viewModelScope.coroutineScope.launch {
            emergencyRepository.getPendingPostCrisis(com.afilaxy.domain.model.getCurrentTimeMillis())
                .onSuccess { pending -> _state.update { it.copy(pendingPostCrisis = pending) } }
                .onFailure { e ->
                    com.afilaxy.util.Logger.e("EmergencyViewModel", "loadPendingPostCrisis failed: ${e.message}", e)
                }
        }
    }

    /** Resposta pós-crise: precisou de pronto-socorro/UPA ou internação?
     *  Remove da fila na hora (a UI avança) e grava em segundo plano. */
    fun registerPostCrisisEmergencyVisit(emergencyId: String, visited: Boolean) {
        if (emergencyId.isBlank()) return
        removePendingPostCrisis(emergencyId)
        viewModelScope.coroutineScope.launch {
            emergencyRepository.registerPostCrisisEmergencyVisit(emergencyId, visited)
                .onFailure { e ->
                    com.afilaxy.util.Logger.e("EmergencyViewModel", "registerPostCrisisEmergencyVisit failed: ${e.message}", e)
                }
        }
    }

    /** "Prefiro não dizer": grava a recusa explícita e remove da fila. */
    fun declinePostCrisisEmergencyVisit(emergencyId: String) {
        if (emergencyId.isBlank()) return
        removePendingPostCrisis(emergencyId)
        viewModelScope.coroutineScope.launch {
            emergencyRepository.declinePostCrisisEmergencyVisit(emergencyId)
                .onFailure { e ->
                    com.afilaxy.util.Logger.e("EmergencyViewModel", "declinePostCrisisEmergencyVisit failed: ${e.message}", e)
                }
        }
    }

    private fun removePendingPostCrisis(emergencyId: String) {
        _state.update { s -> s.copy(pendingPostCrisis = s.pendingPostCrisis.filterNot { it.emergencyId == emergencyId }) }
    }
}
