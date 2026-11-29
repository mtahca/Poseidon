package dev.mugla.poseidon.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.mugla.poseidon.MainActivity
import dev.mugla.poseidon.R
import dev.mugla.poseidon.core.ai.AIProviderChoice
import dev.mugla.poseidon.core.network.CloudWeatherService
import dev.mugla.poseidon.core.storage.SecureKeyStore
import dev.mugla.poseidon.core.storage.SummaryInboxRepository
import dev.mugla.poseidon.core.storage.SummaryMessage
import dev.mugla.poseidon.core.storage.WeatherArchive
import dev.mugla.poseidon.sync.WearSyncSender
import dev.mugla.poseidon.widget.PoseidonGlanceWidget
import java.util.concurrent.TimeUnit

class WeatherSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val archive = WeatherArchive.getInstance(applicationContext)
        val keyStore = SecureKeyStore(applicationContext)
        val inbox = SummaryInboxRepository.getInstance(applicationContext)

        // 1. Refresh consensus + Cloud AI brief (if active) + Widget + Wear sync
        val snap = archive.consensus(force = false)
        if (snap != null) {
            if (archive.getAIProvider(keyStore) == AIProviderChoice.CLOUD) {
                runCatching { CloudWeatherService.fetchBrief() }.getOrNull()?.let { archive.saveBrief(it) }
            }
            val aiHeadline = archive.loadBrief()?.text?.headline
            val shared = snap.sharedSummary(aiHeadline)
            archive.saveSharedSummary(shared)
            WearSyncSender.push(applicationContext, shared)
            PoseidonGlanceWidget.refreshAll(applicationContext)
        }

        // 2. Check due daily/weekly summaries & cloud weather alerts
        val newMessages = inbox.checkAndGenerateDue()
        if (newMessages.isNotEmpty()) {
            ensureChannel(applicationContext)
            newMessages.forEach { (msg, _) ->
                postNotification(applicationContext, msg)
            }
        }

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "poseidon_mentese_sync"
        private const val CHANNEL_ID = "poseidon_weather_alerts"
        const val EXTRA_OPEN_MESSAGE_ID = "open_message_id"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<WeatherSyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Menteşe Hava Özetleri ve Uyarılar",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Günlük/haftalık hava özetleri ve yağış, ayaz, rüzgâr uyarıları"
                    }
                    manager.createNotificationChannel(channel)
                }
            }
        }

        fun postNotification(context: Context, message: SummaryMessage) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return

            ensureChannel(context)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_MESSAGE_ID, message.id)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                message.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_weather)
                .setContentTitle(message.displayTitle)
                .setContentText(message.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message.text))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
            NotificationManagerCompat.from(context).notify(message.id.hashCode(), notif)
        }
    }
}
