package com.dwixlabs.remotecontroller.ui.dashboard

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
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dwixlabs.remotecontroller.core.designsystem.component.DeviceSummaryCard
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixMetricCard
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixSectionHeader
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixStatusBadge
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixAmber
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixEmerald
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSky
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSlateMuted
import com.dwixlabs.remotecontroller.domain.model.OverallConnectionStatus

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenDevicesTab: () -> Unit,
    onOpenDeviceDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val summary = uiState.summary

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            OverallConnectionBanner(
                status = summary.overallConnectionStatus,
                monitoringModeLabel = uiState.monitoringMode.label,
                isFirebaseConfigured = uiState.isFirebaseConfigured,
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DwixMetricCard(
                        title = "Registered",
                        value = summary.totalRegisteredDevices.toString(),
                        accentColor = DwixSky,
                        icon = Icons.Outlined.Devices,
                        modifier = Modifier.weight(1f),
                    )
                    DwixMetricCard(
                        title = "Online",
                        value = summary.onlineDevices.toString(),
                        accentColor = DwixEmerald,
                        icon = Icons.Outlined.CloudDone,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DwixMetricCard(
                        title = "Offline",
                        value = summary.offlineDevices.toString(),
                        accentColor = DwixSlateMuted,
                        icon = Icons.Outlined.CloudOff,
                        modifier = Modifier.weight(1f),
                    )
                    DwixMetricCard(
                        title = "Attention",
                        value = summary.attentionRequiredDevices.toString(),
                        accentColor = DwixAmber,
                        icon = Icons.Outlined.WarningAmber,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item {
            DwixSectionHeader(
                title = "Recently Active Devices",
                subtitle = if (summary.recentlyActiveDevices.isEmpty()) {
                    "Pair a DWIX Remote Agent device to monitor live telemetry"
                } else {
                    "${summary.recentlyActiveDevices.size} device(s) ordered by latest activity"
                },
                trailing = {
                    FilledTonalButton(onClick = onOpenDevicesTab) {
                        Icon(
                            imageVector = Icons.Outlined.AddLink,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text("Manage")
                    }
                },
            )
        }

        if (summary.recentlyActiveDevices.isEmpty()) {
            item {
                DwixEmptyState(
                    icon = Icons.Outlined.DevicesOther,
                    title = "No Paired Devices",
                    description = "DWIX Remote Controller does not fabricate device telemetry. Generate or enter a pairing code in Devices to link an authorized DWIX Remote Agent.",
                    actionLabel = "Pair New Device",
                    onAction = onOpenDevicesTab,
                )
            }
        } else {
            items(
                items = summary.recentlyActiveDevices,
                key = { it.deviceId },
            ) { device ->
                DeviceSummaryCard(
                    device = device,
                    onClick = { onOpenDeviceDetail(device.deviceId) },
                )
            }
        }
    }
}

@Composable
private fun OverallConnectionBanner(
    status: OverallConnectionStatus,
    monitoringModeLabel: String,
    isFirebaseConfigured: Boolean,
) {
    val (label, color, detail) = when (status) {
        OverallConnectionStatus.NO_DEVICES -> Triple(
            "Awaiting Devices",
            DwixSlateMuted,
            "No devices paired to this operator account yet.",
        )
        OverallConnectionStatus.ALL_CONNECTED -> Triple(
            "All Systems Online",
            DwixEmerald,
            "All authorized Agent devices are reachable.",
        )
        OverallConnectionStatus.PARTIALLY_CONNECTED -> Triple(
            "Partial Connectivity",
            DwixAmber,
            "Some paired devices are currently offline.",
        )
        OverallConnectionStatus.ALL_OFFLINE -> Triple(
            "All Devices Offline",
            DwixSlateMuted,
            "Paired devices are not actively connected.",
        )
        OverallConnectionStatus.BACKEND_LOCAL_ONLY -> Triple(
            "Local Mode",
            DwixSky,
            "Firestore & WebSocket sync activate in Phase 3.",
        )
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Fleet Connection Status",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DwixStatusBadge(label = label, color = color)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Mode: $monitoringModeLabel  •  Backend: ${if (isFirebaseConfigured) "Firebase Ready" else "Local Foundation"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
