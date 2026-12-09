package com.afilaxy.di

import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.afilaxy.data.repository.AndroidHealthRepository
import com.afilaxy.data.repository.LocationRepositoryImpl
import com.afilaxy.domain.repository.HealthRepository
import com.afilaxy.domain.repository.LocationRepository
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import org.koin.dsl.module
import android.content.Context

actual fun platformModule() = module {
    // EncryptedSharedPreferences está obsoleto, mas segue funcionando. Guarda só o
    // consentimento de analytics e o id da sessão local. Trocar sem copiar os valores
    // perderia o id da sessão (logout na atualização); migrar só se a biblioteca sair.
    @Suppress("DEPRECATION")
    single<Settings> {
        val context: Context = get()
        val prefs = try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                "afilaxy_prefs_enc",
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // Fallback para dispositivos com keystore corrompido ou indisponível
            context.getSharedPreferences("afilaxy_prefs", Context.MODE_PRIVATE)
        }
        SharedPreferencesSettings(prefs)
    }
    
    single<LocationRepository> {
        LocationRepositoryImpl(get())
    }

    single<HealthRepository> {
        AndroidHealthRepository()
    }
}
