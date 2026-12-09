package com.afilaxy.data.repository

import com.afilaxy.data.firestore.getOrNull
import com.afilaxy.domain.model.CheckInResponse
import com.afilaxy.domain.model.CheckInType
import com.afilaxy.domain.model.getCurrentTimeMillis
import com.afilaxy.domain.repository.CheckInRepository
import com.afilaxy.util.Logger
import com.afilaxy.util.platformName
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.firestore.FirebaseFirestore
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

class CheckInRepositoryImpl(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) : CheckInRepository {

    companion object {
        /**
         * Versão do formulário gravada em cada check-in; suba sempre que uma mudança no app
         * alterar o significado ou a coleta das respostas. A pesquisa
         * (scripts/export_ml_dataset.py, MIN_CHECKIN_FORM_VERSION) descarta as anteriores.
         *  - sem campo: respostas pré-marcadas e botões rápidos do iOS invertidos
         *    (enviesadas para "bem");
         *  - 2: perguntas sem resposta pré-marcada e botões rápidos corrigidos, mas o
         *    Android ainda só lembrava o check-in matinal em dias de risco >= 45;
         *  - 3: lembrete matinal todo dia nas duas plataformas, mas a tela matinal ainda
         *    mostrava, antes das perguntas, "⚠️ Qualidade do ar baixa hoje: N/100" quando
         *    riskScore >= 45 (N era o índice de risco, não a qualidade do ar);
         *  - 4: tela matinal sem esse aviso;
         *  - 5: check-in noturno ganha a pergunta opcional de remédios de uso diário
         *    (dailyMedication). As respostas das outras perguntas não mudaram.
         */
        const val CHECKIN_FORM_VERSION = 5
    }

    override suspend fun saveCheckIn(response: CheckInResponse): Result<Unit> {
        return try {
            val userId = auth.currentUser?.uid
                ?: return Result.failure(IllegalStateException("Usuário não autenticado"))

            val today = todayKey()
            val docId = "${response.type}_$today"

            val data = mutableMapOf<String, Any?>(
                "userId" to userId,
                "type" to response.type,
                "timestamp" to response.timestamp,
                "morningMoodGood" to response.morningMoodGood,
                "morningEnergyGood" to response.morningEnergyGood,
                "selfCareGood" to response.selfCareGood,
                "rescueInhalerUses" to response.rescueInhalerUses,
                "dailyMedication" to response.dailyMedication,
                "nighttimeAwakening" to response.nighttimeAwakening,
                "daytimeBreathingEase" to response.daytimeBreathingEase,
                "activityAsPlanned" to response.activityAsPlanned,
                "riskScore" to response.riskScore,
                "aqi" to response.aqi,
                "temperature" to response.temperature,
                "humidity" to response.humidity,
                "hourOfDay" to response.hourOfDay,
                "dayOfWeek" to response.dayOfWeek,
                "monthOfYear" to response.monthOfYear,
                "formVersion" to CHECKIN_FORM_VERSION,
                "platform" to platformName()
            )

            firestore.collection("checkins")
                .document(userId)
                .collection("responses")
                .document(docId)
                .set(data)

            Result.success(Unit)
        } catch (e: Exception) {
            Logger.e("CheckInRepository", "Falha ao gravar check-in ${response.type}: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getTodayCheckIn(
        userId: String,
        type: CheckInType
    ): Result<CheckInResponse?> {
        return try {
            val today = todayKey()
            val docId = "${type.name}_$today"
            val doc = firestore.collection("checkins")
                .document(userId)
                .collection("responses")
                .document(docId)
                .get()

            if (!doc.exists) return Result.success(null)

            Result.success(
                CheckInResponse(
                    id = docId,
                    userId = userId,
                    type = doc.getOrNull<String>("type") ?: type.name,
                    timestamp = doc.getOrNull<Long>("timestamp") ?: 0L,
                    morningMoodGood = doc.get("morningMoodGood"),
                    morningEnergyGood = doc.get("morningEnergyGood"),
                    selfCareGood = doc.get("selfCareGood"),
                    rescueInhalerUses = doc.get("rescueInhalerUses"),
                    dailyMedication = doc.get("dailyMedication"),
                    nighttimeAwakening = doc.get("nighttimeAwakening"),
                    daytimeBreathingEase = doc.get("daytimeBreathingEase"),
                    activityAsPlanned = doc.get("activityAsPlanned")
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getRecentCheckIns(
        userId: String,
        days: Int
    ): Result<List<CheckInResponse>> {
        return try {
            val cutoff = getCurrentTimeMillis() - days.toLong() * 24 * 3600 * 1000

            val docs = firestore.collection("checkins")
                .document(userId)
                .collection("responses")
                .where { "timestamp" greaterThanOrEqualTo cutoff }
                .get().documents

            val responses = docs.mapNotNull { doc ->
                try {
                    CheckInResponse(
                        id = doc.id,
                        userId = userId,
                        type = doc.getOrNull<String>("type") ?: "",
                        timestamp = doc.getOrNull<Long>("timestamp") ?: 0L,
                        morningMoodGood = doc.get("morningMoodGood"),
                        morningEnergyGood = doc.get("morningEnergyGood"),
                        selfCareGood = doc.get("selfCareGood"),
                        rescueInhalerUses = doc.get("rescueInhalerUses"),
                        dailyMedication = doc.get("dailyMedication"),
                        nighttimeAwakening = doc.get("nighttimeAwakening"),
                        daytimeBreathingEase = doc.get("daytimeBreathingEase"),
                        activityAsPlanned = doc.get("activityAsPlanned")
                    )
                } catch (e: Exception) { null }
            }

            Result.success(responses)
        } catch (e: Exception) {
            Result.success(emptyList())
        }
    }

    private fun todayKey(): String {
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        return "${now.year}-${now.month.number.toString().padStart(2, '0')}-${now.day.toString().padStart(2, '0')}"
    }
}
