package com.afilaxy.data.repository

import com.afilaxy.data.firestore.getOrNull
import com.afilaxy.domain.model.ChatMessage
import com.afilaxy.domain.repository.ChatRepository
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ChatRepositoryImpl(
    private val firestore: FirebaseFirestore
) : ChatRepository {
    
    override suspend fun sendMessage(message: ChatMessage): Result<Unit> {
        return try {
            val messageData = buildMap<String, Any> {
                put("id", message.id)
                put("emergencyId", message.emergencyId)
                put("senderId", message.senderId)
                put("senderName", message.senderName)
                put("message", message.message)
                // Server timestamp — set by Firestore servers, immune to device clock skew
                // between iOS and Android devices. Eliminates cross-platform message ordering issues.
                put("timestamp", FieldValue.serverTimestamp)
                put("isFromHelper", message.isFromHelper)
                // Localização: só nas mensagens desse tipo (a regra recusa coordenadas sem o tipo)
                if (message.isLocation) {
                    put("type", ChatMessage.TYPE_LOCATION)
                    message.latitude?.let { put("latitude", it) }
                    message.longitude?.let { put("longitude", it) }
                }
            }
            
            firestore
                .collection("emergency_chats")
                .document(message.emergencyId)
                .collection("messages")
                .document(message.id)
                .set(messageData)
            
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    override fun getMessages(emergencyId: String): Flow<List<ChatMessage>> {
        com.afilaxy.util.Logger.d("ChatRepository", "getMessages emergencyId=$emergencyId")
        return firestore
            .collection("emergency_chats")
            .document(emergencyId)
            .collection("messages")
            .orderBy("timestamp")
            .snapshots
            .map { snapshot ->
                com.afilaxy.util.Logger.d("ChatRepository", "snapshot docs=${snapshot.documents.size}")
                snapshot.documents.mapNotNull { doc ->
                    try {
                        val ts: Long = try {
                            // New format: server timestamp → Firestore Timestamp type
                            val t = doc.get<Timestamp>("timestamp")
                            t.seconds * 1000L + t.nanoseconds / 1_000_000L
                        } catch (e1: Exception) {
                            try {
                                // Legacy: stored as Double (old messages before server timestamp migration)
                                doc.get<Double>("timestamp").toLong()
                            } catch (e2: Exception) {
                                doc.get<Long?>("timestamp") ?: 0L
                            }
                        }
                        com.afilaxy.util.Logger.d("ChatRepository", "doc=${doc.id} ts=$ts")
                        ChatMessage(
                            id = doc.get("id") as? String ?: doc.id,
                            emergencyId = doc.get("emergencyId") as? String ?: "",
                            senderId = doc.get("senderId") as? String ?: "",
                            senderName = doc.get("senderName") as? String ?: "",
                            message = doc.get("message") as? String ?: "",
                            timestamp = ts,
                            isFromHelper = (doc.get("isFromHelper") as? Boolean) ?: false,
                            type = doc.getOrNull<String>("type"),
                            // Apagadas pelo servidor quando a emergência encerra
                            latitude = doc.getOrNull<Double>("latitude"),
                            longitude = doc.getOrNull<Double>("longitude")
                        )
                    } catch (e: Exception) {
                        com.afilaxy.util.Logger.e("ChatRepository", "failed to parse doc=${doc.id}: ${e.message}")
                        null
                    }
                }
            }
    }
    
    override suspend fun clearChat(emergencyId: String): Result<Unit> {
        return try {
            val messagesRef = firestore
                .collection("emergency_chats")
                .document(emergencyId)
                .collection("messages")

            val snapshot = messagesRef.get()

            // Deletar em lote — operação atômica mais eficiente que deletes individuais
            if (snapshot.documents.isNotEmpty()) {
                firestore.batch().apply {
                    snapshot.documents.forEach { doc -> delete(doc.reference) }
                }.commit()
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
