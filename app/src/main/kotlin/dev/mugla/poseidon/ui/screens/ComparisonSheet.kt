package dev.mugla.poseidon.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mugla.poseidon.core.model.ConsensusSnapshot
import dev.mugla.poseidon.core.model.MultiSourceEdition
import dev.mugla.poseidon.core.model.SourceDailySummary
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.WeatherSourceID
import dev.mugla.poseidon.core.network.ComparisonFeed
import dev.mugla.poseidon.ui.theme.BentoCard
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComparisonSheet(
    snapshot: ConsensusSnapshot?,
    editions: List<MultiSourceEdition>,
    loading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var selectedEditionMillis by remember { mutableStateOf<Long?>(null) }
    var editionMenuOpen by remember { mutableStateOf(false) }

    fun openLink(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Kapat")
                }
                Text(
                    text = "Kaynaklar & Doğruluk",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefresh, enabled = !loading) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Refresh, contentDescription = "Yenile")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Live Ground Truth Stations
                item {
                    SectionLabel("Menteşe · Anlık İstasyon Ölçümleri")
                    BentoCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val official = snapshot?.officialStation
                            if (official != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.Verified, contentDescription = null, tint = WeatherStyle.Teal, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = " ${official.name}",
                                            fontWeight = FontWeight.Bold,
                                            color = WeatherStyle.Teal,
                                            fontSize = 14.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("${TimeFormat.formatNumber(official.temperature, 1)} °C", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    }
                                    val meta = buildList {
                                        official.humidity?.let { add("Nem %${it.roundToInt()}") }
                                        official.pressure?.let { add("${TimeFormat.formatNumber(it, 0)} hPa") }
                                        official.windSpeed?.let { add("Rüzgâr ${TimeFormat.formatNumber(it, 1)} m/s") }
                                    }
                                    if (meta.isNotEmpty()) {
                                        Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        "Ölçüm: ${TimeFormat.format(official.observedAtMillis, "d MMM HH.mm")} TSİ · Birincil referans",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Text(
                                    if (loading) "MGM Menteşe istasyonu okunuyor…" else "MGM anlık istasyon verisine şu an ulaşılamadı.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

                            val pws = snapshot?.pwsStation
                            if (pws != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { openLink(ComparisonFeed.STATION_URL) },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(pws.name, color = WeatherStyle.Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                        Text(
                                            "${TimeFormat.formatNumber(pws.temperature, 1)} °C",
                                            fontWeight = FontWeight.Bold,
                                            color = if (pws.isOutlier) WeatherStyle.Orange else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        "Ölçüm: ${TimeFormat.format(pws.observedAtMillis, "d MMM HH.mm")} TSİ",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (pws.isOutlier && pws.outlierReason != null) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = WeatherStyle.Orange, modifier = Modifier.size(14.dp))
                                            Text(
                                                "Aykırı değer uyarısı: ${pws.outlierReason}. Konsensüs hesabına katılmadı.",
                                                fontSize = 11.sp,
                                                color = WeatherStyle.Orange
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    "Weather Underground · IMULA18",
                                    color = WeatherStyle.Accent,
                                    fontSize = 14.sp,
                                    modifier = Modifier.clickable { openLink(ComparisonFeed.STATION_URL) }
                                )
                            }
                        }
                    }
                }

                // 2. Rolling 30-day Accuracy Scorecard
                val scores = snapshot?.scores.orEmpty()
                if (scores.isNotEmpty()) {
                    item {
                        SectionLabel("Menteşe Doğruluk Karnesi & Ağırlıklar")
                        BentoCard {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                scores.forEachIndexed { index, score ->
                                    val isActive = snapshot?.activeSources?.contains(score.source) == true
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(score.source.displayName, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                                    if (!isActive) {
                                                        Text(
                                                            "Çevrimdışı",
                                                            fontSize = 10.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier
                                                                .clip(CircleShape)
                                                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f))
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                Text(score.source.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text("Ağırlık ${score.normalizedShareLabel}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = WeatherStyle.Accent)
                                                Text(
                                                    score.tempMAE?.let { "Ort. hata ±${TimeFormat.formatNumber(it, 1)}°" } ?: "Ön ağırlık",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (score.sampleDays > 0) {
                                            val extra = buildList {
                                                add("${score.sampleDays} doğrulanan gün")
                                                score.rainHitRate?.let { add("Yağış isabeti %${(it * 100).roundToInt()}") }
                                                if (abs(score.lowBias) >= 0.5) {
                                                    val sign = if (score.lowBias > 0) "+" else ""
                                                    add("Gece sapma $sign${TimeFormat.formatNumber(score.lowBias, 1)}°")
                                                }
                                            }
                                            Text(extra.joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (index < scores.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                    }
                                }
                                Text(
                                    "Her gün kaydedilen tahminler gerçekleşen Menteşe ölçümleriyle kıyaslanır. Doğrulanan gün sayısı arttıkça model ağırlıkları ve sistematik sapma (bias) düzeltmesi otomatik iyileşir.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 3. Historical Edition Picker
                if (editions.isNotEmpty()) {
                    item {
                        SectionLabel("Kayıtlı Tahmin Arşivi")
                        BentoCard(padding = 12.dp) {
                            Box {
                                val currentLabel = selectedEditionMillis?.let { ts ->
                                    editions.firstOrNull { it.savedAtMillis == ts }?.let {
                                        "${TimeFormat.format(it.savedAtMillis, "d MMM HH.mm")} (${it.dailyBySource.size} kaynak)"
                                    }
                                } ?: "Güncel Sentez"
                                OutlinedButton(onClick = { editionMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Kayıt: $currentLabel")
                                }
                                DropdownMenu(expanded = editionMenuOpen, onDismissRequest = { editionMenuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Güncel Sentez") },
                                        onClick = {
                                            selectedEditionMillis = null
                                            editionMenuOpen = false
                                        }
                                    )
                                    editions.reversed().forEach { item ->
                                        DropdownMenuItem(
                                            text = { Text("${TimeFormat.format(item.savedAtMillis, "d MMM HH.mm")} (${item.dailyBySource.size} kaynak)") },
                                            onClick = {
                                                selectedEditionMillis = item.savedAtMillis
                                                editionMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Day-by-Day Multi-Source Breakdown
                val selectedEd = selectedEditionMillis?.let { ts -> editions.firstOrNull { it.savedAtMillis == ts } }
                if (selectedEd != null) {
                    val allDates = selectedEd.dailyBySource.values.flatten().map { it.dayMillis }.distinct().sorted()
                    items(allDates.size) { idx ->
                        val day = allDates[idx]
                        SectionLabel(TimeFormat.format(day, "d MMMM EEEE"))
                        BentoCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                WeatherSourceID.entries.forEach { src ->
                                    val item = selectedEd.dailyBySource[src]?.firstOrNull { TimeFormat.isSameDay(it.dayMillis, day) }
                                    if (item != null) SourceRow(src.displayName, item)
                                }
                            }
                        }
                    }
                } else {
                    val days = snapshot?.days?.take(7).orEmpty()
                    items(days.size) { idx ->
                        val day = days[idx]
                        SectionLabel(TimeFormat.format(day.dayMillis, "d MMMM EEEE"))
                        BentoCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = WeatherStyle.Accent, modifier = Modifier.size(16.dp))
                                    Text(
                                        " Konsensüs (${day.confidence.label} uyum)",
                                        fontWeight = FontWeight.Bold,
                                        color = WeatherStyle.Accent,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${TimeFormat.formatNumber(day.low, 0)}° / ${TimeFormat.formatNumber(day.high, 0)}°", fontWeight = FontWeight.Bold)
                                }
                                if (day.rainMM > 0.05 || day.precipProbability >= 20) {
                                    Text(
                                        "Yağış olasılığı %${day.precipProbability} · Beklenen toplam ${TimeFormat.formatNumber(day.rainMM, 1)} mm · Model yayılımı ±${TimeFormat.formatNumber(day.tempSpread, 1)}°",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                WeatherSourceID.entries.forEach { src ->
                                    val item = day.sources[src]
                                    if (item != null) SourceRow(src.displayName, item)
                                }
                            }
                        }
                    }
                }

                // 5. Source Links
                item {
                    SectionLabel("Kaynak Bağlantıları")
                    BentoCard {
                        val links = listOf(
                            "Poseidon · HCMR (Menteşe)" to "https://poseidon.hcmr.gr/",
                            "MGM · Muğla ve İlçeleri" to ComparisonFeed.MGM_URL,
                            "Foreca · Muğla" to ComparisonFeed.FORECA_URL,
                            "Open-Meteo · ECMWF / ICON / GFS / ARPEGE" to "https://open-meteo.com/",
                            "MET Norway · Yr.no" to "https://www.yr.no/"
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            links.forEachIndexed { idx, (label, url) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { openLink(url) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(label, color = WeatherStyle.Accent, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = WeatherStyle.Accent, modifier = Modifier.size(16.dp))
                                }
                                if (idx < links.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp, top = 4.dp)
    )
}

@Composable
private fun SourceRow(name: String, item: SourceDailySummary) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("${TimeFormat.formatNumber(item.low, 1)}° / ${TimeFormat.formatNumber(item.high, 1)}°", fontSize = 14.sp)
        }
        val detail = if (item.source == WeatherSourceID.POSEIDON && (item.slots ?: 8) < 8) {
            "${item.detail} · ${item.slots}/8 dilim"
        } else item.detail
        Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
