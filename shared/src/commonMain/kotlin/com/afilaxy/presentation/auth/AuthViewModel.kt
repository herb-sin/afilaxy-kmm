package com.afilaxy.presentation.auth

import com.afilaxy.domain.model.User
import com.afilaxy.domain.repository.AuthRepository
import com.afilaxy.domain.validation.Validator
import com.afilaxy.util.Logger
import com.rickclephas.kmp.observableviewmodel.ViewModel
import com.rickclephas.kmp.observableviewmodel.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State for authentication
 */
data class AuthState(
    val user: User? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val isAuthenticated: Boolean = false,
    val isSessionInvalidated: Boolean = false
)

/**
 * Shared ViewModel for Authentication
 */
class AuthViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {
    
    private val _state = MutableStateFlow(AuthState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private var sessionGuardJob: Job? = null

    init {
        checkAuthState()
        observeAuthState()
        // Session guard is started after auth is ready — see startSessionGuard()
    }
    
    /**
     * Check current authentication state on init
     */
    fun checkAuthState() {
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true) }
            
            val currentUser = authRepository.getCurrentUser()
            _state.update {
                it.copy(
                    user = currentUser,
                    isAuthenticated = currentUser != null,
                    isLoading = false
                )
            }
        }
    }
    
    /**
     * Observe auth state changes. Also starts/stops the session guard reactively.
     */
    private fun observeAuthState() {
        viewModelScope.coroutineScope.launch {
            authRepository.observeAuthState().collect { user ->
                _state.update { it.copy(user = user, isAuthenticated = user != null) }
                if (user != null) {
                    startSessionGuard()
                } else {
                    sessionGuardJob?.cancel()
                    sessionGuardJob = null
                }
            }
        }
    }

    /**
     * Starts the Firestore session guard. Called when Firebase Auth confirms the user is ready,
     * avoiding the cold-start race where currentUser is null and the Flow returns immediately.
     * Cancels any previous guard job to prevent duplicate listeners.
     */
    private fun startSessionGuard() {
        sessionGuardJob?.cancel()
        sessionGuardJob = viewModelScope.coroutineScope.launch {
            // Padrão de try/catch idêntico ao de EmergencyViewModel.observeEmergencyStatus
            // (EmergencyViewModel.kt, ~88-96): sem isso, uma exceção do Firestore (rede,
            // PERMISSION_DENIED) aqui dentro derrubaria o app em vez de apenas logar.
            try {
                authRepository.observeSessionInvalidation().collect { invalidated ->
                    if (invalidated) {
                        // Só local: o sessionId e o fcmToken do perfil já são do aparelho que
                        // acabou de entrar. logout() os apagava — o aparelho novo parava de
                        // receber pushes e, com o sessionId vazio, os demais nunca saíam.
                        authRepository.signOutLocally()
                        _state.update {
                            it.copy(user = null, isAuthenticated = false, isSessionInvalidated = true)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // deixa o job cancelar normalmente
            } catch (e: Exception) {
                Logger.e("AuthViewModel", "startSessionGuard collector failed", e)
            }
        }
    }

    fun clearSessionInvalidated() {
        _state.update { it.copy(isSessionInvalidated = false) }
    }

    fun updateError(message: String) {
        _state.update { it.copy(isLoading = false, error = message) }
    }

    fun onGoogleSignInResult(idToken: String, accessToken: String?) {
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            authRepository.loginWithGoogleCredential(idToken, accessToken)
                .onSuccess { user ->
                    authRepository.createSession()
                    _state.update { it.copy(user = user, isAuthenticated = true, isLoading = false) }
                }
                .onFailure { exception ->
                    Logger.e("AuthViewModel", "Google sign-in failed: ${exception::class.simpleName} — ${exception.message}", exception)
                    _state.update {
                        it.copy(isLoading = false, error = getErrorMessage(exception))
                    }
                }
        }
    }

    fun onAppleSignInResult(identityToken: String, nonce: String, fullName: String? = null) {
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            authRepository.loginWithAppleCredential(identityToken, nonce, fullName)
                .onSuccess { user ->
                    authRepository.createSession()
                    _state.update { it.copy(user = user, isAuthenticated = true, isLoading = false) }
                }
                .onFailure { exception ->
                    Logger.e("AuthViewModel", "Apple sign-in failed: ${exception::class.simpleName} — ${exception.message}", exception)
                    _state.update { it.copy(isLoading = false, error = getErrorMessage(exception)) }
                }
        }
    }

    /**
     * Login with email and password
     */
    fun onLogin(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _state.update { it.copy(error = "Email e senha são obrigatórios") }
            return
        }
        
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            
            authRepository.login(email, password)
                .onSuccess { user ->
                    authRepository.createSession()
                    _state.update {
                        it.copy(user = user, isAuthenticated = true, isLoading = false)
                    }
                }
                .onFailure { exception ->
                    _state.update {
                        it.copy(isLoading = false, error = getErrorMessage(exception))
                    }
                }
        }
    }

    /**
     * Register new user
     */
    fun onRegister(email: String, password: String, name: String) {
        if (email.isBlank() || password.isBlank() || name.isBlank()) {
            _state.update { it.copy(error = "Todos os campos são obrigatórios") }
            return
        }

        if (!Validator.isValidEmail(email)) {
            _state.update { it.copy(error = "Email inválido") }
            return
        }
        
        if (!Validator.isValidPassword(password)) {
            _state.update { it.copy(error = "Senha fraca. ${Validator.PASSWORD_RULE}.") }
            return
        }
        
        viewModelScope.coroutineScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            
            authRepository.register(email, password, name)
                .onSuccess { user ->
                    authRepository.createSession()
                    _state.update {
                        it.copy(user = user, isAuthenticated = true, isLoading = false)
                    }
                }
                .onFailure { exception ->
                    _state.update {
                        it.copy(isLoading = false, error = getErrorMessage(exception))
                    }
                }
        }
    }
    
    /**
     * Logout current user
     */
    fun onLogout() {
        viewModelScope.coroutineScope.launch {
            authRepository.logout()
            _state.update {
                it.copy(
                    user = null,
                    isAuthenticated = false
                )
            }
        }
    }
    
    /**
     * Clear error message
     */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }
    
    /**
     * Convert exception to user-friendly error message
     */
    private fun getErrorMessage(exception: Throwable): String {
        return when {
            exception.message?.contains("INVALID_LOGIN_CREDENTIALS") == true -> 
                "Email ou senha incorretos"
            // REST devolve EMAIL_EXISTS; os SDKs do Android e do iOS, "...already in use..."
            exception.message?.contains("EMAIL_EXISTS") == true ||
                exception.message?.contains("already in use", ignoreCase = true) == true ->
                "Este e-mail já está cadastrado. Entre com ele ou use \"Esqueci minha senha\"."
            exception.message?.contains("WEAK_PASSWORD") == true -> 
                "Senha muito fraca. Use no mínimo 8 caracteres"
            exception.message?.contains("INVALID_EMAIL") == true -> 
                "Email inválido"
            exception.message?.contains("network") == true -> 
                "Erro de conexão. Verifique sua internet"
            // Genérico: NÃO expor exception.message aqui (vazava PERMISSION_DENIED,
            // paths e uids crus do Firestore/Functions direto para a pessoa).
            else -> "Erro inesperado. Tente novamente."
        }
    }
}
