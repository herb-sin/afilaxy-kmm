package com.afilaxy.data.fake

import com.afilaxy.domain.model.AsthmaControlTestResult
import com.afilaxy.domain.repository.ActRepository
import kotlinx.coroutines.awaitCancellation

class FakeActRepository : ActRepository {

    private val saved = mutableListOf<AsthmaControlTestResult>()

    /** Resultado devolvido pela gravação (padrão: sucesso). */
    var saveResult: Result<Unit> = Result.success(Unit)

    /** Simula uma gravação que nunca responde (sem conexão). */
    var hangOnSave = false

    override suspend fun saveResult(result: AsthmaControlTestResult): Result<Unit> {
        if (hangOnSave) awaitCancellation()
        if (saveResult.isSuccess) saved.add(result)
        return saveResult
    }

    override suspend fun getLatestResult(userId: String): Result<AsthmaControlTestResult?> =
        Result.success(saved.lastOrNull())

    override suspend fun getHistory(userId: String, limit: Int): Result<List<AsthmaControlTestResult>> =
        Result.success(saved.takeLast(limit))

    fun getSavedCount() = saved.size
}
