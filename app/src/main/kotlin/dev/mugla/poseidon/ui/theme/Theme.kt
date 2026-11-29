package dev.mugla.poseidon.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = WeatherStyle.Accent,
    onPrimary = Color.White,
    secondary = WeatherStyle.Teal,
    onSecondary = Color.White,
    background = Color(0xFFF2F3F7),
    onBackground = Color(0xFF0E131F),
    surface = Color.White,
    onSurface = Color(0xFF0E131F),
    surfaceVariant = Color(0xFFE7EAF2),
    onSurfaceVariant = Color(0xFF5D6678),
    outline = Color(0xFFD5DAE5)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4D94FF),
    onPrimary = Color(0xFF06162E),
    secondary = Color(0xFF2CC5BE),
    onSecondary = Color(0xFF032322),
    background = Color(0xFF0C0F14),
    onBackground = Color(0xFFF2F4F8),
    surface = Color(0xFF171C26),
    onSurface = Color(0xFFF2F4F8),
    surfaceVariant = Color(0xFF232A38),
    onSurfaceVariant = Color(0xFF9BA5B8),
    outline = Color(0xFF2E3748)
)

@Composable
fun PoseidonTheme(
    preference: AppThemePreference = AppThemePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (preference) {
        AppThemePreference.SYSTEM -> isSystemInDarkTheme()
        AppThemePreference.LIGHT -> false
        AppThemePreference.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = Typography(),
        content = content
    )
}
