package com.afilaxy.data.repository

import com.afilaxy.domain.model.User
import com.afilaxy.domain.model.getCurrentTimeMillis
import com.afilaxy.domain.repository.AuthRepository
import com.afilaxy.domain.repository.PreferencesRepository
import com.afilaxy.util.Logger
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.auth.GoogleAuthProvider
import dev.gitlive.firebase.auth.OAuthProvider
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Implementação do AuthRepository usando Firebase Authentication
 * Compatível com KMM (comum para Android e iOS)
 */
private const val PREF_SESSION_ID = "session_id"

/** Mesmo mínimo da regra de criação de users no firestore.rules. */
private const val MIN_NAME_LENGTH = 2

class AuthRepositoryImpl(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val preferences: PreferencesRepository,
    private val functions: FirebaseFunctions
) : AuthRepository {
    
    override suspend fun login(email: String, password: String): Result<User> {
        return try {
            val result = auth.signInWithEmailAndPassword(email, password)
            val firebaseUser = result.user

            if (firebaseUser == null) {
                return Result.failure(Exception("Usuário não encontrado"))
            }

            // Buscar dados do perfil no Firestore — falha silenciosa se App Check ainda não estiver pronto
            val user = try {
                val userDoc = firestore
                    .collection("users")
                    .document(firebaseUser.uid)
                    .get()
                User(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: "",
                    name = userDoc.get<String?>("name") ?: firebaseUser.displayName,
                    fcmToken = userDoc.get<String?>("fcmToken"),
                    isHelper = userDoc.get<Boolean?>("isHelper") ?: false
                )
            } catch (e: Exception) {
                Logger.e("AuthRepository", "Firestore indisponível no login, usando dados locais: ${e.message}", e)
                User(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: "",
                    name = firebaseUser.displayName,
                    fcmToken = null,
                    isHelper = false
                )
            }

            Result.success(user)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    override suspend fun register(email: String, password: String, name: String): Result<User> {
        return try {
            val result = auth.createUserWithEmailAndPassword(email, password)
            val firebaseUser = result.user

            if (firebaseUser == null) {
                return Result.failure(Exception("Erro ao criar usuário"))
            }

            // Enviar email de verificação (não bloqueia o registro se falhar)
            try {
                firebaseUser.sendEmailVerification()
            } catch (e: Exception) {
                Logger.e("AuthRepository", "Falha ao enviar email de verificação uid=${firebaseUser.uid}: ${e.message}", e)
            }

            // Criar perfil no Firestore
            val userData = mapOf(
                "uid" to firebaseUser.uid,
                "email" to email,
                "name" to name,
                "isHelper" to false,
                "createdAt" to getCurrentTimeMillis()
            )

            firestore
                .collection("users")
                .document(firebaseUser.uid)
                .set(userData)

            val user = User(
                uid = firebaseUser.uid,
                email = email,
                name = name,
                fcmToken = null,
                isHelper = false
            )

            Result.success(user)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    override suspend fun logout() {
        val uid = auth.currentUser?.uid
        preferences.putString(PREF_SESSION_ID, "")
        // Clear sessionId in Firestore so the stale token doesn't confuse future sessions
        if (uid != null) {
            try {
                // Timeout defensivo: best-effort, não pode travar o sign-out se a rede
                // estiver degradada (ex.: stream do Firestore caiu — visto em testes no emulador).
                // fcmToken também sai: sem isso, este aparelho seguia recebendo as notificações
                // desta conta depois do logout (e de outra conta, se alguém logasse em seguida).
                withTimeoutOrNull(3_000) {
                    firestore.collection("users").document(uid).update(
                        mapOf("sessionId" to "", "fcmToken" to FieldValue.delete)
                    )
                }
            } catch (e: Exception) {
                Logger.e("AuthRepository", "Falha ao limpar sessionId no logout: ${e.message}", e)
            }
        }
        try {
            auth.signOut()
        } catch (e: Exception) {
            Logger.e("AuthRepository", "Falha ao fazer logout: ${e.message}", e)
        }
    }

    override suspend fun signOutLocally() {
        preferences.putString(PREF_SESSION_ID, "")
        try {
            auth.signOut()
        } catch (e: Exception) {
            Logger.e("AuthRepository", "Falha ao encerrar a sessão local: ${e.message}", e)
        }
    }

    override suspend fun deleteAccount(): Result<Unit> {
        return try {
            // A função apaga os dados e a conta no servidor. Depois disso o users/{uid} não
            // existe mais, então não passa pelo logout() (que tentaria atualizar esse doc):
            // só limpa a sessão local.
            // Espera um pouco mais que o limite da função (9 min): o padrão do SDK (~70 s)
            // desistia antes de contas com centenas de pedidos de ajuda terminarem.
            functions.httpsCallable("deleteAccount", timeout = 10.minutes).invoke()
            preferences.putString(PREF_SESSION_ID, "")
            try {
                auth.signOut()
            } catch (e: Exception) {
                Logger.e("AuthRepository", "Falha ao encerrar sessão após exclusão: ${e.message}", e)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Logger.e("AuthRepository", "Falha ao excluir conta: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getCurrentUser(): User? {
        val firebaseUser = auth.currentUser ?: return null
        return try {
            mapFirebaseUser(firebaseUser)
        } catch (e: Exception) {
            null
        }
    }
    
    override fun getCurrentUserId(): String? {
        return auth.currentUser?.uid
    }
    
    override suspend fun updateFcmToken(token: String) {
        val firebaseUser = auth.currentUser ?: return
        try {
            firestore
                .collection("users")
                .document(firebaseUser.uid)
                .updateFields { "fcmToken" to token }
        } catch (e: Exception) {
            // FCM token failure means the user won't receive push alerts — log at error level.
            Logger.e("AuthRepository", "Falha ao atualizar FCM token uid=${firebaseUser.uid}: ${e.message}", e)
        }
    }
    
    override fun observeAuthState(): Flow<User?> {
        return auth.authStateChanged.map { firebaseUser ->
            if (firebaseUser != null) {
                try {
                    mapFirebaseUser(firebaseUser)
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            }
        }
        .distinctUntilChangedBy { it?.uid }
    }
    
    override suspend fun updateUserLocation(latitude: Double, longitude: Double) {
        val firebaseUser = auth.currentUser ?: return
        try {
            firestore
                .collection("users")
                .document(firebaseUser.uid)
                .update(mapOf(
                    "latitude" to latitude,
                    "longitude" to longitude,
                    "locationUpdatedAt" to FieldValue.serverTimestamp
                ))
        } catch (e: Exception) {
            Logger.e("AuthRepository", "Falha ao atualizar localização: ${e.message}", e)
        }
    }
    
    override suspend fun sendPasswordResetEmail(email: String): Result<Unit> {
        return try {
            auth.sendPasswordResetEmail(email)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun sendEmailVerification(): Result<Unit> {
        return try {
            val firebaseUser = auth.currentUser
                ?: return Result.failure(Exception("Usuário não autenticado"))
            firebaseUser.sendEmailVerification()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun isEmailVerified(): Boolean {
        return try {
            auth.currentUser?.isEmailVerified ?: false
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun reloadUser() {
        try {
            auth.currentUser?.reload()
        } catch (e: Exception) {
            Logger.e("AuthRepository", "Falha ao recarregar usuário: ${e.message}", e)
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun createSession() {
        val userId = auth.currentUser?.uid ?: return
        val sessionId = Uuid.random().toString()
        preferences.putString(PREF_SESSION_ID, sessionId)
        try {
            firestore.collection("users").document(userId)
                .update(mapOf("sessionId" to sessionId))
        } catch (e: Exception) {
            Logger.e("AuthRepository", "Falha ao registrar sessão uid=$userId: ${e.message}", e)
        }
    }

    override fun observeSessionInvalidation(): Flow<Boolean> {
        val userId = auth.currentUser?.uid ?: return flowOf(false)
        val localSessionId = preferences.getString(PREF_SESSION_ID, null)
        if (localSessionId.isNullOrBlank()) return flowOf(false)

        return firestore.collection("users").document(userId).snapshots
            .map { snapshot ->
                if (!snapshot.exists) return@map false
                val remoteSessionId = snapshot.get<String?>("sessionId")
                // Emite true apenas quando outro dispositivo sobrescreveu o sessionId
                !remoteSessionId.isNullOrBlank() && remoteSessionId != localSessionId
            }
    }

    /**
     * Mapeia FirebaseUser + documento Firestore para o modelo User do domínio.
     * Método centralizado para evitar duplicação em login, getCurrentUser e observeAuthState.
     */
    override suspend fun loginWithGoogleCredential(idToken: String, accessToken: String?): Result<User> {
        return try {
            val credential = GoogleAuthProvider.credential(idToken, accessToken)
            val result = auth.signInWithCredential(credential)
            val firebaseUser = result.user
                ?: return Result.failure(Exception("Usuário não encontrado após autenticação Google"))

            // Cria ou atualiza o documento do usuário no Firestore — falha silenciosa se App Check ainda não estiver pronto
            try {
                val updates = buildMap<String, Any?> {
                    put("uid", firebaseUser.uid)
                    // Sem e-mail, o campo fica de fora: "" seria recusado pela regra de criação
                    firebaseUser.email?.takeIf { it.isNotBlank() }?.let { put("email", it) }
                    put("authProvider", "google")
                    put("updatedAt", getCurrentTimeMillis())
                    firebaseUser.displayName?.let { put("name", it) }
                    firebaseUser.photoURL?.let { put("photoUrl", it) }
                }
                firestore.collection("users").document(firebaseUser.uid)
                    .set(updates, merge = true)
            } catch (e: Exception) {
                Logger.e("AuthRepository", "Firestore indisponível no login Google, perfil será sincronizado depois: ${e.message}", e)
            }

            Result.success(mapFirebaseUserLocal(firebaseUser, "google"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun loginWithAppleCredential(
        identityToken: String,
        nonce: String,
        fullName: String?
    ): Result<User> {
        return try {
            val credential = OAuthProvider.credential("apple.com", idToken = identityToken, rawNonce = nonce)
            val result = auth.signInWithCredential(credential)
            val firebaseUser = result.user
                ?: return Result.failure(Exception("Usuário não encontrado após autenticação Apple"))

            // O Firebase não preenche o displayName no login com Apple, e a Apple só entrega o
            // nome na primeira autorização: ele é guardado aqui, senão se perde de vez.
            val existingName = firebaseUser.displayName?.takeIf { it.isNotBlank() }
            val appleName = fullName?.trim()?.takeIf { it.length >= MIN_NAME_LENGTH }
            if (existingName == null && appleName != null) {
                try {
                    firebaseUser.updateProfile(displayName = appleName)
                } catch (e: Exception) {
                    Logger.e("AuthRepository", "Falha ao gravar o nome da Apple no perfil: ${e.message}", e)
                }
            }
            val name = existingName ?: appleName

            // Cria ou atualiza o documento do usuário no Firestore — falha silenciosa se App Check ainda não estiver pronto.
            // Sem nome (logins seguintes da Apple não trazem), o campo fica de fora e o usuário completa no Perfil.
            try {
                val updates = buildMap<String, Any?> {
                    put("uid", firebaseUser.uid)
                    firebaseUser.email?.takeIf { it.isNotBlank() }?.let { put("email", it) }
                    put("authProvider", "apple")
                    put("updatedAt", getCurrentTimeMillis())
                    name?.let { put("name", it) }
                }
                firestore.collection("users").document(firebaseUser.uid).set(updates, merge = true)
            } catch (e: Exception) {
                Logger.e("AuthRepository", "Firestore indisponível no login Apple, perfil será sincronizado depois: ${e.message}", e)
            }

            Result.success(mapFirebaseUserLocal(firebaseUser, "apple").copy(name = name))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun mapFirebaseUserLocal(firebaseUser: dev.gitlive.firebase.auth.FirebaseUser, authProvider: String): User {
        return User(
            uid = firebaseUser.uid,
            email = firebaseUser.email ?: "",
            name = firebaseUser.displayName,
            fcmToken = null,
            isHelper = false,
            photoUrl = firebaseUser.photoURL,
            authProvider = authProvider
        )
    }

    private suspend fun mapFirebaseUser(firebaseUser: dev.gitlive.firebase.auth.FirebaseUser): User {
        val userDoc = firestore
            .collection("users")
            .document(firebaseUser.uid)
            .get()
        return User(
            uid = firebaseUser.uid,
            email = firebaseUser.email ?: "",
            name = userDoc.get<String?>("name") ?: firebaseUser.displayName,
            fcmToken = userDoc.get<String?>("fcmToken"),
            isHelper = userDoc.get<Boolean?>("isHelper") ?: false,
            photoUrl = userDoc.get<String?>("photoUrl") ?: firebaseUser.photoURL,
            authProvider = userDoc.get<String?>("authProvider")
        )
    }

}
