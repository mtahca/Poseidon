package dev.mugla.poseidon.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.ai.AIProviderChoice
import dev.mugla.poseidon.core.ai.BriefInput
import dev.mugla.poseidon.core.ai.ClaudeModelOption
import dev.mugla.poseidon.core.ai.GeminiModelOption
import dev.mugla.poseidon.core.ai.SavedBrief
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.ui.theme.BentoCard
import dev.mugla.poseidon.ui.theme.CardHeader
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AIBriefScreen(
    report: SavedBrief?,
    selectedProvider: AIProviderChoice,
    geminiModel: GeminiModelOption,
    claudeModel: ClaudeModelOption,
    hasGeminiKey: Boolean,
    hasClaudeKey: Boolean,
    progress: String?,
    error: String?,
    onSelectProvider: (AIProviderChoice) -> Unit,
    onGenerate: (AIProviderChoice?) -> Unit,
    onOpenSettings: () -> Unit
) {
    fun hasKey(p: AIProviderChoice): Boolean = when (p) {
        AIProviderChoice.CLOUD, AIProviderChoice.ON_DEVICE -> true
        AIProviderChoice.GEMINI -> hasGeminiKey
        AIProviderChoice.CLAUDE -> hasClaudeKey
    }

    val activeModelLabel = when (selectedProvider) {
        AIProviderChoice.CLOUD -> "Bulut AI (Ücretsiz)"
        AIProviderChoice.ON_DEVICE -> "Cihaz İçi (Çevrimdışı)"
        AIProviderChoice.GEMINI -> geminiModel.shortTitle
        AIProviderChoice.CLAUDE -> claudeModel.shortTitle
    }

    LaunchedEffect(Unit) {
        if (report == null && progress == null) {
            val fallback = if (hasKey(selectedProvider)) selectedProvider else AIProviderChoice.CLOUD
            onGenerate(fallback)
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("AI Sentez", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    IconButton(onClick = { onGenerate(null) }, enabled = progress == null) {
                        if (progress != null) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Refresh, contentDescription = "Yenile")
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val wide = maxWidth >= 660.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (wide) 20.dp else 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 1120.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Editorial Gradient Hero Banner
                    val gradientColors = when (selectedProvider) {
                        AIProviderChoice.CLOUD -> listOf(Color(0xFF1457C7), Color(0xFF247ADB), Color(0xFF1485A3))
                        AIProviderChoice.GEMINI -> listOf(Color(0xFF1C57DB), Color(0xFF523DD1), Color(0xFF2480CC))
                        AIProviderChoice.CLAUDE -> listOf(Color(0xFF293D8A), Color(0xFF613D8F), Color(0xFF9E5242))
                        AIProviderChoice.ON_DEVICE -> listOf(Color(0xFF145C8A), Color(0xFF147A8F), Color(0xFF29529E))
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(6.dp, RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp))
                            .background(Brush.linearGradient(gradientColors))
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            // Provider chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AIProviderChoice.entries.forEach { choice ->
                                    val active = choice == selectedProvider
                                    val unlocked = hasKey(choice)
                                    val icon = when (choice) {
                                        AIProviderChoice.CLOUD -> Icons.Rounded.Cloud
                                        AIProviderChoice.ON_DEVICE -> Icons.Rounded.Memory
                                        AIProviderChoice.GEMINI -> Icons.Rounded.AutoAwesome
                                        AIProviderChoice.CLAUDE -> Icons.Rounded.AutoAwesome
                                    }
                                    Surface(
                                        onClick = { onSelectProvider(choice) },
                                        shape = CircleShape,
                                        color = if (active) Color.White else Color.White.copy(alpha = 0.18f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            val fg = if (active) Color(0xFF17387A) else Color.White
                                            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
                                            Text(choice.shortTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg)
                                            if (!unlocked) {
                                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = fg.copy(alpha = 0.75f), modifier = Modifier.size(11.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            Text(
                                text = report?.text?.headline?.takeIf { it.isNotBlank() }
                                    ?: "Menteşe Çoklu Model Meteoroloji Sentezi",
                                fontSize = 20.sp,
                                lineHeight = 25.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )

                            if (report != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    report.text.confidenceNote?.takeIf { it.isNotBlank() }?.let { conf ->
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(14.dp))
                                            Text(conf, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.92f))
                                        }
                                    }
                                    Text(
                                        text = "${report.text.providerLabel ?: activeModelLabel} · ${report.input.sources.size} kaynak · ${report.input.asOfLocal} TSİ",
                                        fontSize = 11.sp,
                                        color = Color.White.copy(alpha = 0.78f)
                                    )
                                }
                            }

                            // Action buttons
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (progress != null) {
                                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text(progress, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                } else if (!hasKey(selectedProvider)) {
                                    Surface(onClick = onOpenSettings, shape = CircleShape, color = Color.White) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Key, contentDescription = null, tint = Color(0xFF1A408F), modifier = Modifier.size(14.dp))
                                            Text("${selectedProvider.shortTitle} API anahtarı ekle", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A408F))
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            onSelectProvider(AIProviderChoice.CLOUD)
                                            onGenerate(AIProviderChoice.CLOUD)
                                        },
                                        shape = CircleShape,
                                        color = Color.White.copy(alpha = 0.20f)
                                    ) {
                                        Text(
                                            "Ücretsiz bulut sentez",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                        )
                                    }
                                } else {
                                    Surface(onClick = { onGenerate(null) }, shape = CircleShape, color = Color.White) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFF1A408F), modifier = Modifier.size(14.dp))
                                            Text(
                                                if (report == null) "Sentez oluştur" else "Sentezi güncelle ($activeModelLabel)",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF1A408F)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Error banner
                    if (error != null) {
                        BentoCard(padding = 12.dp) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Error, contentDescription = null, tint = WeatherStyle.AlertRed)
                                Text(error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                if (selectedProvider != AIProviderChoice.ON_DEVICE && !hasKey(selectedProvider)) {
                                    TextButton(onClick = onOpenSettings) { Text("Ayarlar") }
                                }
                            }
                        }
                    }

                    if (report != null) {
                        val alerts = report.text.alerts.orEmpty()
                        if (alerts.isNotEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                color = WeatherStyle.Orange.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, WeatherStyle.Orange.copy(alpha = 0.30f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = WeatherStyle.Orange, modifier = Modifier.size(16.dp))
                                        Text("DİKKAT & UYARILAR", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.Orange)
                                    }
                                    alerts.forEach { item ->
                                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 6.dp)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(WeatherStyle.Orange)
                                            )
                                            Text(item, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                        }

                        val dailyCard: @Composable () -> Unit = {
                            InsightCard("Günün Analizi", Icons.Rounded.WbSunny, WeatherStyle.Orange, report.text.daily)
                        }
                        val weeklyCard: @Composable () -> Unit = { WeeklyBriefCard(report) }
                        val compCard: @Composable () -> Unit = { ComparisonBriefCard(report) }
                        val evidenceCard: @Composable () -> Unit = { EvidenceBriefCard(report.input) }

                        if (wide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    dailyCard()
                                    weeklyCard()
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    compCard()
                                    evidenceCard()
                                }
                            }
                        } else {
                            dailyCard()
                            weeklyCard()
                            compCard()
                            evidenceCard()
                        }
                    } else if (progress == null) {
                        BentoCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = WeatherStyle.Accent, modifier = Modifier.size(40.dp))
                                Text("Menteşe Sentezini Oluşturun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "API anahtarınız olmasa bile “Bulut AI” veya “Cihaz İçi” modu ile tüm 8 modeli anında sentezleyebilirsiniz.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(onClick = { onGenerate(AIProviderChoice.ON_DEVICE) }) {
                                    Text("Şimdi sentezle")
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun InsightCard(title: String, icon: ImageVector, accent: Color, text: String) {
    BentoCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun WeeklyBriefCard(report: SavedBrief) {
    BentoCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(WeatherStyle.Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Text("Haftalık Görünüm", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }

            if (report.input.days.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    report.input.days.take(6).forEach { day ->
                        val c = day.consensus ?: return@forEach
                        val shortDay = day.date.split(" ").getOrNull(1)?.take(3) ?: day.date.take(5)
                        Column(
                            modifier = Modifier
                                .width(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(shortDay, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${c.highC.roundToInt()}°", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.temperatureColor(c.highC))
                            Text("${c.lowC.roundToInt()}°", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (c.precipProbability >= 20) "%${c.precipProbability}" else "—",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (c.precipProbability >= 20) WeatherStyle.RainBlue else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }

            Text(report.text.weekly, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComparisonBriefCard(report: SavedBrief) {
    BentoCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(WeatherStyle.Purple),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.BarChart, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Text("Modeller Ne Diyor?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                report.input.days.firstOrNull()?.consensus?.tempSpreadC?.let { spread ->
                    Text(
                        text = "±${TimeFormat.formatNumber(spread, 1)}° yayılım",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = WeatherStyle.Purple,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(WeatherStyle.Purple.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            val todayModels = report.input.days.firstOrNull()?.allModels.orEmpty()
            if (todayModels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    todayModels.entries.sortedBy { it.key }.forEach { (name, v) ->
                        Column(
                            modifier = Modifier
                                .widthIn(min = 86.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(name, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${v.lowC.roundToInt()}° / ${v.highC.roundToInt()}°", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            v.precipitationMM?.takeIf { it >= 0.1 }?.let { mm ->
                                Text("${TimeFormat.formatNumber(mm, 1)} mm", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = WeatherStyle.RainBlue)
                            }
                        }
                    }
                }
            }

            Text(report.text.comparison, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun EvidenceBriefCard(input: BriefInput) {
    var historyExpanded by remember { mutableStateOf(false) }

    BentoCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHeader("İstasyon & Model Ağırlıkları", Icons.Rounded.MonitorHeart)

            input.liveStation?.let { station ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WeatherStyle.Teal.copy(alpha = 0.10f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Sensors, contentDescription = null, tint = WeatherStyle.Teal)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(station.name, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Son ölçüm: ${station.observedLocal} TSİ", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${TimeFormat.formatNumber(station.temperatureC, 1)}°", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.Teal)
                }
            }

            val scores = input.modelScores.orEmpty()
            if (scores.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    scores.take(6).forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(s.source, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                            ) {
                                val pct = (s.weightPercent / 30f).coerceIn(0.06f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(pct)
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(WeatherStyle.Accent)
                                )
                            }
                            Text("%${s.weightPercent}", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp), textAlign = TextAlign.End)
                            s.tempMAEC?.let { mae ->
                                Text("±${TimeFormat.formatNumber(mae, 1)}°", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(38.dp), textAlign = TextAlign.End)
                            }
                        }
                    }
                }
            }

            val history = input.historicalWeather.orEmpty()
            if (history.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { historyExpanded = !historyExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Geçmiş 30 gün · ${history.size} gün (Open-Meteo)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Icon(if (historyExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }
                AnimatedVisibility(visible = historyExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        history.takeLast(10).reversed().forEach { day ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(day.date, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                Text(
                                    "${TimeFormat.formatNumber(day.lowC, 1)}° / ${TimeFormat.formatNumber(day.highC, 1)}° · ${TimeFormat.formatNumber(day.totalPrecipitationMM, 1)} mm",
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
