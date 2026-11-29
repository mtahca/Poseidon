package dev.mugla.poseidon.core.storage

import android.content.Context
import dev.mugla.poseidon.core.ai.AIProviderChoice
import dev.mugla.poseidon.core.ai.ClaudeModelOption
import dev.mugla.poseidon.core.ai.GeminiModelOption
import dev.mugla.poseidon.core.ai.SavedBrief
import dev.mugla.poseidon.core.engine.ConsensusEngine
import dev.mugla.poseidon.core.model.ConsensusSnapshot
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.HistoricalWeatherDay
import dev.mugla.poseidon.core.model.MultiSourceBundle
import dev.mugla.poseidon.core.model.MultiSourceEdition
import dev.mugla.poseidon.core.model.ObservedDayRecord
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.model.SourceDailySummary
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.WeatherSourceID
import dev.mugla.poseidon.core.network.HistoricalWeatherFeed
import dev.mugla.poseidon.core.network.HttpClient
import dev.mugla.poseidon.core.network.MultiSourceFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import kotlin.math.max
import kotlin.math.min

@Serializable
private data class PersistedArchive(
    val history: List<HistoricalWeatherDay> = emptyList(),
    val multiBundle: MultiSourceBundle? = null,
    val editions: List<MultiSourceEdition> = emptyList(),
    val observedDays: Map<String, ObservedDayRecord> = emptyMap()
)

@Serializable
private data class BundledAppleEdition(
    val saved: Double,
    val rows: List<Row> = emptyList()
) {
    @Serializable
    data class Row(
        val day: Double,
        val slots: Int = 0,
        val poseidon: SourceItem? = null,
        val mgm: SourceItem? = null,
        val foreca: SourceItem? = null
    )

    @Serializable
    data class SourceItem(
        val day: Double,
        val low: Double,
        val high: Double,
        val rain: Boolean? = null,
        val detail: String = "",
        val precipitationMM: Double? = null
    )
}

class WeatherArchive(private val context: Context) {
    private val mutex = Mutex()
    private val archiveFile: File = File(context.filesDir, "poseidon_archive_v1.json")
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var archive: PersistedArchive = loadInitialArchive()

    @Volatile
    private var lastBundleAttemptMillis: Long = 0L

    @Volatile
    private var lastHistoryAttemptMillis: Long = 0L

    fun cachedConsensus(): ConsensusSnapshot? {
        val saved = archive
        val bundle = saved.multiBundle ?: return null
        if (bundle.richHourly.isEmpty() && bundle.poseidonPoints.isEmpty()) return null
        val scores = ConsensusEngine.scoreSources(saved.editions, saved.history, saved.observedDays)
        return ConsensusEngine.synthesize(bundle, scores)
    }

    fun savedEditions(): List<MultiSourceEdition> = archive.editions

    fun saveSharedSummary(summary: SharedForecastSummary) {
        prefs.edit().putString(KEY_SHARED_SUMMARY, HttpClient.json.encodeToString(summary)).apply()
    }

    fun loadSharedSummary(): SharedForecastSummary? {
        val raw = prefs.getString(KEY_SHARED_SUMMARY, null) ?: return null
        return runCatching { HttpClient.json.decodeFromString<SharedForecastSummary>(raw) }.getOrNull()
    }

    fun saveBrief(brief: SavedBrief) {
        prefs.edit().putString(KEY_SAVED_BRIEF, HttpClient.json.encodeToString(brief)).apply()
    }

    fun loadBrief(): SavedBrief? {
        val raw = prefs.getString(KEY_SAVED_BRIEF, null) ?: return null
        return runCatching { HttpClient.json.decodeFromString<SavedBrief>(raw) }.getOrNull()
    }

    fun getThemePreference(): String = prefs.getString(KEY_THEME, "system") ?: "system"
    fun setThemePreference(value: String) {
        prefs.edit().putString(KEY_THEME, value).apply()
    }

    fun getAIProvider(keyStore: SecureKeyStore): AIProviderChoice {
        val saved = prefs.getString(KEY_AI_PROVIDER, null)
        if (saved != null) return AIProviderChoice.fromRaw(saved)
        if (keyStore.hasClaudeKey()) return AIProviderChoice.CLAUDE
        if (keyStore.hasGeminiKey()) return AIProviderChoice.GEMINI
        return AIProviderChoice.CLOUD
    }

    fun setAIProvider(choice: AIProviderChoice) {
        prefs.edit().putString(KEY_AI_PROVIDER, choice.rawValue).apply()
    }

    fun getGeminiModel(): GeminiModelOption =
        GeminiModelOption.fromId(prefs.getString(KEY_GEMINI_MODEL, null))

    fun setGeminiModel(opt: GeminiModelOption) {
        prefs.edit().putString(KEY_GEMINI_MODEL, opt.modelId).apply()
    }

    fun getClaudeModel(): ClaudeModelOption =
        ClaudeModelOption.fromId(prefs.getString(KEY_CLAUDE_MODEL, null))

    fun setClaudeModel(opt: ClaudeModelOption) {
        prefs.edit().putString(KEY_CLAUDE_MODEL, opt.modelId).apply()
    }

    suspend fun consensus(force: Boolean = false): ConsensusSnapshot? = coroutineScope {
        val bundleDef = async { multiBundle(force) }
        val historyDef = async { pastWeather() }
        val bundle = bundleDef.await()
        val history = historyDef.await()
        val current = archive
        val scores = ConsensusEngine.scoreSources(current.editions, history, current.observedDays)
        ConsensusEngine.synthesize(bundle, scores)
    }

    suspend fun multiBundle(force: Boolean = false): MultiSourceBundle = mutex.withLock {
        val now = System.currentTimeMillis()
        val cached = archive.multiBundle
        val cachedValid = cached != null &&
            (now - cached.fetchedAtMillis) < 900_000L &&
            (cached.richHourly.isNotEmpty() || cached.poseidonPoints.isNotEmpty())

        if (force || !cachedValid || (now - lastBundleAttemptMillis) >= 900_000L) {
            lastBundleAttemptMillis = now
            refreshMultiBundleLocked()
        }
        archive.multiBundle ?: MultiSourceBundle.EMPTY
    }

    suspend fun pastWeather(nowMillis: Long = System.currentTimeMillis()): List<HistoricalWeatherDay> {
        val window = HistoricalWeatherFeed.dates(nowMillis)
        val windowSet = window.toSet()
        val existing = archive.history.filter { it.date in windowSet }
        if (existing.size < HistoricalWeatherFeed.HISTORY_DAYS &&
            (System.currentTimeMillis() - lastHistoryAttemptMillis) >= 900_000L
        ) {
            lastHistoryAttemptMillis = System.currentTimeMillis()
            val fresh = runCatching { HistoricalWeatherFeed.load(window) }.getOrElse { emptyList() }
            if (fresh.isNotEmpty()) {
                mutex.withLock {
                    val map = LinkedHashMap<String, HistoricalWeatherDay>()
                    archive.history.forEach { map[it.date] = it }
                    fresh.forEach { map[it.date] = it }
                    val merged = window.mapNotNull { map[it] }
                    archive = archive.copy(history = merged)
                    persistLocked()
                }
            }
        }
        return archive.history.filter { it.date in windowSet }
    }

    private suspend fun refreshMultiBundleLocked() {
        val fresh = MultiSourceFeed.fetchAll()
        val readAt = System.currentTimeMillis()
        val old = archive.multiBundle

        var poseidonPoints = fresh.poseidonPoints
        val dailyBySource = LinkedHashMap(fresh.dailyBySource)
        val hourlyBySource = LinkedHashMap(fresh.hourlyBySource)
        val sourceReadAt = LinkedHashMap(fresh.sourceReadAt)

        if (poseidonPoints.isEmpty() && old != null && (old.poseidonPoints.lastOrNull()?.timeMillis ?: 0L) >= readAt) {
            poseidonPoints = old.poseidonPoints
            old.dailyBySource[WeatherSourceID.POSEIDON]?.let { dailyBySource[WeatherSourceID.POSEIDON] = it }
            old.hourlyBySource[WeatherSourceID.POSEIDON]?.let { hourlyBySource[WeatherSourceID.POSEIDON] = it }
            old.sourceReadAt[WeatherSourceID.POSEIDON]?.let { sourceReadAt[WeatherSourceID.POSEIDON] = it }
        }
        val richHourly = if (fresh.richHourly.isEmpty() && old != null && old.richHourly.isNotEmpty()) {
            old.richHourly
        } else {
            fresh.richHourly
        }

        val merged = fresh.copy(
            poseidonPoints = poseidonPoints,
            richHourly = richHourly,
            dailyBySource = dailyBySource,
            hourlyBySource = hourlyBySource,
            sourceReadAt = sourceReadAt
        )

        val observedDays = LinkedHashMap(archive.observedDays)
        val station = merged.officialStation
        if (station != null && !station.isOutlier) {
            val key = TimeFormat.format(station.observedAtMillis, "yyyy-MM-dd", english = true)
            val existing = observedDays[key]
            observedDays[key] = if (existing != null) {
                existing.copy(
                    minTemp = min(existing.minTemp, station.temperature),
                    maxTemp = max(existing.maxTemp, station.temperature),
                    maxRainMM = max(existing.maxRainMM, station.rainMM ?: 0.0),
                    sampleCount = existing.sampleCount + 1
                )
            } else {
                ObservedDayRecord(
                    dateKey = key,
                    minTemp = station.temperature,
                    maxTemp = station.temperature,
                    maxRainMM = station.rainMM ?: 0.0,
                    sampleCount = 1
                )
            }
            if (observedDays.size > 60) {
                observedDays.keys.sorted().take(observedDays.size - 60).forEach { observedDays.remove(it) }
            }
        }

        val editions = archive.editions.toMutableList()
        if (merged.dailyBySource.size >= 2) {
            val idx = editions.indexOfLast { TimeFormat.isSameDay(it.savedAtMillis, readAt) }
            if (idx >= 0) {
                if (merged.dailyBySource.size > editions[idx].dailyBySource.size) {
                    editions[idx] = MultiSourceEdition(readAt, merged.dailyBySource)
                }
            } else {
                editions.add(MultiSourceEdition(readAt, merged.dailyBySource))
                while (editions.size > 90) editions.removeAt(0)
            }
        }

        archive = archive.copy(
            multiBundle = merged,
            editions = editions,
            observedDays = observedDays
        )
        persistLocked()
    }

    private suspend fun persistLocked() = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = HttpClient.json.encodeToString(archive)
            archiveFile.writeText(encoded)
        }
    }

    private fun loadInitialArchive(): PersistedArchive {
        var loaded = runCatching {
            if (archiveFile.exists()) {
                HttpClient.json.decodeFromString<PersistedArchive>(archiveFile.readText())
            } else {
                PersistedArchive()
            }
        }.getOrElse { PersistedArchive() }

        // Seed bundled Mentese-2026-11-22.json (Apple reference date: 2001-01-01T00:00:00Z = 978307200s)
        runCatching {
            val raw = context.assets.open("Mentese-2026-11-22.json").bufferedReader().use { it.readText() }
            val bundled = HttpClient.json.decodeFromString<BundledAppleEdition>(raw)
            val savedMillis = ((bundled.saved + APPLE_EPOCH_OFFSET_SECONDS) * 1000.0).toLong()
            if (loaded.editions.none { TimeFormat.isSameDay(it.savedAtMillis, savedMillis) }) {
                val map = LinkedHashMap<WeatherSourceID, MutableList<SourceDailySummary>>()
                for (row in bundled.rows) {
                    row.poseidon?.let { p ->
                        val dayMs = ((p.day + APPLE_EPOCH_OFFSET_SECONDS) * 1000.0).toLong()
                        map.getOrPut(WeatherSourceID.POSEIDON) { mutableListOf() }.add(
                            SourceDailySummary(
                                source = WeatherSourceID.POSEIDON,
                                dayMillis = dayMs,
                                low = p.low,
                                high = p.high,
                                rainMM = p.precipitationMM,
                                rain = p.rain,
                                detail = p.detail,
                                slots = row.slots
                            )
                        )
                    }
                    row.mgm?.let { m ->
                        val dayMs = ((m.day + APPLE_EPOCH_OFFSET_SECONDS) * 1000.0).toLong()
                        map.getOrPut(WeatherSourceID.MGM) { mutableListOf() }.add(
                            SourceDailySummary(
                                source = WeatherSourceID.MGM,
                                dayMillis = dayMs,
                                low = m.low,
                                high = m.high,
                                rainMM = m.precipitationMM,
                                rain = m.rain,
                                condition = ForecastCondition.fromTurkishPhrase(m.detail),
                                detail = m.detail
                            )
                        )
                    }
                    row.foreca?.let { f ->
                        val dayMs = ((f.day + APPLE_EPOCH_OFFSET_SECONDS) * 1000.0).toLong()
                        map.getOrPut(WeatherSourceID.FORECA) { mutableListOf() }.add(
                            SourceDailySummary(
                                source = WeatherSourceID.FORECA,
                                dayMillis = dayMs,
                                low = f.low,
                                high = f.high,
                                rainMM = f.precipitationMM,
                                rain = f.rain,
                                detail = f.detail
                            )
                        )
                    }
                }
                if (map.isNotEmpty()) {
                    val updated = (loaded.editions + MultiSourceEdition(savedMillis, map))
                        .sortedBy { it.savedAtMillis }
                    loaded = loaded.copy(editions = updated)
                }
            }
        }
        return loaded
    }

    companion object {
        private const val APPLE_EPOCH_OFFSET_SECONDS = 978_307_200.0
        private const val PREFS_NAME = "poseidon_mentese_prefs"
        private const val KEY_SHARED_SUMMARY = "mentese.shared.consensus.v1"
        private const val KEY_SAVED_BRIEF = "mentese.claude.lastBrief.v1"
        private const val KEY_THEME = "mentese.app.theme.v1"
        private const val KEY_AI_PROVIDER = "mentese.ai.provider.v1"
        private const val KEY_GEMINI_MODEL = "mentese.gemini.model.v1"
        private const val KEY_CLAUDE_MODEL = "mentese.claude.model.v1"

        @Volatile
        private var instance: WeatherArchive? = null

        fun getInstance(context: Context): WeatherArchive =
            instance ?: synchronized(this) {
                instance ?: WeatherArchive(context.applicationContext).also { instance = it }
            }
    }
}
