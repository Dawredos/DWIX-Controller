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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import com.dwixlabs.remotecontroller.domain.model.PairingSession
import com.dwixlabs.remotecontroller.domain.model.PairingState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    viewModel: DevicesViewModel,
    onOpenDeviceDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialPairingCode: String? = null,
    onInitialPairingCodeConsumed: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    var showPairingSheet by remember { mutableStateOf(false) }
    var prefilledPairingCode by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<Device?>(null) }
    var revokeTarget by remember { mutableStateOf<Device?>(null) }

    LaunchedEffect(initialPairingCode) {
        if (initialPairingCode != null) {
            prefilledPairingCode = initialPairingCode
            showPairingSheet = true
            onInitialPairingCodeConsumed()
        }
    }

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
        floatingActionButton = {
            FloatingActionButton(onClick = { showPairingSheet = true }) {
                Icon(Icons.Outlined.Add, contentDescription = "Pair New Device")
            }
        },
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
                    title = "Paired Devices",
                    subtitle = "Protocol v1.0.0 • Multi-device authorized fleet",
                    trailing = {
                        FilterChip(
                            selected = uiState.showRevokedDevices,
                            onClick = viewModel::toggleShowRevoked,
                            label = { Text("Show Revoked") },
                        )
                    },
                )
            }

            if (uiState.pairingSessions.isNotEmpty()) {
                item {
                    Text(
                        text = "Pairing Sessions",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(
                    items = uiState.pairingSessions,
                    key = { it.pairingId },
                ) { session ->
                    PairingSessionCard(
                        session = session,
                        onCopyCode = {
                            clipboard.setText(AnnotatedString(session.formattedCode))
                        },
                        onCopyUri = {
                            clipboard.setText(AnnotatedString(session.qrUri))
                        },
                        onCancel = { viewModel.cancelPairingSession(session.pairingId) },
                    )
                }
            }

            if (uiState.devices.isEmpty()) {
                item {
                    DwixEmptyState(
                        icon = Icons.Outlined.Devices,
                        title = "No Devices Paired",
                        description = "Generate a pairing code to claim on a DWIX Remote Agent, or enter a code generated by an Agent device.",
                        actionLabel = "Start Pairing",
                        onAction = { showPairingSheet = true },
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
                                if (device.authorizationState != AuthorizationState.REVOKED) {
                                    IconButton(onClick = { revokeTarget = device }) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = "Revoke authorization",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(64.dp)) }
        }
    }

    if (showPairingSheet) {
        PairingBottomSheet(
            initialCode = prefilledPairingCode,
            onDismiss = {
                showPairingSheet = false
                prefilledPairingCode = null
            },
            onGenerateCode = { customName ->
                viewModel.generatePairingCode(customName)
                showPairingSheet = false
                prefilledPairingCode = null
            },
            onJoinWithCode = { code, customName ->
                viewModel.joinWithPairingCode(code, customName)
                showPairingSheet = false
                prefilledPairingCode = null
            },
        )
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
            title = { Text("Revoke Device Authorization?") },
            text = {
                Text("Revoking ${target.displayName} prevents this Controller and the Agent from communicating until re-paired.")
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
private fun PairingSessionCard(
    session: PairingSession,
    onCopyCode: () -> Unit,
    onCopyUri: () -> Unit,
    onCancel: () -> Unit,
) {
    var nowMillis by remember(session.pairingId) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session.pairingId, session.state) {
        while (session.state == PairingState.AWAITING_AGENT || session.state == PairingState.AWAITING_BACKEND_SYNC) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val remainingSec = ((session.expiresAt - nowMillis) / 1000L).coerceAtLeast(0L)
    val badgeColor = when (session.state) {
        PairingState.AWAITING_AGENT -> DwixSky
        PairingState.AWAITING_BACKEND_SYNC -> DwixAmber
        PairingState.COMPLETED -> DwixEmerald
        PairingState.EXPIRED, PairingState.CANCELLED -> DwixSlateMuted
        PairingState.FAILED -> DwixRed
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = session.formattedCode,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
                DwixStatusBadge(
                    label = session.state.name.replace('_', ' '),
                    color = badgeColor,
                )
            }

            if (!session.targetCustomName.isNullOrBlank()) {
                Text(
                    text = "Assigned name: ${session.targetCustomName}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Text(
                text = if (remainingSec > 0 && (session.state == PairingState.AWAITING_AGENT || session.state == PairingState.AWAITING_BACKEND_SYNC)) {
                    "Expires in ${remainingSec / 60}m ${remainingSec % 60}s • Session ID: ${session.pairingId.take(8)}"
                } else {
                    "Session ID: ${session.pairingId.take(8)} • Created ${DwixFormatters.formatFullDateTime(session.createdAt)}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = session.qrUri,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(8.dp),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCopyCode) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text("Copy Code")
                }
                OutlinedButton(onClick = onCopyUri) {
                    Text("Copy URI")
                }
                if (session.state == PairingState.AWAITING_AGENT || session.state == PairingState.AWAITING_BACKEND_SYNC) {
                    TextButton(onClick = onCancel) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairingBottomSheet(
    initialCode: String?,
    onDismiss: () -> Unit,
    onGenerateCode: (String?) -> Unit,
    onJoinWithCode: (String, String) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(if (initialCode != null) 1 else 0) }
    var customName by remember { mutableStateOf("") }
    var enteredCode by remember { mutableStateOf(initialCode?.uppercase().orEmpty()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Pair DWIX Remote Agent",
                style = MaterialTheme.typography.titleLarge,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) {
                    Text("Generate Code")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) {
                    Text("Enter Agent Code")
                }
            }

            OutlinedTextField(
                value = customName,
                onValueChange = { customName = it },
                label = { Text("Custom Device Name (optional)") },
                placeholder = { Text("e.g., Office Tablet") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (selectedTab == 0) {
                Text(
                    text = "Generates a cryptographically random 8-character Crockford Base32 pairing code and dwix://pair URI valid for 5 minutes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { onGenerateCode(customName) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Generate Pairing Code")
                }
            } else {
                OutlinedTextField(
                    value = enteredCode,
                    onValueChange = { enteredCode = it.uppercase() },
                    label = { Text("Agent Pairing Code") },
                    placeholder = { Text("XXXX-XXXX") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onJoinWithCode(enteredCode, customName) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Submit Pairing Request")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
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
