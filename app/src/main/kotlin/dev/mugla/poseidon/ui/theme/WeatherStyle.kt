package dev.mugla.poseidon.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.FilterDrama
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.TimeFormat.uppercaseTurkish

enum class AppThemePreference(val rawValue: String, val title: String) {
    SYSTEM("system", "Sistem"),
    LIGHT("light", "Açık"),
    DARK("dark", "Koyu");

    companion object {
        fun fromRaw(raw: String?): AppThemePreference =
            entries.firstOrNull { it.rawValue == raw } ?: SYSTEM
    }
}

object WeatherStyle {
    val Accent = Color(0xFF1A73EB)
    val Teal = Color(0xFF0A8F8A)
    val Orange = Color(0xFFF58F29)
    val RainBlue = Color(0xFF248AF5)
    val WindGreen = Color(0xFF38B857)
    val Purple = Color(0xFF9C4DF4)
    val AlertRed = Color(0xFFE63D38)

    fun skyGradient(condition: ForecastCondition, daylight: Boolean): List<Color> {
        if (!daylight) {
            return when (condition) {
                ForecastCondition.CLEAR, ForecastCondition.PARTLY_CLOUDY -> listOf(
                    Color(0xFF122157),
                    Color(0xFF1F3885),
                    Color(0xFF2B4794)
                )
                ForecastCondition.RAIN, ForecastCondition.THUNDERSTORM -> listOf(
                    Color(0xFF17213D),
                    Color(0xFF243657),
                    Color(0xFF2E4261)
                )
                else -> listOf(
                    Color(0xFF1C294D),
                    Color(0xFF2B3D6B)
                )
            }
        }
        return when (condition) {
            ForecastCondition.CLEAR -> listOf(
                Color(0xFF1C70F0),
                Color(0xFF2E8AF7),
                Color(0xFF45A6FA)
            )
            ForecastCondition.PARTLY_CLOUDY -> listOf(
                Color(0xFF2478E6),
                Color(0xFF4094ED),
                Color(0xFF61B0F0)
            )
            ForecastCondition.CLOUDY, ForecastCondition.OVERCAST -> listOf(
                Color(0xFF4A6991),
                Color(0xFF6180A6),
                Color(0xFF7894B8)
            )
            ForecastCondition.FOG -> listOf(
                Color(0xFF5C738A),
                Color(0xFF7A8FA3)
            )
            ForecastCondition.RAIN -> listOf(
                Color(0xFF294F87),
                Color(0xFF38669E),
                Color(0xFF477AAB)
            )
            ForecastCondition.THUNDERSTORM -> listOf(
                Color(0xFF24305C),
                Color(0xFF384575),
                Color(0xFF475485)
            )
            ForecastCondition.SNOW, ForecastCondition.MIXED -> listOf(
                Color(0xFF407AB8),
                Color(0xFF6BA3D6)
            )
        }
    }

    fun temperatureColor(celsius: Double): Color = when {
        celsius < 0 -> Color(0xFF337AF5)
        celsius < 6 -> Color(0xFF2EADEB)
        celsius < 11 -> Color(0xFF2BC4AD)
        celsius < 16 -> Color(0xFF57D16B)
        celsius < 21 -> Color(0xFFC2D638)
        celsius < 27 -> Color(0xFFF5B329)
        celsius < 33 -> Color(0xFFF5702E)
        else -> Color(0xFFE6383D)
    }

    fun temperatureGradient(low: Double, high: Double): Brush {
        val mid = (low + high) / 2.0
        return Brush.horizontalGradient(
            listOf(temperatureColor(low), temperatureColor(mid), temperatureColor(high))
        )
    }

    fun iconColor(condition: ForecastCondition, daylight: Boolean, onDark: Boolean = false): Color =
        when (condition) {
            ForecastCondition.CLEAR ->
                if (daylight) Color(0xFFFFC71F)
                else if (onDark) Color(0xFFE0D1FF) else Color(0xFFAD38EB)
            ForecastCondition.PARTLY_CLOUDY ->
                if (daylight) Color(0xFFF2A824)
                else if (onDark) Color(0xFFD9C7FF) else Color(0xFF9E42E0)
            ForecastCondition.RAIN, ForecastCondition.THUNDERSTORM ->
                if (onDark) Color(0xFF94DBFF) else Color(0xFF2485F2)
            ForecastCondition.SNOW, ForecastCondition.MIXED -> Color(0xFF26C6DA)
            ForecastCondition.CLOUDY, ForecastCondition.OVERCAST, ForecastCondition.FOG ->
                if (onDark) Color.White.copy(alpha = 0.92f) else Color(0xFF6E7A8A)
        }

    fun conditionIcon(condition: ForecastCondition, daylight: Boolean = true): ImageVector =
        when (condition) {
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
}

@Composable
fun WeatherConditionIcon(
    condition: ForecastCondition,
    daylight: Boolean = true,
    onDark: Boolean = false,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    Icon(
        imageVector = WeatherStyle.conditionIcon(condition, daylight),
        contentDescription = condition.label,
        tint = WeatherStyle.iconColor(condition, daylight, onDark),
        modifier = modifier.size(size)
    )
}

@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            content = content
        )
    }
}

@Composable
fun CardHeader(
    title: String,
    icon: ImageVector,
    trailing: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = title.uppercaseTurkish(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.weight(1f))
            if (trailing != null) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
    }
}
