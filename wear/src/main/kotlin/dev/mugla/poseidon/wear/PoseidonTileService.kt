package dev.mugla.poseidon.wear

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Colors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import dev.mugla.poseidon.core.network.ForecastFeed
import dev.mugla.poseidon.core.network.QuickOpenMeteoFeed
import dev.mugla.poseidon.core.storage.WeatherArchive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.guava.future
import kotlin.math.roundToInt

class PoseidonTileService : TileService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        serviceScope.future {
            val archive = WeatherArchive.getInstance(applicationContext)
            var summary = archive.loadSharedSummary()
            if (summary == null || System.currentTimeMillis() - summary.generatedAtMillis > 1_800_000L) {
                val poseidon = runCatching { ForecastFeed.fetchPoints(timeoutSeconds = 10) }.getOrElse { emptyList() }
                val fresh = QuickOpenMeteoFeed.fetchQuickSummary(poseidon, timeoutSeconds = 10)
                if (fresh != null) {
                    archive.saveSharedSummary(fresh)
                    summary = fresh
                }
            }

            val launchAction = ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(packageName)
                        .setClassName(WearMainActivity::class.java.name)
                        .build()
                )
                .build()

            val clickable = ModifiersBuilders.Clickable.Builder()
                .setId("open_poseidon_wear")
                .setOnClick(launchAction)
                .build()

            val content = if (summary != null) {
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .addContent(
                        Text.Builder(applicationContext, "${summary.temperature.roundToInt()}°")
                            .setTypography(Typography.TYPOGRAPHY_DISPLAY1)
                            .setColor(argb(0xFFFFFFFF.toInt()))
                            .build()
                    )
                    .addContent(
                        Text.Builder(
                            applicationContext,
                            "${summary.condition.label.capitalizeTurkish()} · ${summary.todayLow.roundToInt()}°/${summary.todayHigh.roundToInt()}°"
                        )
                            .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                            .setColor(argb(0xFF94DBFF.toInt()))
                            .build()
                    )
                    .addContent(
                        LayoutElementBuilders.Spacer.Builder().setHeight(dp(4f)).build()
                    )
                    .addContent(
                        Text.Builder(applicationContext, summary.headline)
                            .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                            .setMaxLines(2)
                            .setColor(argb(0xFFDDE6F5.toInt()))
                            .build()
                    )
                    .build()
            } else {
                Text.Builder(applicationContext, "Menteşe tahmini bekleniyor")
                    .setTypography(Typography.TYPOGRAPHY_BODY2)
                    .setColor(argb(0xFFFFFFFF.toInt()))
                    .build()
            }

            val layout = PrimaryLayout.Builder(requestParams.deviceConfiguration)
                .setPrimaryLabelTextContent(
                    Text.Builder(applicationContext, "Menteşe")
                        .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                        .setColor(argb(0xFF80E5FF.toInt()))
                        .build()
                )
                .setContent(content)
                .setPrimaryChipContent(
                    CompactChip.Builder(applicationContext, "Detay", clickable, requestParams.deviceConfiguration)
                        .setChipColors(
                            androidx.wear.protolayout.material.ChipColors.primaryChipColors(
                                Colors(0xFF1A73EB.toInt(), 0xFFFFFFFF.toInt(), 0xFF1E2633.toInt(), 0xFFFFFFFF.toInt())
                            )
                        )
                        .build()
                )
                .build()

            val timeline = TimelineBuilders.Timeline.Builder()
                .addTimelineEntry(
                    TimelineBuilders.TimelineEntry.Builder()
                        .setLayout(LayoutElementBuilders.Layout.Builder().setRoot(layout).build())
                        .build()
                )
                .build()

            TileBuilders.Tile.Builder()
                .setResourcesVersion("1")
                .setFreshnessIntervalMillis(1_800_000L)
                .setTileTimeline(timeline)
                .build()
        }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        serviceScope.future {
            ResourceBuilders.Resources.Builder()
                .setVersion("1")
                .build()
        }
}
