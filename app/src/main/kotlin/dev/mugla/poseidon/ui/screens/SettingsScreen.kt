package dev.mugla.poseidon.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.mugla.poseidon.core.ai.AIProviderChoice
import dev.mugla.poseidon.core.ai.ClaudeModelOption
import dev.mugla.poseidon.core.ai.GeminiModelOption
import dev.mugla.poseidon.core.network.CloudNotificationPrefs
import dev.mugla.poseidon.core.storage.SummarySchedule
import dev.mugla.poseidon.ui.theme.AppThemePreference
import dev.mugla.poseidon.ui.theme.BentoCard
import dev.mugla.poseidon.ui.theme.WeatherStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themePreference: AppThemePreference,
    aiProvider: AIProviderChoice,
    geminiModel: GeminiModelOption,
    claudeModel: ClaudeModelOption,
    hasGeminiKey: Boolean,
    hasClaudeKey: Boolean,
    enabledSchedules: Set<SummarySchedule>,
    alertPrefs: CloudNotificationPrefs,
    onThemeChange: (AppThemePreference) -> Unit,
    onProviderChange: (AIProviderChoice) -> Unit,
    onGeminiModelChange: (GeminiModelOption) -> Unit,
    onClaudeModelChange: (ClaudeModelOption) -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onRemoveGeminiKey: () -> Unit,
    onSaveClaudeKey: (String) -> Unit,
    onRemoveClaudeKey: () -> Unit,
    onToggleSchedule: (SummarySchedule, Boolean) -> Unit,
    onUpdateAlertPrefs: ((CloudNotificationPrefs) -> CloudNotificationPrefs) -> Unit
) {
    val context = LocalContext.current

    var editingGemini by remember { mutableStateOf(false) }
    var geminiDraft by remember { mutableStateOf("") }
    var confirmRemoveGemini by remember { mutableStateOf(false) }

    var editingClaude by remember { mutableStateOf(false) }
    var claudeDraft by remember { mutableStateOf("") }
    var confirmRemoveClaude by remember { mutableStateOf(false) }

    var providerMenuOpen by remember { mutableStateOf(false) }
    var geminiModelMenuOpen by remember { mutableStateOf(false) }
    var claudeModelMenuOpen by remember { mutableStateOf(false) }

    var pendingAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingAfterPermission?.invoke()
        pendingAfterPermission = null
    }

    fun ensureNotifPermissionThen(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingAfterPermission = action
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Ayarlar", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Appearance
                SettingsSectionHeader("Görünüm")
                BentoCard {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AppThemePreference.entries.forEachIndexed { idx, pref ->
                            SegmentedButton(
                                selected = themePreference == pref,
                                onClick = { onThemeChange(pref) },
                                shape = SegmentedButtonDefaults.itemShape(idx, AppThemePreference.entries.size),
                                label = { Text(pref.title) }
                            )
                        }
                    }
                }

                // AI Engine
                SettingsSectionHeader("Yapay Zeka Sentez Motoru")
                BentoCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExposedDropdownMenuBox(
                            expanded = providerMenuOpen,
                            onExpandedChange = { providerMenuOpen = it }
                        ) {
                            OutlinedTextField(
                                value = aiProvider.title,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Aktif motor") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenuOpen) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = providerMenuOpen,
                                onDismissRequest = { providerMenuOpen = false }
                            ) {
                                AIProviderChoice.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.title) },
                                        onClick = {
                                            onProviderChange(opt)
                                            providerMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            "“Bulut AI (Ücretsiz)” modu Cloudflare Worker üzerinden her 3 saatte bir güncellenen paylaşımlı Gemini sentezini API anahtarı olmadan sunar. Çevrimdışıyken “Cihaz İçi” sentezi otomatik devreye girer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Google Gemini
                SettingsSectionHeader("Google Gemini")
                BentoCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!hasGeminiKey || editingGemini) {
                            OutlinedTextField(
                                value = geminiDraft,
                                onValueChange = { geminiDraft = it },
                                label = { Text("Gemini API anahtarınızı girin") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        onSaveGeminiKey(geminiDraft.trim())
                                        onProviderChange(AIProviderChoice.GEMINI)
                                        geminiDraft = ""
                                        editingGemini = false
                                    },
                                    enabled = geminiDraft.trim().isNotEmpty()
                                ) {
                                    Text("Gemini anahtarını kaydet")
                                }
                                if (editingGemini && hasGeminiKey) {
                                    TextButton(onClick = {
                                        geminiDraft = ""
                                        editingGemini = false
                                    }) { Text("Vazgeç") }
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = WeatherStyle.Teal, modifier = Modifier.size(18.dp))
                                Text("Gemini anahtarı kayıtlı", color = WeatherStyle.Teal, fontWeight = FontWeight.SemiBold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { editingGemini = true }) { Text("Anahtarı değiştir") }
                                TextButton(onClick = { confirmRemoveGemini = true }) {
                                    Text("Anahtarı sil", color = WeatherStyle.AlertRed)
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = geminiModelMenuOpen,
                            onExpandedChange = { geminiModelMenuOpen = it }
                        ) {
                            OutlinedTextField(
                                value = geminiModel.title,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Gemini modeli") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = geminiModelMenuOpen) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = geminiModelMenuOpen,
                                onDismissRequest = { geminiModelMenuOpen = false }
                            ) {
                                GeminiModelOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.title) },
                                        onClick = {
                                            onGeminiModelChange(opt)
                                            geminiModelMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            "Google AI Studio anahtarınız yalnızca bu cihazın Android Keystore donanım şifrelemesinde saklanır.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Anthropic Claude
                SettingsSectionHeader("Anthropic Claude")
                BentoCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!hasClaudeKey || editingClaude) {
                            OutlinedTextField(
                                value = claudeDraft,
                                onValueChange = { claudeDraft = it },
                                label = { Text("Anthropic API anahtarınızı girin") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        onSaveClaudeKey(claudeDraft.trim())
                                        onProviderChange(AIProviderChoice.CLAUDE)
                                        claudeDraft = ""
                                        editingClaude = false
                                    },
                                    enabled = claudeDraft.trim().isNotEmpty()
                                ) {
                                    Text("Claude anahtarını kaydet")
                                }
                                if (editingClaude && hasClaudeKey) {
                                    TextButton(onClick = {
                                        claudeDraft = ""
                                        editingClaude = false
                                    }) { Text("Vazgeç") }
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = WeatherStyle.Teal, modifier = Modifier.size(18.dp))
                                Text("Claude anahtarı kayıtlı", color = WeatherStyle.Teal, fontWeight = FontWeight.SemiBold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { editingClaude = true }) { Text("Anahtarı değiştir") }
                                TextButton(onClick = { confirmRemoveClaude = true }) {
                                    Text("Anahtarı sil", color = WeatherStyle.AlertRed)
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = claudeModelMenuOpen,
                            onExpandedChange = { claudeModelMenuOpen = it }
                        ) {
                            OutlinedTextField(
                                value = claudeModel.title,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Claude modeli") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = claudeModelMenuOpen) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = claudeModelMenuOpen,
                                onDismissRequest = { claudeModelMenuOpen = false }
                            ) {
                                ClaudeModelOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.title) },
                                        onClick = {
                                            onClaudeModelChange(opt)
                                            claudeModelMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            "Anthropic anahtarınız yalnızca bu cihazın Android Keystore donanım şifrelemesinde saklanır.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Automatic Summaries
                SettingsSectionHeader("Otomatik hava özetleri")
                BentoCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SummarySchedule.entries.forEachIndexed { idx, period ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(period.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text("${period.label} TSİ", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = period in enabledSchedules,
                                    onCheckedChange = { checked ->
                                        if (checked) ensureNotifPermissionThen { onToggleSchedule(period, true) }
                                        else onToggleSchedule(period, false)
                                    }
                                )
                            }
                            if (idx < SummarySchedule.entries.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                            }
                        }
                        if (!notificationsAllowed) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            ) {
                                Text("Android bildirim ayarlarını aç")
                            }
                        }
                    }
                }

                // Smart Alerts
                SettingsSectionHeader("Akıllı Menteşe Uyarıları")
                BentoCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToggleRow("Yağış yaklaşıyor uyarısı", alertPrefs.rainAlert) { checked ->
                            val update = { onUpdateAlertPrefs { it.copy(rainAlert = checked) } }
                            if (checked) ensureNotifPermissionThen(update) else update()
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        ToggleRow("Gece ayazı ve ani soğuma", alertPrefs.coldAlert) { checked ->
                            val update = { onUpdateAlertPrefs { it.copy(coldAlert = checked) } }
                            if (checked) ensureNotifPermissionThen(update) else update()
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        ToggleRow("Kuvvetli rüzgâr uyarısı", alertPrefs.windAlert) { checked ->
                            val update = { onUpdateAlertPrefs { it.copy(windAlert = checked) } }
                            if (checked) ensureNotifPermissionThen(update) else update()
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        ToggleRow("Sessiz saatler (23.00 – 07.00)", alertPrefs.quietHours) { checked ->
                            onUpdateAlertPrefs { it.copy(quietHours = checked) }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Cloudflare Worker her saat başı Menteşe için yaklaşan yağış, kırağı (≤ 2 °C), ani soğuma ve sert rüzgâr koşullarını izler. Yalnızca şiddetli uyarılar sessiz saatlerde iletilir.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Engine info
                SettingsSectionHeader("Tahmin Motoru")
                BentoCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRow("Konum", "Menteşe, Muğla")
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        InfoRow("Koordinat", "37.2153°K, 28.3636°D")
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        InfoRow("Kaynaklar", "Poseidon, ECMWF, ICON, MGM, MET No, ARPEGE, GFS, Foreca")
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (confirmRemoveGemini) {
        AlertDialog(
            onDismissRequest = { confirmRemoveGemini = false },
            title = { Text("Gemini API anahtarı silinsin mi?") },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveGeminiKey()
                    confirmRemoveGemini = false
                }) { Text("Anahtarı sil", color = WeatherStyle.AlertRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveGemini = false }) { Text("Vazgeç") }
            }
        )
    }

    if (confirmRemoveClaude) {
        AlertDialog(
            onDismissRequest = { confirmRemoveClaude = false },
            title = { Text("Claude API anahtarı silinsin mi?") },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveClaudeKey()
                    confirmRemoveClaude = false
                }) { Text("Anahtarı sil", color = WeatherStyle.AlertRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveClaude = false }) { Text("Vazgeç") }
            }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp)
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
