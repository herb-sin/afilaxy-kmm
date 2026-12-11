package com.afilaxy.domain.repository

import com.afilaxy.domain.model.User
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    suspend fun login(email: String, password: String): Result<User>
    suspend fun register(email: String, password: String, name: String): Result<User>
    suspend fun logout()
    /**
     * Encerra a sessão só neste aparelho, sem escrever no perfil. Usado quando outro aparelho
     * fez login: o sessionId e o fcmToken do perfil já são dele, e o logout() os apagaria.
     */
    suspend fun signOutLocally()
    /**
     * Exclui a conta e todos os dados do usuário (Cloud Function deleteAccount) e encerra a
     * sessão local. Irreversível. Em caso de falha nada é perdido e a sessão continua ativa.
     */
    suspend fun deleteAccount(): Result<Unit>
    suspend fun getCurrentUser(): User?
    fun getCurrentUserId(): String?
    suspend fun updateFcmToken(token: String)
    suspend fun updateUserLocation(latitude: Double, longitude: Double)
    fun observeAuthState(): Flow<User?>
    suspend fun sendPasswordResetEmail(email: String): Result<Unit>
    suspend fun sendEmailVerification(): Result<Unit>
    suspend fun isEmailVerified(): Boolean
    suspend fun reloadUser()
    /** Grava um sessionId único no Firestore e localmente. Deve ser chamado após login bem-sucedido. */
    suspend fun createSession()
    /** Emite true quando outro dispositivo sobrescreve o sessionId — sessão atual deve ser encerrada. */
    fun observeSessionInvalidation(): Flow<Boolean>
    /** Autentica com um idToken do Google obtido pela plataforma (Android/iOS). */
    suspend fun loginWithGoogleCredential(idToken: String, accessToken: String?): Result<User>
    /**
     * Autentica com um identityToken da Apple obtido pela plataforma (Android/iOS).
     * [fullName] é o nome que a Apple entrega só na primeira autorização; nos logins seguintes vem nulo.
     */
    suspend fun loginWithAppleCredential(identityToken: String, nonce: String, fullName: String? = null): Result<User>
}

