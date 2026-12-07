package com.afilaxy.data.fake

import com.afilaxy.domain.model.HealthSnapshot
import com.afilaxy.domain.repository.HealthRepository

class FakeHealthRepository : HealthRepository {
    override fun isAvailable(): Boolean = false
    override suspend fun hasPermissions(): Boolean = false
    override suspend fun getSnapshot(isEvening: Boolean): HealthSnapshot? = null
    override suspend fun requestPermissions(): Boolean = false
}
