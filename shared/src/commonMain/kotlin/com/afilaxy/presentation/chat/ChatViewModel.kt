package com.afilaxy.presentation.chat

import com.afilaxy.domain.model.ChatMessage
import com.afilaxy.domain.model.getCurrentTimeMillis
import com.afilaxy.domain.repository.AuthRepository
import com.afilaxy.domain.repository.ChatRepository
import com.afilaxy.domain.repository.EmergencyRepository
import com.afilaxy.domain.repository.ReviewRepository
import com.rickclephas.kmp.observableviewmodel.ViewModel
import com.rickclephas.kmp.observableviewmodel.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * ViewModel compartilhado para Chat
 */
class ChatViewModel(
    private val emergencyId: String,
    private val chatRepository: ChatRepository,
    private val authRepository: AuthRepository,
    private val emergencyRepository: EmergencyRepository,
    private val reviewRepository: ReviewRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ChatState(
        emergencyId = emergencyId,
        currentUserId = authRepository.getCurrentUserId()
    ))
    val state: StateFlow<ChatState> = _state.asStateFlow()

    init {
        observeMessages()
        loadParticipants()
        observeEmergencyStatus()
    }

    private fun observeMessages() {
        viewModelScope.coroutineScope.launch {
            // Padrão de try/catch idêntico ao de EmergencyViewModel.observeEmergencyStatus
            // (EmergencyViewModel.kt, ~88-96): sem isso uma exceção do Firestore (rede,
            // PERMISSION_DENIED) lançada dentro do collect propaga pela coroutine e derruba
            // o app inteiro.
            try {
                chatRepository.getMessages(emergencyId).collect { messages ->
                    // Sort explicitly on the client: Firestore orderBy can behave differently
                    // when mixing stored types (Double from Android, Timestamp from iOS native).
                    _state.update { it.copy(messages = messages.sortedBy { it.timestamp }, isLoading = false) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // deixa o job cancelar normalmente
            } catch (e: Exception) {
                com.afilaxy.util.Logger.e("ChatViewModel", "observeMessages failed emergencyId=$emergencyId", e)
            }
        }
    }

    private fun loadParticipants() {
        viewModelScope.coroutineScope.launch {
            repeat(5) { attempt ->
                reviewRepository.getEmergencyParticipants(emergencyId)
                    .onSuccess { (requesterId, helperId) ->
                        val currentUserId = _state.value.currentUserId
                        val isRequester = currentUserId == requesterId
                        val reviewedId = if (isRequester) helperId else requesterId
                        if (requesterId != null && (helperId != null || attempt == 4)) {
                            _state.update { it.copy(reviewedId = reviewedId, isRequester = isRequester) }
                            return@launch
                        }
                    }
                    .onFailure { e ->
                        if (attempt == 4) {
                            com.afilaxy.util.Logger.e("ChatViewModel",
                                "loadParticipants failed after 5 attempts: ${e.message}", e)
                        }
                    }
                if (attempt < 4) delay(1_000L)
            }
        }
    }

    private fun observeEmergencyStatus() {
        viewModelScope.coroutineScope.launch {
            // Mesmo padrão de EmergencyViewModel.observeEmergencyStatus (EmergencyViewModel.kt, ~88-96).
            try {
                emergencyRepository.observeEmergencyStatus(emergencyId).collect { status ->
                    if (status == "resolved" || status == "finished") {
                        _state.update { it.copy(isResolvedByOther = true) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // deixa o job cancelar normalmente
            } catch (e: Exception) {
                com.afilaxy.util.Logger.e("ChatViewModel", "observeEmergencyStatus failed emergencyId=$emergencyId", e)
            }
        }
    }

    fun onMessageChange(message: String) {
        _state.update { it.copy(currentMessage = message) }
    }

    @OptIn(ExperimentalUuidApi::class)
    fun sendMessage(message: String) {
        val messageText = message.trim()
        if (messageText.isBlank()) return

        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }

            val currentUser = authRepository.getCurrentUser()
            if (currentUser == null) {
                _state.update { it.copy(isLoading = false, error = "Usuário não autenticado") }
                return@launch
            }

            val currentUserId = currentUser.uid
            val isRequester = _state.value.isRequester
            // Determine sender role: helpers have isFromHelper=true
            val chatMessage = ChatMessage(
                id = Uuid.random().toString(),
                emergencyId = emergencyId,
                senderId = currentUserId,
                senderName = currentUser.name ?: "Usuário",
                message = messageText,
                timestamp = getCurrentTimeMillis(),
                isFromHelper = !isRequester
            )

            chatRepository.sendMessage(chatMessage)
                .onSuccess { _state.update { it.copy(isLoading = false) } }
                .onFailure { exception ->
                    _state.update {
                        it.copy(isLoading = false, error = exception.message ?: "Erro ao enviar mensagem")
                    }
                }
        }
    }

    fun onSamuCalled() {
        viewModelScope.coroutineScope.launch {
            reviewRepository.updateSamuCalled(emergencyId)
        }
    }

    fun submitReview(rating: Int, comment: String?) {
        val reviewedId = _state.value.reviewedId ?: return
        viewModelScope.coroutineScope.launch {
            reviewRepository.submitReview(emergencyId, reviewedId, rating, comment)
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
