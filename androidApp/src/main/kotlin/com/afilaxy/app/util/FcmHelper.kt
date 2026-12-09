package com.afilaxy.app.util

import android.util.Log
import com.afilaxy.domain.repository.AuthRepository
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

object FcmHelper {
    
    fun requestFcmToken(authRepository: AuthRepository) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Token de notificação obsoleto, mas ainda válido. O substituto (register/onRegistered)
                // entrega o ID da instalação em vez do token e exige mudar o envio nas Functions
                // antes; essa migração é feita à parte.
                @Suppress("DEPRECATION")
                val token = FirebaseMessaging.getInstance().token.await()
                // Token não logado — dado sensível (CWE-117)
                Log.d("FCM", "Token obtido com sucesso")
                authRepository.updateFcmToken(token)
            } catch (e: Exception) {
                Log.e("FCM", "Erro ao obter token")
            }
        }
    }
}
