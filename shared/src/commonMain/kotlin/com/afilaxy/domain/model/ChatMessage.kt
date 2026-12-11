package com.afilaxy.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ChatMessage(
    val id: String = "",
    val emergencyId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val message: String = "",
    val timestamp: Long = 0L,
    val isFromHelper: Boolean = false,
    /** [TYPE_LOCATION] para localização compartilhada; null para texto. */
    val type: String? = null,
    /** Só em mensagens de localização, e só enquanto a emergência está ativa (o servidor apaga ao encerrar). */
    val latitude: Double? = null,
    val longitude: Double? = null
) {
    val isLocation: Boolean get() = type == TYPE_LOCATION

    /** Coordenadas ainda disponíveis para abrir no mapa. */
    val hasCoordinates: Boolean get() = isLocation && latitude != null && longitude != null

    companion object {
        private const val ID_PREFIX_LENGTH = 8

        const val TYPE_LOCATION = "location"

        /** Texto gravado junto: é o que versões antigas do app e o push mostram (sem coordenadas). */
        const val LOCATION_MESSAGE_TEXT = "📍 Localização compartilhada"

        fun create(
            emergencyId: String,
            senderId: String,
            senderName: String,
            message: String,
            isFromHelper: Boolean = false
        ): ChatMessage {
            val currentTime = getCurrentTimeMillis()
            return ChatMessage(
                id = "${currentTime}_${senderId.take(ID_PREFIX_LENGTH)}",
                emergencyId = emergencyId,
                senderId = senderId,
                senderName = senderName,
                message = message,
                timestamp = currentTime,
                isFromHelper = isFromHelper
            )
        }
    }
}
