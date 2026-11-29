package dev.mugla.poseidon.wear

import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.network.HttpClient
import dev.mugla.poseidon.core.storage.WeatherArchive

class WearDataListenerService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val archive = WeatherArchive.getInstance(applicationContext)
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == DATA_PATH) {
                val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                val json = dataMap.getString(KEY_PAYLOAD) ?: continue
                val summary = runCatching {
                    HttpClient.json.decodeFromString<SharedForecastSummary>(json)
                }.getOrNull() ?: continue
                archive.saveSharedSummary(summary)
                TileService.getUpdater(applicationContext)
                    .requestUpdate(PoseidonTileService::class.java)
            }
        }
    }

    companion object {
        const val DATA_PATH = "/poseidon/consensus"
        const val KEY_PAYLOAD = "consensus_json"
    }
}
