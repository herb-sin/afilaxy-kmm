package com.afilaxy.data.repository

import com.afilaxy.data.firestore.getOrNull
import com.afilaxy.domain.model.EMERGENCY_CREATE_TIMEOUT_MS
import com.afilaxy.domain.model.EMERGENCY_TIMEOUT_MS
import com.afilaxy.domain.model.Emergency
import com.afilaxy.domain.model.EmergencyOfflineException
import com.afilaxy.domain.model.EmergencyStatus
import com.afilaxy.domain.model.Helper
import com.afilaxy.domain.model.Location
import com.afilaxy.domain.model.getCurrentTimeMillis
import com.afilaxy.domain.repository.EmergencyRepository
import com.afilaxy.domain.repository.EnvironmentalRepository
import com.afilaxy.util.haversineDistance
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.firestore.DocumentReference
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.GeoPoint
import dev.gitlive.firebase.functions.FirebaseFunctions
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.round
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Limite para buscar clima/AQI após criar a emergência — além disso o contexto é descartado. */
private const val ENVIRONMENT_FETCH_TIMEOUT_MS = 15_000L

class EmergencyRepositoryImpl(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val functions: FirebaseFunctions,
    private val environmentalRepository: EnvironmentalRepository? = null
) : EmergencyRepository {

    // Escopo próprio para tarefas pós-criação que não podem atrasar o pedido de ajuda
    // nem ser canceladas quando a tela que disparou a emergência sai de cena.
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override suspend fun createEmergency(emergency: Emergency): Result<String> {
        return createEmergency(emergency.location.latitude, emergency.location.longitude)
    }

    override suspend fun createEmergency(latitude: Double, longitude: Double): Result<String> {
        val userId = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("User not authenticated"))

        // Sem conexão, o Firestore guarda a gravação na fila local e só conclui o set() quando o
        // servidor confirma. Esperar por isso travava a tela e, pior, enviava o pedido quando a
        // rede voltasse — horas depois, avisando ajudantes de uma crise que já passou.
        // O id é gerado no aparelho antes de gravar para poder cancelar o pedido da fila.
        val docRef = firestore.collection("emergency_requests").document
        val result = withTimeoutOrNull(EMERGENCY_CREATE_TIMEOUT_MS) {
            writeEmergency(docRef, userId, latitude, longitude)
        }
        if (result == null || result.exceptionOrNull() is CancellationException) {
            com.afilaxy.util.Logger.e(
                "EmergencyRepo",
                "Pedido ${docRef.id} sem confirmação em ${EMERGENCY_CREATE_TIMEOUT_MS / 1000}s — cancelando o da fila"
            )
            backgroundScope.launch { cancelQueuedEmergency(docRef) }
            return Result.failure(EmergencyOfflineException())
        }
        result.onSuccess { backgroundScope.launch { attachEnvironmentalContext(docRef.id, latitude, longitude) } }
        return result
    }

    private suspend fun writeEmergency(
        docRef: DocumentReference,
        userId: String,
        latitude: Double,
        longitude: Double
    ): Result<String> {
        return try {
            // Buscar nome do usuário
            val userName = try {
                val userDoc = firestore.collection("users").document(userId).get()
                userDoc.get<String?>("name")
                    ?: auth.currentUser?.displayName
                    ?: "Usuário"
            } catch (e: Exception) {
                auth.currentUser?.displayName ?: "Usuário"
            }

            val currentTime = getCurrentTimeMillis()
            val emergencyData = mapOf(
                "requesterId" to userId,
                "requesterName" to userName,
                "location" to GeoPoint(latitude, longitude),
                "latitude" to latitude,
                "longitude" to longitude,
                "status" to "waiting",
                "active" to true,
                "timestamp" to currentTime,
                "expiresAt" to (currentTime + EMERGENCY_TIMEOUT_MS)
            )

            // Criar emergência — retry para App Check timing (mesmo padrão de activateHelper).
            // set() no id fixo (e não add()): repetir não cria um segundo pedido.
            var lastException: Exception? = null
            for (attempt in 1..3) {
                try {
                    docRef.set(emergencyData)
                    return Result.success(docRef.id)
                } catch (e: Exception) {
                    lastException = e
                    if (e.message?.contains("PERMISSION_DENIED") == true && attempt < 3) {
                        kotlinx.coroutines.delay(if (attempt == 1) 3_000L else 5_000L)
                    } else {
                        break
                    }
                }
            }
            Result.failure(lastException ?: Exception("Erro ao criar emergência"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Cancela o pedido que pode ter ficado na fila local: a atualização entra na fila depois
    // da criação e é enviada logo em seguida quando a rede voltar. A Cloud Function
    // onEmergencyCreated confere o estado antes de avisar os ajudantes. Se a criação nem
    // chegou a ser gravada, o servidor recusa a atualização (documento inexistente) — sem efeito.
    private suspend fun cancelQueuedEmergency(docRef: DocumentReference) {
        try {
            docRef.update(mapOf("status" to "cancelled", "active" to false))
        } catch (e: Exception) {
            com.afilaxy.util.Logger.w("EmergencyRepo", "Cancelamento do pedido ${docRef.id} não aplicado: ${e.message}")
        }
    }

    /**
     * Grava no pedido de ajuda o clima e a qualidade do ar no local e momento da crise —
     * mesmo contexto ambiental que os check-ins já registram, para que cada crise possa ser
     * cruzada com as condições que podem tê-la desencadeado (base para o futuro modelo de ML).
     * Roda depois da criação e nunca falha o pedido: sem rede/API, a emergência segue sem esses campos.
     * Campos planos (env*) em vez de mapa aninhado para manter a regra de update simples.
     */
    private suspend fun attachEnvironmentalContext(emergencyId: String, latitude: Double, longitude: Double) {
        val repository = environmentalRepository ?: return
        try {
            val env = withTimeoutOrNull(ENVIRONMENT_FETCH_TIMEOUT_MS) {
                repository.getEnvironmentalData(latitude, longitude).getOrNull()
            } ?: return

            firestore.collection("emergency_requests").document(emergencyId).updateFields {
                "envTemperature" to env.temperatureCelsius.toDouble()
                "envHumidity" to env.humidity.toDouble()
                env.aqi?.let { "envAqi" to it }
                env.pm25?.let { "envPm25" to it.toDouble() }
                "envCapturedAt" to getCurrentTimeMillis()
            }
        } catch (e: Exception) {
            com.afilaxy.util.Logger.w("EmergencyRepo", "Contexto ambiental não gravado em $emergencyId: ${e.message}")
        }
    }

    override suspend fun cancelEmergency(emergencyId: String): Result<Boolean> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("User not authenticated"))

            // Verificar ownership antes de cancelar
            val doc = firestore.collection("emergency_requests").document(emergencyId).get()
            if (!doc.exists) {
                return Result.failure(IllegalStateException("Emergência não encontrada"))
            }
            val requesterId = doc.get<String?>("requesterId")
            if (requesterId != userId) {
                return Result.failure(IllegalStateException("Não autorizado: apenas o solicitante pode cancelar a emergência"))
            }

            firestore.collection("emergency_requests")
                .document(emergencyId)
                .updateFields {
                    "active" to false
                    "status" to "cancelled"
                }
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun activateHelper(latitude: Double, longitude: Double): Result<Boolean> {
        return try {
            val userId = auth.currentUser?.uid 
                ?: return Result.failure(IllegalStateException("User not authenticated"))
            
            // LGPD: arredonda coordenadas para 0.001° ≈ 111m (latitude) / 78m (longitude em -23°)
            // Impede exposição de endereço exato. Precisão suficiente para mapa de proximidade.
            val obfuscatedLat = round(latitude * 1000) / 1000.0
            val obfuscatedLon = round(longitude * 1000) / 1000.0
            
            try {
                firestore.collection("users").document(userId)
                    .update(mapOf("latitude" to obfuscatedLat, "longitude" to obfuscatedLon))
            } catch (e: Exception) {
                com.afilaxy.util.Logger.w("EmergencyRepo", "Falha ao atualizar localização em users/${userId}: ${e.message}")
            }

            // Grava coordenadas obfuscadas no Firestore — sem email (PII desnecessária para o mapa)
            // takeIf { isNotBlank() } evita string vazia quando GitLive retorna "" em vez de null
            val helperName = auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "Ajudante"
            val helperData = mapOf(
                "id" to userId,
                "name" to helperName,
                "location" to GeoPoint(obfuscatedLat, obfuscatedLon),
                "latitude" to obfuscatedLat,
                "longitude" to obfuscatedLon,
                "geohash" to encodeGeohash(obfuscatedLat, obfuscatedLon),
                "isActive" to true,
                "lastUpdate" to getCurrentTimeMillis()
            )

            // Retry com backoff para App Check timing: Play Integrity pode levar até ~5s
            // para emitir o primeiro token, causando PERMISSION_DENIED transitório.
            var lastError: Exception? = null
            for (attempt in 1..3) {
                try {
                    firestore.collection("helpers")
                        .document(userId)
                        .set(helperData)
                    return Result.success(true)
                } catch (e: Exception) {
                    lastError = e
                    if (e.message?.contains("PERMISSION_DENIED") == true && attempt < 3) {
                        kotlinx.coroutines.delay(if (attempt == 1) 3_000L else 5_000L)
                    } else {
                        break
                    }
                }
            }
            Result.failure(lastError ?: Exception("Erro desconhecido ao ativar helper"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deactivateHelper(): Result<Boolean> {
        return try {
            val userId = auth.currentUser?.uid 
                ?: return Result.failure(IllegalStateException("User not authenticated"))
            firestore.collection("helpers")
                .document(userId)
                .delete()
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun acceptEmergency(emergencyId: String): Result<Boolean> {
        return try {
            val userId = auth.currentUser?.uid 
                ?: return Result.failure(IllegalStateException("User not authenticated"))
            // Busca o nome do helper com timeout — evita que um get pausado trave toda a operação
            val helperName = try {
                kotlinx.coroutines.withTimeout(5_000) {
                    val userDoc = firestore.collection("users").document(userId).get()
                    userDoc.get<String?>("name")
                        ?: auth.currentUser?.displayName
                        ?: "Helper"
                }
            } catch (e: Exception) {
                auth.currentUser?.displayName ?: "Helper"
            }
            
            // Timeout de 10s na transação — sem ele, um runTransaction com regra rejeitada
            // ou problema de rede pode travara indefinidamente sem retornar sucesso nem falha.
            kotlinx.coroutines.withTimeout(10_000) {
                firestore.runTransaction {
                    // A checagem de elegibilidade lê emergency_pings (projeção sem PII, legível
                    // por qualquer autenticado) em vez de emergency_requests — quem está
                    // aceitando ainda não é participante, e emergency_requests só permite
                    // list/get a participantes (ver firestore.rules). A escrita, abaixo,
                    // continua no documento real.
                    val emergencyRef = firestore.collection("emergency_requests").document(emergencyId)
                    val pingRef = firestore.collection("emergency_pings").document(emergencyId)
                    val pingDoc = get(pingRef)

                    if (!pingDoc.exists) throw Exception("Emergência não encontrada")

                    val isActive = pingDoc.getOrNull<Boolean>("active") ?: false
                    val currentHelperId = pingDoc.get<String?>("helperId")
                    val currentStatus = pingDoc.getOrNull<String>("status") ?: ""

                    if (!isActive) throw Exception("Emergência não está ativa")
                    if (currentHelperId != null || currentStatus != "waiting") throw Exception("Emergência já foi aceita")

                    // Guard anti auto-match: impede que o requester aceite sua própria emergência
                    val requesterId = pingDoc.get<String?>("requesterId")
                    if (requesterId == userId) throw Exception("Não é possível aceitar sua própria emergência")

                    updateFields(emergencyRef) {
                        "status" to "matched"
                        "helperId" to userId
                        "helperName" to helperName
                        "matchedAt" to getCurrentTimeMillis()
                        "expiresAt" to (getCurrentTimeMillis() + EMERGENCY_TIMEOUT_MS)
                    }
                }
            }
            
            Result.success(true)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            // Converte para Exception regular — evita que seja tratada como cancelamento
            // do coroutine e deixe isLoading=true indefinidamente sem tocar o onFailure.
            com.afilaxy.util.Logger.e("EmergencyRepo", "acceptEmergency timeout emergencyId=$emergencyId")
            Result.failure(Exception("Tempo esgotado ao aceitar emergência. Tente novamente."))
        } catch (e: Exception) {
            com.afilaxy.util.Logger.e("EmergencyRepo", "acceptEmergency failed emergencyId=$emergencyId: ${e.message}")
            Result.failure(e)
        }
    }

    override suspend fun getActiveEmergency(): Result<String?> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("User not authenticated"))
            val currentTime = getCurrentTimeMillis()

            // Filtros no servidor — reduz leituras do Firestore ao mínimo necessário
            val requesterQuery = firestore.collection("emergency_requests")
                .where { ("requesterId" equalTo userId) and ("active" equalTo true) }
                .get()

            for (doc in requesterQuery.documents) {
                val expiresAt = doc.getOrNull<Long>("expiresAt") ?: 0L
                if (expiresAt > currentTime) return Result.success(doc.id)
            }

            val helperQuery = firestore.collection("emergency_requests")
                .where { ("helperId" equalTo userId) and ("active" equalTo true) }
                .get()

            for (doc in helperQuery.documents) {
                val expiresAt = doc.getOrNull<Long>("expiresAt") ?: 0L
                if (expiresAt > currentTime) return Result.success(doc.id)
            }

            Result.success(null)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun clearUserEmergencies(): Result<Boolean> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("User not authenticated"))

            // Filtrar no servidor — apenas emergências ativas do usuário
            val requesterDocs = firestore.collection("emergency_requests")
                .where { ("requesterId" equalTo userId) and ("active" equalTo true) }
                .get()

            for (doc in requesterDocs.documents) {
                doc.reference.updateFields {
                    "active" to false
                    "status" to "cancelled"
                }
            }

            val helperDocs = firestore.collection("emergency_requests")
                .where { ("helperId" equalTo userId) and ("active" equalTo true) }
                .get()

            for (doc in helperDocs.documents) {
                doc.reference.updateFields {
                    "active" to false
                    "status" to "cancelled"
                }
            }

            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun isHelperActive(): Result<Boolean> {
        return try {
            val userId = auth.currentUser?.uid 
                ?: return Result.failure(IllegalStateException("User not authenticated"))
            
            val doc = firestore.collection("helpers").document(userId).get()
            val isActive = doc.getOrNull<Boolean>("isActive") ?: false
            
            Result.success(isActive)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Chama a Cloud Function getNearbyHelpers (Admin SDK — bypassa regras Firestore).
    // Isso permite que a regra `allow read` da coleção helpers fique fechada para clientes.
    @Suppress("UNCHECKED_CAST")
    private suspend fun callNearbyHelpers(latitude: Double, longitude: Double, radiusKm: Double): List<Helper> {
        val result = functions.httpsCallable("getNearbyHelpers").invoke(
            mapOf("latitude" to latitude, "longitude" to longitude, "radiusKm" to radiusKm)
        )
        val data = result.data<Any>() as? Map<*, *> ?: return emptyList()
        val list = data["helpers"] as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val h = item as? Map<*, *> ?: return@mapNotNull null
            val id = h["id"] as? String ?: return@mapNotNull null
            // A função não devolve mais a posição do helper (minimização LGPD); a UI só usa
            // nome e distância. latitude/longitude ficam como opcionais.
            Helper(
                id = id,
                name = h["name"] as? String ?: "Helper",
                email = "",
                latitude = (h["latitude"] as? Number)?.toDouble() ?: 0.0,
                longitude = (h["longitude"] as? Number)?.toDouble() ?: 0.0,
                isActive = true,
                lastUpdate = 0L,
                distance = (h["distance"] as? Number)?.toDouble() ?: 0.0
            )
        }
    }

    override suspend fun findNearbyHelpers(location: Location, radiusKm: Double): Result<List<Helper>> {
        return try {
            Result.success(callNearbyHelpers(location.latitude, location.longitude, radiusKm))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateEmergencyStatus(emergencyId: String, status: EmergencyStatus): Result<Unit> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("User not authenticated"))

            val emergencyRef = firestore.collection("emergency_requests").document(emergencyId)
            var capturedHelperId: String? = null

            // Transação atômica — elimina race condition de resolução simultânea
            // onde dois participantes poderiam resolver ao mesmo tempo passando na
            // verificação de autorização e gerando estado inconsistente.
            kotlinx.coroutines.withTimeout(10_000) {
                firestore.runTransaction {
                    val doc = get(emergencyRef)
                    if (!doc.exists) throw IllegalStateException("Emergência não encontrada")

                    val requesterId = doc.get<String?>("requesterId")
                    val helperId = doc.get<String?>("helperId")
                    capturedHelperId = helperId
                    if (requesterId != userId && helperId != userId) {
                        throw IllegalStateException("Não autorizado")
                    }

                    if (status == EmergencyStatus.RESOLVED) {
                        updateFields(emergencyRef) {
                            "status" to status.dbValue
                            "active" to false
                            "resolvedAt" to getCurrentTimeMillis()
                        }
                    } else {
                        updateFields(emergencyRef) { "status" to status.dbValue }
                    }
                }
            }

            // Mensagem de sistema pós-encerramento — fora da transação (best-effort)
            if (status == EmergencyStatus.RESOLVED) {
                val helperId = capturedHelperId
                @OptIn(ExperimentalUuidApi::class)
                val msgId = Uuid.random().toString()
                val resolverName = try {
                    firestore.collection("users").document(userId).get().get<String?>("name")
                        ?: auth.currentUser?.displayName
                        ?: "Usuário"
                } catch (e: Exception) { auth.currentUser?.displayName ?: "Usuário" }
                try {
                    firestore.collection("emergency_chats")
                        .document(emergencyId)
                        .collection("messages")
                        .document(msgId)
                        .set(mapOf(
                            "id" to msgId,
                            "emergencyId" to emergencyId,
                            "senderId" to userId,
                            "senderName" to resolverName,
                            "message" to "✅ $resolverName encerrou a emergência.",
                            "timestamp" to getCurrentTimeMillis().toDouble(),
                            "isFromHelper" to (userId == helperId)
                        ))
                } catch (e: Exception) {
                    com.afilaxy.util.Logger.e("EmergencyRepo", "Falha ao enviar mensagem de encerramento: ${e.message}", e)
                }
            }

            Result.success(Unit)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(Exception("Tempo esgotado ao atualizar emergência. Tente novamente."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun finishEmergency(emergencyId: String): Result<Boolean> {
        return updateEmergencyStatus(emergencyId, EmergencyStatus.RESOLVED).map { true }
    }
    
    override suspend fun getUserEmergencyHistory(userId: String): Result<List<com.afilaxy.domain.model.EmergencyHistory>> {
        return try {
            // Filtrar requester no servidor — evita leitura de dados de outros usuários
            val requesterSnapshot = firestore.collection("emergency_requests")
                .where { ("requesterId" equalTo userId) and ("active" equalTo false) }
                .get()

            // Filtrar helper no servidor separadamente (Firestore não suporta OR em campos distintos num único where)
            val helperSnapshot = firestore.collection("emergency_requests")
                .where { ("helperId" equalTo userId) and ("active" equalTo false) }
                .get()

            val allDocs = (requesterSnapshot.documents + helperSnapshot.documents)
                .distinctBy { it.id } // evitar duplicatas se o usuário for requester e helper

            val history = allDocs.mapNotNull { doc ->
                val requesterId = doc.getOrNull<String>("requesterId") ?: ""
                val helperId = doc.get<String?>("helperId")
                val status = doc.getOrNull<String>("status") ?: ""

                com.afilaxy.domain.model.EmergencyHistory(
                    id = doc.id,
                    requesterId = requesterId,
                    requesterName = doc.get("requesterName") ?: "",
                    helperId = helperId,
                    helperName = doc.get("helperName"),
                    latitude = doc.get("latitude") ?: 0.0,
                    longitude = doc.get("longitude") ?: 0.0,
                    status = status,
                    timestamp = doc.get("timestamp") ?: 0L,
                    resolvedAt = doc.get("resolvedAt"),
                    cancelledAt = if (status == "cancelled") doc.get("timestamp") else null,
                    severity = doc.get("severity") // null se o paciente não selecionou
                )
            }.sortedByDescending { it.timestamp }

            Result.success(history)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun observeNearbyEmergencies(latitude: Double, longitude: Double, radiusKm: Double): Flow<List<Emergency>> {
        val deltaLat = radiusKm / 111.0
        val currentUserId = auth.currentUser?.uid
        // Timestamp capturado antes do Flow — emergências anteriores à sessão são filtradas
        // client-side para evitar range em dois campos (latitude + timestamp) que exigiria
        // índice composto adicional e causava PERMISSION_DENIED em alguns ambientes Firestore.
        val sessionStartMs = getCurrentTimeMillis()
        // Lê emergency_pings (projeção sem PII, mantida pela Cloud Function
        // onEmergencyRequestWrite) em vez de emergency_requests — que não é mais listável
        // por quem não participa (ver firestore.rules). Por isso não há requesterName aqui;
        // o nome real só chega via notificação push ou depois que o helper aceita.
        return firestore.collection("emergency_pings")
            .where {
                ("active" equalTo true) and
                ("latitude" greaterThanOrEqualTo latitude - deltaLat) and
                ("latitude" lessThanOrEqualTo latitude + deltaLat)
            }
            // limit(50) (API dev.gitlive:firebase-firestore 2.1.0 — Query.limit(Number)):
            // (1) longitude NÃO entra no where: o Firestore só permite inequality (range) em
            //     UM campo por query, então já há range em "latitude" e não pode haver também
            //     em "longitude". O corte por distância real é client-side pelo haversine
            //     (ver filter logo abaixo, ~linhas haversineDistance).
            // (2) O índice composto emergency_pings active|latitude JÁ existe em
            //     firestore.indexes.json — não precisa criar índice novo.
            // (3) limit(50) pina o número de documentos lidos por snapshot: pings ativos são
            //     raros e a banda de latitude filtrada é estreita, então 50 é folgado e evita
            //     leituras descontroladas em rajada de emergências.
            .limit(50)
            .snapshots
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    val requesterId = doc.get<String?>("requesterId") ?: return@mapNotNull null
                    if (requesterId == currentUserId) return@mapNotNull null
                    val lat = doc.get<Double?>("latitude") ?: return@mapNotNull null
                    val lon = doc.get<Double?>("longitude") ?: return@mapNotNull null
                    val ts = doc.get<Long?>("timestamp") ?: 0L
                    if (ts < sessionStartMs) return@mapNotNull null // emergências pré-sessão ignoradas
                    val distance = haversineDistance(latitude, longitude, lat, lon)
                    if (distance > radiusKm) return@mapNotNull null
                    Emergency(
                        id = doc.id,
                        userId = requesterId,
                        userName = "",
                        location = Location(lat, lon, "", ts),
                        status = EmergencyStatus.fromDb(doc.get("status") ?: "waiting"),
                        assignedHelperId = doc.get("helperId"),
                        timestamp = ts,
                        severity = null
                    )
                }
            }
    }

    // Lê emergency_pings pelo mesmo motivo de observeEmergencyStatus logo abaixo: chamado por
    // EmergencyResponseScreen assim que a tela abre, antes do helper aceitar e virar
    // participante de emergency_requests — ler de lá direto dava PERMISSION_DENIED (silencioso
    // aqui, por causa do try/catch, mas forçava o fallback de 3min estimados em vez do valor real).
    override suspend fun getEmergencyExpiresAt(emergencyId: String): Long? {
        return try {
            val doc = firestore.collection("emergency_pings").document(emergencyId).get()
            // O Firestore KMM às vezes serializa campos numéricos como Double em vez de Long.
            // Tenta Long primeiro; fallback para Double.toLong() para garantir que o countdown
            // da EmergencyResponseScreen (Android) receba um valor não-nulo e inicie corretamente.
            doc.get<Long?>("expiresAt")
                ?: doc.get<Double?>("expiresAt")?.toLong()
        } catch (e: Exception) { null }
    }

    // Lista de espera de especialistas parceiros — captada no acompanhamento pós-crise
    // (PostCrisisCard). Write-only por design (ver firestore.rules): o app nunca lê de
    // volta, é exportado pela equipe. contactConsent é sempre true: a UI só chama isto
    // depois que a pessoa confirma o texto de consentimento de contato.
    override suspend fun registerConsultationInterest(source: String, emergencyId: String?): Result<Unit> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("User not authenticated"))

            val data = buildMap<String, Any> {
                put("userId", userId)
                put("source", source)
                put("timestamp", getCurrentTimeMillis())
                put("contactConsent", true)
                if (!emergencyId.isNullOrBlank()) put("emergencyId", emergencyId)
            }
            firestore.collection("consultation_interest").add(data)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Grava no próprio emergency_requests (e não numa coleção nova) para herdar a
    // exportação de dados e a exclusão de conta que já cobrem essa coleção. As Cloud
    // Functions de update só reagem a status/active, então o campo não dispara nada.
    override suspend fun registerPostCrisisEmergencyVisit(emergencyId: String, visited: Boolean): Result<Unit> {
        return try {
            firestore.collection("emergency_requests").document(emergencyId).update(
                mapOf(
                    "emergencyVisitAfter" to visited,
                    "emergencyVisitAnsweredAt" to getCurrentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun declinePostCrisisEmergencyVisit(emergencyId: String): Result<Unit> {
        return try {
            firestore.collection("emergency_requests").document(emergencyId).update(
                mapOf(
                    "emergencyVisitDeclined" to true,
                    "emergencyVisitAnsweredAt" to getCurrentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Filtro só por requesterId no servidor (exigido pela regra de list e sem índice
    // composto, como em EnvironmentalRepositoryImpl); janela e "já respondido" no cliente.
    override suspend fun getPendingPostCrisis(nowMs: Long): Result<List<com.afilaxy.domain.model.PendingPostCrisis>> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("User not authenticated"))
            val docs = firestore.collection("emergency_requests")
                .where { "requesterId" equalTo userId }
                .get().documents
            val requests = docs.map { doc ->
                val requestedAt = doc.getOrNull<Long>("timestamp") ?: 0L
                val answeredAt = doc.getOrNull<Long>("emergencyVisitAnsweredAt")
                Triple(doc.id, requestedAt, answeredAt != null)
            }
            Result.success(com.afilaxy.domain.model.PostCrisisFollowUp.selectPending(requests, nowMs))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Lê emergency_pings (projeção sem PII) em vez de emergency_requests — este observer é
    // ligado assim que EmergencyResponseScreen abre, ou seja, ANTES do usuário aceitar e virar
    // participante (helperId). emergency_requests só permite get/listen a participantes (ver
    // firestore.rules), então ligar direto nele aqui derruba com PERMISSION_DENIED — foi
    // exatamente esse crash que motivou a migração. emergency_pings tem 'status' espelhado
    // pela Cloud Function onEmergencyRequestWrite a cada escrita real, incluindo o
    // status="matched" do aceite, então o comportamento observado não muda.
    override fun observeEmergencyStatus(emergencyId: String): Flow<String?> {
        return firestore.collection("emergency_pings")
            .document(emergencyId)
            .snapshots
            .map { snapshot ->
                if (snapshot.exists) {
                    snapshot.get<String>("status")
                } else {
                    null
                }
            }
    }

    // Geohash precision=9 — compatível com geofire-common usado na Cloud Function
    private fun encodeGeohash(latitude: Double, longitude: Double, precision: Int = 9): String {
        val base32 = "0123456789bcdefghjkmnpqrstuvwxyz"
        var minLat = -90.0; var maxLat = 90.0
        var minLon = -180.0; var maxLon = 180.0
        val hash = StringBuilder()
        var bits = 0; var bitsTotal = 0; var hashValue = 0
        while (hash.length < precision) {
            if (bitsTotal % 2 == 0) {
                val mid = (minLon + maxLon) / 2
                if (longitude >= mid) { hashValue = (hashValue shl 1) or 1; minLon = mid }
                else { hashValue = hashValue shl 1; maxLon = mid }
            } else {
                val mid = (minLat + maxLat) / 2
                if (latitude >= mid) { hashValue = (hashValue shl 1) or 1; minLat = mid }
                else { hashValue = hashValue shl 1; maxLat = mid }
            }
            bits++; bitsTotal++
            if (bits == 5) { hash.append(base32[hashValue]); bits = 0; hashValue = 0 }
        }
        return hash.toString()
    }

}
