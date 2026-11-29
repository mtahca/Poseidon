package dev.mugla.poseidon.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FilterDrama
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.SharedForecastSummary
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import kotlin.math.roundToInt

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val vm: WearWeatherViewModel = viewModel()
                val uiState by vm.uiState.collectAsStateWithLifecycle()
                WearForecastRoot(state = uiState, onRefresh = vm::refresh)
            }
        }
    }
}

@Composable
private fun WearForecastRoot(
    state: WearWeatherUiState,
    onRefresh: () -> Unit
) {
    Scaffold(timeText = { TimeText() }) {
        val summary = state.summary
        if (summary != null) {
            val pagerState = rememberPagerState(pageCount = { 3 })
            VerticalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                when (page) {
                    0 -> WatchHeroPage(summary, state.loading, onRefresh)
                    1 -> WatchHourlyPage(summary)
                    else -> WatchDailyAndMetricsPage(summary, state.loading, state.failed, onRefresh)
                }
            }
        } else if (state.loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator()
                    Text("Menteşe alınıyor…", fontSize = 12.sp)
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(28.dp))
                    Text("Tahmin alınamadı", fontSize = 13.sp, textAlign = TextAlign.Center)
                    Chip(
                        onClick = onRefresh,
                        label = { Text("Yenile", fontSize = 12.sp) },
                        colors = ChipDefaults.primaryChipColors()
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchHeroPage(
    s: SharedForecastSummary,
    loading: Boolean,
    onRefresh: () -> Unit
) {
    val gradientColors = when {
        !s.isDaylight -> listOf(Color(0xFF14245C), Color(0xFF243D80))
        s.condition.isWet -> listOf(Color(0xFF26477A), Color(0xFF3D6B9E))
        else -> listOf(Color(0xFF1A6BE6), Color(0xFF3894F0))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(gradientColors))
            .padding(horizontal = 16.dp, vertical = 24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Menteşe", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.85f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = wearConditionIcon(s.condition, s.isDaylight),
                        contentDescription = s.condition.label,
                        tint = wearIconColor(s.condition, s.isDaylight),
                        modifier = Modifier.size(30.dp)
                    )
                    Column {
                        Text(
                            text = "${s.temperature.roundToInt()}°",
                            fontSize = 34.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Hiss. ${s.feelsLike.roundToInt()}°",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
                Text(
                    text = s.condition.label.capitalizeTurkish(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(12.dp))
                        Text("${s.todayLow.roundToInt()}°/${s.todayHigh.roundToInt()}°", fontSize = 11.sp, color = Color.White.copy(alpha = 0.9f))
                    }
                    if (s.precipProbability >= 15) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = Color(0xFF80E5FF), modifier = Modifier.size(12.dp))
                            Text("%${s.precipProbability}", fontSize = 11.sp, color = Color(0xFF80E5FF), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(
                    text = s.headline,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.confidenceLabel,
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Yenile",
                    tint = if (loading) Color.White.copy(alpha = 0.4f) else Color.White,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(enabled = !loading, onClick = onRefresh)
                )
            }
        }
    }
}

@Composable
private fun WatchHourlyPage(s: SharedForecastSummary) {
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Text(
                text = "Saatlik tahmin",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF80E5FF),
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        items(s.hourly.take(10)) { hr ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1A1F2B))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(TimeFormat.format(hr.timeMillis, "HH.mm"), fontSize = 12.sp, modifier = Modifier.width(42.dp))
                Icon(
                    imageVector = wearConditionIcon(hr.condition, hr.isDaylight),
                    contentDescription = null,
                    tint = wearIconColor(hr.condition, hr.isDaylight),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                if (hr.precipProbability >= 20) {
                    Text("%${hr.precipProbability}", fontSize = 11.sp, color = Color(0xFF80E5FF))
                }
                Spacer(Modifier.weight(1f))
                Text("${hr.temperature.roundToInt()}°", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun WatchDailyAndMetricsPage(
    s: SharedForecastSummary,
    loading: Boolean,
    failed: Boolean,
    onRefresh: () -> Unit
) {
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Text("Önümüzdeki günler", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF80E5FF))
        }
        items(s.daily.take(7)) { d ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1A1F2B))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(TimeFormat.format(d.dayMillis, "EEE d"), fontSize = 11.sp, modifier = Modifier.width(44.dp))
                Icon(
                    imageVector = wearConditionIcon(d.condition, true),
                    contentDescription = null,
                    tint = wearIconColor(d.condition, true),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.weight(1f))
                Text("${d.low.roundToInt()}° / ${d.high.roundToInt()}°", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Text("Detaylar", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF80E5FF))
        }
        item { MetricChipRow("Rüzgâr", "${TimeFormat.formatNumber(s.windSpeed, 1)} m/s") }
        s.humidity?.let { hum -> item { MetricChipRow("Nem", "%$hum") } }
        item { MetricChipRow("Basınç", "${s.pressure.roundToInt()} hPa") }
        s.uvIndex?.let { uv -> item { MetricChipRow("UV", "${uv.roundToInt()}") } }
        item { MetricChipRow("Yağış", "${TimeFormat.formatNumber(s.rainMMToday, 1)} mm") }

        item {
            Spacer(Modifier.height(4.dp))
            Chip(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (loading) "Yenileniyor…" else "Yenile", fontSize = 12.sp) },
                icon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                colors = ChipDefaults.primaryChipColors()
            )
        }
        if (failed) {
            item {
                Text(
                    "Son yenileme başarısız oldu, kayıtlı veri gösteriliyor.",
                    fontSize = 10.sp,
                    color = Color.LightGray,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun MetricChipRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1A1F2B))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 11.sp, color = Color.LightGray)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

private fun wearConditionIcon(condition: ForecastCondition, daylight: Boolean): ImageVector = when (condition) {
    ForecastCondition.CLEAR -> if (daylight) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay
    ForecastCondition.PARTLY_CLOUDY -> if (daylight) Icons.Rounded.FilterDrama else Icons.Rounded.NightsStay
    ForecastCondition.CLOUDY -> Icons.Rounded.Cloud
    ForecastCondition.OVERCAST -> Icons.Rounded.WbCloudy
    ForecastCondition.FOG -> Icons.Rounded.Dehaze
    ForecastCondition.RAIN -> Icons.Rounded.Umbrella
    ForecastCondition.THUNDERSTORM -> Icons.Rounded.Thunderstorm
    ForecastCondition.SNOW -> Icons.Rounded.AcUnit
    ForecastCondition.MIXED -> Icons.Rounded.Grain
}

private fun wearIconColor(condition: ForecastCondition, daylight: Boolean): Color = when (condition) {
    ForecastCondition.CLEAR -> if (daylight) Color(0xFFFFC71F) else Color(0xFFE0D1FF)
    ForecastCondition.PARTLY_CLOUDY -> if (daylight) Color(0xFFF2A824) else Color(0xFFD9C7FF)
    ForecastCondition.RAIN, ForecastCondition.THUNDERSTORM -> Color(0xFF94DBFF)
    ForecastCondition.SNOW, ForecastCondition.MIXED -> Color(0xFF26C6DA)
    else -> Color.White.copy(alpha = 0.92f)
}
