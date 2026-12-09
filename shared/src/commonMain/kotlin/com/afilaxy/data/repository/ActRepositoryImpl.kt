package com.afilaxy.data.repository

import com.afilaxy.data.firestore.getOrNull
import com.afilaxy.domain.model.AsthmaControlTestResult
import com.afilaxy.domain.repository.ActRepository
import dev.gitlive.firebase.firestore.FirebaseFirestore

class ActRepositoryImpl(
    private val firestore: FirebaseFirestore
) : ActRepository {

    override suspend fun saveResult(result: AsthmaControlTestResult): Result<Unit> {
        return try {
            val data: Map<String, Any> = buildMap {
                put("userId", result.userId)
                put("timestamp", result.timestamp)
                put("activityImpairment", result.activityImpairment)
                put("shortnessOfBreath", result.shortnessOfBreath)
                put("nighttimeSymptoms", result.nighttimeSymptoms)
                put("rescueMedicationUse", result.rescueMedicationUse)
                put("selfRatedControl", result.selfRatedControl)
                put("score", result.score)
                result.oralSteroidCourse4w?.let { put("oralSteroidCourse4w", it) }
                result.emergencyVisit4w?.let { put("emergencyVisit4w", it) }
            }

            firestore.collection("act")
                .document(result.userId)
                .collection("results")
                .add(data)

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getLatestResult(userId: String): Result<AsthmaControlTestResult?> {
        return try {
            val results = fetchAll(userId)
            Result.success(results.maxByOrNull { it.timestamp })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getHistory(userId: String, limit: Int): Result<List<AsthmaControlTestResult>> {
        return try {
            val results = fetchAll(userId)
                .sortedByDescending { it.timestamp }
                .take(limit)
            Result.success(results)
        } catch (e: Exception) {
            Result.success(emptyList())
        }
    }

    private suspend fun fetchAll(userId: String): List<AsthmaControlTestResult> {
        val docs = firestore.collection("act")
            .document(userId)
            .collection("results")
            .get().documents

        return docs.mapNotNull { doc ->
            // Respostas, nota e data são obrigatórias (as regras exigem e a nota é a soma).
            // Um resultado incompleto é descartado: um valor padrão inventaria uma nota de ACT.
            try {
                AsthmaControlTestResult(
                    id = doc.id,
                    userId = userId,
                    timestamp = doc.get<Long>("timestamp"),
                    activityImpairment = doc.get<Long>("activityImpairment").toInt(),
                    shortnessOfBreath = doc.get<Long>("shortnessOfBreath").toInt(),
                    nighttimeSymptoms = doc.get<Long>("nighttimeSymptoms").toInt(),
                    rescueMedicationUse = doc.get<Long>("rescueMedicationUse").toInt(),
                    selfRatedControl = doc.get<Long>("selfRatedControl").toInt(),
                    score = doc.get<Long>("score").toInt(),
                    oralSteroidCourse4w = doc.getOrNull<Boolean>("oralSteroidCourse4w"),
                    emergencyVisit4w = doc.getOrNull<Boolean>("emergencyVisit4w")
                )
            } catch (e: Exception) { null }
        }
    }
}
