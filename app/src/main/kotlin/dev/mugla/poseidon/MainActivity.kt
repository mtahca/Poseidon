package dev.mugla.poseidon

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mugla.poseidon.core.storage.SummaryMessage
import dev.mugla.poseidon.ui.screens.AIBriefScreen
import dev.mugla.poseidon.ui.screens.DashboardScreen
import dev.mugla.poseidon.ui.screens.InboxScreen
import dev.mugla.poseidon.ui.screens.RainMapScreen
import dev.mugla.poseidon.ui.screens.SettingsScreen
import dev.mugla.poseidon.ui.theme.PoseidonTheme
import dev.mugla.poseidon.worker.WeatherSyncWorker

private enum class PoseidonTab(val label: String, val icon: ImageVector) {
    FORECAST("Tahmin", Icons.Rounded.Cloud),
    MAP("Harita", Icons.Rounded.Map),
    AI("AI Sentez", Icons.Rounded.AutoAwesome),
    INBOX("Bildirimler", Icons.Rounded.Notifications),
    SETTINGS("Ayarlar", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    private val pendingMessageId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingMessageId.value = intent?.getStringExtra(WeatherSyncWorker.EXTRA_OPEN_MESSAGE_ID)

        setContent {
            val vm: PoseidonViewModel = viewModel()
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val inboxState by vm.inboxState.collectAsStateWithLifecycle()

            PoseidonTheme(preference = uiState.themePreference) {
                PoseidonRoot(
                    uiState = uiState,
                    inboxMessages = inboxState.messages,
                    enabledSchedules = inboxState.enabledSchedules,
                    alertPrefs = inboxState.alertPrefs,
                    openMessageId = pendingMessageId.value,
                    onConsumeOpenMessage = { pendingMessageId.value = null },
                    vm = vm
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(WeatherSyncWorker.EXTRA_OPEN_MESSAGE_ID)?.let {
            pendingMessageId.value = it
        }
    }
}

@Composable
private fun PoseidonRoot(
    uiState: PoseidonUiState,
    inboxMessages: List<SummaryMessage>,
    enabledSchedules: Set<dev.mugla.poseidon.core.storage.SummarySchedule>,
    alertPrefs: dev.mugla.poseidon.core.network.CloudNotificationPrefs,
    openMessageId: String?,
    onConsumeOpenMessage: () -> Unit,
    vm: PoseidonViewModel
) {
    var activeTab by remember { mutableStateOf(PoseidonTab.FORECAST) }
    var mapTimeMillis by remember { mutableStateOf<Long?>(null) }
    var openedSummary by remember { mutableStateOf<SummaryMessage?>(null) }

    LaunchedEffect(openMessageId, inboxMessages) {
        if (openMessageId != null) {
            activeTab = PoseidonTab.INBOX
            openedSummary = inboxMessages.firstOrNull { it.id == openMessageId }
            onConsumeOpenMessage()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                PoseidonTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 11.sp, maxLines = 1) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (activeTab) {
                PoseidonTab.FORECAST -> DashboardScreen(
                    snapshot = uiState.snapshot,
                    savedBrief = uiState.savedBrief,
                    editions = uiState.editions,
                    loading = uiState.loadingForecast,
                    error = uiState.forecastError,
                    onRefresh = { vm.refreshForecast(force = true) },
                    onOpenMap = { timeMillis ->
                        mapTimeMillis = timeMillis
                        activeTab = PoseidonTab.MAP
                    },
                    onOpenAI = { activeTab = PoseidonTab.AI }
                )

                PoseidonTab.MAP -> RainMapScreen(forecastTimeMillis = mapTimeMillis)

                PoseidonTab.AI -> AIBriefScreen(
                    report = uiState.savedBrief,
                    selectedProvider = uiState.aiProvider,
                    geminiModel = uiState.geminiModel,
                    claudeModel = uiState.claudeModel,
                    hasGeminiKey = uiState.hasGeminiKey,
                    hasClaudeKey = uiState.hasClaudeKey,
                    progress = uiState.briefProgress,
                    error = uiState.briefError,
                    onSelectProvider = vm::setAIProvider,
                    onGenerate = vm::generateBrief,
                    onOpenSettings = { activeTab = PoseidonTab.SETTINGS }
                )

                PoseidonTab.INBOX -> InboxScreen(
                    messages = inboxMessages,
                    openedMessage = openedSummary,
                    onOpenMessage = { openedSummary = it },
                    onDeleteMessage = vm::removeMessage,
                    onOpenSettings = { activeTab = PoseidonTab.SETTINGS }
                )

                PoseidonTab.SETTINGS -> SettingsScreen(
                    themePreference = uiState.themePreference,
                    aiProvider = uiState.aiProvider,
                    geminiModel = uiState.geminiModel,
                    claudeModel = uiState.claudeModel,
                    hasGeminiKey = uiState.hasGeminiKey,
                    hasClaudeKey = uiState.hasClaudeKey,
                    enabledSchedules = enabledSchedules,
                    alertPrefs = alertPrefs,
                    onThemeChange = vm::setTheme,
                    onProviderChange = vm::setAIProvider,
                    onGeminiModelChange = vm::setGeminiModel,
                    onClaudeModelChange = vm::setClaudeModel,
                    onSaveGeminiKey = vm::saveGeminiKey,
                    onRemoveGeminiKey = vm::removeGeminiKey,
                    onSaveClaudeKey = vm::saveClaudeKey,
                    onRemoveClaudeKey = vm::removeClaudeKey,
                    onToggleSchedule = vm::setScheduleEnabled,
                    onUpdateAlertPrefs = vm::updateAlertPrefs
                )
            }
        }
    }
}
