package com.afilaxy.data.fake

import com.afilaxy.domain.model.User
import com.afilaxy.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Fake implementation of AuthRepository for testing
 */
class FakeAuthRepository(
    private var currentUser: User? = null,
    private var shouldSucceed: Boolean = true
) : AuthRepository {
    
    override suspend fun login(email: String, password: String): Result<User> {
        return if (shouldSucceed) {
            val user = User(
                uid = "test-uid",
                email = email,
                name = "Test User",
                fcmToken = null,
                isHelper = false
            )
            currentUser = user
            Result.success(user)
        } else {
            Result.failure(Exception("Login failed"))
        }
    }
    
    override suspend fun register(email: String, password: String, name: String): Result<User> {
        return if (shouldSucceed) {
            val user = User(
                uid = "test-uid",
                email = email,
                name = name,
                fcmToken = null,
                isHelper = false
            )
            currentUser = user
            Result.success(user)
        } else {
            Result.failure(Exception("Registration failed"))
        }
    }
    
    override suspend fun logout() {
        currentUser = null
    }

    override suspend fun signOutLocally() {
        currentUser = null
    }

    var deleteAccountResult: Result<Unit> = Result.success(Unit)
    var deleteAccountCalls = 0
        private set

    override suspend fun deleteAccount(): Result<Unit> {
        deleteAccountCalls++
        if (deleteAccountResult.isSuccess) currentUser = null
        return deleteAccountResult
    }
    
    override suspend fun getCurrentUser(): User? {
        return currentUser
    }
    
    override fun getCurrentUserId(): String? {
        return currentUser?.uid
    }
    
    override suspend fun updateFcmToken(token: String) {
        // No-op for testing
    }
    
    override suspend fun updateUserLocation(latitude: Double, longitude: Double) {
        // No-op for testing
    }
    
    override fun observeAuthState(): Flow<User?> {
        return flowOf(currentUser)
    }

    override suspend fun sendPasswordResetEmail(email: String): Result<Unit> {
        return if (shouldSucceed) Result.success(Unit)
        else Result.failure(Exception("Password reset failed"))
    }

    override suspend fun sendEmailVerification(): Result<Unit> {
        return if (shouldSucceed) Result.success(Unit)
        else Result.failure(Exception("Email verification failed"))
    }

    override suspend fun isEmailVerified(): Boolean = shouldSucceed

    override suspend fun reloadUser() { /* no-op */ }

    override suspend fun createSession() { /* no-op in tests */ }

    override fun observeSessionInvalidation(): Flow<Boolean> = flowOf(false)

    override suspend fun loginWithGoogleCredential(idToken: String, accessToken: String?): Result<User> {
        return if (shouldSucceed) {
            val user = User(uid = "test-uid", email = "google@test.com", name = "Google User",
                fcmToken = null, isHelper = false, authProvider = "google")
            currentUser = user
            Result.success(user)
        } else {
            Result.failure(Exception("Google sign-in failed"))
        }
    }

    /** Último nome repassado pela tela de login com Apple. */
    var lastAppleFullName: String? = null

    override suspend fun loginWithAppleCredential(identityToken: String, nonce: String, fullName: String?): Result<User> {
        lastAppleFullName = fullName
        return if (shouldSucceed) {
            val user = User(uid = "test-uid", email = "apple@test.com", name = "Apple User",
                fcmToken = null, isHelper = false, authProvider = "apple")
            currentUser = user
            Result.success(user)
        } else {
            Result.failure(Exception("Apple sign-in failed"))
        }
    }

    // Test helpers
    fun setCurrentUser(user: User?) {
        currentUser = user
    }
    
    fun setShouldSucceed(shouldSucceed: Boolean) {
        this.shouldSucceed = shouldSucceed
    }
}
