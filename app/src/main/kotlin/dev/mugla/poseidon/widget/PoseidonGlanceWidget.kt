package dev.mugla.poseidon.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.mugla.poseidon.MainActivity
import dev.mugla.poseidon.R
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import dev.mugla.poseidon.core.network.ForecastFeed
import dev.mugla.poseidon.core.network.QuickOpenMeteoFeed
import dev.mugla.poseidon.core.storage.WeatherArchive
import kotlin.math.roundToInt

class PoseidonGlanceWidget : GlanceAppWidget() {

    companion object {
        private val SMALL = DpSize(130.dp, 130.dp)
        private val MEDIUM = DpSize(250.dp, 130.dp)
        private val LARGE = DpSize(250.dp, 260.dp)

        suspend fun refreshAll(context: Context) {
            runCatching {
                PoseidonGlanceWidget().updateAll(context.applicationContext)
            }
        }
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val archive = WeatherArchive.getInstance(context)
        val cached = archive.loadSharedSummary()
        val now = System.currentTimeMillis()
        val summary = if (cached != null && (now - cached.generatedAtMillis) < 1_500_000L) {
            cached
        } else {
            val poseidon = runCatching { ForecastFeed.fetchPoints(timeoutSeconds = 10) }.getOrElse { emptyList() }
            QuickOpenMeteoFeed.fetchQuickSummary(poseidon, timeoutSeconds = 10)?.also {
                archive.saveSharedSummary(it)
            } ?: cached
        }

        provideContent {
            val size = LocalSize.current
            WidgetContent(summary = summary, size = size)
        }
    }
}

class PoseidonWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PoseidonGlanceWidget()
}

@Composable
private fun WidgetContent(summary: SharedForecastSummary?, size: DpSize) {
    val bgRes = when {
        summary == null -> R.drawable.widget_bg_clear
        !summary.isDaylight -> R.drawable.widget_bg_night
        summary.condition == ForecastCondition.RAIN || summary.condition == ForecastCondition.THUNDERSTORM -> R.drawable.widget_bg_rain
        summary.condition == ForecastCondition.CLEAR || summary.condition == ForecastCondition.PARTLY_CLOUDY -> R.drawable.widget_bg_clear
        else -> R.drawable.widget_bg_cloudy
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(ImageProvider(bgRes))
            .clickable(actionStartActivity<MainActivity>())
            .padding(14.dp)
    ) {
        if (summary == null) {
            Column(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Menteşe",
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                )
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    text = "Tahmin yüklemek için dokunun",
                    style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.85f)), fontSize = 12.sp)
                )
            }
        } else if (size.width >= 240.dp && size.height >= 240.dp) {
            LargeWidgetLayout(summary)
        } else if (size.width >= 240.dp) {
            MediumWidgetLayout(summary)
        } else {
            SmallWidgetLayout(summary)
        }
    }
}

@Composable
private fun SmallWidgetLayout(s: SharedForecastSummary) {
    val white = ColorProvider(Color.White)
    val softWhite = ColorProvider(Color.White.copy(alpha = 0.86f))

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Menteşe",
                style = TextStyle(color = white, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = conditionEmoji(s.condition, s.isDaylight),
                style = TextStyle(fontSize = 16.sp)
            )
        }
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = "${s.temperature.roundToInt()}°",
            style = TextStyle(color = white, fontSize = 38.sp, fontWeight = FontWeight.Bold)
        )
        Text(
            text = s.condition.label.capitalizeTurkish(),
            style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        Spacer(GlanceModifier.defaultWeight())
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                text = "${s.todayLow.roundToInt()}° / ${s.todayHigh.roundToInt()}°",
                style = TextStyle(color = softWhite, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            )
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = if (s.precipProbability >= 20) "💧%${s.precipProbability}" else "Hiss. ${s.feelsLike.roundToInt()}°",
                style = TextStyle(color = softWhite, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            )
        }
    }
}

@Composable
private fun MediumWidgetLayout(s: SharedForecastSummary) {
    val white = ColorProvider(Color.White)
    val softWhite = ColorProvider(Color.White.copy(alpha = 0.84f))

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(
                    text = "Menteşe, Muğla",
                    style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${s.temperature.roundToInt()}°",
                        style = TextStyle(color = white, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    )
                    Spacer(GlanceModifier.width(8.dp))
                    Column {
                        Text(
                            text = s.condition.label.capitalizeTurkish(),
                            style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        )
                        Text(
                            text = "${s.todayLow.roundToInt()}° / ${s.todayHigh.roundToInt()}° · Hiss. ${s.feelsLike.roundToInt()}°",
                            style = TextStyle(color = softWhite, fontSize = 11.sp)
                        )
                    }
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = conditionEmoji(s.condition, s.isDaylight),
                style = TextStyle(fontSize = 28.sp)
            )
        }

        Spacer(GlanceModifier.defaultWeight())

        // 6-hour mini strip
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(ColorProvider(Color.White.copy(alpha = 0.16f)))
                .padding(vertical = 6.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            s.hourly.take(6).forEach { hr ->
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = TimeFormat.format(hr.timeMillis, "HH"),
                        style = TextStyle(color = softWhite, fontSize = 10.sp)
                    )
                    Text(
                        text = conditionEmoji(hr.condition, hr.isDaylight),
                        style = TextStyle(fontSize = 12.sp)
                    )
                    Text(
                        text = "${hr.temperature.roundToInt()}°",
                        style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun LargeWidgetLayout(s: SharedForecastSummary) {
    val white = ColorProvider(Color.White)
    val softWhite = ColorProvider(Color.White.copy(alpha = 0.84f))

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column {
                Text("Menteşe, Muğla", style = TextStyle(color = white, fontSize = 14.sp, fontWeight = FontWeight.Bold))
                Text("${s.temperature.roundToInt()}°", style = TextStyle(color = white, fontSize = 42.sp, fontWeight = FontWeight.Bold))
            }
            Spacer(GlanceModifier.defaultWeight())
            Column(horizontalAlignment = Alignment.End) {
                Text(conditionEmoji(s.condition, s.isDaylight), style = TextStyle(fontSize = 30.sp))
                Text(s.condition.label.capitalizeTurkish(), style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                Text("${s.todayLow.roundToInt()}° / ${s.todayHigh.roundToInt()}°", style = TextStyle(color = softWhite, fontSize = 11.sp))
            }
        }

        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = s.headline,
            style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.92f)), fontSize = 12.sp),
            maxLines = 2
        )

        Spacer(GlanceModifier.height(8.dp))

        // 6-hour strip
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(ColorProvider(Color.White.copy(alpha = 0.16f)))
                .padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
            s.hourly.take(6).forEach { hr ->
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(TimeFormat.format(hr.timeMillis, "HH"), style = TextStyle(color = softWhite, fontSize = 10.sp))
                    Text(conditionEmoji(hr.condition, hr.isDaylight), style = TextStyle(fontSize = 12.sp))
                    Text("${hr.temperature.roundToInt()}°", style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Bold))
                }
            }
        }

        Spacer(GlanceModifier.height(8.dp))

        // 4-day outlook
        s.daily.take(4).forEach { d ->
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = TimeFormat.format(d.dayMillis, "EEE"),
                    style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    modifier = GlanceModifier.width(38.dp)
                )
                Text(
                    text = conditionEmoji(d.condition, true),
                    style = TextStyle(fontSize = 13.sp),
                    modifier = GlanceModifier.width(24.dp)
                )
                Text(
                    text = if (d.precipProbability >= 20) "%${d.precipProbability}" else "",
                    style = TextStyle(color = ColorProvider(Color(0xFF94DBFF)), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.width(34.dp)
                )
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    text = "${d.low.roundToInt()}° / ${d.high.roundToInt()}°",
                    style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

private fun conditionEmoji(condition: ForecastCondition, daylight: Boolean): String = when (condition) {
    ForecastCondition.CLEAR -> if (daylight) "☀️" else "🌙"
    ForecastCondition.PARTLY_CLOUDY -> if (daylight) "⛅" else "☁️"
    ForecastCondition.CLOUDY, ForecastCondition.OVERCAST -> "☁️"
    ForecastCondition.FOG -> "🌫️"
    ForecastCondition.RAIN -> "🌧️"
    ForecastCondition.THUNDERSTORM -> "⛈️"
    ForecastCondition.SNOW -> "❄️"
    ForecastCondition.MIXED -> "🌨️"
}
