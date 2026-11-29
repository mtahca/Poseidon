package dev.mugla.poseidon.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.astronomy.AstronomyDay
import dev.mugla.poseidon.core.engine.ForecastSummary
import dev.mugla.poseidon.core.model.AirQualitySnapshot
import dev.mugla.poseidon.core.model.ConsensusDay
import dev.mugla.poseidon.core.model.PressureTrend
import dev.mugla.poseidon.core.model.RichHourlyPoint
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.WeatherSourceID
import dev.mugla.poseidon.ui.theme.BentoCard
import dev.mugla.poseidon.ui.theme.CardHeader
import dev.mugla.poseidon.ui.theme.WeatherConditionIcon
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// 1. Sun Arc Card

@Composable
fun SunArcCard(
    astronomy: AstronomyDay?,
    referenceMillis: Long,
    modifier: Modifier = Modifier
) {
    val resolved = astronomy ?: AstronomyDay.local(referenceMillis)
    val currentMinutes = TimeFormat.minuteOfDay(referenceMillis)
    val riseMin = AstronomyDay.parseMinutes(resolved.sunrise)
    val setMin = AstronomyDay.parseMinutes(resolved.sunset)
    val progress = if (riseMin != null && setMin != null && setMin > riseMin) {
        ((currentMinutes - riseMin).toDouble() / (setMin - riseMin)).coerceIn(0.0, 1.0)
    } else 0.5
    val isAfterSunset = setMin != null && currentMinutes >= setMin
    val isBeforeSunrise = riseMin != null && currentMinutes < riseMin
    val showSunrisePrimary = isAfterSunset || isBeforeSunrise
    val title = if (showSunrisePrimary) "Gün doğumu" else "Gün batımı"
    val mainTime = if (showSunrisePrimary) (resolved.sunrise ?: "—") else (resolved.sunset ?: "—")
    val subLabel = if (showSunrisePrimary) "Gün batımı" else "Gün doğumu"
    val subTime = if (showSunrisePrimary) (resolved.sunset ?: "—") else (resolved.sunrise ?: "—")
    val isDay = resolved.isDaylight(referenceMillis) ?: !showSunrisePrimary
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant

    BentoCard(modifier = modifier.heightIn(min = 172.dp), padding = 14.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardHeader(title = title, icon = Icons.Rounded.WbTwilight)

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                val w = size.width
                val h = size.height
                val horizonY = h - 10.dp.toPx()
                val radius = min(w * 0.38f, h - 16.dp.toPx())
                val center = Offset(w / 2f, horizonY)
                val arcRect = Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius)

                drawLine(
                    color = trackColor.copy(alpha = 0.28f),
                    start = Offset(w * 0.08f, horizonY),
                    end = Offset(w * 0.92f, horizonY),
                    strokeWidth = 1.5.dp.toPx()
                )

                drawArc(
                    color = trackColor.copy(alpha = 0.32f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = arcRect.topLeft,
                    size = arcRect.size,
                    style = Stroke(
                        width = 3.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))
                    )
                )

                if (isDay) {
                    val clamped = progress.coerceIn(0.03, 0.97).toFloat()
                    val sweep = 180f * clamped
                    drawArc(
                        color = WeatherStyle.Orange,
                        startAngle = 180f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = arcRect.topLeft,
                        size = arcRect.size,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    )
                    val endRad = (180.0 + sweep) * PI / 180.0
                    val sunX = center.x + radius * cos(endRad).toFloat()
                    val sunY = center.y + radius * sin(endRad).toFloat()
                    drawCircle(color = WeatherStyle.Orange, radius = 5.5.dp.toPx(), center = Offset(sunX, sunY))
                } else {
                    val dotX = if (isAfterSunset) center.x + radius else center.x - radius
                    drawCircle(
                        color = WeatherStyle.Orange.copy(alpha = 0.75f),
                        radius = 4.5.dp.toPx(),
                        center = Offset(dotX, horizonY + 3.5.dp.toPx())
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = mainTime,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$subLabel: $subTime",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// 2. Moon Phase Card

@Composable
fun MoonPhaseCard(
    astronomy: AstronomyDay?,
    referenceMillis: Long,
    modifier: Modifier = Modifier
) {
    val resolved = astronomy ?: AstronomyDay.local(referenceMillis)
    val illumination = resolved.illuminationFraction
    val isWaxing = resolved.isWaxing

    BentoCard(modifier = modifier.heightIn(min = 172.dp), padding = 14.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardHeader(title = "Ay", icon = Icons.Rounded.NightsStay, trailing = resolved.fracillum)

            Canvas(modifier = Modifier.size(56.dp)) {
                val r = min(size.width, size.height) / 2f - 2.dp.toPx()
                val cx = size.width / 2f
                val cy = size.height / 2f
                val circleRect = Rect(cx - r, cy - r, cx + r, cy + r)
                val shadowColor = Color(0xFF4D248F).copy(alpha = 0.85f)
                val litColor = Color(0xFFD647F5)

                drawCircle(color = shadowColor, radius = r, center = Offset(cx, cy))

                val litPath = Path()
                if (illumination >= 0.98) {
                    litPath.addOval(circleRect)
                } else if (illumination > 0.02) {
                    val k = (2.0 * illumination - 1.0)
                    val steps = 48
                    if (isWaxing) {
                        litPath.arcTo(circleRect, -90f, 180f, false)
                        for (step in 0..steps) {
                            val t = step.toDouble() / steps * PI
                            val y = cy + r * cos(t).toFloat()
                            val x = cx - r * k.toFloat() * sin(t).toFloat()
                            litPath.lineTo(x, y)
                        }
                        litPath.close()
                    } else {
                        litPath.arcTo(circleRect, 90f, 180f, false)
                        for (step in 0..steps) {
                            val t = step.toDouble() / steps * PI
                            val y = cy - r * cos(t).toFloat()
                            val x = cx + r * k.toFloat() * sin(t).toFloat()
                            litPath.lineTo(x, y)
                        }
                        litPath.close()
                    }
                }
                drawPath(litPath, litColor)
                drawCircle(color = litColor.copy(alpha = 0.45f), radius = r, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = resolved.phaseTurkishName ?: "Ay evresi",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = resolved.moonrise?.let { "Doğuş: $it" } ?: resolved.moonset?.let { "Batış: $it" }
                if (sub != null) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// 3. Wind Chart Card

@Composable
fun WindChartCard(
    hours: List<RichHourlyPoint>,
    currentSpeed: Double,
    currentGusts: Double,
    compass: String,
    modifier: Modifier = Modifier
) {
    val samples = remember(hours) { hours.take(24) }
    val minPoint = samples.minByOrNull { it.windSpeed }
    val maxPoint = samples.maxByOrNull { it.windSpeed }
    val maxVal = max(1.0, (maxPoint?.windSpeed ?: currentSpeed) * 1.15)
    val green = WeatherStyle.WindGreen
    val surfaceColor = MaterialTheme.colorScheme.surface

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(
                title = "Rüzgâr hızı",
                icon = Icons.Rounded.Air,
                trailing = "${TimeFormat.formatNumber(currentSpeed, 1)} m/s · $compass"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("MİN", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = green)
                    Text("${TimeFormat.formatNumber(minPoint?.windSpeed ?: 0.0, 1)} m/s", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = green)
                }
                Spacer(Modifier.weight(1f))
                if (currentGusts > currentSpeed + 1.0) {
                    Text(
                        text = "Hamle ${TimeFormat.formatNumber(currentGusts, 1)} m/s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text("MAKS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = green)
                    Text("${TimeFormat.formatNumber(maxPoint?.windSpeed ?: currentSpeed, 1)} m/s", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = green)
                }
            }

            if (samples.size >= 2) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(82.dp)
                ) {
                    val padX = 10.dp.toPx()
                    val padY = 12.dp.toPx()
                    val plotW = size.width - padX * 2f
                    val plotH = size.height - padY * 2f
                    val coords = samples.mapIndexed { idx, pt ->
                        val x = padX + plotW * idx / max(1, samples.size - 1)
                        val y = padY + plotH * (1f - (pt.windSpeed / maxVal).toFloat())
                        Offset(x, y)
                    }
                    val line = Path().apply {
                        coords.forEachIndexed { i, c ->
                            if (i == 0) moveTo(c.x, c.y) else lineTo(c.x, c.y)
                        }
                    }
                    drawPath(
                        path = line,
                        color = green,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    val arrowLen = 5.5.dp.toPx()
                    for (i in coords.indices step 2) {
                        val pt = coords[i]
                        val deg = samples[i].windDirection
                        val rad = (deg + 180.0) * PI / 180.0
                        val tip = Offset(pt.x + sin(rad).toFloat() * arrowLen, pt.y - cos(rad).toFloat() * arrowLen)
                        val left = Offset(pt.x + sin(rad + 2.4).toFloat() * arrowLen * 0.85f, pt.y - cos(rad + 2.4).toFloat() * arrowLen * 0.85f)
                        val right = Offset(pt.x + sin(rad - 2.4).toFloat() * arrowLen * 0.85f, pt.y - cos(rad - 2.4).toFloat() * arrowLen * 0.85f)
                        drawCircle(color = surfaceColor, radius = 5.5.dp.toPx(), center = pt)
                        val arrow = Path().apply {
                            moveTo(tip.x, tip.y)
                            lineTo(left.x, left.y)
                            lineTo(pt.x, pt.y)
                            lineTo(right.x, right.y)
                            close()
                        }
                        drawPath(arrow, green)
                    }
                }
                HourAxisLabels(samples)
            }
        }
    }
}

// 4. UV Index Card

@Composable
fun UVIndexCard(hours: List<RichHourlyPoint>, modifier: Modifier = Modifier) {
    val samples = remember(hours) { hours.take(24) }
    val maxUV = samples.maxOfOrNull { it.uvIndex } ?: 0.0
    val color = uvColor(maxUV)
    val cat = uvLabel(maxUV)

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "UV indeksi", icon = Icons.Rounded.WbSunny)

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("MAKS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
                Text("${maxUV.roundToInt()} ($cat)", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = color)
            }

            if (samples.isNotEmpty()) {
                val ceiling = max(6.0, maxUV + 1.0)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    samples.forEach { pt ->
                        val ratio = max(0.08, pt.uvIndex / ceiling).toFloat()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height((44f * ratio).coerceAtLeast(5f).dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(uvColor(pt.uvIndex))
                        )
                    }
                }
                HourAxisLabels(samples)
            }
        }
    }
}

private fun uvColor(uv: Double): Color = when {
    uv < 3 -> Color(0xFF47CC57)
    uv < 6 -> Color(0xFFF5BD24)
    uv < 8 -> Color(0xFFF57A24)
    uv < 11 -> Color(0xFFE6383D)
    else -> WeatherStyle.Purple
}

private fun uvLabel(uv: Double): String = when {
    uv < 3 -> "Düşük"
    uv < 6 -> "Orta"
    uv < 8 -> "Yüksek"
    uv < 11 -> "Çok Yüksek"
    else -> "Aşırı"
}

// 5. Humidity & Dew Point Card

@Composable
fun HumidityCard(
    humidity: Double,
    dewPoint: Double,
    comfort: String,
    modifier: Modifier = Modifier
) {
    val comfortColor = when {
        humidity < 35 -> Color(0xFF2E8AF5)
        humidity < 60 -> Color(0xFF38C26B)
        humidity < 75 -> Color(0xFFF2A624)
        else -> Color(0xFFE64242)
    }
    val fraction = (humidity / 100.0).coerceIn(0.0, 1.0).toFloat()

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "Nem", icon = Icons.Rounded.WaterDrop)

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("%${humidity.roundToInt()}", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(comfort, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = comfortColor)
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF2196F3), Color(0xFF00BCD4), Color(0xFF4CAF50), Color(0xFFFFEB3B), Color(0xFFFF9800), Color(0xFFF44336))
                            )
                        )
                )
                val offsetX = ((maxWidth.value - 12f) * fraction).coerceIn(0f, (maxWidth.value - 12f).coerceAtLeast(0f)).dp
                Box(
                    modifier = Modifier
                        .offset(x = offsetX)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(comfortColor)
                        .border(2.dp, Color.White, CircleShape)
                )
            }

            Text(
                text = "Çiy noktası şu an ${TimeFormat.formatNumber(dewPoint, 0)}°.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// 6. Precipitation Bar Card

@Composable
fun PrecipitationCard(
    hours: List<RichHourlyPoint>,
    totalMM: Double,
    precipProbability: Int,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val samples = remember(hours) { hours.take(24) }
    val maxRain = max(1.0, samples.maxOfOrNull { it.rainMM + it.snowMM } ?: 1.0)
    val blue = WeatherStyle.RainBlue

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "Yağış", icon = Icons.Rounded.Umbrella, trailing = "Olasılık %$precipProbability")

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("TOPLAM", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = blue)
                    Text("${TimeFormat.formatNumber(totalMM, 2)} mm", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = blue)
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = onOpenMap,
                    shape = CircleShape,
                    color = blue.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, tint = blue, modifier = Modifier.size(14.dp))
                        Text("Haritada aç", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = blue)
                    }
                }
            }

            if (samples.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    samples.forEach { pt ->
                        val amt = pt.rainMM + pt.snowMM
                        val ratio = if (amt > 0) max(0.14, amt / maxRain).toFloat() else 0.08f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height((44f * ratio).coerceAtLeast(5f).dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (amt > 0.02) blue else blue.copy(alpha = 0.22f))
                        )
                    }
                }
                HourAxisLabels(samples)
            }
        }
    }
}

// 7. Pressure Circular Gauge Card

@Composable
fun PressureGaugeCard(
    pressure: Double,
    trend: PressureTrend,
    modifier: Modifier = Modifier
) {
    val fraction = ((pressure - 990.0) / 45.0).coerceIn(0.0, 1.0)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    BentoCard(modifier = modifier.heightIn(min = 172.dp), padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardHeader(title = "Basınç", icon = Icons.Rounded.Speed)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val cx = size.width / 2f
                    val cy = size.height * 0.56f
                    val radius = min(size.width, size.height) * 0.44f
                    val tickCount = 36
                    val startDeg = 135.0
                    val sweepDeg = 270.0
                    val activeIndex = (fraction * (tickCount - 1)).roundToInt()

                    for (i in 0 until tickCount) {
                        val deg = startDeg + sweepDeg * i / (tickCount - 1)
                        val rad = deg * PI / 180.0
                        val isPointer = (i == activeIndex)
                        val innerR = radius - (if (isPointer) 12.dp.toPx() else 8.dp.toPx())
                        val outerR = radius + (if (isPointer) 2.dp.toPx() else 0f)
                        val color = when {
                            isPointer -> WeatherStyle.AlertRed
                            abs(i - activeIndex) <= 3 -> WeatherStyle.AlertRed.copy(alpha = 0.45f)
                            else -> muted.copy(alpha = 0.28f)
                        }
                        drawLine(
                            color = color,
                            start = Offset(cx + innerR * cos(rad).toFloat(), cy + innerR * sin(rad).toFloat()),
                            end = Offset(cx + outerR * cos(rad).toFloat(), cy + outerR * sin(rad).toFloat()),
                            strokeWidth = if (isPointer) 3.5.dp.toPx() else 1.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.offset(y = 4.dp)
                ) {
                    Text(trend.symbol, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = muted)
                    Text(TimeFormat.formatNumber(pressure, 0), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("hPa", fontSize = 11.sp, color = muted)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Düşük", fontSize = 11.sp, color = muted)
                Text("Yüksek", fontSize = 11.sp, color = muted)
            }
        }
    }
}

// 8. Cloud Cover Card

@Composable
fun CloudCoverCard(
    cloudCover: Double,
    description: String,
    modifier: Modifier = Modifier
) {
    BentoCard(modifier = modifier.heightIn(min = 172.dp), padding = 14.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardHeader(title = "Bulutluluk", icon = Icons.Rounded.Cloud)
            Text("%${cloudCover.roundToInt()}", fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// 9. Feels Like Chart Card

@Composable
fun FeelsLikeChartCard(hours: List<RichHourlyPoint>, modifier: Modifier = Modifier) {
    val samples = remember(hours) { hours.take(24) }
    val minVal = samples.minOfOrNull { it.feelsLike } ?: 0.0
    val maxVal = samples.maxOfOrNull { it.feelsLike } ?: 1.0
    val span = max(1.0, maxVal - minVal)
    val surfaceColor = MaterialTheme.colorScheme.surface

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "Hissedilen sıcaklık", icon = Icons.Rounded.DeviceThermostat)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("MAKS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.temperatureColor(maxVal))
                    Text("${TimeFormat.formatNumber(maxVal, 0)}°", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.temperatureColor(maxVal))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("MİN", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.temperatureColor(minVal))
                    Text("${TimeFormat.formatNumber(minVal, 0)}°", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.temperatureColor(minVal))
                }
            }

            if (samples.size >= 2) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                ) {
                    val padX = 10.dp.toPx()
                    val padY = 10.dp.toPx()
                    val plotW = size.width - padX * 2f
                    val plotH = size.height - padY * 2f
                    val coords = samples.mapIndexed { i, pt ->
                        val x = padX + plotW * i / max(1, samples.size - 1)
                        val norm = ((pt.feelsLike - minVal) / span).toFloat()
                        val y = padY + plotH * (1f - norm)
                        Offset(x, y) to pt.feelsLike
                    }
                    for (i in 0 until coords.size - 1) {
                        val c = WeatherStyle.temperatureColor((coords[i].second + coords[i + 1].second) / 2.0)
                        drawLine(c, coords[i].first, coords[i + 1].first, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    }
                    coords.forEach { (pt, v) ->
                        drawCircle(surfaceColor, radius = 3.2.dp.toPx(), center = pt)
                        drawCircle(WeatherStyle.temperatureColor(v), radius = 3.2.dp.toPx(), center = pt, style = Stroke(1.8.dp.toPx()))
                    }
                }
                HourAxisLabels(samples)
            }
        }
    }
}

// 10. Visibility & Air Quality Cards

@Composable
fun VisibilityCard(
    visibilityKm: Double,
    description: String,
    modifier: Modifier = Modifier
) {
    BentoCard(modifier = modifier.heightIn(min = 148.dp), padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "Görüş", icon = Icons.Rounded.Visibility)
            Text("${TimeFormat.formatNumber(visibilityKm, 0)} km", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AirQualityCard(
    aqi: AirQualitySnapshot?,
    modifier: Modifier = Modifier
) {
    val color = when (val v = aqi?.europeanAQI) {
        null -> MaterialTheme.colorScheme.onSurfaceVariant
        in Int.MIN_VALUE..19 -> Color(0xFF33C773)
        in 20..39 -> Color(0xFF6BD152)
        in 40..59 -> Color(0xFFF5B824)
        in 60..79 -> Color(0xFFF57529)
        else -> Color(0xFFE6383D)
    }

    BentoCard(modifier = modifier.heightIn(min = 148.dp), padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "Hava kalitesi", icon = Icons.Rounded.Eco)
            if (aqi != null) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("${aqi.europeanAQI}", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text(aqi.categoryLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color, modifier = Modifier.padding(bottom = 3.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "PM2.5: ${TimeFormat.formatNumber(aqi.pm25, 1)} · PM10: ${TimeFormat.formatNumber(aqi.pm10, 1)} µg/m³",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text("—", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Hava kalitesi verisi alınıyor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// 11. Daily Forecast Card (10 Days + Expandable Model Votes)

@Composable
fun DailyForecastCard(
    days: List<ConsensusDay>,
    selectedDayMillis: Long?,
    currentTemp: Double,
    onSelectDay: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedDayMillis by remember { mutableStateOf<Long?>(null) }
    val globalLow = days.minOfOrNull { it.low } ?: 0.0
    val globalHigh = days.maxOfOrNull { it.high } ?: 1.0
    val span = max(1.0, globalHigh - globalLow)
    val surfaceColor = MaterialTheme.colorScheme.surface

    BentoCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(title = "Günlük tahmin", icon = Icons.Rounded.CalendarMonth, trailing = "${days.size} gün")

            Text(
                text = ForecastSummary.consensusOutlook(days),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                days.forEach { day ->
                    val isSelected = selectedDayMillis != null && TimeFormat.isSameDay(day.dayMillis, selectedDayMillis)
                    val isToday = TimeFormat.isToday(day.dayMillis)
                    val isExpanded = expandedDayMillis == day.dayMillis

                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) WeatherStyle.Accent.copy(alpha = 0.09f) else Color.Transparent)
                                .clickable { onSelectDay(day.dayMillis) }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (isToday) "Bugün" else TimeFormat.format(day.dayMillis, "EEE d"),
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.width(62.dp)
                            )

                            Column(
                                modifier = Modifier.width(30.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                WeatherConditionIcon(condition = day.condition, daylight = true, size = 18.dp)
                                if (day.precipProbability >= 25) {
                                    Text(
                                        text = "%${day.precipProbability}",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = WeatherStyle.RainBlue
                                    )
                                }
                            }

                            Text(
                                text = "${TimeFormat.formatNumber(day.low, 0)}°",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(30.dp)
                            )

                            // Temperature range bar
                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(20.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                val w = maxWidth.value
                                val barX = (w * ((day.low - globalLow) / span)).toFloat()
                                val barW = max(8f, (w * ((day.high - day.low) / span)).toFloat())
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.5.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f))
                                )
                                Box(
                                    modifier = Modifier
                                        .offset(x = barX.dp)
                                        .width(barW.dp)
                                        .height(5.5.dp)
                                        .clip(CircleShape)
                                        .background(WeatherStyle.temperatureGradient(day.low, day.high))
                                )
                                if (isToday) {
                                    val clamped = currentTemp.coerceIn(day.low, day.high)
                                    val dotX = (w * ((clamped - globalLow) / span)).toFloat()
                                    Box(
                                        modifier = Modifier
                                            .offset(x = (dotX - 4f).coerceIn(0f, max(0f, w - 8f)).dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(WeatherStyle.temperatureColor(currentTemp))
                                            .border(1.5.dp, surfaceColor, CircleShape)
                                    )
                                }
                            }

                            Text(
                                text = "${TimeFormat.formatNumber(day.high, 0)}°",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(32.dp)
                            )

                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        expandedDayMillis = if (isExpanded) null else day.dayMillis
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Kaynak dağılımını göster",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Model dağılımı · ${day.confidence.label} uyum",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (day.rainMM > 0.05) {
                                        Text(
                                            text = "Ort. ${TimeFormat.formatNumber(day.rainMM, 1)} mm",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = WeatherStyle.RainBlue
                                        )
                                    }
                                }
                                WeatherSourceID.entries.forEach { src ->
                                    val item = day.sources[src]
                                    if (item != null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = src.shortName,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.width(68.dp)
                                            )
                                            Text(
                                                text = item.detail,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "${TimeFormat.formatNumber(item.low, 0)}° / ${TimeFormat.formatNumber(item.high, 0)}°",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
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
    }
}

@Composable
private fun HourAxisLabels(hours: List<RichHourlyPoint>) {
    val count = hours.size
    val indices = if (count >= 5) listOf(0, count / 4, count / 2, (count * 3) / 4, count - 1) else hours.indices.toList()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        indices.forEach { idx ->
            Text(
                text = TimeFormat.format(hours[idx].timeMillis, "HH"),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            )
        }
    }
}
