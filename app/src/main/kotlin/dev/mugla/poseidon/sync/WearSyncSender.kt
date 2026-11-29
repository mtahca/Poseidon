package dev.mugla.poseidon.sync

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.network.HttpClient
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString

/**
 * Mirrors WatchSyncManager.swift on Android using Wear OS Wearable Data Layer API.
 */
object WearSyncSender {
    const val DATA_PATH = "/poseidon/consensus"
    const val KEY_PAYLOAD = "consensus_json"
    const val KEY_TIMESTAMP = "updated_at"

    suspend fun push(context: Context, summary: SharedForecastSummary) {
        runCatching {
            val payload = HttpClient.json.encodeToString(summary)
            val request = PutDataMapRequest.create(DATA_PATH).apply {
                dataMap.putString(KEY_PAYLOAD, payload)
                dataMap.putLong(KEY_TIMESTAMP, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context.applicationContext).putDataItem(request).await()
        }
    }
}
