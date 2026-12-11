package com.afilaxy.domain.repository

import com.afilaxy.domain.model.Location

interface LocationRepository {
    suspend fun getCurrentLocation(): Location?

    /**
     * Localização recente, para mandar alguém até a pessoa (ex.: compartilhar no chat de emergência).
     * Diferente de [getCurrentLocation], não aceita uma posição antiga guardada pelo sistema.
     */
    suspend fun getFreshLocation(): Location?
    fun hasLocationPermission(): Boolean
}
