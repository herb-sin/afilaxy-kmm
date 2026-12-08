package com.afilaxy.data.fake

import com.afilaxy.domain.model.EnvironmentalData
import com.afilaxy.domain.model.RiskScore
import com.afilaxy.domain.repository.EnvironmentalRepository

class FakeEnvironmentalRepository(
    var riskResult: Result<RiskScore> = Result.success(
        RiskScore(
            score = 42, level = "MODERATE", factors = emptyList(), recommendations = emptyList(),
            aqi = 55, temperature = 29.5f, humidity = 70f
        )
    )
) : EnvironmentalRepository {

    var riskCalls = 0
        private set

    override suspend fun getEnvironmentalData(latitude: Double, longitude: Double): Result<EnvironmentalData> =
        Result.failure(UnsupportedOperationException("não usado nos testes"))

    override suspend fun calculateRiskScore(
        userId: String,
        latitude: Double,
        longitude: Double,
        crises7dOverride: Int,
        crises30dOverride: Int
    ): Result<RiskScore> {
        riskCalls++
        return riskResult
    }
}
