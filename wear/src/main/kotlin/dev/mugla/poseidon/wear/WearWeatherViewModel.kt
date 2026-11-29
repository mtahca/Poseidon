package dev.mugla.poseidon.wear

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.network.ForecastFeed
import dev.mugla.poseidon.core.network.HttpClient
import dev.mugla.poseidon.core.network.QuickOpenMeteoFeed
import dev.mugla.poseidon.core.storage.WeatherArchive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WearWeatherUiState(
    val summary: SharedForecastSummary? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

class WearWeatherViewModel(application: Application) : AndroidViewModel(application), DataClient.OnDataChangedListener {
    private val appContext = application.applicationContext
    private val archive = WeatherArchive.getInstance(appContext)
    private val dataClient = Wearable.getDataClient(appContext)

    private val _uiState = MutableStateFlow(WearWeatherUiState(summary = archive.loadSharedSummary()))
    val uiState: StateFlow<WearWeatherUiState> = _uiState.asStateFlow()

    init {
        runCatching { dataClient.addListener(this) }
        val existing = _uiState.value.summary
        if (existing == null || System.currentTimeMillis() - existing.generatedAtMillis > 900_000L) {
            refresh()
        }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { dataClient.removeListener(this) }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearDataListenerService.DATA_PATH) {
                val json = DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearDataListenerService.KEY_PAYLOAD)
                    ?: continue
                val decoded = runCatching {
                    HttpClient.json.decodeFromString<SharedForecastSummary>(json)
                }.getOrNull() ?: continue
                archive.saveSharedSummary(decoded)
                _uiState.update { it.copy(summary = decoded, failed = false) }
                TileService.getUpdater(appContext).requestUpdate(PoseidonTileService::class.java)
            }
        }
    }

    fun refresh() {
        if (_uiState.value.loading) return
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            val poseidon = runCatching { ForecastFeed.fetchPoints(timeoutSeconds = 12) }.getOrElse { emptyList() }
            val fresh = QuickOpenMeteoFeed.fetchQuickSummary(poseidon, timeoutSeconds = 12)
            if (fresh != null) {
                val existing = _uiState.value.summary
                val mergedHeadline = if (existing != null &&
                    System.currentTimeMillis() - existing.generatedAtMillis < 21_600_000L &&
                    existing.sourceCount >= 3
                ) {
                    existing.headline
                } else {
                    fresh.headline
                }
                val finalSummary = fresh.copy(headline = mergedHeadline)
                archive.saveSharedSummary(finalSummary)
                _uiState.update { it.copy(summary = finalSummary, loading = false, failed = false) }
                TileService.getUpdater(appContext).requestUpdate(PoseidonTileService::class.java)
            } else {
                _uiState.update { it.copy(loading = false, failed = true) }
            }
        }
    }
}
