package dev.mugla.poseidon

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mugla.poseidon.core.ai.AIProviderChoice
import dev.mugla.poseidon.core.ai.AIWeatherEngine
import dev.mugla.poseidon.core.ai.BriefInput
import dev.mugla.poseidon.core.ai.ClaudeModelOption
import dev.mugla.poseidon.core.ai.GeminiModelOption
import dev.mugla.poseidon.core.ai.SavedBrief
import dev.mugla.poseidon.core.model.ConsensusSnapshot
import dev.mugla.poseidon.core.model.MultiSourceEdition
import dev.mugla.poseidon.core.network.CloudNotificationPrefs
import dev.mugla.poseidon.core.network.CloudWeatherService
import dev.mugla.poseidon.core.storage.InboxState
import dev.mugla.poseidon.core.storage.SecureKeyStore
import dev.mugla.poseidon.core.storage.SummaryInboxRepository
import dev.mugla.poseidon.core.storage.SummaryMessage
import dev.mugla.poseidon.core.storage.SummarySchedule
import dev.mugla.poseidon.core.storage.WeatherArchive
import dev.mugla.poseidon.sync.WearSyncSender
import dev.mugla.poseidon.ui.theme.AppThemePreference
import dev.mugla.poseidon.widget.PoseidonGlanceWidget
import dev.mugla.poseidon.worker.WeatherSyncWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PoseidonUiState(
    val snapshot: ConsensusSnapshot? = null,
    val editions: List<MultiSourceEdition> = emptyList(),
    val loadingForecast: Boolean = false,
    val forecastError: String? = null,
    val savedBrief: SavedBrief? = null,
    val briefProgress: String? = null,
    val briefError: String? = null,
    val themePreference: AppThemePreference = AppThemePreference.SYSTEM,
    val aiProvider: AIProviderChoice = AIProviderChoice.CLOUD,
    val geminiModel: GeminiModelOption = GeminiModelOption.FLASH_38,
    val claudeModel: ClaudeModelOption = ClaudeModelOption.HAIKU,
    val hasGeminiKey: Boolean = false,
    val hasClaudeKey: Boolean = false
)

class PoseidonViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val archive = WeatherArchive.getInstance(appContext)
    private val keyStore = SecureKeyStore(appContext)
    private val inboxRepo = SummaryInboxRepository.getInstance(appContext)

    val inboxState: StateFlow<InboxState> = inboxRepo.state.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = inboxRepo.state.value
    )

    private val _uiState = MutableStateFlow(
        PoseidonUiState(
            snapshot = archive.cachedConsensus(),
            editions = archive.savedEditions(),
            savedBrief = archive.loadBrief(),
            themePreference = AppThemePreference.fromRaw(archive.getThemePreference()),
            aiProvider = archive.getAIProvider(keyStore),
            geminiModel = archive.getGeminiModel(),
            claudeModel = archive.getClaudeModel(),
            hasGeminiKey = keyStore.hasGeminiKey(),
            hasClaudeKey = keyStore.hasClaudeKey()
        )
    )
    val uiState: StateFlow<PoseidonUiState> = _uiState.asStateFlow()

    init {
        WeatherSyncWorker.schedule(appContext)
        refreshForecast(force = false)
        checkInboxForeground()
    }

    fun refreshForecast(force: Boolean = false) {
        if (_uiState.value.loadingForecast) return
        viewModelScope.launch {
            _uiState.update { it.copy(loadingForecast = true) }
            val result = archive.consensus(force = force)
            if (result != null) {
                if (_uiState.value.aiProvider == AIProviderChoice.CLOUD) {
                    runCatching { CloudWeatherService.fetchBrief() }.getOrNull()?.let { cloud ->
                        archive.saveBrief(cloud)
                        _uiState.update { it.copy(savedBrief = cloud) }
                    }
                }
                val aiHeadline = archive.loadBrief()?.text?.headline
                val shared = result.sharedSummary(aiHeadline)
                archive.saveSharedSummary(shared)
                launch { WearSyncSender.push(appContext, shared) }
                launch { PoseidonGlanceWidget.refreshAll(appContext) }

                _uiState.update {
                    it.copy(
                        snapshot = result,
                        editions = archive.savedEditions(),
                        loadingForecast = false,
                        forecastError = null
                    )
                }
            } else {
                val hasCached = _uiState.value.snapshot != null
                _uiState.update {
                    it.copy(
                        loadingForecast = false,
                        forecastError = if (hasCached) {
                            "Güncel veriler alınamadı, kayıtlı tahmin gösteriliyor."
                        } else {
                            "Tahmin kaynaklarına ulaşılamadı. İnternet bağlantınızı kontrol edip yenileyin."
                        }
                    )
                }
            }
        }
    }

    fun generateBrief(providerOverride: AIProviderChoice? = null) {
        if (_uiState.value.briefProgress != null) return
        val provider = providerOverride ?: _uiState.value.aiProvider
        viewModelScope.launch {
            _uiState.update { it.copy(briefError = null, briefProgress = "8 kaynak ve istasyon verileri toplanıyor…") }
            runCatching {
                if (provider == AIProviderChoice.CLOUD) {
                    _uiState.update { it.copy(briefProgress = "Bulut AI sentezi alınıyor…") }
                    val cloudBrief = runCatching { CloudWeatherService.fetchBrief() }.getOrNull()
                    if (cloudBrief != null) {
                        archive.saveBrief(cloudBrief)
                        _uiState.update { it.copy(savedBrief = cloudBrief, briefProgress = null) }
                        syncSharedWithHeadline(cloudBrief.text.headline)
                        return@launch
                    }
                }
                val snap = archive.consensus(force = false)
                    ?: throw IllegalStateException("Güncel tahmin alınamadı. Biraz sonra tekrar deneyin.")
                val past = archive.pastWeather()
                val input = BriefInput.fromConsensus(snap, past = past)
                val stepMsg = if (provider == AIProviderChoice.ON_DEVICE || provider == AIProviderChoice.CLOUD) {
                    "Cihaz içi meteoroloji sentezi hazırlanıyor…"
                } else {
                    "${provider.shortTitle} tahminleri analiz ediyor…"
                }
                _uiState.update { it.copy(briefProgress = stepMsg) }
                val text = AIWeatherEngine.interpret(
                    input = input,
                    provider = provider,
                    geminiKey = keyStore.readGeminiKey(),
                    geminiModel = _uiState.value.geminiModel,
                    claudeKey = keyStore.readClaudeKey(),
                    claudeModel = _uiState.value.claudeModel
                )
                val saved = SavedBrief(input, text)
                archive.saveBrief(saved)
                _uiState.update { it.copy(savedBrief = saved, briefProgress = null) }
                syncSharedWithHeadline(text.headline)
            }.onFailure { err ->
                _uiState.update { it.copy(briefProgress = null, briefError = err.message ?: "Sentez oluşturulamadı.") }
            }
        }
    }

    private suspend fun syncSharedWithHeadline(headline: String?) {
        val snap = _uiState.value.snapshot ?: archive.consensus(force = false) ?: return
        val shared = snap.sharedSummary(headline)
        archive.saveSharedSummary(shared)
        WearSyncSender.push(appContext, shared)
        PoseidonGlanceWidget.refreshAll(appContext)
    }

    fun checkInboxForeground() {
        viewModelScope.launch {
            val newMsgs = inboxRepo.checkAndGenerateDue()
            newMsgs.forEach { (msg, _) ->
                WeatherSyncWorker.postNotification(appContext, msg)
            }
        }
    }

    fun setTheme(pref: AppThemePreference) {
        archive.setThemePreference(pref.rawValue)
        _uiState.update { it.copy(themePreference = pref) }
    }

    fun setAIProvider(choice: AIProviderChoice) {
        archive.setAIProvider(choice)
        _uiState.update { it.copy(aiProvider = choice) }
    }

    fun setGeminiModel(opt: GeminiModelOption) {
        archive.setGeminiModel(opt)
        _uiState.update { it.copy(geminiModel = opt) }
    }

    fun setClaudeModel(opt: ClaudeModelOption) {
        archive.setClaudeModel(opt)
        _uiState.update { it.copy(claudeModel = opt) }
    }

    fun saveGeminiKey(key: String) {
        keyStore.saveGeminiKey(key)
        _uiState.update { it.copy(hasGeminiKey = true) }
    }

    fun removeGeminiKey() {
        keyStore.removeGeminiKey()
        _uiState.update { it.copy(hasGeminiKey = false) }
    }

    fun saveClaudeKey(key: String) {
        keyStore.saveClaudeKey(key)
        _uiState.update { it.copy(hasClaudeKey = true) }
    }

    fun removeClaudeKey() {
        keyStore.removeClaudeKey()
        _uiState.update { it.copy(hasClaudeKey = false) }
    }

    fun setScheduleEnabled(period: SummarySchedule, enabled: Boolean) {
        inboxRepo.setScheduleEnabled(period, enabled)
        WeatherSyncWorker.schedule(appContext)
    }

    fun updateAlertPrefs(transform: (CloudNotificationPrefs) -> CloudNotificationPrefs) {
        inboxRepo.updateAlertPrefs(transform)
        WeatherSyncWorker.schedule(appContext)
    }

    fun removeMessage(message: SummaryMessage) {
        inboxRepo.removeMessage(message.id)
    }
}
