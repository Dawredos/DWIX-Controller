package com.dwixlabs.remotecontroller.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.BuildConfig
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixSectionHeader
import com.dwixlabs.remotecontroller.core.network.DwixWebSocketClient
import com.dwixlabs.remotecontroller.core.network.WebSocketConnectionState
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.ThemePreference
import com.dwixlabs.remotecontroller.domain.model.UserPreferences
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val lastError: String? = null,
    val isRelayConfigured: Boolean = false,
    val webSocketState: WebSocketConnectionState = WebSocketConnectionState.UNCONFIGURED,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val authRepository: AuthRepository,
    webSocketClient: DwixWebSocketClient,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferences,
        webSocketClient.connectionState,
        webSocketClient.lastError,
    ) { prefs, wsState, lastError ->
        SettingsUiState(
            preferences = prefs,
            lastError = lastError,
            isRelayConfigured = authRepository.isRelayConfigured,
            webSocketState = wsState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(isRelayConfigured = authRepository.isRelayConfigured),
    )

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { preferencesRepository.setThemePreference(theme) }
    }

    fun setMonitoringMode(mode: MonitoringMode) {
        viewModelScope.launch { preferencesRepository.setMonitoringMode(mode) }
    }

    fun setSilentStatusNotifications(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setSilentStatusNotifications(enabled) }
    }

    fun setAttentionAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAttentionAlertsEnabled(enabled) }
    }

    fun setDeviceOnlineAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDeviceOnlineAlertsEnabled(enabled)
            // Buka-otomatis hanya bermakna jika pemantauan latar belakang aktif.
            if (!enabled) preferencesRepository.setAutoOpenOnDeviceOnline(false)
        }
    }

    fun setAutoOpenOnDeviceOnline(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoOpenOnDeviceOnline(enabled) }
    }
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val context = LocalContext.current

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        overlayGranted = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    // Setelah pengguna memberi izin overlay dari layar sistem, aktifkan buka-otomatis yang tadi diminta.
    var autoOpenRequested by remember { mutableStateOf(false) }
    LaunchedEffect(overlayGranted, autoOpenRequested) {
        if (overlayGranted && autoOpenRequested) {
            viewModel.setAutoOpenOnDeviceOnline(true)
            autoOpenRequested = false
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            DwixSectionHeader(
                title = "Settings",
                subtitle = "DWIX Remote Controller • Dwix Labs",
            )
        }

        item {
            SettingsCard(title = "Appearance") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemePreference.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = prefs.themePreference == option,
                            onClick = { viewModel.setThemePreference(option) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ThemePreference.entries.size,
                            ),
                        ) {
                            Text(option.name.lowercase().replaceFirstChar { it.uppercase() })
                        }
                    }
                }
            }
        }

        item {
            SettingsCard(title = "Monitoring Mode") {
                MonitoringMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = prefs.monitoringMode == mode,
                            onClick = { viewModel.setMonitoringMode(mode) },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${mode.label} (${mode.syncIntervalSeconds}s)",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            SettingsCard(title = "Notification Preferences") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Silent Status Updates", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Suppress popups and sounds during routine device sync.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.silentStatusNotifications,
                        onCheckedChange = viewModel::setSilentStatusNotifications,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Attention Alerts", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Notify on device offline or critical battery.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.attentionAlertsEnabled,
                        onCheckedChange = viewModel::setAttentionAlertsEnabled,
                    )
                }
            }
        }

        item {
            SettingsCard(title = "Perangkat Online") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Notifikasi realtime", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Beri tahu saat DWIX Camera menjadi aktif, juga ketika aplikasi di latar belakang. " +
                                "Koneksi dijaga lewat notifikasi tetap, jadi pemakaian baterai sedikit lebih tinggi.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.deviceOnlineAlertsEnabled,
                        onCheckedChange = viewModel::setDeviceOnlineAlertsEnabled,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Buka aplikasi otomatis", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (overlayGranted) {
                                "Aplikasi langsung terbuka saat ada perangkat online."
                            } else {
                                "Butuh izin \"Tampil di atas aplikasi lain\"."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.autoOpenOnDeviceOnline && overlayGranted,
                        enabled = prefs.deviceOnlineAlertsEnabled,
                        onCheckedChange = { wantOn ->
                            if (!wantOn) {
                                viewModel.setAutoOpenOnDeviceOnline(false)
                            } else if (overlayGranted) {
                                viewModel.setAutoOpenOnDeviceOnline(true)
                            } else {
                                autoOpenRequested = true
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }
                        },
                    )
                }
                if (prefs.deviceOnlineAlertsEnabled) {
                    Text(
                        "Agar tetap tersambung saat layar mati, izinkan aplikasi berjalan tanpa pembatasan baterai.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        },
                    ) {
                        Text("Pengaturan baterai")
                    }
                }
            }
        }

        item {
            SettingsCard(title = "Koneksi ke DWIX Camera") {
                Text(
                    text = if (uiState.isRelayConfigured) {
                        "Terpasang otomatis lewat relay. Tidak perlu login, kode, atau QR."
                    } else {
                        "RELAY_URL / PAIR_SECRET belum diisi saat build. Isi di local.properties atau Codemagic, lalu build ulang."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "Relay: ${uiState.webSocketState.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                uiState.lastError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "Protocol v${BuildConfig.PROTOCOL_VERSION} • App ${BuildConfig.VERSION_NAME} • TLS",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}
