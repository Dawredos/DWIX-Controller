package com.dwixlabs.remotecontroller.ui.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixFormatters
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixSectionHeader
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixStatusBadge
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixAmber
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixEmerald
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixRed
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSky
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSlateMuted
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.CommandStatus
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.RemoteCommand
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.CommandRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ActivityUiState(
    val authorizedDevices: List<Device> = emptyList(),
    val selectedDeviceId: String? = null,
    val selectedCommandType: CommandType = CommandType.SYNC_STATUS,
    val commands: List<RemoteCommand> = emptyList(),
    val feedbackMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityViewModel @Inject constructor(
    authRepository: AuthRepository,
    deviceRepository: DeviceRepository,
    private val commandRepository: CommandRepository,
) : ViewModel() {

    private val selectedDeviceId = MutableStateFlow<String?>(null)
    private val selectedCommandType = MutableStateFlow(CommandType.SYNC_STATUS)
    private val feedbackMessage = MutableStateFlow<String?>(null)

    private val devicesFlow = authRepository.authState.flatMapLatest { state ->
        when (state) {
            is AuthState.Authenticated -> deviceRepository.observeDevices(state.account.uid)
            else -> flowOf(emptyList())
        }
    }

    val uiState: StateFlow<ActivityUiState> = combine(
        devicesFlow,
        commandRepository.observeCommands(),
        selectedDeviceId,
        selectedCommandType,
        feedbackMessage,
    ) { devices, commands, pickedId, cmdType, feedback ->
        val authorized = devices.filter { it.authorizationState == AuthorizationState.AUTHORIZED }
        val effectiveId = pickedId?.takeIf { id -> authorized.any { it.deviceId == id } }
            ?: authorized.firstOrNull()?.deviceId
        ActivityUiState(
            authorizedDevices = authorized,
            selectedDeviceId = effectiveId,
            selectedCommandType = cmdType,
            commands = commands,
            feedbackMessage = feedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ActivityUiState(),
    )

    init {
        viewModelScope.launch {
            commandRepository.expireStaleCommands()
        }
    }

    fun selectDevice(deviceId: String) {
        selectedDeviceId.value = deviceId
    }

    fun selectCommandType(type: CommandType) {
        selectedCommandType.value = type
    }

    fun dispatchSelectedCommand() {
        val targetId = uiState.value.selectedDeviceId
        if (targetId == null) {
            feedbackMessage.value = "Pair an authorized device first."
            return
        }
        val cmdType = uiState.value.selectedCommandType
        viewModelScope.launch {
            commandRepository.expireStaleCommands()
            commandRepository.queueCommand(targetId, cmdType).fold(
                onSuccess = { cmd ->
                    feedbackMessage.value = "Command ${cmd.commandType.name} -> ${cmd.status.name}"
                },
                onFailure = { error ->
                    feedbackMessage.value = error.message
                },
            )
        }
    }

    fun cancelCommand(commandId: String) {
        viewModelScope.launch {
            commandRepository.cancelCommand(commandId)
        }
    }

    fun clearFeedback() {
        feedbackMessage.value = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityScreen(
    viewModel: ActivityViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                DwixSectionHeader(
                    title = "Remote Command Center",
                    subtitle = "8-state command lifecycle • Never marked COMPLETED without Agent confirmation",
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Dispatch Command", style = MaterialTheme.typography.titleMedium)

                        if (uiState.authorizedDevices.isEmpty()) {
                            Text(
                                text = "No authorized devices available. Pair a DWIX Remote Agent device to dispatch commands.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(uiState.authorizedDevices, key = { it.deviceId }) { device ->
                                    FilterChip(
                                        selected = uiState.selectedDeviceId == device.deviceId,
                                        onClick = { viewModel.selectDevice(device.deviceId) },
                                        label = { Text(device.displayName) },
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(
                                CommandType.SYNC_STATUS,
                                CommandType.REQUEST_LOCATION,
                                CommandType.SYNC_NOTIFICATIONS,
                                CommandType.SYNC_GALLERY,
                                CommandType.START_SCREEN_SHARE,
                                CommandType.START_CAMERA_STREAM,
                                CommandType.START_MICROPHONE_STREAM,
                                CommandType.TERMINATE_SESSION,
                            ).forEach { cmdType ->
                                FilterChip(
                                    selected = uiState.selectedCommandType == cmdType,
                                    onClick = { viewModel.selectCommandType(cmdType) },
                                    label = { Text(cmdType.name.replace('_', ' ')) },
                                )
                            }
                        }

                        Button(
                            onClick = viewModel::dispatchSelectedCommand,
                            enabled = uiState.authorizedDevices.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Send ${uiState.selectedCommandType.name}")
                        }
                    }
                }
            }

            if (uiState.commands.isEmpty()) {
                item {
                    DwixEmptyState(
                        icon = Icons.Outlined.History,
                        title = "No Command Activity Yet",
                        description = "Every dispatched command tracks a unique commandId, targetDeviceId, timestamp, and strict 8-state status.",
                    )
                }
            } else {
                items(uiState.commands, key = { it.commandId }) { cmd ->
                    val color = when (cmd.status) {
                        CommandStatus.COMPLETED -> DwixEmerald
                        CommandStatus.FAILED -> DwixRed
                        CommandStatus.EXECUTING, CommandStatus.ACCEPTED -> DwixSky
                        CommandStatus.PENDING, CommandStatus.DELIVERED -> DwixAmber
                        CommandStatus.CANCELLED, CommandStatus.EXPIRED -> DwixSlateMuted
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(cmd.commandType.name, style = MaterialTheme.typography.titleMedium)
                                DwixStatusBadge(label = cmd.status.name, color = color)
                            }
                            Text(
                                text = "Command ID: ${cmd.commandId.take(12)}... • Target: ${cmd.targetDeviceId.take(12)}...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            (cmd.errorMessage ?: cmd.responseSummary)?.let { detail ->
                                Text(detail, style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Created ${DwixFormatters.formatFullDateTime(cmd.createdAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (!cmd.status.isTerminal) {
                                    TextButton(onClick = { viewModel.cancelCommand(cmd.commandId) }) {
                                        Text("Cancel")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
