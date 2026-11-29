package dev.mugla.poseidon.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.astronomy.AstronomyDay
import dev.mugla.poseidon.core.model.RichHourlyPoint
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.ui.theme.BentoCard
import dev.mugla.poseidon.ui.theme.CardHeader
import dev.mugla.poseidon.ui.theme.WeatherConditionIcon
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class HourlyMetric(val label: String, val unit: String) {
    TEMPERATURE("Sıcaklık", "°C"),
    FEELS_LIKE("Hissedilen", "°C"),
    PRECIP_CHANCE("Yağış %", "%"),
    PRECIP_AMOUNT("Yağış mm", "mm"),
    WIND("Rüzgâr", "m/s"),
    PRESSURE("Basınç", "hPa");

    fun value(point: RichHourlyPoint): Double = when (this) {
        TEMPERATURE -> point.temperature
        FEELS_LIKE -> point.feelsLike
        PRECIP_CHANCE -> point.precipProbability.toDouble()
        PRECIP_AMOUNT -> point.rainMM + point.snowMM
        WIND -> point.windSpeed
        PRESSURE -> point.pressure
    }

    fun formatted(point: RichHourlyPoint): String {
        val v = value(point)
        return when (this) {
            TEMPERATURE, FEELS_LIKE -> TimeFormat.formatNumber(v, 0)
            PRECIP_CHANCE -> "%${v.roundToInt()}"
            PRECIP_AMOUNT -> if (v < 0.05) "0" else TimeFormat.formatNumber(v, 1)
            WIND -> TimeFormat.formatNumber(v, 1)
            PRESSURE -> TimeFormat.formatNumber(v, 0)
        }
    }

    fun color(value: Double): Color = when (this) {
        TEMPERATURE, FEELS_LIKE -> WeatherStyle.temperatureColor(value)
        PRECIP_CHANCE, PRECIP_AMOUNT -> WeatherStyle.RainBlue
        WIND -> WeatherStyle.WindGreen
        PRESSURE -> Color(0xFF5C6BC0)
    }
}

private sealed class HourlySlot {
    data class Hour(val point: RichHourlyPoint) : HourlySlot()
    data class SunEvent(
        val label: String,
        val isSunrise: Boolean,
        val approxTemp: Double,
        val timeMillis: Long
    ) : HourlySlot()
}

@Composable
fun HourlyCurveCard(
    hours: List<RichHourlyPoint>,
    selectedTimeMillis: Long?,
    astronomy: AstronomyDay?,
    metric: HourlyMetric,
    onMetricChange: (HourlyMetric) -> Unit,
    onSelectHour: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colWidthDp = 54.dp
    val curveHeightDp = 58.dp
    val surfaceColor = MaterialTheme.colorScheme.surface

    val slots = remember(hours, astronomy) {
        if (hours.isEmpty()) emptyList()
        else buildList {
            val firstDay = hours.first().timeMillis
            val riseMillis = AstronomyDay.parseMinutes(astronomy?.sunrise)?.let {
                TimeFormat.atLocalTime(firstDay, it / 60, it % 60)
            }
            val setMillis = AstronomyDay.parseMinutes(astronomy?.sunset)?.let {
                TimeFormat.atLocalTime(firstDay, it / 60, it % 60)
            }
            for (i in hours.indices) {
                val h = hours[i]
                add(HourlySlot.Hour(h))
                if (i + 1 < hours.size) {
                    val next = hours[i + 1]
                    if (riseMillis != null && riseMillis > h.timeMillis && riseMillis < next.timeMillis &&
                        TimeFormat.isSameDay(riseMillis, h.timeMillis)
                    ) {
                        add(HourlySlot.SunEvent(astronomy?.sunrise.orEmpty(), true, (h.temperature + next.temperature) / 2.0, riseMillis))
                    }
                    if (setMillis != null && setMillis > h.timeMillis && setMillis < next.timeMillis &&
                        TimeFormat.isSameDay(setMillis, h.timeMillis)
                    ) {
                        add(HourlySlot.SunEvent(astronomy?.sunset.orEmpty(), false, (h.temperature + next.temperature) / 2.0, setMillis))
                    }
                }
            }
        }
    }

    val values = remember(slots, metric) {
        slots.map { slot ->
            when (slot) {
                is HourlySlot.Hour -> metric.value(slot.point)
                is HourlySlot.SunEvent ->
                    if (metric == HourlyMetric.TEMPERATURE || metric == HourlyMetric.FEELS_LIKE) slot.approxTemp else 0.0
            }
        }
    }
    val minV = values.minOrNull() ?: 0.0
    val maxV = values.maxOrNull() ?: 1.0
    val span = max(1.0, maxV - minV)

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHeader(title = "Saatlik tahmin", icon = Icons.Rounded.Schedule, trailing = metric.unit)

            if (slots.isEmpty()) {
                Text(
                    text = "Saatlik veri bekleniyor…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                val hScroll = rememberScrollState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                ) {
                    // Color-coded curve behind numeric pill labels
                    Canvas(
                        modifier = Modifier
                            .width(colWidthDp * slots.size)
                            .height(128.dp)
                    ) {
                        if (slots.size >= 2) {
                            val colW = colWidthDp.toPx()
                            val topOffset = 60.dp.toPx()
                            val curveH = curveHeightDp.toPx()
                            val inset = 9.dp.toPx()
                            val coords = slots.indices.map { idx ->
                                val x = idx * colW + colW / 2f
                                val norm = ((values[idx] - minV) / span).toFloat()
                                val y = topOffset + curveH - norm * (curveH - inset * 2f) - inset
                                Offset(x, y) to values[idx]
                            }
                            for (i in 0 until coords.size - 1) {
                                val (p1, v1) = coords[i]
                                val (p2, v2) = coords[i + 1]
                                drawLine(
                                    color = metric.color((v1 + v2) / 2.0),
                                    start = p1,
                                    end = p2,
                                    strokeWidth = 3.2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }

                    // Interactive hour & sunrise/sunset columns
                    Row {
                        slots.forEachIndexed { idx, slot ->
                            val norm = ((values[idx] - minV) / span).toFloat()
                            val yOffsetDp = ((curveHeightDp.value - norm * (curveHeightDp.value - 18f) - 9f) - 10f)
                                .coerceAtLeast(0f).dp

                            when (slot) {
                                is HourlySlot.Hour -> {
                                    val point = slot.point
                                    val isSelected = selectedTimeMillis != null && abs(selectedTimeMillis - point.timeMillis) < 1_800_000L
                                    Column(
                                        modifier = Modifier
                                            .width(colWidthDp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isSelected) WeatherStyle.Accent.copy(alpha = 0.10f) else Color.Transparent)
                                            .clickable { onSelectHour(point.timeMillis) }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = TimeFormat.format(point.timeMillis, "HH"),
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) WeatherStyle.Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.height(18.dp)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .height(30.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            WeatherConditionIcon(
                                                condition = point.condition,
                                                daylight = point.isDaylight,
                                                size = 20.dp
                                            )
                                        }
                                        Box(
                                            modifier = Modifier.height(curveHeightDp + 16.dp),
                                            contentAlignment = Alignment.TopCenter
                                        ) {
                                            Text(
                                                text = metric.formatted(point),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier
                                                    .offset(y = yOffsetDp)
                                                    .clip(CircleShape)
                                                    .background(if (isSelected) WeatherStyle.Accent else surfaceColor)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }

                                is HourlySlot.SunEvent -> {
                                    Column(
                                        modifier = Modifier
                                            .width(colWidthDp)
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = slot.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.height(18.dp)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .height(30.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.WbTwilight,
                                                contentDescription = if (slot.isSunrise) "Gün doğumu" else "Gün batımı",
                                                tint = Color(0xFFE64047),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier.height(curveHeightDp + 16.dp),
                                            contentAlignment = Alignment.TopCenter
                                        ) {
                                            if (metric == HourlyMetric.TEMPERATURE || metric == HourlyMetric.FEELS_LIKE) {
                                                Text(
                                                    text = TimeFormat.formatNumber(slot.approxTemp, 0),
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier
                                                        .offset(y = yOffsetDp)
                                                        .clip(CircleShape)
                                                        .background(surfaceColor)
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Scrollable capsule metric toggles
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HourlyMetric.entries.forEach { item ->
                    val active = item == metric
                    Surface(
                        onClick = { onMetricChange(item) },
                        shape = CircleShape,
                        color = if (active) WeatherStyle.Accent else Color.Transparent,
                        border = if (active) null else BorderStroke(1.2.dp, WeatherStyle.Accent.copy(alpha = 0.72f))
                    ) {
                        Text(
                            text = item.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) Color.White else WeatherStyle.Accent,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}
