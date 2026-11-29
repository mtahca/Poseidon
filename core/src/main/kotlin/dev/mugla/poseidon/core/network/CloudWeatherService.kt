package dev.mugla.poseidon.core.network

import dev.mugla.poseidon.core.ai.BriefException
import dev.mugla.poseidon.core.ai.BriefInput
import dev.mugla.poseidon.core.ai.BriefText
import dev.mugla.poseidon.core.ai.SavedBrief
import kotlinx.serialization.Serializable

@Serializable
data class CloudAlertEvent(
    val id: String,
    val kind: String,
    val severity: String,
    val title: String,
    val body: String,
    val createdAt: String? = null
)

@Serializable
data class CloudAlertFeed(
    val updatedAt: String = "",
    val asOfLocal: String = "",
    val dailySummary: String = "",
    val weeklySummary: String = "",
    val events: List<CloudAlertEvent> = emptyList()
)

@Serializable
data class CloudNotificationPrefs(
    val dailySummary: Boolean = true,
    val weeklySummary: Boolean = true,
    val rainAlert: Boolean = true,
    val coldAlert: Boolean = true,
    val windAlert: Boolean = true,
    val quietHours: Boolean = true
) {
    fun allows(kind: String): Boolean = when (kind) {
        "dailySummary" -> dailySummary
        "weeklySummary" -> weeklySummary
        "rainAlert" -> rainAlert
        "coldAlert" -> coldAlert
        "windAlert" -> windAlert
        else -> true
    }
}

object CloudWeatherService {
    const val BASE_URL = "https://poseidon-mentese.teknofikir.workers.dev"

    @Serializable
    private data class CloudBriefResponse(
        val generatedAt: String? = null,
        val asOfLocal: String = "",
        val sources: List<String>? = null,
        val liveStation: BriefInput.LiveStation? = null,
        val days: List<DayItem>? = null,
        val text: BriefText
    ) {
        @Serializable
        data class DayItem(
            val date: String,
            val poseidonSlots: Int? = null,
            val consensus: BriefInput.ConsensusValues? = null,
            val allModels: Map<String, BriefInput.Values>? = null
        )
    }

    suspend fun fetchBrief(timeoutSeconds: Long = 14): SavedBrief {
        val raw = runCatching {
            HttpClient.getText("$BASE_URL/mentese/brief.json", timeoutSeconds = timeoutSeconds)
        }.getOrElse {
            throw BriefException("Bulut sentez servisine ulaşılamadı.")
        }
        val decoded = HttpClient.json.decodeFromString<CloudBriefResponse>(raw)
        val briefDays = decoded.days.orEmpty().map { d ->
            BriefInput.Day(
                date = d.date,
                poseidonSlots = d.poseidonSlots ?: 0,
                poseidon = d.allModels?.get("Poseidon"),
                mgm = d.allModels?.get("MGM"),
                foreca = d.allModels?.get("Foreca"),
                consensus = d.consensus,
                allModels = d.allModels
            )
        }
        val input = BriefInput(
            asOfLocal = decoded.asOfLocal,
            days = briefDays,
            todayRemainingPoseidon = emptyList(),
            historicalWeather = null,
            modelScores = null,
            liveStation = decoded.liveStation
        )
        return SavedBrief(input = input, text = decoded.text)
    }

    suspend fun fetchAlerts(timeoutSeconds: Long = 12): CloudAlertFeed {
        val raw = HttpClient.getText("$BASE_URL/mentese/alerts.json", timeoutSeconds = timeoutSeconds)
        return HttpClient.json.decodeFromString<CloudAlertFeed>(raw)
    }
}
