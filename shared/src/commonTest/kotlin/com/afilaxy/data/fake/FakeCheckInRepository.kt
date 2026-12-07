package com.afilaxy.data.fake

import com.afilaxy.domain.model.CheckInResponse
import com.afilaxy.domain.model.CheckInType
import com.afilaxy.domain.repository.CheckInRepository
import kotlinx.coroutines.awaitCancellation

class FakeCheckInRepository : CheckInRepository {

    private var savedCheckIns = mutableListOf<CheckInResponse>()
    private var todayCheckIn: CheckInResponse? = null

    /** Resultado devolvido pela gravação (padrão: sucesso). */
    var saveResult: Result<Unit> = Result.success(Unit)

    /** Simula uma gravação que nunca responde. */
    var hangOnSave = false

    override suspend fun saveCheckIn(response: CheckInResponse): Result<Unit> {
        if (hangOnSave) awaitCancellation()
        if (saveResult.isSuccess) savedCheckIns.add(response)
        return saveResult
    }

    override suspend fun getTodayCheckIn(userId: String, type: CheckInType): Result<CheckInResponse?> =
        Result.success(todayCheckIn)

    override suspend fun getRecentCheckIns(userId: String, days: Int): Result<List<CheckInResponse>> =
        Result.success(savedCheckIns.toList())

    fun setTodayCheckIn(response: CheckInResponse?) { todayCheckIn = response }
    fun getSavedCount() = savedCheckIns.size
}
