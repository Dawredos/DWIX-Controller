package com.dwixlabs.remotecontroller.ui.devicedetail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dwixlabs.remotecontroller.core.designsystem.component.DeviceSummaryCard
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixFormatters
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.ui.location.DeviceLocationTab
import com.dwixlabs.remotecontroller.ui.streaming.LiveAudioTab
import com.dwixlabs.remotecontroller.ui.streaming.RemoteCameraTab
import com.dwixlabs.remotecontroller.ui.streaming.ScreenMirroringTab

private enum class DeviceDetailTab(val label: String) {
    OVERVIEW("Overview"),
    LIVE_AUDIO("Live Audio"),
    NOTIFICATIONS("Notifications"),
    LOCATION("Location"),
    GALLERY("Gallery"),
    SCREEN_MIRRORING("Screen Mirroring"),
    CAMERA("Camera"),
    DEVICE_INFO("Device Information"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceDetailScreen(
    viewModel: DeviceDetailViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTabIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(uiState.actionMessage) {
        val msg = uiState.actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(uiState.device?.displayName ?: "Device Details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            PrimaryScrollableTabRow(selectedTabIndex = selectedTabIndex, edgePadding = 16.dp) {
                DeviceDetailTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(tab.label) },
                    )
                }
            }

            val device = uiState.device
            if (device == null) {
                Column(modifier = Modifier.padding(16.dp)) {
                    DwixEmptyState(
                        icon = Icons.Outlined.Info,
                        title = "Device Record Not Found",
                        description = "This device may have been removed or is not synced to the local store.",
                    )
                }
            } else {
                when (DeviceDetailTab.entries[selectedTabIndex]) {
                    DeviceDetailTab.OVERVIEW -> OverviewTab(
                        device = device,
                        commandCount = uiState.commands.size,
                        onQueueCommand = viewModel::queueCommand,
                        onOpenLiveAudio = { selectedTabIndex = DeviceDetailTab.LIVE_AUDIO.ordinal },
                    )
                    DeviceDetailTab.NOTIFICATIONS -> DeviceNotificationsTab(
                        notifications = uiState.notifications,
                        onRequestSync = { viewModel.queueCommand(CommandType.SYNC_NOTIFICATIONS) },
                        onMarkRead = viewModel::markNotificationRead,
                    )
                    DeviceDetailTab.LOCATION -> DeviceLocationTab(
                        deviceName = device.displayName,
                        latestLocation = uiState.latestLocation,
                        locationHistory = uiState.locationHistory,
                        onRefreshLocation = { viewModel.queueCommand(CommandType.REQUEST_LOCATION) },
                    )
                    DeviceDetailTab.GALLERY -> DeviceGalleryTab(
                        media = uiState.media,
                        onRequestSync = { viewModel.queueCommand(CommandType.SYNC_GALLERY) },
                    )
                    DeviceDetailTab.SCREEN_MIRRORING -> ScreenMirroringTab(
                        deviceId = device.deviceId,
                        session = uiState.mediaSession,
                        webRtcClient = viewModel.webRtcClient,
                        onStartMirroring = viewModel::startScreenMirroring,
                        onUpdateQuality = viewModel::updateStreamQuality,
                        onEndSession = viewModel::endMediaSession,
                    )
                    DeviceDetailTab.CAMERA -> RemoteCameraTab(
                        deviceId = device.deviceId,
                        session = uiState.mediaSession,
                        webRtcClient = viewModel.webRtcClient,
                        onStartCamera = viewModel::startCameraStream,
                        onSwitchLens = viewModel::switchCameraLens,
                        onEndSession = viewModel::endMediaSession,
                    )
                    DeviceDetailTab.LIVE_AUDIO -> LiveAudioTab(
                        deviceId = device.deviceId,
                        session = uiState.mediaSession,
                        onStartAudio = viewModel::startMicrophoneStream,
                        onSetMuted = viewModel::setRemoteAudioMuted,
                        onEndSession = viewModel::endMediaSession,
                    )
                    DeviceDetailTab.DEVICE_INFO -> DeviceInfoTab(device = device)
                }
            }
        }
    }
}

@Composable
private fun OverviewTab(
    device: Device,
    commandCount: Int,
    onQueueCommand: (CommandType) -> Unit,
    onOpenLiveAudio: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DeviceSummaryCard(device = device, onClick = {})
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Commands require Agent confirmation before transitioning to COMPLETED ($commandCount recorded).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onQueueCommand(CommandType.SYNC_STATUS) }) {
                            Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Sync Status")
                        }
                        FilledTonalButton(onClick = { onQueueCommand(CommandType.REQUEST_LOCATION) }) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Location")
                        }
                        FilledTonalButton(onClick = onOpenLiveAudio) {
                            Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Dengar")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceNotificationsTab(
    notifications: List<DeviceNotification>,
    onRequestSync: () -> Unit,
    onMarkRead: (String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Synced Notifications (${notifications.size})", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = onRequestSync) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text("Sync")
                }
            }
        }

        if (notifications.isEmpty()) {
            item {
                DwixEmptyState(
                    icon = Icons.Outlined.Notifications,
                    title = "No Notifications From Device",
                    description = "Notification data is synced via the backend from an authorized DWIX Remote Agent.",
                    actionLabel = "Request Notification Sync",
                    onAction = onRequestSync,
                )
            }
        } else {
            val grouped = notifications.groupBy { it.appName }
            grouped.forEach { (appName, list) ->
                item(key = "app_$appName") {
                    Text(
                        text = "$appName (${list.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(list, key = { it.notificationId }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title ?: "(No title)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (item.isSensitiveRedacted) {
                                        "Sensitive content redacted by Agent"
                                    } else {
                                        item.content.orEmpty()
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = DwixFormatters.formatTimestamp(item.postedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!item.isRead) {
                                IconButton(onClick = { onMarkRead(item.notificationId) }) {
                                    Icon(Icons.Outlined.MarkEmailRead, contentDescription = "Mark read")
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
private fun DeviceInfoTab(device: Device) {
    val rows = listOf(
        "Device ID" to device.deviceId,
        "Manufacturer" to device.manufacturer,
        "Model" to device.model,
        "Android Version" to "${device.androidVersion} (SDK ${device.sdkInt})",
        "Agent Version" to device.agentAppVersion,
        "Protocol Version" to device.protocolVersion,
        "Battery" to (device.batteryPercent?.let { "$it% (${DwixFormatters.formatCharging(device.chargingState)})" } ?: "Unavailable"),
        "Storage Available" to DwixFormatters.formatBytes(device.storageAvailableBytes),
        "Storage Total" to DwixFormatters.formatBytes(device.storageTotalBytes),
        "Network" to DwixFormatters.formatNetwork(device.networkConnectivity),
        "Wi-Fi Connected" to if (device.wifiConnected) "Yes" else "No",
        "Device Uptime" to DwixFormatters.formatUptime(device.uptimeMillis),
        "Last Online" to DwixFormatters.formatFullDateTime(device.lastOnlineAt),
        "Last Sync" to DwixFormatters.formatFullDateTime(device.lastSyncAt),
        "Paired At" to DwixFormatters.formatFullDateTime(device.pairedAt),
    )

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(rows) { (label, value) ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
