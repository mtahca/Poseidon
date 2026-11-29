package dev.mugla.poseidon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.ai.SavedBrief
import dev.mugla.poseidon.core.astronomy.AstronomyDay
import dev.mugla.poseidon.core.engine.ForecastSummary
import dev.mugla.poseidon.core.model.ConsensusSnapshot
import dev.mugla.poseidon.core.model.MultiSourceEdition
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.ui.components.AirQualityCard
import dev.mugla.poseidon.ui.components.CloudCoverCard
import dev.mugla.poseidon.ui.components.DailyForecastCard
import dev.mugla.poseidon.ui.components.FeelsLikeChartCard
import dev.mugla.poseidon.ui.components.HeroSceneCard
import dev.mugla.poseidon.ui.components.HourlyCurveCard
import dev.mugla.poseidon.ui.components.HourlyMetric
import dev.mugla.poseidon.ui.components.HumidityCard
import dev.mugla.poseidon.ui.components.MoonPhaseCard
import dev.mugla.poseidon.ui.components.PrecipitationCard
import dev.mugla.poseidon.ui.components.PressureGaugeCard
import dev.mugla.poseidon.ui.components.SunArcCard
import dev.mugla.poseidon.ui.components.UVIndexCard
import dev.mugla.poseidon.ui.components.VisibilityCard
import dev.mugla.poseidon.ui.components.WindChartCard
import dev.mugla.poseidon.ui.theme.BentoCard
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlin.math.abs
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    snapshot: ConsensusSnapshot?,
    savedBrief: SavedBrief?,
    editions: List<MultiSourceEdition>,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onOpenMap: (Long) -> Unit,
    onOpenAI: () -> Unit
) {
    var showSources by remember { mutableStateOf(false) }
    var selectedDayMillis by remember { mutableStateOf<Long?>(null) }
    var selectedTimeMillis by remember { mutableStateOf<Long?>(null) }
    var hourlyMetric by remember { mutableStateOf(HourlyMetric.TEMPERATURE) }
    val astronomyCache = remember { mutableStateMapOf<Long, AstronomyDay>() }

    LaunchedEffect(snapshot?.days) {
        val ids = snapshot?.days?.map { it.dayMillis }.orEmpty()
        if (ids.isNotEmpty() && (selectedDayMillis == null || selectedDayMillis !in ids)) {
            selectedDayMillis = ids.first()
        }
    }

    LaunchedEffect(selectedDayMillis) {
        selectedTimeMillis = null
        val key = selectedDayMillis?.let { TimeFormat.startOfDayMillis(it) } ?: return@LaunchedEffect
        if (key !in astronomyCache) {
            AstronomyDay.load(key)?.let { loaded ->
                if (astronomyCache.size >= 12) astronomyCache.clear()
                astronomyCache[key] = loaded
            }
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Menteşe", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    IconButton(onClick = { showSources = true }) {
                        Icon(Icons.Rounded.BarChart, contentDescription = "Kaynaklar")
                    }
                    IconButton(onClick = onRefresh, enabled = !loading) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Tahmini yenile")
                        }
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val wide = maxWidth >= 660.dp
                val nowMillis = System.currentTimeMillis()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = if (wide) 20.dp else 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 1240.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (error != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.WifiOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (snapshot != null && snapshot.days.isNotEmpty()) {
                            val days = snapshot.days
                            val activeDay = days.firstOrNull { it.dayMillis == selectedDayMillis } ?: days.first()
                            val isToday = TimeFormat.isSameDay(activeDay.dayMillis, nowMillis)

                            val hourlyWindow = remember(snapshot.hourly, activeDay.dayMillis, isToday) {
                                if (isToday) {
                                    snapshot.hourly.filter { it.timeMillis >= nowMillis - 3_600_000L }.take(24)
                                } else {
                                    activeDay.hourly
                                }
                            }

                            val focusedHour = selectedTimeMillis?.let { sel ->
                                hourlyWindow.firstOrNull { abs(it.timeMillis - sel) < 1_800_000L }
                            }

                            val dayAstronomy = astronomyCache[TimeFormat.startOfDayMillis(activeDay.dayMillis)]
                                ?: AstronomyDay.local(activeDay.dayMillis)
                            val displayTemp = focusedHour?.temperature ?: if (isToday) snapshot.current.temperature else activeDay.high
                            val displayFeels = focusedHour?.feelsLike ?: if (isToday) snapshot.current.feelsLike else activeDay.high
                            val displayCond = focusedHour?.condition ?: if (isToday) snapshot.current.condition else activeDay.condition
                            val displayDaylight = focusedHour?.isDaylight
                                ?: if (isToday) (dayAstronomy.isDaylight(nowMillis) ?: snapshot.current.isDaylight) else true
                            val displayHumidity = focusedHour?.humidity ?: snapshot.current.humidity
                            val displayDew = focusedHour?.dewPoint ?: snapshot.current.dewPoint
                            val displayPressure = focusedHour?.pressure ?: snapshot.current.pressure
                            val displayWind = focusedHour?.windSpeed ?: snapshot.current.windSpeed
                            val displayGusts = focusedHour?.windGusts ?: snapshot.current.windGusts
                            val displayCompass = focusedHour?.compassDirection ?: snapshot.current.compassDirection
                            val displayCloud = focusedHour?.cloudCover ?: snapshot.current.cloudCover
                            val displayVis = focusedHour?.visibilityKm ?: snapshot.current.visibilityKm
                            val displayPrecipProb = focusedHour?.precipProbability ?: activeDay.precipProbability
                            val focusMillis = focusedHour?.timeMillis ?: if (isToday) nowMillis else activeDay.dayMillis

                            val aiHead = savedBrief?.text?.headline?.trim().takeIf { !it.isNullOrEmpty() }
                            val isAIHeadline = isToday && selectedTimeMillis == null && aiHead != null
                            val heroText = if (isAIHeadline) aiHead!! else ForecastSummary.consensusHero(activeDay, isToday, nowMillis)

                            val timestampLabel = when {
                                focusedHour != null -> TimeFormat.format(focusedHour.timeMillis, "d MMMM EEEE · HH.mm") + " TSİ"
                                isToday -> TimeFormat.format(nowMillis, "d MMMM EEEE · HH.mm") + " TSİ"
                                else -> TimeFormat.format(activeDay.dayMillis, "d MMMM EEEE")
                            }

                            val shiftDay: (Int) -> Unit = { step ->
                                val idx = days.indexOfFirst { it.dayMillis == activeDay.dayMillis }
                                val target = idx + step
                                if (idx >= 0 && target in days.indices) {
                                    selectedDayMillis = days[target].dayMillis
                                }
                            }

                            val heroSection: @Composable () -> Unit = {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HeroSceneCard(
                                        temperature = displayTemp,
                                        feelsLike = displayFeels,
                                        condition = displayCond,
                                        daylight = displayDaylight,
                                        timestampLabel = timestampLabel,
                                        headline = heroText,
                                        isFromAI = isAIHeadline,
                                        sourceCount = max(1, activeDay.sources.size),
                                        confidence = activeDay.confidence,
                                        isLiveStation = snapshot.current.isFromOfficialStation && selectedTimeMillis == null,
                                        isToday = isToday,
                                        low = activeDay.low,
                                        high = activeDay.high,
                                        humidity = displayHumidity,
                                        windSpeed = displayWind,
                                        precipProbability = displayPrecipProb,
                                        pressure = displayPressure,
                                        onSwipeDay = shiftDay
                                    )

                                    if (days.size > 1) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            days.take(7).forEach { day ->
                                                val chosen = day.dayMillis == activeDay.dayMillis
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .clickable { selectedDayMillis = day.dayMillis }
                                                        .padding(vertical = 4.dp)
                                                        .width(if (chosen) 18.dp else 6.dp)
                                                        .height(6.dp)
                                                        .background(
                                                            if (chosen) WeatherStyle.Accent
                                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f),
                                                            CircleShape
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val alertsBanner: @Composable () -> Unit = {
                                val alerts = savedBrief?.text?.alerts.orEmpty()
                                if (alerts.isNotEmpty() && isToday) {
                                    BentoCard(
                                        modifier = Modifier.clickable(onClick = onOpenAI),
                                        padding = 12.dp
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Warning,
                                                contentDescription = null,
                                                tint = WeatherStyle.Orange,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(18.dp)
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(
                                                    "Menteşe Uyarıları",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = WeatherStyle.Orange
                                                )
                                                Text(
                                                    alerts.joinToString(" • "),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            Icon(
                                                Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            val hourlyCard: @Composable () -> Unit = {
                                HourlyCurveCard(
                                    hours = hourlyWindow,
                                    selectedTimeMillis = selectedTimeMillis,
                                    astronomy = dayAstronomy,
                                    metric = hourlyMetric,
                                    onMetricChange = { hourlyMetric = it },
                                    onSelectHour = { t ->
                                        selectedTimeMillis = if (selectedTimeMillis != null && abs(selectedTimeMillis!! - t) < 1_800_000L) {
                                            null
                                        } else t
                                    }
                                )
                            }

                            val dailyCard: @Composable () -> Unit = {
                                DailyForecastCard(
                                    days = days,
                                    selectedDayMillis = activeDay.dayMillis,
                                    currentTemp = snapshot.current.temperature,
                                    onSelectDay = { selectedDayMillis = it }
                                )
                            }

                            val sunMoonPair: @Composable () -> Unit = {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SunArcCard(dayAstronomy, focusMillis, modifier = Modifier.weight(1f))
                                    MoonPhaseCard(dayAstronomy, focusMillis, modifier = Modifier.weight(1f))
                                }
                            }

                            val windCard: @Composable () -> Unit = {
                                WindChartCard(hourlyWindow, displayWind, displayGusts, displayCompass)
                            }
                            val humidityCard: @Composable () -> Unit = {
                                HumidityCard(displayHumidity, displayDew, humidityComfort(displayHumidity))
                            }
                            val precipCard: @Composable () -> Unit = {
                                PrecipitationCard(hourlyWindow, activeDay.rainMM, activeDay.precipProbability, onOpenMap = { onOpenMap(focusMillis) })
                            }
                            val pressureCloudPair: @Composable () -> Unit = {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    PressureGaugeCard(displayPressure, snapshot.current.pressureTrend, modifier = Modifier.weight(1f))
                                    CloudCoverCard(displayCloud, cloudDesc(displayCloud), modifier = Modifier.weight(1f))
                                }
                            }
                            val uvCard: @Composable () -> Unit = { UVIndexCard(hourlyWindow) }
                            val feelsLikeCard: @Composable () -> Unit = { FeelsLikeChartCard(hourlyWindow) }
                            val visAQIPair: @Composable () -> Unit = {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    VisibilityCard(displayVis, visDesc(displayVis), modifier = Modifier.weight(1f))
                                    AirQualityCard(snapshot.airQuality, modifier = Modifier.weight(1f))
                                }
                            }

                            if (wide) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        heroSection()
                                        alertsBanner()
                                        sunMoonPair()
                                        windCard()
                                        humidityCard()
                                        precipCard()
                                        pressureCloudPair()
                                        visAQIPair()
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        hourlyCard()
                                        dailyCard()
                                        uvCard()
                                        feelsLikeCard()
                                    }
                                }
                            } else {
                                heroSection()
                                alertsBanner()
                                hourlyCard()
                                dailyCard()
                                sunMoonPair()
                                windCard()
                                humidityCard()
                                precipCard()
                                pressureCloudPair()
                                uvCard()
                                feelsLikeCard()
                                visAQIPair()
                            }

                            // Footer attribution
                            val names = snapshot.activeSources.joinToString(" · ") { it.shortName }
                            val stamp = TimeFormat.format(snapshot.generatedAtMillis, "d MMM HH.mm")
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Sentez: ${names.ifEmpty { "Poseidon" }}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Son güncelleme $stamp TSİ · Menteşe (37.22°K, 28.36°D)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else if (loading) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 84.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Menteşe çoklu kaynak tahmini hazırlanıyor…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 72.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text("Tahmin görüntülenemiyor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "Sağ üstteki yenile düğmesiyle tekrar deneyebilirsiniz.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(onClick = onRefresh) {
                                    Text("Tekrar dene")
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    if (showSources) {
        ComparisonSheet(
            snapshot = snapshot,
            editions = editions,
            loading = loading,
            onRefresh = onRefresh,
            onDismiss = { showSources = false }
        )
    }
}

private fun humidityComfort(h: Double): String = when {
    h < 35 -> "Kuru"
    h < 60 -> "İdeal"
    h < 75 -> "Nemli"
    else -> "Bunaltıcı"
}

private fun cloudDesc(c: Double): String = when {
    c < 15 -> "Gökyüzü açık."
    c < 35 -> "Gökyüzü çoğunlukla açık."
    c < 65 -> "Yer yer bulutlu."
    c < 88 -> "Çoğunlukla bulutlu."
    else -> "Gökyüzü kapalı."
}

private fun visDesc(km: Double): String = when {
    km >= 12 -> "Görüş mesafesi son derece net."
    km >= 6 -> "Görüş mesafesi iyi."
    km >= 2 -> "Hafif puslu görüş."
    else -> "Sis veya yağış nedeniyle görüş düşük."
}
