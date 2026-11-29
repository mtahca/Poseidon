package dev.mugla.poseidon.core.storage

import android.content.Context
import dev.mugla.poseidon.core.ai.AIWeatherEngine
import dev.mugla.poseidon.core.ai.BriefInput
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.network.CloudNotificationPrefs
import dev.mugla.poseidon.core.network.CloudWeatherService
import dev.mugla.poseidon.core.network.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.DayOfWeek

@Serializable
enum class SummarySchedule(
    val title: String,
    val label: String,
    val iconKey: String,
    private val intervalDays: Long
) {
    DAILY("Günlük hava özeti", "Her gün 09.00", "sun", 1L),
    WEEKLY("Haftalık hava özeti", "Pazar 20.00", "calendar", 7L);

    fun latestOccurrenceMillis(nowMillis: Long): Long {
        val zdt = TimeFormat.zonedDateTime(nowMillis)
        val today = zdt.toLocalDate()
        val targetDate = if (this == DAILY) {
            today
        } else {
            val daysSinceSunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) 0L else today.dayOfWeek.value.toLong()
            today.minusDays(daysSinceSunday)
        }
        val hour = if (this == DAILY) 9 else 20
        val candidate = targetDate.atTime(hour, 0).atZone(TimeFormat.istanbulZone).toInstant().toEpochMilli()
        return if (candidate <= nowMillis) candidate else TimeFormat.addDays(candidate, -intervalDays)
    }

    fun expiresAfterMillis(occurrenceMillis: Long): Long {
        val dayStart = TimeFormat.startOfDayMillis(occurrenceMillis)
        return TimeFormat.addDays(dayStart, if (this == DAILY) 1L else 2L)
    }

    fun forecastStartMillis(occurrenceMillis: Long): Long {
        val dayStart = TimeFormat.startOfDayMillis(occurrenceMillis)
        return TimeFormat.addDays(dayStart, if (this == DAILY) 0L else 1L)
    }
}

@Serializable
data class SummaryMessage(
    val period: SummarySchedule,
    val scheduledMillis: Long,
    val createdMillis: Long,
    val text: String,
    val sources: List<String>,
    val customID: String? = null,
    val customTitle: String? = null,
    val customIcon: String? = null
) {
    val id: String
        get() = customID ?: "mugla.summary.${period.name.lowercase()}.${scheduledMillis / 1000L}"

    val displayTitle: String get() = customTitle ?: period.title
    val displayIconKey: String get() = customIcon ?: period.iconKey
}

@Serializable
private data class InboxArchive(
    val messages: List<SummaryMessage> = emptyList(),
    val completed: Map<SummarySchedule, Long> = emptyMap(),
    val attempts: Map<SummarySchedule, Attempt> = emptyMap(),
    val deliveredAlertIDs: List<String> = emptyList()
) {
    @Serializable
    data class Attempt(
        val occurrenceMillis: Long,
        val lastMillis: Long,
        val count: Int
    )
}

data class InboxState(
    val messages: List<SummaryMessage> = emptyList(),
    val enabledSchedules: Set<SummarySchedule> = emptySet(),
    val alertPrefs: CloudNotificationPrefs = CloudNotificationPrefs()
) {
    val hasAnyAlertsEnabled: Boolean
        get() = enabledSchedules.isNotEmpty() || alertPrefs.rainAlert || alertPrefs.coldAlert || alertPrefs.windAlert
}

class SummaryInboxRepository(
    context: Context,
    private val weatherArchive: WeatherArchive,
    private val keyStore: SecureKeyStore
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private var archive: InboxArchive = loadArchive()
    private val _state = MutableStateFlow(
        InboxState(
            messages = archive.messages,
            enabledSchedules = loadEnabledSchedules(),
            alertPrefs = loadAlertPrefs()
        )
    )
    val state: StateFlow<InboxState> = _state.asStateFlow()

    @Volatile
    private var lastAlertCheckMillis: Long = 0L

    fun setScheduleEnabled(period: SummarySchedule, enabled: Boolean) {
        val current = _state.value
        val nextSet = if (enabled) current.enabledSchedules + period else current.enabledSchedules - period
        val nextAlertPrefs = when (period) {
            SummarySchedule.DAILY -> current.alertPrefs.copy(dailySummary = enabled)
            SummarySchedule.WEEKLY -> current.alertPrefs.copy(weeklySummary = enabled)
        }
        prefs.edit()
            .putStringSet(KEY_ENABLED, nextSet.map { it.name }.toSet())
            .putString(KEY_ALERT_PREFS, HttpClient.json.encodeToString(nextAlertPrefs))
            .apply()
        _state.value = current.copy(enabledSchedules = nextSet, alertPrefs = nextAlertPrefs)
    }

    fun updateAlertPrefs(transform: (CloudNotificationPrefs) -> CloudNotificationPrefs) {
        val current = _state.value
        val next = transform(current.alertPrefs)
        prefs.edit().putString(KEY_ALERT_PREFS, HttpClient.json.encodeToString(next)).apply()
        _state.value = current.copy(alertPrefs = next)
    }

    fun removeMessage(id: String) {
        archive = archive.copy(messages = archive.messages.filterNot { it.id == id })
        persistArchive()
        _state.value = _state.value.copy(messages = archive.messages)
    }

    /**
     * Checks Cloudflare Worker smart alerts and generates due daily/weekly summaries.
     * Returns newly created messages that should be posted as system notifications (respecting quiet hours).
     */
    suspend fun checkAndGenerateDue(): List<Pair<SummaryMessage, Boolean>> = mutex.withLock {
        val st = _state.value
        if (!st.hasAnyAlertsEnabled) return emptyList()
        val toNotify = mutableListOf<Pair<SummaryMessage, Boolean>>()

        // 1. Cloud alerts
        val now = System.currentTimeMillis()
        if ((st.alertPrefs.rainAlert || st.alertPrefs.coldAlert || st.alertPrefs.windAlert) &&
            (now - lastAlertCheckMillis) >= 600_000L
        ) {
            lastAlertCheckMillis = now
            val feed = runCatching { CloudWeatherService.fetchAlerts() }.getOrNull()
            if (feed != null) {
                val seen = archive.deliveredAlertIDs.toMutableSet()
                val updatedMessages = archive.messages.toMutableList()
                val updatedAlertIds = archive.deliveredAlertIDs.toMutableList()
                for (ev in feed.events) {
                    if (!st.alertPrefs.allows(ev.kind) || ev.id in seen) continue
                    val iconKey = when (ev.kind) {
                        "rainAlert" -> "rain"
                        "coldAlert" -> "cold"
                        "windAlert" -> "wind"
                        else -> "warning"
                    }
                    val msg = SummaryMessage(
                        period = SummarySchedule.DAILY,
                        scheduledMillis = now,
                        createdMillis = now,
                        text = ev.body,
                        sources = listOf("Bulut Uyarı"),
                        customID = "mugla.summary.alert.${ev.id}",
                        customTitle = ev.title,
                        customIcon = iconKey
                    )
                    seen.add(ev.id)
                    updatedAlertIds.add(ev.id)
                    updatedMessages.add(0, msg)
                    toNotify.add(msg to (ev.severity == "high"))
                }
                if (toNotify.isNotEmpty()) {
                    archive = archive.copy(
                        messages = updatedMessages,
                        deliveredAlertIDs = updatedAlertIds.takeLast(60)
                    )
                    persistArchive()
                    _state.value = _state.value.copy(messages = archive.messages)
                }
            }
        }

        // 2. Due scheduled summaries
        for (period in SummarySchedule.entries) {
            if (period !in _state.value.enabledSchedules) continue
            val currentMillis = System.currentTimeMillis()
            val occ = period.latestOccurrenceMillis(currentMillis)
            val ready = readyAt(period, occ, currentMillis)
            if (ready == null || ready > currentMillis) continue

            val prevAttempt = archive.attempts[period]
            val nextAttempts = archive.attempts.toMutableMap()
            nextAttempts[period] = InboxArchive.Attempt(
                occurrenceMillis = occ,
                lastMillis = currentMillis,
                count = if (prevAttempt?.occurrenceMillis == occ) prevAttempt.count + 1 else 1
            )
            archive = archive.copy(attempts = nextAttempts)
            persistArchive()

            runCatching {
                val snap = weatherArchive.consensus(force = false) ?: return@runCatching
                val past = weatherArchive.pastWeather(currentMillis)
                val input = BriefInput.fromConsensus(
                    consensus = snap,
                    startingOnMillis = period.forecastStartMillis(occ),
                    dayCount = if (period == SummarySchedule.DAILY) 1 else 7,
                    past = past,
                    nowMillis = currentMillis
                )
                val text = AIWeatherEngine.scheduledSummary(
                    input = input,
                    period = period,
                    provider = weatherArchive.getAIProvider(keyStore),
                    geminiKey = keyStore.readGeminiKey(),
                    geminiModel = weatherArchive.getGeminiModel(),
                    claudeKey = keyStore.readClaudeKey(),
                    claudeModel = weatherArchive.getClaudeModel()
                )
                val created = System.currentTimeMillis()
                if (created < period.expiresAfterMillis(occ)) {
                    val msg = SummaryMessage(
                        period = period,
                        scheduledMillis = occ,
                        createdMillis = created,
                        text = text,
                        sources = input.sources
                    )
                    val nextCompleted = archive.completed.toMutableMap().apply { put(period, occ) }
                    archive = archive.copy(
                        messages = listOf(msg) + archive.messages,
                        completed = nextCompleted
                    )
                    persistArchive()
                    _state.value = _state.value.copy(messages = archive.messages)
                    toNotify.add(msg to false)
                }
            }
        }

        // Filter quiet hours (23:00 - 07:00 TSİ) unless high-severity bypass
        val hour = TimeFormat.hourOfDay(System.currentTimeMillis())
        val isQuiet = hour >= 23 || hour < 7
        return toNotify.filter { (_, bypassQuiet) ->
            !(isQuiet && _state.value.alertPrefs.quietHours && !bypassQuiet)
        }
    }

    private fun readyAt(period: SummarySchedule, occMillis: Long, nowMillis: Long): Long? {
        val cutoff = period.expiresAfterMillis(occMillis)
        val lastCompleted = archive.completed[period] ?: Long.MIN_VALUE
        if (lastCompleted >= occMillis || nowMillis >= cutoff) return null
        val attempt = archive.attempts[period]
        if (attempt == null || attempt.occurrenceMillis != occMillis) return nowMillis
        val retry = attempt.lastMillis + RETRY_DELAY_MS
        return if (attempt.count < MAX_ATTEMPTS && retry < cutoff) maxOf(nowMillis, retry) else null
    }

    private fun persistArchive() {
        prefs.edit().putString(KEY_ARCHIVE, HttpClient.json.encodeToString(archive)).apply()
    }

    private fun loadArchive(): InboxArchive {
        val raw = prefs.getString(KEY_ARCHIVE, null) ?: return InboxArchive()
        return runCatching { HttpClient.json.decodeFromString<InboxArchive>(raw) }.getOrElse { InboxArchive() }
    }

    private fun loadEnabledSchedules(): Set<SummarySchedule> {
        val raw = prefs.getStringSet(KEY_ENABLED, emptySet()).orEmpty()
        return raw.mapNotNull { runCatching { SummarySchedule.valueOf(it) }.getOrNull() }.toSet()
    }

    private fun loadAlertPrefs(): CloudNotificationPrefs {
        val raw = prefs.getString(KEY_ALERT_PREFS, null) ?: return CloudNotificationPrefs()
        return runCatching { HttpClient.json.decodeFromString<CloudNotificationPrefs>(raw) }
            .getOrElse { CloudNotificationPrefs() }
    }

    companion object {
        private const val PREFS_NAME = "poseidon_inbox_prefs"
        private const val KEY_ARCHIVE = "mugla.summary.inbox.v1"
        private const val KEY_ENABLED = "mugla.summary.enabled.v1"
        private const val KEY_ALERT_PREFS = "mentese.cloud.notif.prefs.v1"
        private const val RETRY_DELAY_MS = 3_600_000L
        private const val MAX_ATTEMPTS = 3

        @Volatile
        private var instance: SummaryInboxRepository? = null

        fun getInstance(context: Context): SummaryInboxRepository =
            instance ?: synchronized(this) {
                instance ?: SummaryInboxRepository(
                    context = context.applicationContext,
                    weatherArchive = WeatherArchive.getInstance(context),
                    keyStore = SecureKeyStore(context)
                ).also { instance = it }
            }
    }
}
