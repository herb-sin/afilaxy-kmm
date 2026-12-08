package com.afilaxy.presentation.act

import com.afilaxy.domain.model.AsthmaControlTestResult
import com.afilaxy.domain.model.getCurrentTimeMillis
import com.afilaxy.domain.repository.ActRepository
import com.afilaxy.domain.repository.AuthRepository
import com.rickclephas.kmp.observableviewmodel.ViewModel
import com.rickclephas.kmp.observableviewmodel.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class ActState(
    val isLoading: Boolean = false,
    val isSubmitted: Boolean = false,
    val latestResult: AsthmaControlTestResult? = null,
    val history: List<AsthmaControlTestResult> = emptyList(),
    val error: String? = null,
    // Resultado salvo só no aparelho: sem conexão, o Firestore guarda a gravação e a envia
    // quando a internet volta. A tela de resultado avisa isso.
    val savedOffline: Boolean = false
)

class ActViewModel(
    private val actRepository: ActRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ActState())
    val state: StateFlow<ActState> = _state.asStateFlow()

    /** Carrega o resultado mais recente — usado pra tela de entrada (Perfil / card da Home). */
    fun loadLatest() {
        val userId = authRepository.getCurrentUserId() ?: return
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true) }
            actRepository.getLatestResult(userId)
                .onSuccess { result -> _state.update { it.copy(isLoading = false, latestResult = result) } }
                .onFailure { e -> _state.update { it.copy(isLoading = false, error = e.message) } }
        }
    }

    fun loadHistory() {
        val userId = authRepository.getCurrentUserId() ?: return
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true) }
            actRepository.getHistory(userId)
                .onSuccess { history -> _state.update { it.copy(isLoading = false, history = history) } }
                .onFailure { e -> _state.update { it.copy(isLoading = false, error = e.message) } }
        }
    }

    /** Reseta o estado de "respondido" para permitir refazer o teste. */
    fun startNewTest() {
        _state.update { it.copy(isSubmitted = false) }
    }

    fun submitTest(
        activityImpairment: Int,
        shortnessOfBreath: Int,
        nighttimeSymptoms: Int,
        rescueMedicationUse: Int,
        selfRatedControl: Int,
        oralSteroidCourse4w: Boolean,
        emergencyVisit4w: Boolean
    ) {
        // Antes retornava calado: o botão "Enviar" parecia não fazer nada.
        val userId = authRepository.getCurrentUserId() ?: run {
            _state.update { it.copy(error = "Sua sessão não foi encontrada. Saia da conta e entre de novo para registrar o teste.") }
            return
        }
        val score = activityImpairment + shortnessOfBreath + nighttimeSymptoms +
            rescueMedicationUse + selfRatedControl

        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null, savedOffline = false) }

            val result = AsthmaControlTestResult(
                userId = userId,
                timestamp = getCurrentTimeMillis(),
                activityImpairment = activityImpairment,
                shortnessOfBreath = shortnessOfBreath,
                nighttimeSymptoms = nighttimeSymptoms,
                rescueMedicationUse = rescueMedicationUse,
                selfRatedControl = selfRatedControl,
                score = score,
                oralSteroidCourse4w = oralSteroidCourse4w,
                emergencyVisit4w = emergencyVisit4w
            )

            // Mesmo caso do check-in (ver CheckInViewModel.submit): sem conexão, o set() só
            // termina quando o servidor confirma e a tela ficava girando até a rede voltar.
            // Sem resposta em OFFLINE_GRACE_MS, o resultado é dado como salvo no aparelho e a
            // gravação segue na fila do Firestore.
            val save = async { actRepository.saveResult(result) }
            val saved = withTimeoutOrNull(OFFLINE_GRACE_MS) { save.await() }
            when {
                saved == null -> _state.update {
                    it.copy(isLoading = false, isSubmitted = true, latestResult = result, savedOffline = true)
                }
                saved.isSuccess -> _state.update {
                    it.copy(isLoading = false, isSubmitted = true, latestResult = result)
                }
                else -> _state.update {
                    it.copy(isLoading = false, error = saved.exceptionOrNull()?.message ?: "Erro ao salvar resultado")
                }
            }
        }
    }

    private companion object {
        const val OFFLINE_GRACE_MS = 5_000L
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
