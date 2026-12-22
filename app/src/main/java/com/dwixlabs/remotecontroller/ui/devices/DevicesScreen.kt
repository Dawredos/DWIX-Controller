package com.dwixlabs.remotecontroller.ui.devices

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dwixlabs.remotecontroller.core.designsystem.component.DeviceSummaryCard
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixFormatters
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixSectionHeader
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixStatusBadge
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixAmber
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixEmerald
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixRed
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSky
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSlateMuted
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.Device
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    viewModel: DevicesViewModel,
    onOpenDeviceDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    var renameTarget by remember { mutableStateOf<Device?>(null) }
    var revokeTarget by remember { mutableStateOf<Device?>(null) }
    var deleteTarget by remember { mutableStateOf<Device?>(null) }

    LaunchedEffect(uiState.feedbackMessage, uiState.errorMessage) {
        val msg = uiState.errorMessage ?: uiState.feedbackMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                DwixSectionHeader(
                    title = "Kamera",
                    subtitle = "Terpasang otomatis lewat relay • Protocol v1.0.0",
                    trailing = {
                        FilterChip(
                            selected = uiState.showRevokedDevices,
                            onClick = viewModel::toggleShowRevoked,
                            label = { Text("Tampilkan yang diblokir") },
                        )
                    },
                )
            }

            if (uiState.devices.isEmpty()) {
                item {
                    DwixEmptyState(
                        icon = Icons.Outlined.Devices,
                        title = "Belum ada kamera",
                        description = "Tidak perlu pairing. Nyalakan DWIX Camera yang dibuild dengan PAIR_SECRET yang sama; ia muncul di sini otomatis.",
                    )
                }
            } else {
                items(
                    items = uiState.devices,
                    key = { it.deviceId },
                ) { device ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DeviceSummaryCard(
                            device = device,
                            onClick = { onOpenDeviceDetail(device.deviceId) },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "ID: ${device.deviceId.take(12)}...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row {
                                IconButton(onClick = { renameTarget = device }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "Rename device")
                                }
                                IconButton(onClick = { viewModel.openConnectionHistory(device) }) {
                                    Icon(Icons.Outlined.History, contentDescription = "Connection history")
                                }
                                if (device.authorizationState == AuthorizationState.PAUSED) {
                                    IconButton(onClick = { viewModel.resumeDevice(device.deviceId) }) {
                                        Icon(
                                            Icons.Outlined.PlayCircleOutline,
                                            contentDescription = "Resume device",
                                        )
                                    }
                                } else if (device.authorizationState != AuthorizationState.REVOKED) {
                                    IconButton(onClick = { viewModel.pauseDevice(device.deviceId) }) {
                                        Icon(
                                            Icons.Outlined.PauseCircleOutline,
                                            contentDescription = "Pause device",
                                        )
                                    }
                                }
                                if (device.authorizationState != AuthorizationState.REVOKED) {
                                    IconButton(onClick = { revokeTarget = device }) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = "Revoke authorization",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                                IconButton(onClick = { deleteTarget = device }) {
                                    Icon(
                                        Icons.Outlined.DeleteForever,
                                        contentDescription = "Delete device",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(64.dp)) }
        }
    }

    renameTarget?.let { target ->
        RenameDeviceDialog(
            device = target,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                viewModel.renameDevice(target.deviceId, newName)
                renameTarget = null
            },
        )
    }

    revokeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("Blokir perangkat ini?") },
            text = {
                Text("Perintah ke ${target.displayName} akan diblokir dan perangkat disembunyikan di Controller ini.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.revokeDevice(target.deviceId)
                        revokeTarget = null
                    },
                ) {
                    Text("Revoke")
                }
            },
            dismissButton = {
                TextButton(onClick = { revokeTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Hapus perangkat ini?") },
            text = {
                Text(
                    "${target.displayName} dan riwayat koneksinya akan dihapus permanen dari Controller ini. " +
                        "Tindakan ini tidak bisa dibatalkan; perangkat harus terpasang ulang (muncul otomatis via relay) untuk tampil kembali.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDevice(target.deviceId)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    uiState.selectedHistoryDevice?.let { device ->
        ModalBottomSheet(onDismissRequest = viewModel::closeConnectionHistory) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${device.displayName} — Connection History",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "Device ID: ${device.deviceId}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (uiState.selectedHistoryEntries.isEmpty()) {
                    Text(
                        text = "No connection history recorded yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    uiState.selectedHistoryEntries.forEach { entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(entry.eventType.name, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        DwixFormatters.formatFullDateTime(entry.timestamp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(entry.summary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}


@Composable
private fun RenameDeviceDialog(
    device: Device,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(device.deviceId) { mutableStateOf(device.displayName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Device") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Custom Device Name") },
                singleLine = true,
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
