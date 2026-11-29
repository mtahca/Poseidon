package dev.mugla.poseidon.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.model.ConfidenceLevel
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import dev.mugla.poseidon.ui.theme.WeatherConditionIcon
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HeroSceneCard(
    temperature: Double,
    feelsLike: Double,
    condition: ForecastCondition,
    daylight: Boolean,
    timestampLabel: String,
    headline: String,
    isFromAI: Boolean,
    sourceCount: Int,
    confidence: ConfidenceLevel,
    isLiveStation: Boolean,
    isToday: Boolean,
    low: Double,
    high: Double,
    humidity: Double? = null,
    windSpeed: Double? = null,
    precipProbability: Int? = null,
    pressure: Double? = null,
    onSwipeDay: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var dragAccumulator by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(26.dp), ambientColor = Color.Black.copy(alpha = 0.16f))
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.verticalGradient(WeatherStyle.skyGradient(condition, daylight)))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulator = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount },
                    onDragEnd = {
                        if (abs(dragAccumulator) > 100f) {
                            onSwipeDay(if (dragAccumulator < 0) 1 else -1)
                        }
                        dragAccumulator = 0f
                    }
                )
            }
    ) {
        SkyAtmosphereLayer(
            condition = condition,
            daylight = daylight,
            modifier = Modifier.matchParentSize()
        )

        MenteseLandscapeCanvas(
            condition = condition,
            daylight = daylight,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(64.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 46.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Location & timestamp
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Menteşe, Muğla",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${condition.label.capitalizeTurkish()} · $timestampLabel",
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Center weather icon + huge temperature + feels like & range
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                WeatherConditionIcon(
                    condition = condition,
                    daylight = daylight,
                    onDark = true,
                    size = 54.dp
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${TimeFormat.formatNumber(temperature, 0)}°",
                        color = Color.White,
                        fontSize = 58.sp,
                        lineHeight = 62.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Hissedilen ${TimeFormat.formatNumber(feelsLike, 0)}° · ${TimeFormat.formatNumber(low, 0)}° / ${TimeFormat.formatNumber(high, 0)}°",
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Headline
            Text(
                text = headline,
                color = Color.White.copy(alpha = 0.96f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            // Status pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isLiveStation && isToday) {
                    StatusPill(icon = Icons.Rounded.Sensors, text = "MGM Canlı")
                }
                if (isFromAI && isToday) {
                    StatusPill(icon = Icons.Rounded.AutoAwesome, text = "AI Sentez")
                }
                val confIcon = when (confidence) {
                    ConfidenceLevel.HIGH -> Icons.Rounded.Verified
                    ConfidenceLevel.MEDIUM -> Icons.Rounded.BarChart
                    ConfidenceLevel.LOW -> Icons.Rounded.Warning
                }
                StatusPill(
                    icon = confIcon,
                    text = "$sourceCount kaynak · ${confidence.label} uyum"
                )
            }

            // Quick-glance telemetry row
            if (humidity != null || windSpeed != null || precipProbability != null || pressure != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.16f))
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    precipProbability?.let {
                        QuickStat(icon = Icons.Rounded.WaterDrop, value = "%$it", label = "Yağış", modifier = Modifier.weight(1f))
                    }
                    humidity?.let {
                        QuickStat(icon = Icons.Rounded.WaterDrop, value = "%${it.roundToInt()}", label = "Nem", modifier = Modifier.weight(1f))
                    }
                    windSpeed?.let {
                        QuickStat(icon = Icons.Rounded.Air, value = "${TimeFormat.formatNumber(it, 1)} m/s", label = "Rüzgâr", modifier = Modifier.weight(1f))
                    }
                    pressure?.let {
                        QuickStat(icon = Icons.Rounded.Speed, value = "${it.roundToInt()}", label = "hPa", modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(icon: ImageVector, text: String) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
        Text(text = text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickStat(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(12.dp))
            Text(text = value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(text = label, color = Color.White.copy(alpha = 0.76f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SkyAtmosphereLayer(
    condition: ForecastCondition,
    daylight: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        if (!daylight && (condition == ForecastCondition.CLEAR || condition == ForecastCondition.PARTLY_CLOUDY)) {
            val stars = listOf(
                Triple(0.09f, 0.14f, 2.2f), Triple(0.20f, 0.24f, 1.8f), Triple(0.28f, 0.11f, 2.5f),
                Triple(0.71f, 0.13f, 2.0f), Triple(0.83f, 0.21f, 2.6f), Triple(0.91f, 0.12f, 1.8f),
                Triple(0.14f, 0.36f, 1.6f), Triple(0.78f, 0.33f, 2.0f), Triple(0.88f, 0.38f, 1.6f)
            )
            stars.forEach { (rx, ry, r) ->
                drawCircle(Color.White.copy(alpha = 0.65f), radius = r * density, center = Offset(w * rx, h * ry))
            }
        }

        val cloudAlpha = when (condition) {
            ForecastCondition.CLEAR -> if (daylight) 0.10f else 0.04f
            ForecastCondition.PARTLY_CLOUDY -> 0.16f
            ForecastCondition.CLOUDY, ForecastCondition.OVERCAST, ForecastCondition.FOG -> 0.22f
            ForecastCondition.RAIN, ForecastCondition.THUNDERSTORM, ForecastCondition.SNOW, ForecastCondition.MIXED -> 0.20f
        }
        val clouds = listOf(
            floatArrayOf(0.08f, 0.14f, 68f, 16f),
            floatArrayOf(0.74f, 0.12f, 78f, 18f),
            floatArrayOf(0.36f, 0.26f, 52f, 13f)
        )
        clouds.forEach { c ->
            val cw = c[2] * density
            val ch = c[3] * density
            drawRoundRect(
                color = Color.White.copy(alpha = cloudAlpha),
                topLeft = Offset(w * c[0], h * c[1]),
                size = Size(cw, ch),
                cornerRadius = CornerRadius(ch / 2f, ch / 2f)
            )
        }

        if (condition == ForecastCondition.RAIN || condition == ForecastCondition.THUNDERSTORM) {
            val maxY = max(40f, h * 0.6f).toInt()
            for (i in 0 until 18) {
                val x = w * (i / 18f) + 12f * density
                val y = ((i * 37) % maxY).toFloat()
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(x, y),
                    end = Offset(x - 6f * density, y + 18f * density),
                    strokeWidth = 1.2f * density
                )
            }
        } else if (condition == ForecastCondition.SNOW || condition == ForecastCondition.MIXED) {
            for (i in 0 until 22) {
                val x = w * (((i * 53) % 100) / 100f)
                val y = h * (((i * 29) % 75) / 100f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.45f),
                    radius = 2.0f * density,
                    center = Offset(x, y)
                )
            }
        }
    }
}

@Composable
private fun MenteseLandscapeCanvas(
    condition: ForecastCondition,
    daylight: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        val backHillColor = if (daylight) {
            if (condition.isWet) Color(0xFF33708F) else Color(0xFF3D94C7)
        } else {
            Color(0xFF1C3866)
        }
        val midHillColor = if (daylight) {
            if (condition.isWet) Color(0xFF388F8A) else Color(0xFF40BAA3)
        } else {
            Color(0xFF1F4D70)
        }
        val frontHillColor = if (daylight) {
            if (condition.isWet) Color(0xFF42A38F) else Color(0xFF57D4A8)
        } else {
            Color(0xFF245E75)
        }
        val pineLight = if (daylight) Color(0xFF6BE3A8) else Color(0xFF2E7A8A)
        val pineDark = if (daylight) Color(0xFF33AD8A) else Color(0xFF1C546B)

        val back = Path().apply {
            moveTo(0f, h)
            lineTo(0f, h * 0.52f)
            cubicTo(w * 0.16f, h * 0.26f, w * 0.32f, h * 0.48f, w * 0.48f, h * 0.34f)
            cubicTo(w * 0.68f, h * 0.18f, w * 0.86f, h * 0.50f, w, h * 0.44f)
            lineTo(w, h)
            close()
        }
        drawPath(back, backHillColor.copy(alpha = 0.68f))

        val mid = Path().apply {
            moveTo(0f, h)
            lineTo(0f, h * 0.64f)
            cubicTo(w * 0.22f, h * 0.48f, w * 0.38f, h * 0.72f, w * 0.56f, h * 0.54f)
            cubicTo(w * 0.75f, h * 0.38f, w * 0.88f, h * 0.64f, w, h * 0.58f)
            lineTo(w, h)
            close()
        }
        drawPath(mid, midHillColor.copy(alpha = 0.85f))

        val trees = listOf(
            Triple(0.06f, 0.74f, 24f), Triple(0.12f, 0.78f, 32f), Triple(0.19f, 0.80f, 20f),
            Triple(0.79f, 0.76f, 22f), Triple(0.86f, 0.74f, 34f), Triple(0.93f, 0.78f, 24f)
        )
        trees.forEach { (rx, ry, thDp) ->
            val cx = w * rx
            val baseY = h * ry
            val treeH = thDp * density
            val treeW = treeH * 0.55f

            drawRect(
                color = pineDark.copy(alpha = 0.9f),
                topLeft = Offset(cx - 1.5f * density, baseY - 4f * density),
                size = Size(3f * density, 8f * density)
            )
            val foliage = Path().apply {
                moveTo(cx, baseY - treeH)
                lineTo(cx - treeW / 2f, baseY - 2f * density)
                lineTo(cx + treeW / 2f, baseY - 2f * density)
                close()
            }
            drawPath(foliage, pineLight)

            val rightShade = Path().apply {
                moveTo(cx, baseY - treeH)
                lineTo(cx, baseY - 2f * density)
                lineTo(cx + treeW / 2f, baseY - 2f * density)
                close()
            }
            drawPath(rightShade, pineDark.copy(alpha = 0.45f))
        }

        val front = Path().apply {
            moveTo(0f, h)
            lineTo(0f, h * 0.78f)
            cubicTo(w * 0.34f, h * 0.66f, w * 0.68f, h * 0.88f, w, h * 0.76f)
            lineTo(w, h)
            close()
        }
        drawPath(front, frontHillColor)
    }
}
